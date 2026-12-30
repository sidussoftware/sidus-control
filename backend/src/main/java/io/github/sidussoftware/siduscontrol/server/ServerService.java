package io.github.sidussoftware.siduscontrol.server;

import io.github.sidussoftware.siduscontrol.activity.ActivityService;
import io.github.sidussoftware.siduscontrol.activity.ActivityType;
import io.github.sidussoftware.siduscontrol.config.ApiException;
import io.github.sidussoftware.siduscontrol.config.AppProperties;
import io.github.sidussoftware.siduscontrol.container.ContainerCount;
import io.github.sidussoftware.siduscontrol.container.ContainerService;
import io.github.sidussoftware.siduscontrol.metrics.MetricRepository;
import io.github.sidussoftware.siduscontrol.ssh.HostKey;
import io.github.sidussoftware.siduscontrol.ssh.PanelKey;
import io.github.sidussoftware.siduscontrol.ssh.SshClient;
import io.github.sidussoftware.siduscontrol.ssh.SshException;
import io.github.sidussoftware.siduscontrol.status.StatusParser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.ErrorResponseException;

/**
 * Shows, adds, changes and removes servers. The calls over SSH are outside transactions, because
 * they can take many seconds.
 */
@Service
class ServerService {

  /**
   * @param confirmed whether the host key found now is the one that the owner has confirmed
   */
  record Probe(String fingerprint, boolean confirmed) {}

  private static final Logger log = LoggerFactory.getLogger(ServerService.class);

  private final ServerRepository servers;
  private final SshClient ssh;
  private final StatusParser parser;
  private final PanelKey panelKey;
  private final AppProperties properties;
  private final ActivityService activities;
  private final MetricRepository metrics;
  private final ContainerService containers;
  private final TransactionOperations transaction;
  private final Clock clock;

  ServerService(
      ServerRepository servers,
      SshClient ssh,
      StatusParser parser,
      PanelKey panelKey,
      AppProperties properties,
      ActivityService activities,
      MetricRepository metrics,
      ContainerService containers,
      TransactionOperations transaction,
      Clock clock) {
    this.servers = servers;
    this.ssh = ssh;
    this.parser = parser;
    this.panelKey = panelKey;
    this.properties = properties;
    this.activities = activities;
    this.metrics = metrics;
    this.containers = containers;
    this.transaction = transaction;
    this.clock = clock;
  }

  /** With the same few queries for any number of servers. */
  List<ServerView> list() {
    var current = metrics.latest();
    var counts = containers.count();
    Instant now = clock.instant();
    return servers.findAll(Sort.by("name")).stream()
        .map(server ->
            server.toView(
                current.get(server.getId()),
                counts.getOrDefault(server.getId(), ContainerCount.NONE),
                now))
        .toList();
  }

  // They are at most a few dozen: one among all costs little more than one alone.
  ServerView get(UUID id) {
    return list().stream()
        .filter(server -> server.id().equals(id))
        .findFirst()
        .orElseThrow(ServerService::notFound);
  }

  @Transactional
  UUID add(NewServer added, String ip) {
    var server = refusingDuplicates(() -> servers.saveAndFlush(new Server(added, clock.instant())));
    activities.record(ActivityType.SERVER_ADDED, server.getName(), ip);
    return server.getId();
  }

  String configLine(ServerSettings settings) {
    return ConfigLine.of(panelKey, settings, properties.panelAddresses());
  }

  /** The host key stays: if there is another one at the new address, the next reading finds out. */
  @Transactional
  void changeIdentity(UUID id, ServerIdentity identity, String ip) {
    int changed =
        refusingDuplicates(() ->
            servers.changeIdentity(
                id, identity.name(), identity.address(), identity.sshPort(), clock.instant()));
    if (changed == 0) {
      throw notFound();
    }
    activities.record(ActivityType.SERVER_CHANGED, identity.name(), ip);
  }

