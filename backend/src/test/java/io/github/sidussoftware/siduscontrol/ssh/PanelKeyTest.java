package io.github.sidussoftware.siduscontrol.ssh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import io.github.sidussoftware.siduscontrol.config.AppProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PanelKeyTest {

  @TempDir Path parent;

  private PanelKey start() {
    return new PanelKey(
        new AppProperties("http://localhost", "0f".repeat(32), parent.resolve("ssh"), List.of()));
  }

  private Path keyFile() {
    return parent.resolve("ssh/id_ed25519");
  }

  private static String mode(Path path) throws IOException {
    return PosixFilePermissions.toString(Files.getPosixFilePermissions(path));
  }

  @Test
  void privateKeyIsOwnerOnlyAndStable() throws Exception {
    // As a volume often is.
    Files.createDirectory(parent.resolve("ssh"));
    Files.setPosixFilePermissions(
        parent.resolve("ssh"), PosixFilePermissions.fromString("rwxr-xr-x"));

    PanelKey key = start();

    assertThat(mode(keyFile())).isEqualTo("rw-------");
    assertThat(mode(keyFile().getParent())).isEqualTo("rwx------");
    assertThat(key.publicKeyBase64()).matches("AAAAC3NzaC1lZDI1NTE5AAAAI[A-Za-z0-9+/]{43}");
    byte[] content = Files.readAllBytes(keyFile());

    assertThat(start().publicKeyBase64()).isEqualTo(key.publicKeyBase64());
    assertThat(Files.readAllBytes(keyFile())).isEqualTo(content);
  }

  @Test
  void theCommentDoesNotNameTheHost() {
    start();
    assertThat(parent.resolve("ssh/id_ed25519.pub"))
        .content()
        .matches("ssh-ed25519 \\S+ sidus-control\\n");
  }

  // The .pub file is only a copy: a backup can have lost it, or hold another one.
  @Test
  void thePublicKeyComesFromThePrivateOne() throws Exception {
    String expected = start().publicKeyBase64();
    Files.writeString(parent.resolve("ssh/id_ed25519.pub"), "ssh-ed25519 another");
    assertThat(start().publicKeyBase64()).isEqualTo(expected);
  }

  @Test
  void aDamagedKeyStopsTheStartAndIsNotReplaced() throws Exception {
    start();
    Files.writeString(keyFile(), "damaged");

    assertThatIllegalStateException()
        .isThrownBy(this::start)
        .withMessageContaining("SSH_KEY_DIR")
        .withMessageContaining(keyFile().toString());
    assertThat(keyFile()).hasContent("damaged");
  }

  // ssh would refuse it at every connection.
  @Test
  void aKeyThatOthersCanReadStopsTheStart() throws Exception {
    start();
    Files.setPosixFilePermissions(keyFile(), PosixFilePermissions.fromString("rw-r--r--"));

    assertThatIllegalStateException().isThrownBy(this::start).withMessageContaining("too open");
  }

  @Test
  void aDirectoryThatCannotBeUsedStopsTheStart() throws Exception {
    Files.writeString(parent.resolve("ssh"), "a file");

    assertThatIllegalStateException().isThrownBy(this::start).withMessageContaining("SSH_KEY_DIR");
  }
}
