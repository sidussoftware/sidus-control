package io.github.sidussoftware.siduscontrol.ssh;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Runs a program, and kills it if it takes too long or says too much. */
final class LimitedProcess {

  /** For each of the two streams. */
  static final int MAX_BYTES = 1024 * 1024;

  /** What the program must print among its errors, within a limit of its own. */
  record Sign(String text, Duration limit) {}

  /** What the program printed; not complete if it was killed. */
  record Result(
      boolean signSeen,
      boolean timedOut,
      boolean tooMuchOutput,
      int exitCode,
      String output,
      String errors) {}

  private LimitedProcess() {}

  static Result run(Duration limit, List<String> command) throws IOException {
    return run(limit, null, command);
  }

  /**
   * @param limit for everything
   * @param sign null if there is nothing to wait for
   */
  static Result run(Duration limit, Sign sign, List<String> command) throws IOException {
    long start = System.nanoTime();
    var builder =
        new ProcessBuilder(command)
            .redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")));
    builder.environment().clear(); // it holds the secrets of the panel
    builder.environment().put("LC_ALL", "C");
    Process process = builder.start();
    try (var readers = Executors.newVirtualThreadPerTaskExecutor()) {
      try {
        var signSeen = new CompletableFuture<Boolean>();
        // Both at once: a full pipe that nobody reads would block the program.
        var output = readers.submit(() -> read(process, process.getInputStream(), null, null));
        var errors = readers.submit(() -> read(process, process.getErrorStream(), sign, signSeen));
        boolean ended =
            (sign == null || isDoneWithin(sign.limit(), signSeen))
                && process.waitFor(limit.minusNanos(System.nanoTime() - start));
        if (!ended) {
          kill(process);
        }
        byte[] out = output.get();
        byte[] err = errors.get();
        return new Result(
            signSeen.getNow(false),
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

  private static boolean isDoneWithin(Duration limit, CompletableFuture<Boolean> signSeen)
      throws InterruptedException, ExecutionException {
    try {
      signSeen.get(limit.toMillis(), TimeUnit.MILLISECONDS);
      return true;
    } catch (TimeoutException e) {
      // Settled before the kill: a sign that is read later does not count.
      return !signSeen.complete(false);
    }
  }

  /**
   * @param signSeen completed when the sign comes, or at the end of the stream; null with no sign
   */
  private static byte[] read(
      Process process, InputStream stream, Sign sign, CompletableFuture<Boolean> signSeen)
      throws IOException {
    var bytes = new ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    try (stream) {
      int count;
      while ((count = stream.read(buffer)) >= 0) {
        bytes.write(buffer, 0, count);
        if (sign != null && !signSeen.isDone() && bytes.toString(UTF_8).contains(sign.text())) {
          signSeen.complete(true);
        }
        if (bytes.size() > MAX_BYTES) {
          kill(process);
          break;
        }
      }
      return bytes.toByteArray();
    } finally {
      if (signSeen != null) {
        signSeen.complete(false); // no effect if it came
      }
    }
  }

  /** Not Process.destroyForcibly, which closes the streams and loses what was printed. */
  private static void kill(Process process) {
    process.toHandle().destroyForcibly();
  }
}
