package io.github.sidussoftware.siduscontrol.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.sidussoftware.siduscontrol.server.ReadingTarget;
import io.github.sidussoftware.siduscontrol.server.ServerReadings;
import io.github.sidussoftware.siduscontrol.server.ServerStatus;
import io.github.sidussoftware.siduscontrol.ssh.SshClient;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** The schedule itself, which is off in the other tests. */
class CollectorScheduleTest {

  private final ServerReadings readings = mock();
  private final SshClient ssh = mock();

  @Test
  void readsAtOnceAndStopsWithoutWaitingOrBlamingTheServer() {
    var target = new ReadingTarget(UUID.randomUUID(), "web", 22, "key", ServerStatus.OK);
    when(readings.targets()).thenReturn(List.of(target));
    when(ssh.status(any(), any(), anyInt(), any()))
        .thenAnswer(call -> {
          try {
            Thread.sleep(Duration.ofMinutes(1));
            return "";
          } catch (InterruptedException e) {
            throw new IllegalStateException(e); // like the real one
          }
        });

    var context = new AnnotationConfigApplicationContext();
    context.register(Schedule.class);
    context.registerBean(
        Collector.class, () -> new Collector(readings, ssh, null, Clock.systemUTC()));
    context.refresh();
    verify(ssh, timeout(5000)).status(any(), any(), anyInt(), any());

    long start = System.nanoTime();
    context.close();
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    verify(readings, never()).storeFailure(any(), any(), any());
  }
}