  @Transactional
  void changeSettings(UUID id, ServerSettings settings, String ip) {
    Server server = find(id);
    // The same line again, for example to install a newer script, is not a change.
    if (settings.equals(server.getSettings())) {
      return;
    }
    int changed =
        servers.changeSettings(
            id,
            settings.role(),
            settings.docker(),
            settings.dockerUser(),
            settings.appsDir(),
            clock.instant());
    if (changed == 0) {
      throw notFound(); // removed by another request in the meantime
    }
    activities.record(ActivityType.SERVER_CHANGED, server.getName(), ip);
  }

  @Transactional
  void remove(UUID id, String ip) {
    Server server = find(id);
    if (servers.remove(id) == 0) {
      throw notFound(); // removed by another request in the meantime
    }
    activities.record(ActivityType.SERVER_REMOVED, server.getName(), ip);
  }

  /** Checks that the panel can read the server, and stores nothing. */
  Probe probe(UUID id) {
    Server server = find(id);
    return explainingFailures(
        server,
        () -> {
          HostKey key = ssh.scan(server.getAddress(), server.getSshPort());
          parser.parse(ssh.status(id, server.getAddress(), server.getSshPort(), key));
          return new Probe(key.fingerprint(), key.base64().equals(server.target().hostKey()));
        });
  }

  /** From now on only this host key is accepted, and the server can be read. */
  void confirm(UUID id, String fingerprint, String ip) {
    Server server = find(id);
    HostKey key =
        explainingFailures(server, () -> ssh.scan(server.getAddress(), server.getSshPort()));
    if (!key.fingerprint().equals(fingerprint)) {
      throw fingerprintMismatch();
    }
    transaction.executeWithoutResult(status -> {
      int confirmed =
          servers.confirmHostKey(
              id, server.getAddress(), server.getSshPort(), key.base64(), clock.instant());
      if (confirmed == 0) {
        throw fingerprintMismatch();
      }
      activities.record(ActivityType.HOST_KEY_CONFIRMED, server.getName(), ip);
    });
  }

  private static ApiException fingerprintMismatch() {
    return new ApiException(
        HttpStatus.CONFLICT,
        "FINGERPRINT_MISMATCH",
        "The server does not have the host key that was confirmed");
  }

  private Server find(UUID id) {
    return servers.findById(id).orElseThrow(ServerService::notFound);
  }

  private static ErrorResponseException notFound() {
    return new ErrorResponseException(HttpStatus.NOT_FOUND);
  }

  /** The database decides, so that two requests at once cannot both pass. */
  private static <T> T refusingDuplicates(Supplier<T> change) {
    try {
      return change.get();
    } catch (DataIntegrityViolationException e) {
      if (e.getCause() instanceof ConstraintViolationException violation) {
        if ("uq_servers_name".equals(violation.getConstraintName())) {
          throw taken("NAME_TAKEN", "name", "Another server has this name");
        }
        if ("uq_servers_address_ssh_port".equals(violation.getConstraintName())) {
          throw taken("ADDRESS_TAKEN", "address", "Another server has this address and port");
        }
      }
      throw e;
    }
  }

  private static ApiException taken(String code, String field, String detail) {
    var error = new ApiException(HttpStatus.CONFLICT, code, detail);
    error.getBody().setProperty("field", field);
    return error;
  }

  private static <T> T explainingFailures(Server server, Supplier<T> call) {
    try {
      return call.get();
    } catch (SshException e) {
      log.warn("Server {}: {}", server.getId(), e.logMessage());
      var error = new ApiException(HttpStatus.BAD_GATEWAY, e.reason().name(), e.getMessage());
      // Rootless Docker gives this network to the containers, which cannot reach the server there.
      if (e.reason() == SshException.Reason.UNREACHABLE
          && server.getAddress().matches("10\\.0\\.2\\.\\d+")) {
        error.getBody().setProperty("hint", "ROOTLESS_SUBNET");
      }
      throw error;
    }
  }
}
