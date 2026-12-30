package io.github.sidussoftware.siduscontrol.ssh;

import io.github.sidussoftware.siduscontrol.config.AppProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * The key with which the panel logs in on the servers. Created at the first start; after that it is
 * never replaced, because every server would refuse the new one.
 */
@Component
public class PanelKey {

  private static final Duration LIMIT = Duration.ofSeconds(10);
  private static final Pattern PUBLIC_KEY =
      Pattern.compile("ssh-ed25519 (" + HostKey.FORMAT + ")\\s.*", Pattern.DOTALL);

  private final Path file;
  private final String publicKeyBase64;

  public PanelKey(AppProperties properties) {
    file = properties.sshKeyDir().resolve("id_ed25519");
    try {
      Files.createDirectories(properties.sshKeyDir());
      Files.setPosixFilePermissions(
          properties.sshKeyDir(), PosixFilePermissions.fromString("rwx------"));
      if (Files.notExists(file)) {
        sshKeygen("-q", "-t", "ed25519", "-N", "", "-C", "sidus-control", "-f", file.toString());
      }
      // From the private key, so that this also checks that ssh will be able to use it.
      var publicKey = PUBLIC_KEY.matcher(sshKeygen("-y", "-P", "", "-f", file.toString()));
      if (!publicKey.matches()) {
        throw unusable("it is not an ed25519 key", null);
      }
      publicKeyBase64 = publicKey.group(1);
    } catch (IOException e) {
      throw unusable(e.toString(), e);
    }
  }

  /** The public key as it stands in the configuration line. */
  public String publicKeyBase64() {
    return publicKeyBase64;
  }

  Path file() {
    return file;
  }

  private String sshKeygen(String... arguments) throws IOException {
    var command = new ArrayList<>(List.of("ssh-keygen"));
    command.addAll(List.of(arguments));
    var result = LimitedProcess.run(LIMIT, command);
    if (result.exitCode() != 0) {
      throw unusable((result.output() + result.errors()).strip(), null);
    }
    return result.output();
  }

  private IllegalStateException unusable(String why, IOException cause) {
    return new IllegalStateException(
        ("Cannot use the panel's SSH key %s (in SSH_KEY_DIR). It must be an ed25519 key without"
                + " passphrase that only the panel's user can read. The reason: %s")
            .formatted(file, why),
        cause);
  }
}
