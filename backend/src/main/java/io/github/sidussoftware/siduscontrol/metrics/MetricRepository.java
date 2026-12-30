package io.github.sidussoftware.siduscontrol.metrics;

import io.github.sidussoftware.siduscontrol.metrics.MetricHistory.Point;
import io.github.sidussoftware.siduscontrol.metrics.SampleCalculator.HostSample;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.id.uuid.UuidVersion7Strategy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The samples of the servers, one a minute. */
@Repository
public class MetricRepository {

  private final JdbcClient db;

  MetricRepository(JdbcClient db) {
    this.db = db;
  }

  public void save(UUID serverId, Instant at, HostSample sample) {
    db.sql(
            """
            INSERT INTO metric_samples (id, server_id, sampled_at, cpu_percent, memory_used,
              memory_total, disk_used, disk_total, rx_bytes_per_second, tx_bytes_per_second)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """)
        .params(
            UuidVersion7Strategy.INSTANCE.generateUuid(null),
            serverId,
            Timestamp.from(at),
            sample.cpuPercent(),
            sample.memoryUsed(),
            sample.memoryTotal(),
            sample.diskUsed(),
            sample.diskTotal(),
            sample.rxBytesPerSecond(),
            sample.txBytesPerSecond())
        .update();
  }

  /** The last sample of each server; those without samples are missing. */
  public Map<UUID, HostSample> latest() {
    var samples = new HashMap<UUID, HostSample>();
    db.sql(
            """
            SELECT m.* FROM servers s CROSS JOIN LATERAL (
              SELECT * FROM metric_samples WHERE server_id = s.id ORDER BY sampled_at DESC LIMIT 1
            ) m
            """)
        .query(row -> {
          samples.put(
              row.getObject("server_id", UUID.class),
              new HostSample(
                  row.getObject("cpu_percent", Double.class),
                  row.getLong("memory_used"),
                  row.getLong("memory_total"),
                  row.getLong("disk_used"),
                  row.getLong("disk_total"),
                  row.getObject("rx_bytes_per_second", Double.class),
                  row.getObject("tx_bytes_per_second", Double.class)));
        });
    return samples;
  }

  /**
   * The buckets from the one of {@code from} to the one of {@code to}.
   *
   * @return empty if there is no such server
   */
  List<Point> history(UUID serverId, Instant from, Instant to, Duration bucket) {
    return db.sql(
            """
            SELECT bucket AS at,
              avg(cpu_percent) AS cpu_avg, max(cpu_percent) AS cpu_max,
              avg(memory_percent) AS memory_avg, max(memory_percent) AS memory_max,
              avg(disk_percent) AS disk_avg, max(disk_percent) AS disk_max,
              avg(rx_bytes_per_second) AS rx_avg, max(rx_bytes_per_second) AS rx_max,
              avg(tx_bytes_per_second) AS tx_avg, max(tx_bytes_per_second) AS tx_max
            FROM servers s
            CROSS JOIN generate_series(
              date_bin(make_interval(secs => :seconds), :from, 'epoch'), :to,
              make_interval(secs => :seconds)) AS bucket
            LEFT JOIN LATERAL (
              SELECT *,
                100 * memory_used::float8 / nullif(memory_total, 0) AS memory_percent,
                100 * disk_used::float8 / nullif(disk_total, 0) AS disk_percent
              FROM metric_samples
              WHERE server_id = s.id
                AND sampled_at >= bucket AND sampled_at < bucket + make_interval(secs => :seconds)
            ) m ON true
            WHERE s.id = :serverId
            GROUP BY bucket ORDER BY bucket
            """)
        .param("seconds", bucket.toSeconds())
        .param("from", Timestamp.from(from))
        .param("to", Timestamp.from(to))
        .param("serverId", serverId)
        .query(Point.class)
        .list();
  }

  /** One server at a time: short transactions, and the index of the charts is enough. */
  public void deleteOlderThan(Instant limit) {
    for (UUID serverId : db.sql("SELECT id FROM servers").query(UUID.class).list()) {
      db.sql("DELETE FROM metric_samples WHERE server_id = ? AND sampled_at < ?")
          .params(serverId, Timestamp.from(limit))
          .update();
    }
  }
}
