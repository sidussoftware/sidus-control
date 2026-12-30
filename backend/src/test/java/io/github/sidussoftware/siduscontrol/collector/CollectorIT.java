package io.github.sidussoftware.siduscontrol.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatException;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.sidussoftware.siduscontrol.IntegrationTest;
import io.github.sidussoftware.siduscontrol.TestServer;
import io.github.sidussoftware.siduscontrol.server.ServerReadings;
import io.github.sidussoftware.siduscontrol.ssh.HostKey;
import io.github.sidussoftware.siduscontrol.ssh.SshClient;
import io.github.sidussoftware.siduscontrol.ssh.SshException;
import io.github.sidussoftware.siduscontrol.ssh.SshException.Reason;
import io.github.sidussoftware.siduscontrol.status.StatusParser;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@ExtendWith(OutputCaptureExtension.class)
class CollectorIT extends IntegrationTest {

  private static final String SERVERS = "/api/v1/servers";
  private static final Duration MINUTE = Duration.ofMinutes(1);

  @Autowired private JdbcClient db;
  @Autowired private JsonMapper json;
  @Autowired private ServerReadings readings;
  @Autowired private StatusParser parser;
  @Autowired private Collector realCollector;

  private final Map<UUID, FakeServer> fakes = new ConcurrentHashMap<>();
  private Collector collector;

  /** A server that answers as the test says. */
  private final class FakeServer {

    final UUID id = UUID.randomUUID();
    final ObjectNode status =
        (ObjectNode)
            json.readTree(
                """
                {"scriptVersion": 2, "role": "apps", "docker": "root", "appsDir": "/srv/apps",
                 "hostname": "host-1", "bootId": "boot", "cores": 2, "uptimeSeconds": 0,
                 "memory": {"totalBytes": 4000, "availableBytes": 1000},
                 "disk": {"totalBytes": 9000, "usedBytes": 3000},
                 "containers": [], "containersError": null}
                """);
    volatile RuntimeException failure;
    volatile CountDownLatch blockedUntil;
    volatile int calls;

    String answer() {
      calls++;
      if (blockedUntil != null) {
        try {
          assertThat(blockedUntil.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
          throw new IllegalStateException(e);
        }
      }
      if (failure != null) {
        throw failure;
      }
      // 25% of CPU, 1000 bytes per second in, 500 out
      long seconds = clock.instant().getEpochSecond() - 1_700_000_000;
      status.put("uptimeSeconds", seconds);
      status.putObject("cpu").put("totalTicks", seconds * 200).put("idleTicks", seconds * 150);
      status.putObject("network").put("rxBytes", seconds * 1000).put("txBytes", seconds * 500);
      for (JsonNode container : status.get("containers")) {
        if (container.get("state").asString().equals("running")) {
          ((ObjectNode) container).put("cpuNanos", seconds * 200_000_000); // 10% of two cores
        }
      }
      return json.writeValueAsString(status);
    }

    ObjectNode container(String id) {
      var container =
          (ObjectNode)
              json.readTree(
                  """
                  {"name": "shop-app-1", "project": "shop", "service": "app",
                   "image": "example/shop:1.4.0", "state": "running", "health": null, "exitCode": 0,
                   "restartPolicy": "always", "restartCount": 0,
                   "startedAt": "2026-12-08T10:00:00Z", "cpuNanos": 0, "memoryBytes": 700}
                  """);
      ((ArrayNode) status.get("containers")).add(container.put("id", id));
      return container;
    }

    void fails(Reason reason) {
      failure = new SshException(reason, "It failed", "details from ssh");
    }

    void docker(String error) {
      status.put("containersError", error);
    }

    JsonNode view() throws Exception {
      return read(SERVERS + "/" + id);
    }
  }

  @BeforeEach
  void start() {
    db.sql("DELETE FROM servers").update();
    collector = newCollector();
  }

  @AfterEach
  void stop() {
    collector.stop();
  }

