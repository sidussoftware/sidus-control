package io.github.sidussoftware.siduscontrol.server;

import io.github.sidussoftware.siduscontrol.container.ContainerCount;
import io.github.sidussoftware.siduscontrol.metrics.SampleCalculator.HostSample;
import io.github.sidussoftware.siduscontrol.ssh.SshException.Reason;
import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.Role;
import io.github.sidussoftware.siduscontrol.status.StatusReport;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * A server the panel reads. Only {@link ServerReadings} changes it, after locking its row: the
 * other changes go through the queries of {@link ServerRepository}, because saving a copy read
 * earlier would undo what a reading has written.
 */
@Entity
@Table(name = "servers")
class Server {

  /** Servers with an older script are read, but the owner should run the installer again. */
  private static final int CURRENT_SCRIPT_VERSION = 2;

  @Id
  @GeneratedValue
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  @Column(nullable = false)
  private String name;

  @Column(nullable = false)
  private String address;

  @Column(name = "ssh_port", nullable = false)
  private int sshPort;

  @Column(name = "host_key")
  private String hostKey;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private Role role;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private DockerMode docker;

  @Column(name = "docker_user")
  private String dockerUser;

  @Column(name = "apps_dir")
  private String appsDir;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private ServerStatus status;

  @Column(name = "status_since", nullable = false)
  private Instant statusSince;

  @Column(name = "script_version")
  private Integer scriptVersion;

  @Column(name = "last_contact_at")
  private Instant lastContactAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "last_error")
  private Reason lastError;

  @Column(name = "failing_since")
  private Instant failingSince;

  @Column(name = "docker_error")
  private String dockerError;

  private String hostname;

  private Integer cores;

  @Column(name = "uptime_seconds")
  private Long uptimeSeconds;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected Server() {}

  Server(NewServer added, Instant now) {
    this.name = added.name();
    this.address = added.address();
    this.sshPort = added.sshPort();
    this.role = added.settings().role();
    this.docker = added.settings().docker();
    this.dockerUser = added.settings().dockerUser();
    this.appsDir = added.settings().appsDir();
    this.status = ServerStatus.PENDING;
    this.statusSince = now;
    this.createdAt = now;
    this.updatedAt = now;
  }

  void answered(StatusReport report, Instant at) {
    changeStatus(ServerStatus.OK, at);
    lastContactAt = at;
    lastError = null;
    failingSince = null;
    scriptVersion = report.scriptVersion();
    role = report.role();
    docker = report.docker();
    appsDir = report.appsDir();
    dockerError = docker == DockerMode.NONE ? null : report.containersError();
    hostname = report.hostname();
    cores = report.cores();
    uptimeSeconds = (long) report.uptimeSeconds();
    updatedAt = at;
  }

  /**
   * A single failure changes nothing that is shown, unless the server has another host key.
   *
   * @return whether this is news: the first failure in a row, or another status or reason
   */
  boolean failed(Reason reason, Instant at) {
    boolean first = failingSince == null;
    if (first) {
      failingSince = at;
    }
    updatedAt = at;
    ServerStatus statusBefore = status;
    Reason errorBefore = lastError;
    if (reason == Reason.HOST_KEY_CHANGED) {
      changeStatus(ServerStatus.HOST_KEY_CHANGED, at);
      lastError = reason;
    } else if (!first) {
      changeStatus(ServerStatus.UNREACHABLE, lastContactAt == null ? failingSince : lastContactAt);
      lastError = reason;
    }
    return first || status != statusBefore || lastError != errorBefore;
  }

  private void changeStatus(ServerStatus newStatus, Instant since) {
    if (newStatus != status) {
      status = newStatus;
      statusSince = since;
    }
  }

  UUID getId() {
    return id;
  }

  String getName() {
    return name;
  }

  String getAddress() {
    return address;
  }

  int getSshPort() {
    return sshPort;
  }

  ServerSettings getSettings() {
    // The server reports how Docker runs, but not the user: the last one chosen is kept for later.
    return new ServerSettings(
        role, docker, docker == DockerMode.ROOTLESS ? dockerUser : null, appsDir);
  }

  String getDockerError() {
    return dockerError;
  }

  ReadingTarget target() {
    return new ReadingTarget(id, address, sshPort, hostKey, status);
  }

  /**
   * @param current the last sample, or null
   */
  ServerView toView(HostSample current, ContainerCount containers, Instant now) {
    ServerSettings settings = getSettings();
    ServerStatus shownStatus = status.shownAt(now, lastContactAt);
    return new ServerView(
        id,
        name,
        address,
        sshPort,
        hostKey != null,
        shownStatus,
        shownStatus == status ? statusSince : lastContactAt,
        lastContactAt,
        lastError,
        dockerError,
        scriptVersion != null && scriptVersion < CURRENT_SCRIPT_VERSION,
        settings.role(),
        settings.docker(),
        settings.dockerUser(),
        settings.appsDir(),
        hostname,
        cores,
        uptimeSeconds,
        current,
        containers.total(),
        containers.ok());
  }
}
