package io.github.sidussoftware.siduscontrol.container;

import io.github.sidussoftware.siduscontrol.status.ContainerReport;
import java.time.Duration;
import java.time.Instant;

/** When a container is to be checked. */
public final class ContainerRules {

  private static final Duration RECENT_RESTART = Duration.ofMinutes(10);

  private ContainerRules() {}

  /**
   * @param lastAutoRestartAt when the container last restarted by itself, or null
   */
  public static ContainerStatus evaluate(
      ContainerReport now, Instant lastAutoRestartAt, Instant at) {
    return switch (now.state()) {
      case "restarting" -> ContainerStatus.RESTARTING;
      // Between two crashes a restart loop looks fine.
      case "running" ->
          recent(lastAutoRestartAt, at) ? ContainerStatus.RESTARTING : running(now.health());
      // No health checks run while paused: a failed one stays a failure.
      case "paused" ->
          "unhealthy".equals(now.health()) ? ContainerStatus.UNHEALTHY : ContainerStatus.PAUSED;
      case "exited", "created" -> stopped(now);
      case "dead" -> ContainerStatus.STOPPED;
      default -> ContainerStatus.UNKNOWN;
    };
  }

  private static boolean recent(Instant restartAt, Instant at) {
    return restartAt != null && Duration.between(restartAt, at).compareTo(RECENT_RESTART) <= 0;
  }

  private static ContainerStatus running(String health) {
    if ("unhealthy".equals(health)) {
      return ContainerStatus.UNHEALTHY;
    }
    return "starting".equals(health) ? ContainerStatus.STARTING : ContainerStatus.OK;
  }

  private static ContainerStatus stopped(ContainerReport now) {
    boolean shouldRun =
        now.restartPolicy().equals("always") || now.restartPolicy().equals("unless-stopped");
    return shouldRun || now.exitCode() != 0 ? ContainerStatus.STOPPED : ContainerStatus.FINISHED;
  }
}
