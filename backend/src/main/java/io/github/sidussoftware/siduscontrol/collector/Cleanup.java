package io.github.sidussoftware.siduscontrol.collector;

import io.github.sidussoftware.siduscontrol.activity.ActivityService;
import io.github.sidussoftware.siduscontrol.metrics.MetricRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes every night what is too old to be shown. */
@Component
class Cleanup {

  private static final Duration KEPT = Duration.ofDays(30);

  private final MetricRepository metrics;
  private final ActivityService activities;
  private final Clock clock;

  Cleanup(MetricRepository metrics, ActivityService activities, Clock clock) {
    this.metrics = metrics;
    this.activities = activities;
    this.clock = clock;
  }

  @Scheduled(cron = "0 40 3 * * *", zone = "UTC")
  void run() {
    Instant limit = clock.instant().minus(KEPT);
    metrics.deleteOlderThan(limit);
    activities.deleteOlderThan(limit);
  }
}
