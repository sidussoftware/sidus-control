package io.github.sidussoftware.siduscontrol.ssh;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.github.sidussoftware.siduscontrol.TestServer;
import io.github.sidussoftware.siduscontrol.config.AppProperties;
import io.github.sidussoftware.siduscontrol.ssh.SshException.Reason;
import io.github.sidussoftware.siduscontrol.status.ContainerReport;
import io.github.sidussoftware.siduscontrol.status.StatusParser;
import jakarta.validation.Validation;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SshClientIT {

  private static final UUID ID = UUID.randomUUID();
  private static final String GATE = "/usr/local/bin/sidus-gate";

  @TempDir static Path keys;
  private static SshClient ssh;

  @BeforeAll
  static void install() {
    PanelKey key = panelKey("panel");
    ssh = new SshClient(key);
    TestServer.install(
        "sidus1 role=apps docker=root apps-dir=/srv/apps key=" + key.publicKeyBase64());
    TestServer.run("cp -p " + GATE + " /gate.installed");
  }

  @BeforeEach
  @AfterEach
  void restoreGate() {
    TestServer.run("cp -p /gate.installed " + GATE);
  }

  @AfterEach
  void nothingIsLeftBehind() throws IOException {
    assertThat(ProcessHandle.current().children().map(child -> child.info().command().orElse("")))
        .noneMatch(command -> command.contains("ssh"));
    try (var files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
      assertThat(files).noneMatch(file -> file.getFileName().toString().startsWith("known-hosts"));
    }
  }

  private static PanelKey panelKey(String directory) {
    return new PanelKey(
        new AppProperties("http://localhost", "0f".repeat(32), keys.resolve(directory), List.of()));
  }

  private static HostKey scan() {
    return ssh.scan(TestServer.address(), TestServer.sshPort());
  }

  private static String status(SshClient client, HostKey key) {
    return client.status(ID, TestServer.address(), TestServer.sshPort(), key);
  }

  private static Reason failure(ThrowingCallable call) {
    var exception = catchThrowableOfType(SshException.class, call);
    assertThat(exception).isNotNull();
    return exception.reason();
  }

  @Test
  void readsTheRealStatus() {
    var parser = new StatusParser(Validation.buildDefaultValidatorFactory().getValidator());

    var report = parser.parse(status(ssh, scan()));

    assertThat(report.appsDir()).isEqualTo("/srv/apps");
    assertThat(report.memory().totalBytes()).isPositive();
    assertThat(report.containersError()).isNull();
    assertThat(report.containers())
        .hasSize(6)
        .extracting(ContainerReport::name)
        .contains("kutt-app-1", "we\"ird $(id) `id` \\n nàme");
  }

  @Test
  void anotherPanelsKeyIsRejected() {
    var other = new SshClient(panelKey("other"));
    assertThat(failure(() -> status(other, scan()))).isEqualTo(Reason.KEY_REJECTED);
  }

  @Test
  void changedHostKeyIsDetected() {
    HostKey before = scan();
    assertThat(status(ssh, before)).startsWith("{");

    TestServer.changeHostKey();

    assertThat(failure(() -> status(ssh, before))).isEqualTo(Reason.HOST_KEY_CHANGED);
    HostKey after = scan();
    assertThat(after).isNotEqualTo(before);
    assertThat(status(ssh, after)).startsWith("{");
  }

  // The panel knows only ed25519 keys: without one the server cannot prove who it is.
  @Test
  void aServerWithoutAnEd25519KeyIsNotTheSame() {
    HostKey before = scan();
    String rules = "/etc/ssh/sshd_config.d/00-rsa.conf";
    TestServer.run(
        "echo 'HostKey /etc/ssh/ssh_host_rsa_key' > " + rules + "; systemctl restart ssh");
    try {
      assertThat(failure(() -> status(ssh, before))).isEqualTo(Reason.HOST_KEY_CHANGED);
      assertThat(failure(SshClientIT::scan)).isEqualTo(Reason.INVALID_RESPONSE);
    } finally {
      TestServer.run("rm " + rules + "; systemctl restart ssh");
    }
  }

  @ParameterizedTest
  @CsvSource({"127.0.0.1, 1", "nowhere.invalid, 22"})
  void nobodyAnswers(String address, int port) {
    assertThat(failure(() -> ssh.scan(address, port))).isEqualTo(Reason.UNREACHABLE);
    assertThat(failure(() -> ssh.status(ID, address, port, scan()))).isEqualTo(Reason.UNREACHABLE);
  }

  @Test
  void aFailingScriptIsNotAnAnswer() {
    TestServer.replaceGate("echo '{}'; echo broken >&2; exit 3");
    assertThat(failure(() -> status(ssh, scan()))).isEqualTo(Reason.SCRIPT_FAILED);
  }

  // Whatever the script does, it is not the connection that fails, and not the identity.
  @ParameterizedTest
  @ValueSource(
      strings = {
        "exit 255",
        "kill -KILL $$",
        "echo 'Host key verification failed.' >&2; exit 255",
        "echo 'sidus@x: Permission denied (publickey).' >&2; exit 255",
      })
  void afterTheLoginOnlyTheScriptCanFail(String script) {
    TestServer.replaceGate(script);
    assertThat(failure(() -> status(ssh, scan()))).isEqualTo(Reason.SCRIPT_FAILED);
  }

  private record Slow(Reason reason, Duration time) {}

  private static Callable<Slow> timed(ThrowingCallable call) {
    return () -> {
      long start = System.nanoTime();
      Reason reason = failure(call);
      return new Slow(reason, Duration.ofNanos(System.nanoTime() - start));
    };
  }

  @Test
  void sshNeverHangs() throws Exception {
    HostKey key = scan();
    TestServer.replaceGate("echo '{'; sleep 60");
    var loopback = InetAddress.getLoopbackAddress();
    var clients = new CopyOnWriteArrayList<Socket>();
    try (var silent = new ServerSocket(0, 50, loopback); // accepts, and never says anything
        var full = new ServerSocket(0, 1, loopback); // drops the packets of new connections
        var threads = Executors.newVirtualThreadPerTaskExecutor();
        // Stops after the first line of SSH. Closed before the threads, one of which waits on it.
        var stalled = new ServerSocket(0, 50, loopback)) {
      for (int i = 0; i < 4; i++) {
        var client = new Socket();
        client.setSoTimeout(1);
        clients.add(client);
        try {
          client.connect(new InetSocketAddress(loopback, full.getLocalPort()), 100);
        } catch (IOException e) {
          break; // the queue is full
        }
      }
      threads.submit(() -> {
        while (true) {
          var client = stalled.accept();
          clients.add(client);
          client.getOutputStream().write("SSH-2.0-OpenSSH_9.6\r\n".getBytes(US_ASCII));
        }
      });
      String here = loopback.getHostAddress();
      var unreachable = new ArrayList<Callable<Slow>>();
      for (int port : new int[] {silent.getLocalPort(), full.getLocalPort()}) {
        unreachable.add(timed(() -> ssh.scan(here, port)));
        unreachable.add(timed(() -> ssh.status(ID, here, port, key)));
      }
      unreachable.add(timed(() -> ssh.status(ID, here, stalled.getLocalPort(), key)));
      var sleeping = threads.submit(timed(() -> status(ssh, key)));

      for (var result : threads.invokeAll(unreachable)) {
        assertThat(result.get().reason()).isEqualTo(Reason.UNREACHABLE);
        assertThat(result.get().time()).isBetween(Duration.ofSeconds(4), Duration.ofSeconds(6));
      }
      assertThat(sleeping.get().reason()).isEqualTo(Reason.SCRIPT_FAILED);
      assertThat(sleeping.get().time()).isBetween(Duration.ofSeconds(19), Duration.ofSeconds(21));
    } finally {
      for (var client : clients) {
        client.close();
      }
    }
  }

  @ParameterizedTest
  @CsvSource({"yes", "yes >&2", "head -c 1100000 /dev/zero"})
  void hugeAnswerIsCut(String script) throws Exception {
    HostKey key = scan();
    TestServer.replaceGate(script);

    var answer = timed(() -> status(ssh, key)).call();

    assertThat(answer.reason()).isEqualTo(Reason.INVALID_RESPONSE);
    assertThat(answer.time()).isLessThan(Duration.ofSeconds(10));
  }

  @Test
  void anAnswerOfOneMegabyteIsRead() {
    TestServer.replaceGate("head -c 1000000 /dev/zero | tr '\\0' x; echo noise >&2");
    assertThat(status(ssh, scan())).hasSize(1_000_000);
  }
}
