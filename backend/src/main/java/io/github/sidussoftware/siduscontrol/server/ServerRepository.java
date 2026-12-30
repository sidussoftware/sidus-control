package io.github.sidussoftware.siduscontrol.server;

import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.Role;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

/** Each change writes only its own columns, and returns 0 if the server is not there any more. */
interface ServerRepository extends JpaRepository<Server, UUID> {

  /** Nobody else changes or removes the server until the end of the transaction. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT s FROM Server s WHERE s.id = :id")
  Optional<Server> lock(UUID id);

  @Transactional
  @Modifying
  @Query(
      """
      UPDATE Server s SET s.name = :name, s.address = :address, s.sshPort = :sshPort,
        s.updatedAt = :now
      WHERE s.id = :id
      """)
  int changeIdentity(UUID id, String name, String address, int sshPort, Instant now);

  /** Without a Docker user the last one stays, for a server that goes back to ROOTLESS. */
  @Transactional
  @Modifying
  @Query(
      """
      UPDATE Server s SET s.role = :role, s.docker = :docker,
        s.dockerUser = coalesce(:dockerUser, s.dockerUser), s.appsDir = :appsDir, s.updatedAt = :now
      WHERE s.id = :id
      """)
  int changeSettings(
      UUID id, Role role, DockerMode docker, String dockerUser, String appsDir, Instant now);

  /**
   * Forgets the failures with the old key. Also returns 0 if the server is no longer at the address
   * where the key was read.
   */
  @Transactional
  @Modifying
  @Query(
      """
      UPDATE Server s SET s.hostKey = :hostKey,
        s.status = io.github.sidussoftware.siduscontrol.server.ServerStatus.PENDING,
        s.statusSince = :now, s.lastError = NULL, s.failingSince = NULL, s.updatedAt = :now
      WHERE s.id = :id AND s.address = :address AND s.sshPort = :sshPort
      """)
  int confirmHostKey(UUID id, String address, int sshPort, String hostKey, Instant now);

  @Transactional
  @Modifying
  @Query("DELETE FROM Server s WHERE s.id = :id")
  int remove(UUID id);
}
