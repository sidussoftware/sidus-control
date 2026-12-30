package io.github.sidussoftware.siduscontrol.server;

import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.Role;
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
 * A server the panel reads. It has no setters: changes go through the queries of {@link
 * ServerRepository}, because saving a copy read earlier would undo what a reading has written.
 */
@Entity
@Table(name = "servers")
class Server {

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
    this.createdAt = now;
    this.updatedAt = now;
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
    return new ServerSettings(role, docker, dockerUser, appsDir);
  }
}
