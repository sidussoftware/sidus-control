package io.github.sidussoftware.siduscontrol.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.sidussoftware.siduscontrol.config.AppProperties;
import io.github.sidussoftware.siduscontrol.ssh.PanelKey;
import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.Role;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The rules and values are those of server/test/cases/10-config-line.sh. */
class ConfigLineTest {

  @TempDir static Path keys;
  private static PanelKey key;
  private static final Validator VALIDATOR =
      Validation.buildDefaultValidatorFactory().getValidator();

  @BeforeAll
  static void createKey() {
    key = new PanelKey(new AppProperties("http://localhost", "0f".repeat(32), keys, List.of()));
  }

  private static List<String> invalidFields(ServerSettings settings) {
    return VALIDATOR.validate(settings).stream()
        .map(violation -> violation.getPropertyPath().toString())
        .sorted()
        .toList();
  }

  private static List<String> invalidFieldsWithFolder(String appsDir) {
    return invalidFields(new ServerSettings(Role.APPS, DockerMode.ROOT, null, appsDir));
  }

  @ParameterizedTest
  @CsvSource({
    "APPS, ROOT, , /srv/apps, role=apps docker=root apps-dir=/srv/apps",
    "APPS, ROOT, , /srv/apps/, role=apps docker=root apps-dir=/srv/apps",
    "APPS, ROOTLESS, deploy, /home/deploy/my.apps_1-x,"
        + " role=apps docker=rootless docker-user=deploy apps-dir=/home/deploy/my.apps_1-x",
    "READ_ONLY, ROOTLESS, _d-1, , role=read-only docker=rootless docker-user=_d-1",
    "READ_ONLY, ROOT, , , role=read-only docker=root",
    "READ_ONLY, NONE, , , role=read-only docker=none",
    "APPS, ROOT, , /etcetera/apps, role=apps docker=root apps-dir=/etcetera/apps",
  })
  void configLineMatchesTheInstallerRules(
      Role role, DockerMode docker, String dockerUser, String appsDir, String line) {
    var settings = new ServerSettings(role, docker, dockerUser, appsDir);

    assertThat(invalidFields(settings)).isEmpty();
    assertThat(ConfigLine.of(key, settings, List.of()))
        .isEqualTo("sidus1 key=" + key.publicKeyBase64() + " " + line);
  }

  @Test
  void theLineSaysWhereThePanelConnectsFrom() {
    var settings = new ServerSettings(Role.READ_ONLY, DockerMode.NONE, null, null);
    assertThat(ConfigLine.of(key, settings, List.of("192.0.2.0/24", "2001:db8::1")))
        .endsWith(" docker=none from=192.0.2.0/24,2001:db8::1");
  }

  @ParameterizedTest
  @CsvSource({
    ", ROOT, , , role",
    "READ_ONLY, , , , docker",
    "APPS, NONE, , /srv/apps, docker",
    "READ_ONLY, ROOTLESS, , , dockerUser",
    "READ_ONLY, ROOTLESS, '', , dockerUser",
    "READ_ONLY, NONE, deploy, , dockerUser",
    "READ_ONLY, ROOT, deploy, , dockerUser",
    "READ_ONLY, ROOTLESS, root, , dockerUser",
    "READ_ONLY, ROOTLESS, sidus, , dockerUser",
    "READ_ONLY, ROOTLESS, ALL, , dockerUser",
    "READ_ONLY, ROOTLESS, 'deploy,root', , dockerUser",
    "READ_ONLY, ROOTLESS, 'a b', , dockerUser",
    "READ_ONLY, ROOT, , /srv/apps, appsDir",
    "APPS, ROOT, , , appsDir",
  })
  void theWrongFieldIsNamed(
      Role role, DockerMode docker, String dockerUser, String appsDir, String field) {
    assertThat(invalidFields(new ServerSettings(role, docker, dockerUser, appsDir)))
        .containsExactly(field);
  }

  @Test
  void userNamesHaveAtMost32Characters() {
    for (int length : new int[] {32, 33}) {
      var settings =
          new ServerSettings(Role.READ_ONLY, DockerMode.ROOTLESS, "a".repeat(length), null);
      assertThat(invalidFields(settings)).hasSize(length - 32);
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "/",
        "srv/apps",
        "/srv",
        "/srv/",
        "/srv/../etc",
        "/srv//apps",
        "/srv/apps//",
        "//srv/apps",
        "/./etc/x",
        "/srv/.",
        "/srv/./x",
        "/srv/a..b",
        "/srv/apps;id",
        "/srv/$(id)",
        "/srv/a b",
        "/srv/apps\n",
        "/srv/è",
        "/etc/x",
        "/usr/x",
        "/bin/x",
        "/sbin/x",
        "/lib/x",
        "/lib64/x",
        "/boot/x",
        "/dev/x",
        "/proc/x",
        "/sys/x",
        "/run/x",
        "/root/x",
        "/tmp/x"
      })
  void theFolderFollowsTheInstallerRules(String appsDir) {
    assertThat(invalidFieldsWithFolder(appsDir)).containsExactly("appsDir");
  }

  /** Otherwise "the script on this server is old" never appears, or never goes away. */
  @Test
  void thePanelKnowsTheVersionOfTheScript() throws IOException {
    assertThat(Files.readString(Path.of("../server/sidus-setup.sh")))
        .contains("\nSCRIPT_VERSION=" + Server.CURRENT_SCRIPT_VERSION + "\n");
  }

  /** The installer refuses more than 4000 characters; the addresses have at most 2000. */
  @Test
  void theLineIsNeverTooLong() {
    String longest = "/srv/" + "a".repeat(507);
    assertThat(invalidFieldsWithFolder(longest)).isEmpty();
    assertThat(invalidFieldsWithFolder(longest + "a")).containsExactly("appsDir");
    assertThat(invalidFieldsWithFolder("/a".repeat(100_000))).containsExactly("appsDir");
  }
}
