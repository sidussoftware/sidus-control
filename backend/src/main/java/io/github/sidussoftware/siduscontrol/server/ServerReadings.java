package io.github.sidussoftware.siduscontrol.server;

import io.github.sidussoftware.siduscontrol.container.ContainerService;
import io.github.sidussoftware.siduscontrol.metrics.MetricRepository;
import io.github.sidussoftware.siduscontrol.metrics.SampleCalculator;
import io.github.sidussoftware.siduscontrol.ssh.SshException;
import io.github.sidussoftware.siduscontrol.status.StatusReport;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Stores what the collector finds on the servers: each reading as a whole, or not at all. */
@Service
public class ServerReadings {

  private static final Logger log = LoggerFactory.getLogger(ServerReadings.class);

  private final ServerRepository servers;
  private final ContainerService containers;
  private final MetricRepository metrics;

  ServerReadings(ServerRepository servers, ContainerService containers, MetricRepository metrics) {
    this.servers = servers;
    this.containers = containers;
    this.metrics = metrics;
  }

  /** The servers to read: not those with a host key that the owner has to confirm. */
  public List<ReadingTarget> targets() {
    return servers.findAll().stream()
        .map(Server::target)
        .filter(
            target -> target.hostKey() != null && target.status() != ServerStatus.HOST_KEY_CHANGED)
        .toList();
  }

  /**
   * @param previous the last good reading, or null
   * @param at when the reading started
   * @return false if the server was removed or changed in the meantime, and nothing was stored
   */
  @Transactional
  public boolean store(
      ReadingTarget target, StatusReport previous, StatusReport report, Instant at) {
    Server server = lockUnchanged(target).orElse(null);
    if (server == null) {
      return false;
    }
    String dockerErrorBefore = server.getDockerError();
    server.answered(report, at);
    metrics.save(target.id(), at, SampleCalculator.host(previous, report));
    if (server.getDockerError() == null) {
      containers.store(target.id(), previous, report, at);
    } else {
      containers.markUnknown(target.id(), at);
    }

    if (target.status() != ServerStatus.OK) {
      log.info("Server {} answers, it was {}", target.id(), target.status());
    }
    if (!Objects.equals(dockerErrorBefore, server.getDockerError())) {
      log.info("Server {}: Docker error: {}", target.id(), server.getDockerError());
    }
    return true;
  }

  /** Does nothing if the server was removed or changed in the meantime. */
  @Transactional
  public void storeFailure(ReadingTarget target, SshException failure, Instant at) {
    Server server = lockUnchanged(target).orElse(null);
    if (server == null) {
      return;
    }
    boolean news = server.failed(failure.reason(), at);
    ServerStatus status = server.target().status();
    if (status == ServerStatus.UNREACHABLE || status == ServerStatus.HOST_KEY_CHANGED) {
      containers.markUnknown(target.id(), server.getStatusSince());
    }
    if (news) {
      log.warn(
          "Server {} could not be read, it is {}: {}", target.id(), status, failure.logMessage());
    }
  }

  private Optional<Server> lockUnchanged(ReadingTarget target) {
    return servers.lock(target.id()).filter(server -> server.target().equals(target));
  }
}