  private Collector newCollector() {
    var ssh =
        new SshClient(null) {
          @Override
          public String status(UUID serverId, String address, int port, HostKey key) {
            return fakes.get(serverId).answer();
          }
        };
    return new Collector(readings, ssh, parser, clock);
  }

  private FakeServer server(String name) {
    var server = new FakeServer();
    fakes.put(server.id, server);
    db.sql(
            """
            INSERT INTO servers (id, name, address, ssh_port, host_key, role, docker, docker_user, status)
            VALUES (?, ?, ?, 22, 'key', 'READ_ONLY', 'ROOTLESS', 'deploy', 'PENDING')
            """)
        .params(server.id, name, name + ".example.com")
        .update();
    return server;
  }

  /** One round, waiting for every reading. */
  private void round() throws Exception {
    waitFor(collector.startRound());
  }

  private static void waitFor(List<Future<?>> round) throws Exception {
    for (Future<?> reading : round) {
      reading.get(20, TimeUnit.SECONDS);
    }
  }

  private void nextRound() throws Exception {
    clock.advance(MINUTE);
    round();
  }

  private JsonNode read(String path) throws Exception {
    var response = mvc.perform(get(path).with(owner())).andExpect(status().isOk()).andReturn();
    return json.readTree(response.getResponse().getContentAsString());
  }

  private JsonNode container(FakeServer server) throws Exception {
    JsonNode containers = read("/api/v1/containers?serverId=" + server.id);
    assertThat(containers).hasSize(1);
    return containers.get(0);
  }

