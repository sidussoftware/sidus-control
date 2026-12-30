package io.github.sidussoftware.siduscontrol.collector;

import io.github.sidussoftware.siduscontrol.server.ReadingTarget;
import io.github.sidussoftware.siduscontrol.server.ServerReadings;
import io.github.sidussoftware.siduscontrol.ssh.HostKey;
import io.github.sidussoftware.siduscontrol.ssh.SshClient;
import io.github.sidussoftware.siduscontrol.ssh.SshException;
import io.github.sidussoftware.siduscontrol.ssh.SshException.Reason;
import io.github.sidussoftware.siduscontrol.status.StatusParser;
import io.github.sidussoftware.siduscontrol.status.StatusReport;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Reads every server once a minute, each in its own thread. */
@Component
class Collector {

  private static final Logger log = LoggerFactory.getLogger(Collector.class);

  private final ServerReadings readings;
  private final SshClient ssh;
  private final StatusParser parser;
  private final Clock clock;

  private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
  private final Set<UUID> beingRead = ConcurrentHashMap.newKeySet();

  /** The last good reading of each server, to compute what happened between two of them. */
  private final Map<UUID, StatusReport> lastReports = new ConcurrentHashMap<>();

  Collector(ServerReadings readings, SshClient ssh, StatusParser parser, Clock clock) {
    this.readings = readings;
    this.ssh = ssh;
    this.parser = parser;
    this.clock = clock;
  }

  /**
   * Starts to read the servers, except those that are still being read, and does not wait.
   *
   * <p>In the middle of the minute, so that a small delay does not move a sample to the next bucket
   * of the charts, and leave one empty.
   */
  @Scheduled(initialDelay = 0)
  @Scheduled(cron = "30 * * * * *")
  List<Future<?>> startRound() {
    List<ReadingTarget> targets = readings.targets();
    lastReports.keySet().retainAll(targets.stream().map(ReadingTarget::id).toList());
    var started = new ArrayList<Future<?>>();
    for (ReadingTarget target : targets) {
      if (beingRead.add(target.id())) {
        started.add(threads.submit(() -> read(target)));
      }
    }
    return started;
  }

  private void read(ReadingTarget target) {
    try {
      Instant at = clock.instant();
      try {
        readAndStore(target, at);
      } catch (SshException e) {
        readings.storeFailure(target, e, at);
      } catch (RuntimeException | Error e) {
        if (threads.isShutdown()) {
          return; // interrupted: the server has nothing to do with it
        }
        // Also a failed reading, or old values would look current.
        log.error("Server {}: unexpected error", target.id(), e);
        readings.storeFailure(
            target, new SshException(Reason.UNREACHABLE, "The panel could not read it"), at);
      }
    } catch (RuntimeException | Error e) {
      log.error("Server {}: the failed reading could not be stored", target.id(), e);
    } finally {
      beingRead.remove(target.id());
    }
  }

  private void readAndStore(ReadingTarget target, Instant at) {
    String answer =
        ssh.status(target.id(), target.address(), target.sshPort(), new HostKey(target.hostKey()));
    StatusReport report = parser.parse(answer);
    if (readings.store(target, lastReports.get(target.id()), report, at)) {
      lastReports.put(target.id(), report);
    }
  }

  @PreDestroy
  void stop() {
    threads.shutdownNow();
    threads.close(); // waits for the interrupted readings to end
  }
}
