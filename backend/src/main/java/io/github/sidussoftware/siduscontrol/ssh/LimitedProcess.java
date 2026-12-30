package io.github.sidussoftware.siduscontrol.ssh;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;

/** Runs a program, and kills it if it takes too long or says too much. */
final class LimitedProcess {

  /** For each of the two streams. */
  static final int MAX_BYTES = 1024 * 1024;

  /** What the program printed; not complete if it was killed. */
  record Result(
      boolean timedOut, boolean tooMuchOutput, int exitCode, String output, String errors) {}

  private LimitedProcess() {}

  static Result run(Duration limit, List<String> command) throws IOException {
    var builder =
        new ProcessBuilder(command)
            .redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")));
    builder.environment().clear(); // it holds the secrets of the panel
    builder.environment().put("LC_ALL", "C");
    Process process = builder.start();
    try (var readers = Executors.newVirtualThreadPerTaskExecutor()) {
      try {
        // Both at once: a full pipe that nobody reads would block the program.
        var output = readers.submit(() -> read(process, process.getInputStream()));
        var errors = readers.submit(() -> read(process, process.getErrorStream()));
        boolean ended = process.waitFor(limit);
        if (!ended) {
          process.destroyForcibly();
        }
        byte[] out = output.get();
        byte[] err = errors.get();
        return new Result(
            !ended,
            Math.max(out.length, err.length) > MAX_BYTES,
            ended ? process.exitValue() : -1,
            new String(out, UTF_8),
            new String(err, UTF_8));
      } finally {
        process.destroyForcibly(); // before waiting for the readers
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while running " + command.getFirst(), e);
    } catch (ExecutionException e) {
      throw new IllegalStateException("Cannot read from " + command.getFirst(), e);
    }
  }

  private static byte[] read(Process process, InputStream stream) {
    try {
      byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
      if (bytes.length > MAX_BYTES) {
        process.destroyForcibly();
      }
      return bytes;
    } catch (IOException e) {
      return new byte[0]; // Java closes the streams of a process that it kills
    }
  }
}
