package io.github.sidussoftware.siduscontrol.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.sidussoftware.siduscontrol.IntegrationTest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class MetricsIT extends IntegrationTest {

  @Autowired private JdbcClient db;
  @Autowired private TransactionOperations transaction;

  // Not the application's, which reads only the small bodies of the requests.
  private final JsonMapper json = new JsonMapper();

  private UUID server;

  @BeforeEach
  void addServer() {
    db.sql("DELETE FROM servers").update();
    server = addServer("web");
  }

  private UUID addServer(String name) {
    UUID id = UUID.randomUUID();
    db.sql(
            """
            INSERT INTO servers (id, name, address, ssh_port, role, docker, status)
            VALUES (?, ?, ?, 22, 'READ_ONLY', 'NONE', 'PENDING')
            """)
        .params(id, name, name)
        .update();
    return id;
  }

  private void sample(Instant at, Double cpu, Double rx, int memoryUsed) {
    db.sql(
            """
            INSERT INTO metric_samples (id, server_id, sampled_at, cpu_percent, rx_bytes_per_second,
              tx_bytes_per_second, memory_used, memory_total, disk_used, disk_total)
            VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, ?, 200, 0, 0)
            """)
        .params(server, Timestamp.from(at), cpu, rx, rx, memoryUsed)
        .update();
  }

  private ResultActions request(UUID id, String query) throws Exception {
    return mvc.perform(get("/api/v1/servers/" + id + "/metrics" + query).with(owner()));
  }

  private JsonNode metrics(String range) throws Exception {
    var response = request(server, "?range=" + range).andExpect(status().isOk()).andReturn();
    return json.readTree(response.getResponse().getContentAsString());
  }

  @ParameterizedTest
  @CsvSource({"1h,60,61", "6h,60,361", "24h,240,361", "7d,1680,361", "30d,7200,361"})
  void bucketsPerRange(String range, long bucketSeconds, int number) throws Exception {
    long now = clock.instant().getEpochSecond();
    Instant current = Instant.ofEpochSecond(now - now % bucketSeconds);
    Instant before = current.minusSeconds(3 * bucketSeconds);
    sample(before, null, null, 50);
    sample(before.plusSeconds(10), 10.0, 100.0, 100);
    sample(before.plusSeconds(bucketSeconds).minusMillis(1), 40.0, 300.0, 150);
    sample(current, null, 0.0, 20);

    JsonNode metrics = metrics(range);

    JsonNode points = metrics.get("points");
    assertThat(points).hasSize(number);
    for (int i = 0; i < number; i++) {
      assertThat(Instant.parse(points.get(i).get("at").asString()))
          .isEqualTo(current.minusSeconds((number - 1 - i) * bucketSeconds));
    }
    JsonNode full = points.get(number - 4);
    assertThat(full.get("cpuAvg").asDouble()).isEqualTo(25.0);
    assertThat(full.get("cpuMax").asDouble()).isEqualTo(40.0);
    assertThat(full.get("rxAvg").asDouble()).isEqualTo(200.0);
    assertThat(full.get("txMax").asDouble()).isEqualTo(300.0);
    assertThat(full.get("memoryAvg").asDouble()).isEqualTo(50.0); // percent, like the CPU
    assertThat(full.get("memoryMax").asDouble()).isEqualTo(75.0);
    assertThat(full.get("diskAvg").isNull()).isTrue(); // a server without a size for its disk
    JsonNode missing = points.get(number - 3);
    assertThat(missing).hasSize(11);
    missing
        .properties()
        .forEach(
            value -> assertThat(value.getValue().isNull()).isEqualTo(!value.getKey().equals("at")));
    JsonNode last = points.get(number - 1);
    assertThat(last.get("cpuAvg").isNull()).isTrue();
    assertThat(last.get("rxAvg").asDouble()).isZero();
  }

  @Test
  void impossibleNumbersDoNotBreakTheChart() throws Exception {
    double highest = (double) Long.MAX_VALUE;
    sample(clock.instant(), 100.0, highest, 1);
    sample(clock.instant().minusMillis(1), 100.0, highest, 1);
    metrics("30d");
  }

  @ParameterizedTest
  @ValueSource(strings = {"?range=2h", "?range=", "", "?range=1h%0A"})
  void anUnknownRangeIsRefused(String query) throws Exception {
    request(server, query)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.errors[*].field").value(contains("range")));
  }

  @Test
  void anUnknownServerIsNotFound() throws Exception {
    request(UUID.randomUUID(), "?range=1h")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  // Rows and not milliseconds, which depend on what else the machine is doing.
  @Test
  void noRequestReadsMoreSamplesThanItNeedsWith20Servers() throws Exception {
    for (int i = 2; i <= 20; i++) {
      addServer("server-" + i);
    }
    // In the order in which they arrive: all the servers, every minute.
    int rows =
        db.sql(
                """
                INSERT INTO metric_samples (id, server_id, sampled_at, cpu_percent, memory_used,
                  memory_total, disk_used, disk_total, rx_bytes_per_second, tx_bytes_per_second)
                SELECT gen_random_uuid(), s.id, ?::timestamptz - make_interval(mins => minute),
                  random() * 100, random() * 4e9, 4e9, 1e10, 4e10, random() * 1e6, random() * 1e6
                FROM generate_series(43199, 0, -1) AS minute CROSS JOIN servers s
                """)
            .param(Timestamp.from(clock.instant()))
            .update();
    assertThat(rows).isEqualTo(864_000);
    db.sql("ANALYZE metric_samples").update();

    int ofOneServer = 43_200;
    assertThat(samplesRead(() -> metrics("30d"))).isLessThanOrEqualTo(ofOneServer);
    assertThat(
            samplesRead(
                () -> mvc.perform(get("/api/v1/servers").with(owner())).andExpect(status().isOk())))
        .isLessThanOrEqualTo(20);
    assertThat(
            samplesRead(() ->
                mvc.perform(delete("/api/v1/servers/" + server).with(owner()))
                    .andExpect(status().isNoContent())))
        .isLessThanOrEqualTo(ofOneServer);
    assertThat(db.sql("SELECT count(*) FROM metric_samples").query(Integer.class).single())
        .isEqualTo(19 * ofOneServer);

    db.sql("TRUNCATE metric_samples").update();
  }

  // Compiling the query of the charts takes much longer than running it.
  @Test
  void queriesAreNotCompiled() {
    assertThat(db.sql("SHOW jit").query(String.class).single()).isEqualTo("off");
  }

  private interface Request {
    void send() throws Exception;
  }

  /** In one transaction, whose counters PostgreSQL gives at once and without those of others. */
  private long samplesRead(Request request) {
    return transaction.execute(status -> {
      // The work of parallel processes would not be counted.
      db.sql("SET LOCAL max_parallel_workers_per_gather = 0").update();
      long before = samplesRead();
      try {
        request.send();
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
      return samplesRead() - before;
    });
  }

  private long samplesRead() {
    return db.sql(
            """
            SELECT seq_tup_read + idx_tup_fetch FROM pg_stat_xact_user_tables
            WHERE relname = 'metric_samples'
            """)
        .query(Long.class)
        .single();
  }
}
