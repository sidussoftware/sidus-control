package io.github.sidussoftware.siduscontrol.ssh;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class LimitedProcessTest {

  // Many programs that give the sign around the moment in which its limit ends.
  @Test
  void aProgramKilledForItsSignHasNotGivenIt() throws Exception {
    var sign = new LimitedProcess.Sign("ready", Duration.ofMillis(100));
    var runs = new ArrayList<Callable<LimitedProcess.Result>>();
    for (int i = 0; i < 400; i++) {
      String script = "sleep 0.%04d; echo ready >&2; sleep 0.1".formatted(900 + i % 100);
      runs.add(() -> LimitedProcess.run(Duration.ofSeconds(20), sign, List.of("sh", "-c", script)));
    }
    try (var threads = Executors.newFixedThreadPool(20)) {
      assertThat(threads.invokeAll(runs))
          .extracting(run -> run.get())
          .allMatch(result -> result.signSeen() != result.timedOut());
    }
  }
}
