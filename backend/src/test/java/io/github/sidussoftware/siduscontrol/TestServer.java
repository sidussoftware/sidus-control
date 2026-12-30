package io.github.sidussoftware.siduscontrol;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Pattern;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.MountableFile;

/**
 * A disposable server with systemd and sshd, the same as in the installer's own tests. One for all
 * test classes: each installs what it needs.
 */
public final class TestServer {

  private static final String GATE = "/usr/local/bin/sidus-gate";
  private static final Path FILES = Path.of("../server").toAbsolutePath().normalize();
  private static final GenericContainer<?> CONTAINER = start();

  private TestServer() {}

  private static GenericContainer<?> start() {
    var image =
        new ImageFromDockerfile("sidus-control-test-server", false)
            .withFileFromPath("Dockerfile", FILES.resolve("test/Dockerfile"))
            .withBuildArg("BASE", "ubuntu:24.04");
    var container =
        new GenericContainer<>(image)
            .withPrivilegedMode(true)
            .withCreateContainerCmdModifier(
                command -> command.getHostConfig().withCgroupnsMode("private"))
            .withTmpFs(Map.of("/run", "rw", "/tmp", "rw"))
            .withCopyFileToContainer(
                MountableFile.forHostPath(FILES.resolve("sidus-setup.sh")), "/sidus-setup.sh")
            .withCopyFileToContainer(
                MountableFile.forHostPath(FILES.resolve("test/fake-docker.py")), "/fake-docker.py")
            .withExposedPorts(22)
            .waitingFor(
                Wait.forSuccessfulCommand("systemctl is-active ssh || systemctl start ssh")
                    .withStartupTimeout(Duration.ofSeconds(60)));
    container.start();
    run("systemd-run -q python3 /fake-docker.py /var/run/docker.sock", container);
    return container;
  }

  public static String address() {
    return CONTAINER.getHost();
  }

  public static int sshPort() {
    return CONTAINER.getMappedPort(22);
  }

  /** Runs the installer, and returns the fingerprint that it prints. */
  public static String install(String configLine) {
    String output = run("bash /sidus-setup.sh --yes <<<'" + configLine + "'");
    var fingerprint = Pattern.compile("Host fingerprint: (\\S+)").matcher(output);
    if (!fingerprint.find()) {
      throw new IllegalStateException("No fingerprint in: " + output);
    }
    return fingerprint.group(1);
  }

  /** Puts something else in the place of the installed script, as whoever controls a server can. */
  public static void replaceGate(String script) {
    CONTAINER.copyFileToContainer(Transferable.of("#!/bin/bash\n" + script + "\n", 0755), GATE);
  }

  public static void changeHostKey() {
    run(
        """
        rm /etc/ssh/ssh_host_ed25519_key*
        ssh-keygen -A
        systemctl restart ssh
        """);
  }

  public static String run(String script) {
    return run(script, CONTAINER);
  }

  private static String run(String script, GenericContainer<?> container) {
    try {
      var result = container.execInContainer("bash", "-ec", script);
      if (result.getExitCode() != 0) {
        throw new IllegalStateException(script + ": " + result);
      }
      return result.getStdout();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }
}
