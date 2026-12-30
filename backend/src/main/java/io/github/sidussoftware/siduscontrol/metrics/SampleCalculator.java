package io.github.sidussoftware.siduscontrol.metrics;

import io.github.sidussoftware.siduscontrol.status.ContainerReport;
import io.github.sidussoftware.siduscontrol.status.StatusReport;
import java.util.Objects;

/**
 * Turns two readings of a server into percentages and rates, with the server's uptime as the clock.
 * A value that cannot be computed honestly is null.
 */
public final class SampleCalculator {

  /** Readings further apart leave a gap in the chart, not an average over the whole period. */
  private static final double MAX_INTERVAL_SECONDS = 150;

  private SampleCalculator() {}

  public record HostSample(
      Double cpuPercent,
      long memoryUsed,
      long memoryTotal,
      long diskUsed,
      long diskTotal,
      Double rxBytesPerSecond,
      Double txBytesPerSecond) {}

  /**
   * @param previous null if there is no earlier reading
   */
  public static HostSample host(StatusReport previous, StatusReport current) {
    Double seconds = interval(previous, current);
    Double cpu = null;
    Double rx = null;
    Double tx = null;
    if (seconds != null) {
      long total = current.cpu().totalTicks() - previous.cpu().totalTicks();
      long idle = current.cpu().idleTicks() - previous.cpu().idleTicks();
      if (total > 0 && idle >= 0 && idle <= total) {
        cpu = 100.0 * (total - idle) / total;
      }
      rx = rate(previous.network().rxBytes(), current.network().rxBytes(), seconds);
      tx = rate(previous.network().txBytes(), current.network().txBytes(), seconds);
    }
    var memory = current.memory();
    var disk = current.disk();
    return new HostSample(
        cpu,
        Math.max(0, memory.totalBytes() - memory.availableBytes()),
        memory.totalBytes(),
        Math.min(disk.usedBytes(), disk.totalBytes()),
        disk.totalBytes(),
        rx,
        tx);
  }

  /** The container's share of the whole server, all cores included. */
  public static Double containerCpu(
      StatusReport previous, StatusReport current, String containerId) {
    Double seconds = interval(previous, current);
    if (seconds == null) {
      return null;
    }
    ContainerReport before = container(previous, containerId);
    ContainerReport after = container(current, containerId);
    // A new start means a new counter, even if it has already passed the old one.
    if (before == null
        || after == null
        || !Objects.equals(before.startedAt(), after.startedAt())
        || before.cpuNanos() == null
        || after.cpuNanos() == null
        || after.cpuNanos() < before.cpuNanos()) {
      return null;
    }
    // The counters of the containers and of the server are read a moment apart.
    return Math.min(
        100, 100.0 * (after.cpuNanos() - before.cpuNanos()) / (seconds * 1e9 * current.cores()));
  }

  private static Double interval(StatusReport previous, StatusReport current) {
    if (previous == null || !Objects.equals(previous.bootId(), current.bootId())) {
      return null;
    }
    double seconds = current.uptimeSeconds() - previous.uptimeSeconds();
    return seconds > 0 && seconds <= MAX_INTERVAL_SECONDS ? seconds : null;
  }

  private static Double rate(long before, long after, double seconds) {
    double rate = (after - before) / seconds;
    // A compromised server can report an interval so short that the rate, or the database's average
    // of a few of them, overflows.
    return after >= before && rate <= Long.MAX_VALUE ? rate : null;
  }

  private static ContainerReport container(StatusReport report, String containerId) {
    return report.containers().stream()
        .filter(container -> container.id().equals(containerId))
        .findFirst()
        .orElse(null);
  }
}