  private void send(MockHttpServletRequestBuilder request, String body) throws Exception {
    mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body).with(owner()))
        .andExpect(status().is2xxSuccessful());
  }

  private int samples(FakeServer server) {
    return db.sql("SELECT count(*) FROM metric_samples WHERE server_id = ?")
        .param(server.id)
        .query(Integer.class)
        .single();
  }

  private static Instant instant(JsonNode node, String field) {
    return Instant.parse(node.get(field).asString());
  }

  private static List<String> warnings(CapturedOutput output, FakeServer server) {
    return output
        .toString()
        .lines()
        .filter(line -> line.contains(server.id.toString()) && !line.contains(" INFO "))
        .toList();
  }

  @Test
  void aReadingFillsThePages() throws Exception {
    var web = server("web");
    web.container("a").put("health", "healthy");
    web.container("b").put("state", "exited").putNull("project").putNull("service");
    var waiting = server("waiting");
    db.sql("UPDATE servers SET host_key = NULL WHERE id = ?").param(waiting.id).update();

    round();
    assertThat(web.view().at("/current/cpuPercent").isNull()).isTrue();
    nextRound();

    JsonNode servers = read(SERVERS);
    assertThat(servers).hasSize(2);
    assertThat(servers.get(0).get("name").asString()).isEqualTo("waiting");
    assertThat(servers.get(0).get("status").asString()).isEqualTo("PENDING");
    assertThat(servers.get(0).get("current").isNull()).isTrue();
    assertThat(waiting.calls).isZero();
    assertThat(servers.get(1)).isEqualTo(web.view());
    var expected =
        """
        {"id": "%s", "name": "web", "address": "web.example.com", "sshPort": 22, "confirmed": true,
         "status": "OK", "statusSince": "%s", "lastContactAt": "%s", "lastError": null, "dockerError": null,
         "scriptOutdated": false, "role": "APPS", "docker": "ROOT", "dockerUser": null,
         "appsDir": "/srv/apps", "hostname": "host-1", "cores": 2, "uptimeSeconds": %d,
         "current": {"cpuPercent": 25.0, "memoryUsed": 3000, "memoryTotal": 4000, "diskUsed": 3000,
           "diskTotal": 9000, "rxBytesPerSecond": 1000.0, "txBytesPerSecond": 500.0},
         "containersTotal": 2, "containersOk": 1}
        """
            .formatted(
                web.id,
                clock.instant().minus(MINUTE),
                clock.instant(),
                clock.instant().getEpochSecond() - 1_700_000_000);
    mvc.perform(get(SERVERS + "/" + web.id).with(owner()))
        .andExpect(content().json(expected, JsonCompareMode.STRICT));

    JsonNode containers = read("/api/v1/containers");
    assertThat(containers).hasSize(2);
    JsonNode running = containers.get(0);
    assertThat(running.get("serverId").asString()).isEqualTo(web.id.toString());
    assertThat(running.get("serverName").asString()).isEqualTo("web");
    assertThat(running.get("app").asString()).isEqualTo("shop");
    assertThat(running.get("container").asString()).isEqualTo("app");
    assertThat(running.get("image").asString()).isEqualTo("example/shop:1.4.0");
    assertThat(running.get("version").asString()).isEqualTo("1.4.0");
    assertThat(running.get("status").asString()).isEqualTo("OK");
    assertThat(running.get("problem").asBoolean()).isFalse();
    assertThat(instant(running, "startedAt")).isEqualTo(Instant.parse("2026-12-08T10:00:00Z"));
    assertThat(running.get("cpuPercent").asDouble()).isEqualTo(10.0);
    assertThat(running.get("memoryBytes").asInt()).isEqualTo(700);
    JsonNode stopped = containers.get(1);
    assertThat(stopped.get("app").asString()).isEqualTo("shop-app-1");
    assertThat(stopped.get("container").asString()).isEqualTo("shop-app-1");
    assertThat(stopped.get("status").asString()).isEqualTo("STOPPED");
    assertThat(stopped.get("problem").asBoolean()).isTrue();
    assertThat(read("/api/v1/containers?serverId=" + waiting.id)).isEmpty();
  }

  @Test
  void unknownServersAreNotFound() throws Exception {
    for (String path : List.of(SERVERS + "/%s", "/api/v1/containers?serverId=%s")) {
      mvc.perform(get(path.formatted(UUID.randomUUID())).with(owner()))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
  }

  @Test
  void oneFailureIsIgnoredTwoAreUnreachable() throws Exception {
    var web = server("web");
    web.container("a");
    round();
    nextRound();
    Instant lastContact = clock.instant();
    JsonNode before = web.view();

    web.fails(Reason.KEY_REJECTED);
    nextRound();
    assertThat(web.view()).isEqualTo(before);
    assertThat(container(web).get("status").asString()).isEqualTo("OK");

    nextRound();
    nextRound();
    JsonNode after = web.view();
    assertThat(after.get("status").asString()).isEqualTo("UNREACHABLE");
    assertThat(after.get("lastError").asString()).isEqualTo("KEY_REJECTED");
    assertThat(instant(after, "statusSince")).isEqualTo(lastContact);
    assertThat(instant(after, "lastContactAt")).isEqualTo(lastContact);
    assertThat(after.get("current")).isEqualTo(before.get("current"));
    assertThat(after.at("/current/cpuPercent").asDouble()).isEqualTo(25.0);
    assertThat(after.get("containersTotal").asInt()).isEqualTo(1);
    assertThat(after.get("containersOk").asInt()).isZero();
    assertThat(container(web).get("status").asString()).isEqualTo("UNKNOWN");
    assertThat(instant(container(web), "statusSince")).isEqualTo(lastContact);
    assertThat(container(web).get("memoryBytes").isNull()).isTrue();
    assertThat(samples(web)).isEqualTo(2);
  }

  // The panel was off, or its collector is stuck: nobody knows how the server is now.
  @Test
  void anOkWithoutReadingsLastsThreeMinutes() throws Exception {
    var web = server("web");
    web.container("a");
    round();
    Instant lastContact = clock.instant();
    JsonNode before = web.view();
    web.fails(Reason.KEY_REJECTED);
    nextRound(); // one failure is ignored, so its reason must not appear later either

    clock.advance(Duration.ofMinutes(2));
    assertThat(web.view()).isEqualTo(before);
    expectContainer(web, "OK", false, lastContact);

    clock.advance(Duration.ofMillis(1));
    JsonNode after = web.view();
    assertThat(after.get("status").asString()).isEqualTo("UNREACHABLE");
    assertThat(instant(after, "statusSince")).isEqualTo(lastContact);
    assertThat(instant(after, "lastContactAt")).isEqualTo(lastContact);
    assertThat(after.get("lastError").isNull()).isTrue();
    assertThat(after.get("current")).isEqualTo(before.get("current"));
    assertThat(after.get("containersTotal").asInt()).isEqualTo(1);
    assertThat(after.get("containersOk").asInt()).isZero();
    expectContainer(web, "UNKNOWN", false, lastContact);
    assertThat(container(web).get("memoryBytes").isNull()).isTrue();

    web.failure = null;
    round();
    assertThat(web.view().get("status").asString()).isEqualTo("OK");
    expectContainer(web, "OK", false, lastContact);
  }

  @Test
  void aServerNeverReachedIsUnreachableSinceTheFirstFailure() throws Exception {
    var web = server("web");
    web.fails(Reason.UNREACHABLE);
    round();
    Instant firstFailure = clock.instant();
    assertThat(web.view().get("status").asString()).isEqualTo("PENDING");

    nextRound();
    assertThat(web.view().get("status").asString()).isEqualTo("UNREACHABLE");
    assertThat(instant(web.view(), "statusSince")).isEqualTo(firstFailure);
    assertThat(web.view().get("lastContactAt").isNull()).isTrue();
    assertThat(web.view().get("current").isNull()).isTrue();
  }

  @Test
  void recoversOnFirstSuccess() throws Exception {
    var web = server("web");
    web.container("a");
    round();
    web.fails(Reason.UNREACHABLE);
    nextRound();
    nextRound();

    web.failure = null;
    nextRound();
    assertThat(web.view().get("status").asString()).isEqualTo("OK");
    assertThat(web.view().get("lastError").isNull()).isTrue();
    assertThat(instant(web.view(), "statusSince")).isEqualTo(clock.instant());
    assertThat(container(web).get("status").asString()).isEqualTo("OK");

    // Not two in a row
    web.fails(Reason.UNREACHABLE);
    nextRound();
    assertThat(web.view().get("status").asString()).isEqualTo("OK");
  }

  @Test
  void hostKeyChangeStopsPolling() throws Exception {
    var web = server("web");
    web.container("a");
    round();
    web.fails(Reason.HOST_KEY_CHANGED);
    nextRound();
    assertThat(web.view().get("status").asString()).isEqualTo("HOST_KEY_CHANGED");
    assertThat(web.view().get("lastError").asString()).isEqualTo("HOST_KEY_CHANGED");
    assertThat(instant(web.view(), "statusSince")).isEqualTo(clock.instant());
    assertThat(container(web).get("status").asString()).isEqualTo("UNKNOWN");

    web.failure = null;
    clock.advance(Duration.ofHours(1));
    round();
    assertThat(web.calls).isEqualTo(2);
    assertThat(web.view().get("status").asString()).isEqualTo("HOST_KEY_CHANGED");

    // Confirmed, but not read yet
    db.sql("UPDATE servers SET status = 'PENDING'").update();
    assertThat(container(web).get("status").asString()).isEqualTo("UNKNOWN");
    assertThat(web.view().get("containersOk").asInt()).isZero();
  }

  @Test
  void anOutageDoesNotChangeSinceWhenAContainerIsStopped() throws Exception {
    var web = server("web");
    var app = web.container("a").put("state", "exited");
    round();
    Instant stopped = clock.instant();
    clock.advance(Duration.ofDays(3));
    round();
    Instant lastSeen = clock.instant();

    web.fails(Reason.UNREACHABLE);
    nextRound();
    nextRound();
    expectContainer(web, "UNKNOWN", false, lastSeen);
    web.failure = null;
    nextRound();
    expectContainer(web, "STOPPED", true, stopped);
    lastSeen = clock.instant();

    web.docker("DOCKER_UNREACHABLE");
    nextRound();
    expectContainer(web, "UNKNOWN", false, lastSeen);
    web.docker(null);
    nextRound();
    expectContainer(web, "STOPPED", true, stopped);

    // It starts again during an outage.
    web.docker("DOCKER_UNREACHABLE");
    nextRound();
    app.put("state", "running");
    web.docker(null);
    nextRound();
    expectContainer(web, "OK", false, clock.instant());
  }

  @Test
  void aStateThatTheRulesDoNotKnowIsAStatusLikeTheOthers() throws Exception {
    var web = server("web");
    web.container("a").put("state", "removing");
    round();
    Instant start = clock.instant();
    nextRound();
    expectContainer(web, "UNKNOWN", false, start);
    assertThat(web.view().get("containersOk").asInt()).isZero();

    web.docker("DOCKER_UNREACHABLE");
    nextRound();
    expectContainer(web, "UNKNOWN", false, start);
  }

  private void expectContainer(FakeServer server, String status, boolean problem, Instant since)
      throws Exception {
    JsonNode container = container(server);
    assertThat(container.get("status").asString()).isEqualTo(status);
    assertThat(container.get("problem").asBoolean()).isEqualTo(problem);
    assertThat(instant(container, "statusSince")).isEqualTo(since);
  }

  @Test
  void aRealServerFromTheFirstReadingToAnotherHostKey() throws Exception {
    var body =
        """
        {"name":"real","address":"%s","sshPort":%d,"role":"APPS","docker":"ROOT",
         "appsDir":"/srv/apps"}
        """
            .formatted(TestServer.address(), TestServer.sshPort());
    var added =
        mvc.perform(
                post(SERVERS).contentType(MediaType.APPLICATION_JSON).content(body).with(owner()))
            .andReturn();
    JsonNode answer = json.readTree(added.getResponse().getContentAsString());
    String path = SERVERS + "/" + answer.get("id").asString();
    TestServer.install(answer.get("configLine").asString());
    confirm(path);

    waitFor(realCollector.startRound());
    JsonNode view = read(path);
    assertThat(view.get("status").asString()).isEqualTo("OK");
    assertThat(view.at("/current/memoryTotal").asLong()).isPositive();
    assertThat(view.get("containersTotal").asInt()).isPositive();

    TestServer.changeHostKey();
    clock.advance(MINUTE);
    waitFor(realCollector.startRound());
    assertThat(read(path).get("status").asString()).isEqualTo("HOST_KEY_CHANGED");
    assertThat(realCollector.startRound()).isEmpty();

    clock.advance(MINUTE);
    confirm(path);
    assertThat(read(path).get("status").asString()).isEqualTo("PENDING");
    assertThat(read(path).get("lastError").isNull()).isTrue();
    assertThat(instant(read(path), "statusSince")).isEqualTo(clock.instant());
    waitFor(realCollector.startRound());
    assertThat(read(path).get("status").asString()).isEqualTo("OK");
  }

  private void confirm(String path) throws Exception {
    var probe = mvc.perform(post(path + "/probe").with(owner())).andExpect(status().isOk());
    send(post(path + "/confirm"), probe.andReturn().getResponse().getContentAsString());
  }

  @Test
  void aSlowServerDoesNotDelayTheOthers() throws Exception {
    var slow = server("slow");
    var fast = server("fast");
    slow.blockedUntil = new CountDownLatch(1);

    var first = collector.startRound();
    assertThat(first).hasSize(2);
    waitForSamples(fast, 1);
    clock.advance(MINUTE);
    var second = collector.startRound();
    assertThat(second).hasSize(1);
    waitFor(second);
    assertThat(samples(fast)).isEqualTo(2);
    assertThat(slow.calls).isEqualTo(1);

    slow.blockedUntil.countDown();
    waitFor(first);
    nextRound();
    assertThat(slow.calls).isEqualTo(2);
    assertThat(samples(slow)).isEqualTo(2);
    assertThat(samples(fast)).isEqualTo(3);
  }

  private void waitForSamples(FakeServer server, int number) throws Exception {
    for (int i = 0; i < 200 && samples(server) < number; i++) {
      Thread.sleep(50);
    }
    assertThat(samples(server)).isEqualTo(number);
  }

  @Test
  void statusSinceMovesOnlyWhenStatusChanges() throws Exception {
    var web = server("web");
    var app = web.container("a");
    round();
    Instant start = clock.instant();
    nextRound();
    assertThat(instant(web.view(), "statusSince")).isEqualTo(start);
    assertThat(instant(container(web), "statusSince")).isEqualTo(start);
    String id = container(web).get("id").asString();

    app.put("health", "unhealthy");
    nextRound();
    Instant unhealthy = clock.instant();
    nextRound();
    assertThat(container(web).get("status").asString()).isEqualTo("UNHEALTHY");
    assertThat(instant(container(web), "statusSince")).isEqualTo(unhealthy);
    assertThat(container(web).get("id").asString()).isEqualTo(id);
  }

  @Test
  void restartCountGrowthIsRemembered10Minutes() throws Exception {
    var web = server("web");
    var app = web.container("a").put("restartCount", 3);
    round();
    assertThat(container(web).get("status").asString()).isEqualTo("OK");

    app.put("restartCount", 4);
    collector.stop();
    collector = newCollector(); // the panel may restart in the meantime
    nextRound();
    assertThat(container(web).get("status").asString()).isEqualTo("RESTARTING");
    clock.advance(Duration.ofMinutes(9));
    nextRound();
    assertThat(container(web).get("status").asString()).isEqualTo("RESTARTING");
    nextRound();
    assertThat(container(web).get("status").asString()).isEqualTo("OK");
  }

  @Test
  void vanishedContainersDisappear() throws Exception {
    var web = server("web");
    web.container("a");
    web.container("b");
    round();
    String first = read("/api/v1/containers").get(0).get("id").asString();
    assertThat(web.view().get("containersTotal").asInt()).isEqualTo(2);

    web.status.putArray("containers");
    web.container("c"); // the same name, created again
    nextRound();
    assertThat(container(web).get("id").asString()).isNotEqualTo(first);
    assertThat(instant(container(web), "statusSince")).isEqualTo(clock.instant());

    web.status.put("docker", "none");
    nextRound();
    assertThat(read("/api/v1/containers")).isEmpty();
    assertThat(web.view().get("containersTotal").asInt()).isZero();
  }

  @Test
  void dockerErrorKeepsTheLastContainersAsUnknown() throws Exception {
    var web = server("web");
    web.container("a");
    round();

    JsonNode containers = web.status.get("containers").deepCopy();
    web.status.putArray("containers");
    web.docker("DOCKER_UNREACHABLE");
    Instant lastSeen = clock.instant();
    nextRound();
    nextRound();
    assertThat(web.view().get("status").asString()).isEqualTo("OK");
    assertThat(web.view().get("dockerError").asString()).isEqualTo("DOCKER_UNREACHABLE");
    assertThat(web.view().get("containersTotal").asInt()).isEqualTo(1);
    assertThat(web.view().get("containersOk").asInt()).isZero();
    assertThat(container(web).get("status").asString()).isEqualTo("UNKNOWN");
    assertThat(container(web).get("problem").asBoolean()).isFalse();
    assertThat(instant(container(web), "statusSince")).isEqualTo(lastSeen);
    assertThat(container(web).get("cpuPercent").isNull()).isTrue();
    assertThat(container(web).get("memoryBytes").isNull()).isTrue();
    assertThat(samples(web)).isEqualTo(3);

    web.docker(null);
    web.status.set("containers", containers);
    nextRound();
    assertThat(web.view().get("dockerError").isNull()).isTrue();
    assertThat(container(web).get("status").asString()).isEqualTo("OK");
  }

  @Test
  void rolesAndFolderComeFromTheServer() throws Exception {
    var web = server("web");
    round();
    assertThat(web.view().get("role").asString()).isEqualTo("APPS");
    assertThat(web.view().get("appsDir").asString()).isEqualTo("/srv/apps");

    web.status.put("role", "read-only").putNull("appsDir").put("docker", "rootless");
    nextRound();
    assertThat(web.view().get("role").asString()).isEqualTo("READ_ONLY");
    assertThat(web.view().get("appsDir").isNull()).isTrue();
    assertThat(web.view().get("docker").asString()).isEqualTo("ROOTLESS");
    assertThat(web.view().get("dockerUser").asString()).isEqualTo("deploy");

    // A new line that the owner never gives to the installer
    send(
        post(SERVERS + "/" + web.id + "/config-line"),
        "{\"role\":\"READ_ONLY\",\"docker\":\"ROOT\"}");
    assertThat(web.view().get("docker").asString()).isEqualTo("ROOT");
    assertThat(web.view().get("dockerUser").isNull()).isTrue();
    nextRound();
    assertThat(web.view().get("docker").asString()).isEqualTo("ROOTLESS");
    assertThat(web.view().get("dockerUser").asString()).isEqualTo("deploy");
  }

  @Test
  void anOldScriptIsReported() throws Exception {
    var web = server("web");
    round();
    db.sql("UPDATE servers SET script_version = 1").update();
    assertThat(web.view().get("scriptOutdated").asBoolean()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aServerDeletedWhileItIsReadStaysDeleted(boolean answers, CapturedOutput output)
      throws Exception {
    var web = server("web");
    web.container("a");
    round();

    whileReading(
        web,
        answers,
        () ->
            mvc.perform(delete(SERVERS + "/" + web.id).with(owner()))
                .andExpect(status().isNoContent()));

    assertThat(read(SERVERS)).isEmpty();
    assertThat(samples(web)).isZero();
    assertThat(read("/api/v1/containers")).isEmpty();
    assertThat(warnings(output, web)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aReadingOfTheOldAddressIsDropped(boolean answers) throws Exception {
    var web = server("web");
    round();
    web.status.put("hostname", "other");

    whileReading(
        web,
        answers,
        () ->
            send(
                put(SERVERS + "/" + web.id),
                "{\"name\":\"web\",\"address\":\"10.0.0.9\",\"sshPort\":22}"));

    assertThat(web.view().get("status").asString()).isEqualTo("OK");
    assertThat(web.view().get("hostname").asString()).isEqualTo("host-1");
    assertThat(samples(web)).isEqualTo(1);
    // The next one counts.
    nextRound();
    assertThat(samples(web)).isEqualTo(answers ? 2 : 1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"another key", "key"})
  void aReadingFromBeforeAConfirmationIsDropped(String confirmed) throws Exception {
    var web = server("web");
    round();

    whileReading(
        web,
        false,
        () ->
            db.sql("UPDATE servers SET status = 'PENDING', host_key = ?")
                .param(confirmed)
                .update());

    assertThat(web.view().get("status").asString()).isEqualTo("PENDING");
  }

  /** The failure is the one that would be stored at once. */
  private void whileReading(FakeServer server, boolean answers, Change change) throws Exception {
    server.blockedUntil = new CountDownLatch(1);
    if (!answers) {
      server.fails(Reason.HOST_KEY_CHANGED);
    }
    clock.advance(MINUTE);
    var reading = collector.startRound();
    while (server.calls < 2) {
      Thread.sleep(10);
    }
    change.run();
    server.blockedUntil.countDown();
    waitFor(reading);
  }

  private interface Change {
    void run() throws Exception;
  }

  @Test
  void renamingAServerWhileItIsReadLosesNothing() throws Exception {
    var web = server("web");
    round();
    whileReading(
        web,
        true,
        () ->
            send(
                put(SERVERS + "/" + web.id),
                "{\"name\":\"new\",\"address\":\"web.example.com\",\"sshPort\":22}"));

    assertThat(web.view().get("name").asString()).isEqualTo("new");
    assertThat(samples(web)).isEqualTo(2);
  }

  @Test
  void anUnexpectedErrorCountsAsAFailedReadingOfThatServerOnly() throws Exception {
    var broken = server("broken");
    var web = server("web");
    broken.failure = new IllegalStateException("A bug");
    round();
    nextRound();
    assertThat(broken.view().get("status").asString()).isEqualTo("UNREACHABLE");
    assertThat(samples(web)).isEqualTo(2);

    broken.failure = null;
    nextRound();
    assertThat(broken.view().get("status").asString()).isEqualTo("OK");
  }

  @Test
  void aRoundThatFailsDoesNotStopTheNext() throws Exception {
    var web = server("web");
    db.sql("ALTER TABLE servers RENAME TO servers_away").update();
    try {
      assertThatException().isThrownBy(collector::startRound);
    } finally {
      db.sql("ALTER TABLE servers_away RENAME TO servers").update();
    }
    round();
    assertThat(samples(web)).isEqualTo(1);
  }

  @Test
  void currentValuesSurviveARestartOfThePanel() throws Exception {
    var web = server("web");
    round();
    nextRound();
    JsonNode before = web.view();

    collector.stop();
    collector = newCollector();
    clock.advance(Duration.ofMinutes(2));
    assertThat(web.view()).isEqualTo(before);
    clock.advance(Duration.ofHours(5));
    assertThat(web.view().get("status").asString()).isEqualTo("UNREACHABLE");
    assertThat(web.view().get("current")).isEqualTo(before.get("current"));

    round();
    assertThat(web.view().get("status").asString()).isEqualTo("OK");
    assertThat(web.view().at("/current/cpuPercent").isNull()).isTrue();
    assertThat(web.view().at("/current/memoryUsed").asInt()).isEqualTo(3000);
    nextRound();
    assertThat(web.view().at("/current/cpuPercent").asDouble()).isEqualTo(25.0);
  }

  @Test
  void garbageIsRefusedAndLoggedOnceWithoutItsContent(CapturedOutput output) throws Exception {
    var web = server("web");
    round();
    web.status.put("role", "TOPSECRET");
    for (int i = 0; i < 5; i++) {
      nextRound();
    }
    assertThat(web.view().get("status").asString()).isEqualTo("UNREACHABLE");
    assertThat(web.view().get("lastError").asString()).isEqualTo("INVALID_RESPONSE");
    assertThat(warnings(output, web))
        .hasSize(2) // the first failure, and the change of status
        .allMatch(line -> line.contains("role") && !line.contains("TOPSECRET"));
  }

  @ParameterizedTest
  @EnumSource(value = Reason.class, names = "HOST_KEY_CHANGED", mode = EnumSource.Mode.EXCLUDE)
  void logsChangesOnly(Reason reason, CapturedOutput output) throws Exception {
    var web = server("web");
    round();
    nextRound();
    assertThat(warnings(output, web)).isEmpty();

    web.fails(reason);
    for (int i = 0; i < 5; i++) {
      nextRound();
    }
    assertThat(warnings(output, web))
        .hasSize(2)
        .allMatch(line -> line.contains("It failed: details from ssh"));
  }

  // The limit on what a browser sends is not for what a server answers.
  @Test
  void anAnswerOfAlmost1MbWithAThousandContainersIsStored() throws Exception {
    var web = server("web");
    for (int i = 0; i < 1000; i++) {
      web.container("c" + i);
    }
    web.status.put("newer", "x".repeat(1024 * 1024 - 10 - web.answer().length() - 10));
    assertThat(web.answer()).hasSizeGreaterThan(1024 * 1024 - 100);
    round();
    assertThat(web.view().get("containersTotal").asInt()).isEqualTo(1000);
    web.status.putArray("containers");
    nextRound();
    assertThat(web.view().get("containersTotal").asInt()).isZero();
  }
}
