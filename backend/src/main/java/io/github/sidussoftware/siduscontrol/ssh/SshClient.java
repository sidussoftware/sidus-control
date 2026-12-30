package io.github.sidussoftware.siduscontrol.ssh;

import io.github.sidussoftware.siduscontrol.ssh.SshException.Reason;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Talks to the servers with the ssh programs of the system, never through a shell. */
@Component
public class SshClient {

  private static final Logger log = LoggerFactory.getLogger(SshClient.class);

  private static final String CONNECT_SECONDS = "5";

  /**
   * For the name, the connection and the login together. The limit of ssh itself starts again for
   * each address of a name, and covers neither DNS nor a server that stops in the middle.
   */
  private static final Duration LOGIN_LIMIT = Duration.ofMillis(5500);

  private static final Duration STATUS_LIMIT = Duration.ofSeconds(20);

  /** What ssh prints, with LogLevel=VERBOSE, when the server has let the panel in. */
  private static final LimitedProcess.Sign LOGGED_IN =
      new LimitedProcess.Sign("Authenticated to ", LOGIN_LIMIT);

  private static final Pattern SCANNED_KEY =
      Pattern.compile("^[^#\\s]\\S* ssh-ed25519 (" + HostKey.FORMAT + ")$", Pattern.MULTILINE);

  private static final Pattern OTHER_HOST_KEY =
      Pattern.compile("^Host key verification failed|no matching host key type", Pattern.MULTILINE);
  private static final Pattern REFUSED =
      Pattern.compile(
          "^sidus@\\S+: Permission denied \\(|Too many authentication failures", Pattern.MULTILINE);

  private final PanelKey panelKey;

  public SshClient(PanelKey panelKey) {
    this.panelKey = panelKey;
  }

  /**
   * Asks a server for its host key. Whoever answers at that address can answer anything: somebody
   * has to compare the fingerprint.
   *
   * @param address an IP address or a DNS name, already checked
   */
  public HostKey scan(String address, int port) {
    var result =
        run(
            LOGIN_LIMIT,
            null,
            List.of(
                "ssh-keyscan",
                "-T",
                CONNECT_SECONDS,
                "-t",
                "ed25519",
                "-p",
                String.valueOf(port),
                "--",
                address));
    var key = SCANNED_KEY.matcher(result.output());
    if (key.find()) {
      return new HostKey(key.group(1));
    }
    if ((result.output() + result.errors()).contains(" SSH-2.0-")) {
      throw failure(
          address, port, Reason.INVALID_RESPONSE, "SSH answers without an ed25519 key", result);
    }
    throw failure(address, port, Reason.UNREACHABLE, "SSH does not answer there", result);
  }

  /**
   * Runs {@code status} on a server.
   *
   * @param key the only host key accepted
   * @return what the server printed, at most 1 MB: still to be checked
   */
  public String status(UUID serverId, String address, int port, HostKey key) {
    LimitedProcess.Result result;
    try {
      Path knownHosts = Files.createTempFile("known-hosts", null); // only this user can read it
      try {
        Files.writeString(knownHosts, serverId + " ssh-ed25519 " + key.base64() + "\n");
        result = run(STATUS_LIMIT, LOGGED_IN, sshCommand(serverId, address, port, knownHosts));
      } finally {
        Files.deleteIfExists(knownHosts);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    if (result.tooMuchOutput()) {
      throw failure(address, port, Reason.INVALID_RESPONSE, "The answer is too long", result);
    }
    if (!result.signSeen()) {
      throw connectionFailure(address, port, result);
    }
    // From here on the errors are those of the script, which can write what it wants.
    if (result.timedOut()) {
      throw failure(
          address, port, Reason.SCRIPT_FAILED, "The script did not finish in time", result);
    }
    if (result.exitCode() != 0) {
      throw failure(address, port, Reason.SCRIPT_FAILED, "The script failed", result);
    }
    return result.output();
  }

  private static SshException connectionFailure(
      String address, int port, LimitedProcess.Result result) {
    if (OTHER_HOST_KEY.matcher(result.errors()).find()) {
      return failure(
          address, port, Reason.HOST_KEY_CHANGED, "The server has another host key", result);
    }
    if (REFUSED.matcher(result.errors()).find()) {
      return failure(
          address, port, Reason.KEY_REJECTED, "SSH answers, but refuses the panel's key", result);
    }
    String message =
        result.timedOut()
            ? "SSH did not let the panel in within 5 seconds" // also when DNS does not answer
            : "The SSH connection failed";
    return failure(address, port, Reason.UNREACHABLE, message, result);
  }

  private List<String> sshCommand(UUID serverId, String address, int port, Path knownHosts) {
    return List.of(
        "ssh",
        "-F",
        "/dev/null",
        "-T",
        "-i",
        panelKey.file().toString(),
        "-p",
        String.valueOf(port),
        "-l",
        "sidus",
        "-o",
        "LogLevel=VERBOSE",
        "-o",
        "BatchMode=yes",
        "-o",
        "IdentitiesOnly=yes",
        "-o",
        "StrictHostKeyChecking=yes",
        "-o",
        "HostKeyAlgorithms=ssh-ed25519",
        "-o",
        "HostKeyAlias=" + serverId,
        "-o",
        "UserKnownHostsFile=" + knownHosts,
        "-o",
        "GlobalKnownHostsFile=/dev/null",
        "-o",
        "ConnectTimeout=" + CONNECT_SECONDS,
        "--",
        address,
        "status");
  }

  private static LimitedProcess.Result run(
      Duration limit, LimitedProcess.Sign sign, List<String> command) {
    try {
      return LimitedProcess.run(limit, sign, command);
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot run " + command.getFirst(), e);
    }
  }

  private static SshException failure(
      String address, int port, Reason reason, String message, LimitedProcess.Result result) {
    log.warn("{} port {}: {}: {}", address, port, message, lastWords(result.errors()));
    return new SshException(reason, message);
  }

  /** The end, where ssh says why it failed. The server can write there too: one line, no codes. */
  private static String lastWords(String errors) {
    String line = errors.replaceAll("[^\\x20-\\x7e]+", " ").strip();
    return line.substring(Math.max(0, line.length() - 300));
  }
}
