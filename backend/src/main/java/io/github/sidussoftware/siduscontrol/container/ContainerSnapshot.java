package io.github.sidussoftware.siduscontrol.container;

import io.github.sidussoftware.siduscontrol.status.ContainerReport;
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

/** The last known state of a container, also while its server or Docker does not answer. */
@Entity
@Table(name = "containers")
class ContainerSnapshot {

  @Id
  @GeneratedValue
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  @Column(name = "server_id", nullable = false)
  private UUID serverId;

  @Column(name = "docker_id", nullable = false)
  private String dockerId;

  @Column(nullable = false)
  private String name;

  private String project;

  private String service;

  @Column(nullable = false)
  private String image;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private ContainerStatus status;

  @Column(name = "status_since", nullable = false)
  private Instant statusSince;

  @Column(name = "restart_count", nullable = false)
  private int restartCount;

  @Column(name = "last_auto_restart_at")
  private Instant lastAutoRestartAt;

  @Column(name = "started_at")
  private Instant startedAt;

  @Column(name = "exit_code", nullable = false)
  private int exitCode;

  @Column(name = "cpu_percent")
  private Double cpuPercent;

  @Column(name = "memory_bytes")
  private Long memoryBytes;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt; // the last reading that found it

  protected ContainerSnapshot() {}

  /** A container seen for the first time: its restarts until now are not news. */
  ContainerSnapshot(UUID serverId, ContainerReport report, Instant at) {
    this.serverId = serverId;
    this.dockerId = report.id();
    this.restartCount = report.restartCount();
    this.createdAt = at;
  }

  void update(ContainerReport report, Double cpuPercent, Instant at) {
    name = report.name();
    project = report.project();
    service = report.service();
    image = report.image();
    startedAt = report.startedAt();
    exitCode = report.exitCode();
    this.cpuPercent = cpuPercent;
    memoryBytes = report.memoryBytes();
    updatedAt = at;
    if (report.restartCount() > restartCount) {
      lastAutoRestartAt = at;
    }
    restartCount = report.restartCount();
    ContainerStatus newStatus = ContainerRules.evaluate(report, lastAutoRestartAt, at);
    if (newStatus != status) {
      status = newStatus;
      statusSince = at;
    }
  }

  String getDockerId() {
    return dockerId;
  }

  ContainerStatus getStatus() {
    return status;
  }

  /**
   * @param shownStatus UNKNOWN if the containers of the server cannot be read now
   */
  ContainerView toView(ContainerStatus shownStatus, String serverName) {
    boolean unknown = shownStatus == ContainerStatus.UNKNOWN;
    return new ContainerView(
        id,
        serverId,
        serverName,
        project == null ? name : project,
        service == null ? name : service,
        image,
        ImageRef.version(image),
        shownStatus,
        shownStatus.isProblem(),
        shownStatus == status ? statusSince : updatedAt,
        startedAt,
        exitCode,
        unknown ? null : cpuPercent,
        unknown ? null : memoryBytes);
  }
}
