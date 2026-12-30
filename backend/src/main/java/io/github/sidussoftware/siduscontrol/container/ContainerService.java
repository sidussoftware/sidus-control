package io.github.sidussoftware.siduscontrol.container;

import io.github.sidussoftware.siduscontrol.metrics.SampleCalculator;
import io.github.sidussoftware.siduscontrol.status.ContainerReport;
import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.StatusReport;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.ErrorResponseException;

/** Keeps the last known state of the containers of every server. */
@Service
public class ContainerService {

  private final ContainerRepository containers;

  ContainerService(ContainerRepository containers) {
    this.containers = containers;
  }

  /**
   * Replaces what was known about a server's containers.
   *
   * @param previous the last good reading of the server, or null
   */
  @Transactional
  public void store(UUID serverId, StatusReport previous, StatusReport report, Instant at) {
    Map<String, ContainerSnapshot> known =
        containers.findByServerId(serverId).stream()
            .collect(Collectors.toMap(ContainerSnapshot::getDockerId, Function.identity()));
    List<ContainerReport> reported =
        report.docker() == DockerMode.NONE ? List.of() : report.containers();
    for (ContainerReport container : reported) {
      ContainerSnapshot snapshot = known.remove(container.id());
      if (snapshot == null) {
        snapshot = new ContainerSnapshot(serverId, container, at);
      }
      snapshot.update(
          container, SampleCalculator.containerCpu(previous, report, container.id()), at);
      containers.save(snapshot);
    }
    containers.deleteAll(known.values());
  }

  /** Keeps the containers of a server that could not be read. */
  @Transactional
  public void markUnknown(UUID serverId, Instant since) {
    containers.markUnknown(serverId, since);
  }

  /** By server; those without containers are missing. */
  public Map<UUID, ContainerCount> count() {
    var counts = new HashMap<UUID, ContainerCount>();
    for (var row : containers.countByStatus()) {
      boolean ok = !row.status().isProblem() && row.status() != ContainerStatus.UNKNOWN;
      counts.merge(
          row.serverId(),
          new ContainerCount(row.containers(), ok ? row.containers() : 0),
          ContainerCount::plus);
    }
    return counts;
  }

  List<ContainerView> list(UUID serverId) {
    if (serverId != null && !containers.serverExists(serverId)) {
      throw new ErrorResponseException(HttpStatus.NOT_FOUND);
    }
    return containers.findWithServerName(serverId).stream()
        .map(found -> found.snapshot().toView(found.serverName()))
        .toList();
  }
}
