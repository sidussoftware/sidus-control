package io.github.sidussoftware.siduscontrol.collector;

import io.github.sidussoftware.siduscontrol.account.LoginThrottle;
import io.github.sidussoftware.siduscontrol.activity.ActivityService;
import io.github.sidussoftware.siduscontrol.metrics.MetricRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes every night what is too old to be shown or needed. */
@Component
class Cleanup {

  private static final Duration KEPT = Duration.ofDays(30);

  private final MetricRepository metrics;
  private final ActivityService activities;
  private final LoginThrottle throttle;
  private final Clock clock;

  Cleanup(
      MetricRepository metrics, ActivityService activities, LoginThrottle throttle, Clock clock) {
    this.metrics = metrics;
    this.activities = activities;
    this.throttle = throttle;
    this.clock = clock;
  }

  @Scheduled(cron = "0 40 3 * * *", zone = "UTC")
  void run() {
    throttle.forgetOldAddresses();
    Instant limit = clock.instant().minus(KEPT);
    metrics.deleteOlderThan(limit);
    activities.deleteOlderThan(limit);
  }
}
