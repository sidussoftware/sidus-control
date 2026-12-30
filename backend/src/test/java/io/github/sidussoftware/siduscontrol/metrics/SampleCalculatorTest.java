package io.github.sidussoftware.siduscontrol.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.sidussoftware.siduscontrol.metrics.SampleCalculator.HostSample;
import io.github.sidussoftware.siduscontrol.status.ContainerReport;
import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.Role;
import io.github.sidussoftware.siduscontrol.status.StatusReport;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SampleCalculatorTest {

  private static final long MAX = Long.MAX_VALUE;

  private final StatusReport previous = report("boot", 1000.10, 600, 450, 70, 80);
  private final StatusReport current = report("boot", 1060.10, 1200, 900, 6_000_070, 1_200_080);

  private static StatusReport report(
      String bootId,
      double uptime,
      long total,
      long idle,
      long rx,
      long tx,
      ContainerReport... containers) {
    return new StatusReport(
        1,
        Role.READ_ONLY,
        DockerMode.ROOTLESS,
        null,
        "apps-01",
        bootId,
        2,
        uptime,
        new StatusReport.Cpu(total, idle),
        new StatusReport.Memory(4000, 1000),
        new StatusReport.Disk(9000, 5000),
        new StatusReport.Network(rx, tx),
        Arrays.asList(containers),
        null);
  }

  private static ContainerReport container(String id, Long cpuNanos) {
    return container(id, cpuNanos, Instant.parse("2026-01-01T10:00:00Z"));
  }

  private static ContainerReport container(String id, Long cpuNanos, Instant startedAt) {
    return new ContainerReport(
        id, "app", null, null, "nginx", "running", null, 0, "no", 0, startedAt, cpuNanos, null);
  }

  @Test
  void computesEveryValue() {
    HostSample sample = SampleCalculator.host(previous, current);
    assertThat(sample.cpuPercent()).isEqualTo(25.0);
    assertThat(sample.memoryUsed()).isEqualTo(3000);
    assertThat(sample.memoryTotal()).isEqualTo(4000);
    assertThat(sample.diskUsed()).isEqualTo(5000);
    assertThat(sample.diskTotal()).isEqualTo(9000);
    assertThat(sample.rxBytesPerSecond()).isCloseTo(100_000.0, within(0.001));
    assertThat(sample.txBytesPerSecond()).isCloseTo(20_000.0, within(0.001));
  }

  @Test
  void hasNoRatesWithoutAPreviousReading() {
    assertNoRates(null, current);
    assertThat(SampleCalculator.host(null, current).memoryUsed()).isEqualTo(3000);
  }

  @ParameterizedTest
  @CsvSource({
    "other,1060", // rebooted
    "boot,1000", // same uptime
    "boot,999", // uptime went back
    "boot,1150.5", // a gap: the panel was off
  })
  void hasNoRatesBetweenUnrelatedReadings(String bootId, double uptime) {
    var before = report("boot", 1000, 600, 450, 70, 80, container("a", 0L));
    var after = report(bootId, uptime, 1200, 900, 700, 800, container("a", 1_000L));
    assertNoRates(before, after);
    assertThat(SampleCalculator.containerCpu(before, after, "a")).isNull();
  }

  private static void assertNoRates(StatusReport before, StatusReport after) {
    HostSample sample = SampleCalculator.host(before, after);
    assertThat(sample.cpuPercent()).isNull();
    assertThat(sample.rxBytesPerSecond()).isNull();
    assertThat(sample.txBytesPerSecond()).isNull();
  }

  @Test
  void acceptsAGapOfExactly150Seconds() {
    var after = report("boot", 1150, 1200, 900, 70, 80);
    assertThat(SampleCalculator.host(report("boot", 1000, 600, 450, 70, 80), after).cpuPercent())
        .isEqualTo(25.0);
  }

  @ParameterizedTest
  @CsvSource({
    "599,450", // total went down
    "1200,449", // idle went down
    "600,450", // total did not grow
    "700,600", // idle grew more than total
  })
  void refusesContradictoryCpuCounters(long total, long idle) {
    var after = report("boot", 1060.10, total, idle, 70, 80);
    assertThat(SampleCalculator.host(previous, after).cpuPercent()).isNull();
  }

  @Test
  void dropsOnlyTheNetworkCounterThatWentDown() {
    var sample = SampleCalculator.host(previous, report("boot", 1060.10, 1200, 900, 69, 80));
    assertThat(sample.rxBytesPerSecond()).isNull();
    assertThat(sample.txBytesPerSecond()).isZero();
  }

  @Test
  void neverShowsMemoryOrDiskBelowZeroOrAboveTheTotal() {
    var contradictory =
        new StatusReport(
            1,
            Role.READ_ONLY,
            DockerMode.NONE,
            null,
            "apps-01",
            "boot",
            1,
            1,
            new StatusReport.Cpu(0, 0),
            new StatusReport.Memory(10, MAX),
            new StatusReport.Disk(10, MAX),
            new StatusReport.Network(0, 0),
            List.of(),
            null);
    var sample = SampleCalculator.host(null, contradictory);
    assertThat(sample.memoryUsed()).isZero();
    assertThat(sample.diskUsed()).isEqualTo(10);
  }

  @ParameterizedTest
  @ValueSource(doubles = {Double.MIN_VALUE, 1e-280}) // an infinite rate, and one that is not
  void survivesHugeCountersAndATinyInterval(double uptime) {
    var before = report("boot", 0, 0, 0, 0, 0, container("a", 0L));
    var after = report("boot", uptime, MAX, 0, MAX, 0, container("a", MAX));
    var sample = SampleCalculator.host(before, after);
    assertThat(sample.cpuPercent()).isEqualTo(100.0);
    assertThat(sample.rxBytesPerSecond()).isNull();
    assertThat(sample.txBytesPerSecond()).isZero();
    assertThat(SampleCalculator.containerCpu(before, after, "a")).isEqualTo(100.0);
  }

  @ParameterizedTest
  @CsvSource({
    "30000000000,25.0", // 30 s of CPU in 60 s on 2 cores
    "0,0.0",
    "600000000000,100.0", // capped
  })
  void computesContainerCpuAsAShareOfTheWholeServer(long grown, double expected) {
    var before = report("boot", 1000, 0, 0, 0, 0, container("a", 5L));
    var after = report("boot", 1060, 0, 0, 0, 0, container("a", 5 + grown));
    assertThat(SampleCalculator.containerCpu(before, after, "a")).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource({
    "2026-01-01T10:00:00Z,2026-01-01T10:00:30Z",
    ",2026-01-01T10:00:30Z",
    "2026-01-01T10:00:00Z,",
  })
  void hasNoContainerCpuAcrossARestart(Instant oldStart, Instant newStart) {
    var before = report("boot", 1000, 0, 0, 0, 0, container("a", 100L, oldStart));
    var after = report("boot", 1060, 0, 0, 0, 0, container("a", 200L, newStart));
    assertThat(SampleCalculator.containerCpu(before, after, "a")).isNull();
  }

  @ParameterizedTest
  @CsvSource({
    "a,100,b,200", // recreated: not in the new reading
    "b,100,a,200", // not in the old reading
    "a,,a,200",
    "a,100,a,",
    "a,200,a,100", // restarted
  })
  void hasNoContainerCpuWithoutTwoComparableCounters(
      String oldId, Long oldNanos, String newId, Long newNanos) {
    var before = report("boot", 1000, 0, 0, 0, 0, container(oldId, oldNanos));
    var after = report("boot", 1060, 0, 0, 0, 0, container(newId, newNanos));
    assertThat(SampleCalculator.containerCpu(before, after, "a")).isNull();
    assertThat(SampleCalculator.containerCpu(null, after, "a")).isNull();
  }
}
