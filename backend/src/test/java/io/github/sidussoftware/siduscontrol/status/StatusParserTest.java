package io.github.sidussoftware.siduscontrol.status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;

import io.github.sidussoftware.siduscontrol.ssh.SshException;
import jakarta.validation.Validation;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class StatusParserTest {

  private static final String ANSWER =
      """
      {"scriptVersion":1,"role":"apps","docker":"rootless","appsDir":"/srv/apps","hostname":"apps-01",
      "bootId":"6f6504af-bc65-466f-8945-d37c59fbc6b5","cores":2,"uptimeSeconds":1814400.55,
      "cpu":{"totalTicks":600,"idleTicks":450},"memory":{"totalBytes":4000,"availableBytes":1000},
      "disk":{"totalBytes":9000,"usedBytes":5000},"network":{"rxBytes":70,"txBytes":80},
      "containers":[{"id":"%s","name":"kutt-app-1","project":"kutt","service":"app",
      "image":"kutt/kutt:v3.2.6","state":"running","health":"healthy","exitCode":137,
      "restartPolicy":"unless-stopped","restartCount":3,"startedAt":"2026-12-08T10:00:00.123456789Z",
      "cpuNanos":123456789012,"memoryBytes":42000000}],"containersError":null}
      """
          .formatted("a".repeat(64));

  private static final JsonMapper JSON = new JsonMapper();

  private final StatusParser parser =
      new StatusParser(Validation.buildDefaultValidatorFactory().getValidator());

  private void assertRefused(String answer) {
    assertThatExceptionOfType(SshException.class)
        .isThrownBy(() -> parser.parse(answer))
        .returns(SshException.Reason.INVALID_RESPONSE, SshException::reason);
  }

  @Test
  void readsEveryField() {
    assertThat(parser.parse(ANSWER))
        .isEqualTo(
            new StatusReport(
                1,
                Role.APPS,
                DockerMode.ROOTLESS,
                "/srv/apps",
                "apps-01",
                "6f6504af-bc65-466f-8945-d37c59fbc6b5",
                2,
                1814400.55,
                new StatusReport.Cpu(600, 450),
                new StatusReport.Memory(4000, 1000),
                new StatusReport.Disk(9000, 5000),
                new StatusReport.Network(70, 80),
                List.of(
                    new ContainerReport(
                        "a".repeat(64),
                        "kutt-app-1",
                        "kutt",
                        "app",
                        "kutt/kutt:v3.2.6",
                        "running",
                        "healthy",
                        137,
                        "unless-stopped",
                        3,
                        Instant.parse("2026-12-08T10:00:00.123456789Z"),
                        123456789012L,
                        42000000L)),
                null));
  }

  @Test
  void readsAServerWithoutDocker() {
    var report =
        parser.parse(
            ANSWER
                .replace("\"apps\"", "\"read-only\"")
                .replace("rootless", "none")
                .replace("\"/srv/apps\"", "null")
                .replaceAll("(?s)\\[.*]", "[]"));
    assertThat(report.role()).isEqualTo(Role.READ_ONLY);
    assertThat(report.docker()).isEqualTo(DockerMode.NONE);
    assertThat(report.containers()).isEmpty();
  }

  // A newer script may say more.
  @Test
  void unknownFieldsInStatusAreIgnored() {
    assertThat(
            parser.parse(
                ANSWER
                    .replace("\"cores\"", "\"swap\":{\"a\":[1]},\"cores\"")
                    .replace("\"exitCode\"", "\"ports\":[80],\"exitCode\"")))
        .isEqualTo(parser.parse(ANSWER));
  }

  /** Keeps the parser in step with the schema: what is required there, and what can be null. */
  @TestFactory
  List<DynamicTest> everyFieldOfTheSchemaIsRequired() {
    var tests = new ArrayList<DynamicTest>();
    JsonNode schema = JSON.readTree(Path.of("../server/status.schema.json").toFile());
    collect(tests, schema, "");
    collect(tests, schema.at("/properties/containers/items"), "/containers/0");
    assertThat(tests).hasSizeGreaterThan(50);
    return tests;
  }

  private void collect(List<DynamicTest> tests, JsonNode schema, String parent) {
    for (JsonNode required : schema.get("required")) {
      String field = required.asString();
      JsonNode rules = schema.get("properties").get(field);
      // appsDir can be null only with the other role
      boolean nullable =
          (rules.path("type").toString() + rules.path("enum")).contains("null")
              && !field.equals("appsDir");
      tests.add(
          DynamicTest.dynamicTest(
              parent + "/" + field + " missing",
              () -> {
                JsonNode answer = JSON.readTree(ANSWER);
                ((ObjectNode) answer.at(parent)).remove(field);
                assertRefused(answer.toString());
              }));
      tests.add(
          DynamicTest.dynamicTest(
              parent + "/" + field + (nullable ? " can be null" : " cannot be null"),
              () -> {
                JsonNode answer = JSON.readTree(ANSWER);
                ((ObjectNode) answer.at(parent)).putNull(field);
                if (nullable) {
                  assertThatNoException().isThrownBy(() -> parser.parse(answer.toString()));
                } else {
                  assertRefused(answer.toString());
                }
              }));
      if (rules.has("required")) {
        collect(tests, rules, parent + "/" + field);
      }
    }
  }

  /** Every field of the schema, with a value of every type that the schema does not allow. */
  @TestFactory
  List<DynamicTest> noFieldAcceptsAnotherType() {
    var tests = new ArrayList<DynamicTest>();
    JsonNode schema = JSON.readTree(Path.of("../server/status.schema.json").toFile());
    collectWrongTypes(tests, schema, "");
    collectWrongTypes(tests, schema.at("/properties/containers/items"), "/containers/0");
    assertThat(tests).hasSizeGreaterThan(200);
    return tests;
  }

  private void collectWrongTypes(List<DynamicTest> tests, JsonNode schema, String parent) {
    for (var property : schema.get("properties").properties()) {
      JsonNode rules = property.getValue();
      String allowed = rules.path("type").toString();
      for (String value :
          List.of(
              "0",
              "1",
              "1790000000",
              "1.5",
              "\"0\"",
              "\"1790000000\"",
              "\"\"",
              "true",
              "[]",
              "{}")) {
        String type =
            switch (JSON.readTree(value).getNodeType()) {
              case NUMBER -> value.contains(".") ? "number" : "integer";
              default -> JSON.readTree(value).getNodeType().name().toLowerCase(Locale.ROOT);
            };
        boolean right =
            allowed.contains(type)
                || (allowed.contains("number") && type.equals("integer"))
                // An empty object is refused anyway: its fields are missing.
                || (allowed.contains("object") && type.equals("object"));
        // The schema says only "string", but this one is a moment.
        if (right && !(property.getKey().equals("startedAt"))) {
          continue;
        }
        tests.add(
            DynamicTest.dynamicTest(
                parent + "/" + property.getKey() + " = " + value,
                () -> {
                  JsonNode answer = JSON.readTree(ANSWER);
                  ((ObjectNode) answer.at(parent)).set(property.getKey(), JSON.readTree(value));
                  assertRefused(answer.toString());
                }));
      }
      if (rules.has("required")) {
        collectWrongTypes(tests, rules, parent + "/" + property.getKey());
      }
    }
  }

  // jq 1.6 writes large integers like this.
  @Test
  void integersCanHaveAnExponent() {
    var report =
        parser.parse(
            ANSWER.replace("123456789012", "1e+17").replace(":70", ":1.2345678901234568e+17"));
    assertThat(report.containers().getFirst().cpuNanos()).isEqualTo(100_000_000_000_000_000L);
    assertThat(report.network().rxBytes()).isEqualTo(123_456_789_012_345_680L);
  }

  // jq 1.6 writes 12345.00 as 12345.
  @ParameterizedTest
  @CsvSource({"12345, 12345", "0, 0", "1.2345e4, 12345", "123.5, 123.5"})
  void theUptimeCanBeAWholeNumber(String written, double uptimeSeconds) {
    assertThat(parser.parse(ANSWER.replace("1814400.55", written)).uptimeSeconds())
        .isEqualTo(uptimeSeconds);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "123456789012 | 1.5",
        "123456789012 | -1",
        "123456789012 | 1e19",
        "123456789012 | 1e1000000000",
        "123456789012 | 1e-1000000000",
        "123456789012 | \"5\"",
        "123456789012 | true",
        ":600 | :-600",
        ":137 | :1.5",
        ":137 | :99999999999",
        ":3, | :-3,",
        "1814400.55 | -1",
        "1814400.55 | 1e400",
        "1814400.55 | \"NaN\"",
        "\"cores\":2 | \"cores\":0",
        "\"cores\":2 | \"cores\":2000000000",
        "\"scriptVersion\":1 | \"scriptVersion\":0",
        "\"apps\" | \"admin\"",
        "rootless | podman",
        "\"/srv/apps\" | null",
        "\"apps\" | \"read-only\"", // which has no apps folder
        "apps-01 | a\\u0000b",
        "apps-01 | a\\nb",
        "apps-01 | a\\ud800b", // PostgreSQL refuses half a character too
        "\"apps-01\" | {}",
        "\"kutt\" | \"a\\u0000b\"",
        "2026-12-08T10 | +999999-12-08T10",
        "2026-12-08T10 | 0001-12-08T10",
        "2026-12-08T10 | yesterday",
        "\"containersError\":null | \"containersError\":\"some <b>text</b>\"",
        "\"containersError\":null} | \"containersError\":null} {}",
        "\"containers\":[ | \"containers\":[null,",
      })
  void nothingIsTrusted(String good, String bad) {
    assertThat(ANSWER).contains(good);
    assertRefused(ANSWER.replace(good, bad));
  }

  @Test
  void textsAndListsAreLimited() {
    assertRefused(ANSWER.replace("kutt/kutt", "k".repeat(10_000)));

    var answer = (ObjectNode) JSON.readTree(ANSWER);
    var containers = answer.withArray("containers");
    var container = (ObjectNode) containers.get(0);
    for (int i = 1; i < 1000; i++) {
      containers.add(container.deepCopy().put("id", "%064x".formatted(i)));
    }
    assertThat(parser.parse(answer.toString()).containers()).hasSize(1000);
    containers.add(container.deepCopy().put("id", "b"));
    assertRefused(answer.toString());
  }

  @Test
  void theSameContainerTwiceIsRefused() {
    var answer = (ObjectNode) JSON.readTree(ANSWER);
    answer.withArray("containers").add(answer.at("/containers/0").deepCopy());
    assertRefused(answer.toString());
  }

  @ParameterizedTest
  @CsvSource(value = {"''", "null", "[]", "{", "Welcome!", "'\"text\"'"})
  void refusesWhatIsNotAStatus(String answer) {
    assertRefused(answer);
  }

  // Its text goes to the interface, and to the logs.
  @Test
  void theErrorNamesTheFieldAndNotItsValue() {
    assertThatExceptionOfType(SshException.class)
        .isThrownBy(() -> parser.parse(ANSWER.replace("kutt-app-1", "\\u001b[2J")))
        .withMessageContaining("containers[0].name")
        .withMessageNotContaining("[2J");
    assertThatExceptionOfType(SshException.class)
        .isThrownBy(() -> parser.parse(ANSWER.replace("123456789012", "\"secret\"")))
        .withMessageContaining("containers.[0].cpuNanos")
        .withMessageNotContainingAny("secret", "StatusReport");
  }
}
