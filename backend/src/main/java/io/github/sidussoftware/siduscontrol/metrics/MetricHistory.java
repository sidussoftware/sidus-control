package io.github.sidussoftware.siduscontrol.metrics;

import java.time.Instant;
import java.util.List;

/** The history of a server for a chart, without gaps: the last point is not complete yet. */
record MetricHistory(long bucketSeconds, List<Point> points) {

  /**
   * CPU, memory and disk are percentages, the network is in bytes per second.
   *
   * @param at start of the bucket; the values are null if there is no sample in it
   */
  record Point(
      Instant at,
      Double cpuAvg,
      Double cpuMax,
      Double memoryAvg,
      Double memoryMax,
      Double diskAvg,
      Double diskMax,
      Double rxAvg,
      Double rxMax,
      Double txAvg,
      Double txMax) {}
}
