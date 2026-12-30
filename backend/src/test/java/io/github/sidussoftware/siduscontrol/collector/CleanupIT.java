package io.github.sidussoftware.siduscontrol.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.github.sidussoftware.siduscontrol.IntegrationTest;
import io.github.sidussoftware.siduscontrol.account.LoginThrottle;
import io.github.sidussoftware.siduscontrol.activity.ActivityService;
import io.github.sidussoftware.siduscontrol.metrics.MetricRepository;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class CleanupIT extends IntegrationTest {

  @Autowired private JdbcClient db;
  @Autowired private Cleanup cleanup;
  @Autowired private MetricRepository metrics;
  @Autowired private ActivityService activities;

  @Test
  void cleanupDeletesOlderThan30Days() {
    db.sql("DELETE FROM servers").update();
    db.sql("DELETE FROM activities").update();
    for (String name : new String[] {"a", "b"}) {
      addServer(name);
    }
    Instant limit = clock.instant().minus(Duration.ofDays(30));
    for (Instant at : new Instant[] {limit.minusMillis(1), limit, clock.instant()}) {
      db.sql(
              """
              INSERT INTO metric_samples
                (id, server_id, sampled_at, memory_used, memory_total, disk_used, disk_total)
              SELECT gen_random_uuid(), id, ?, 1, 1, 1, 1 FROM servers
              """)
          .param(Timestamp.from(at))
          .update();
      db.sql(
              "INSERT INTO activities (id, type, created_at) VALUES (gen_random_uuid(), 'LOGIN_OK', ?)")
          .param(Timestamp.from(at))
          .update();
    }

    cleanup.run();

    assertThat(count("metric_samples")).isEqualTo(4);
    assertThat(count("activities")).isEqualTo(2);
    for (String column : new String[] {"metric_samples.sampled_at", "activities.created_at"}) {
      String table = column.substring(0, column.indexOf('.'));
      assertThat(db.sql("SELECT min(" + column + ") FROM " + table).query(Timestamp.class).single())
          .isEqualTo(Timestamp.from(limit));
    }
  }

  @Test
  void cleanupAlsoForgetsTheAddressesOfOldLogins() {
    LoginThrottle throttle = mock();

    new Cleanup(metrics, activities, throttle, clock).run();

    verify(throttle).forgetOldAddresses();
  }

  private void addServer(String name) {
    db.sql(
            """
            INSERT INTO servers (id, name, address, ssh_port, role, docker, status)
            VALUES (?, ?, ?, 22, 'READ_ONLY', 'NONE', 'OK')
            """)
        .params(UUID.randomUUID(), name, name)
        .update();
  }

  private int count(String table) {
    return db.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
  }
}
