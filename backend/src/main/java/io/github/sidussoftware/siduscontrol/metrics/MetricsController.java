package io.github.sidussoftware.siduscontrol.metrics;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/servers/{id}/metrics")
class MetricsController {

  private static final Map<String, Duration> RANGES =
      Map.of(
          "1h", Duration.ofHours(1),
          "6h", Duration.ofHours(6),
          "24h", Duration.ofHours(24),
          "7d", Duration.ofDays(7),
          "30d", Duration.ofDays(30));

  private static final int MAX_BUCKETS = 360;

  /** There is one sample a minute. */
  private static final long MIN_BUCKET_SECONDS = 60;

  record Query(
      @NotNull @Pattern(regexp = "1h|6h|24h|7d|30d", message = "must be 1h, 6h, 24h, 7d or 30d")
          String range) {}

  private final MetricRepository metrics;
  private final Clock clock;

  MetricsController(MetricRepository metrics, Clock clock) {
    this.metrics = metrics;
    this.clock = clock;
  }

  @GetMapping
  MetricHistory history(@PathVariable UUID id, @Valid Query query) {
    Duration range = RANGES.get(query.range());
    long bucketSeconds = Math.max(MIN_BUCKET_SECONDS, range.toSeconds() / MAX_BUCKETS);
    Instant now = clock.instant();
    var points = metrics.history(id, now.minus(range), now, Duration.ofSeconds(bucketSeconds));
    if (points.isEmpty()) {
      throw new ErrorResponseException(HttpStatus.NOT_FOUND);
    }
    return new MetricHistory(bucketSeconds, points);
  }
}
