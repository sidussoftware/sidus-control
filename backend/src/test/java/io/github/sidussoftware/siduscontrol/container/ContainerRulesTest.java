package io.github.sidussoftware.siduscontrol.container;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.sidussoftware.siduscontrol.status.ContainerReport;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ContainerRulesTest {

  private static final Instant AT = Instant.parse("2026-01-01T12:00:00Z");

  private static ContainerReport container(
      String state, String health, int exitCode, String restartPolicy) {
    return new ContainerReport(
        "a",
        "app",
        null,
        null,
        "nginx",
        state,
        health,
        exitCode,
        restartPolicy,
        0,
        null,
        null,
        null);
  }

  @ParameterizedTest
  @CsvSource({
    "running,healthy,0,always,,OK",
    "running,,0,no,,OK",
    "running,starting,0,always,,STARTING",
    "running,unhealthy,0,always,,UNHEALTHY",
    "running,healthy,0,always,9,RESTARTING",
    "running,healthy,0,always,11,OK",
    "restarting,,1,always,,RESTARTING",
    "exited,,0,no,,FINISHED",
    "exited,,0,on-failure,,FINISHED",
    "exited,,0,unless-stopped,,STOPPED",
    "exited,,0,always,,STOPPED",
    "exited,,137,no,,STOPPED",
    "exited,,1,on-failure,,STOPPED",
    "paused,,0,always,,PAUSED",
    "created,,0,no,,FINISHED",
    "dead,,0,no,,STOPPED",
    "removing,,0,always,,UNKNOWN",
    "something-new,,0,always,,UNKNOWN",
    // a recent restart by itself wins over everything a running container says
    "running,unhealthy,0,always,1,RESTARTING",
    "running,starting,0,always,1,RESTARTING",
    "restarting,,1,always,1,RESTARTING",
    // a container that is not running is judged as if it had never restarted
    "exited,,0,on-failure,3,FINISHED",
    "exited,,0,always,3,STOPPED",
    "exited,,1,on-failure,3,STOPPED",
    "dead,,0,no,3,STOPPED",
    "paused,,0,always,3,PAUSED",
    "paused,unhealthy,0,always,3,UNHEALTHY",
    // unhealthy wins over paused and starting; a stopped container's last health does not count
    "paused,unhealthy,0,always,,UNHEALTHY",
    "paused,starting,0,always,,PAUSED",
    "exited,unhealthy,0,no,,FINISHED",
  })
  void evaluates(
      String state,
      String health,
      int exitCode,
      String restartPolicy,
      Integer minutesSinceAutoRestart,
      ContainerStatus expected) {
    Instant lastAutoRestartAt =
        minutesSinceAutoRestart == null
            ? null
            : AT.minus(Duration.ofMinutes(minutesSinceAutoRestart));
    var now = container(state, health, exitCode, restartPolicy);
    assertThat(ContainerRules.evaluate(now, lastAutoRestartAt, AT)).isEqualTo(expected);
  }

  @Test
  void countsARestartForExactlyTenMinutes() {
    var now = container("running", null, 0, "always");
    Instant tenMinutesAgo = AT.minus(Duration.ofMinutes(10));
    assertThat(ContainerRules.evaluate(now, tenMinutesAgo, AT))
        .isEqualTo(ContainerStatus.RESTARTING);
    assertThat(ContainerRules.evaluate(now, tenMinutesAgo.minusNanos(1), AT))
        .isEqualTo(ContainerStatus.OK);
  }

  @Test
  void onlyThreeStatusesAreProblems() {
    assertThat(EnumSet.allOf(ContainerStatus.class).stream().filter(ContainerStatus::isProblem))
        .containsExactly(
            ContainerStatus.UNHEALTHY, ContainerStatus.STOPPED, ContainerStatus.RESTARTING);
  }
}
