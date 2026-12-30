package io.github.sidussoftware.siduscontrol.container;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface ContainerRepository extends JpaRepository<ContainerSnapshot, UUID> {

  record Named(ContainerSnapshot snapshot, String serverName) {}

  record StatusCount(UUID serverId, ContainerStatus status, long containers) {}

  List<ContainerSnapshot> findByServerId(UUID serverId);

  /**
   * @param serverId null for all the servers
   */
  @Query(
      """
      SELECT new io.github.sidussoftware.siduscontrol.container.ContainerRepository$Named(c, s.name)
      FROM ContainerSnapshot c JOIN Server s ON s.id = c.serverId
      WHERE c.serverId = coalesce(:serverId, c.serverId)
      ORDER BY s.name, coalesce(c.project, c.name), c.name, c.id
      """)
  List<Named> findWithServerName(UUID serverId);

  @Query(
      """
      SELECT new io.github.sidussoftware.siduscontrol.container.ContainerRepository$StatusCount(
        c.serverId, c.status, count(c))
      FROM ContainerSnapshot c GROUP BY c.serverId, c.status
      """)
  List<StatusCount> countByStatus();

  @Query("SELECT count(s) > 0 FROM Server s WHERE s.id = :serverId")
  boolean serverExists(UUID serverId);

  @Modifying
  @Query(
      """
      UPDATE ContainerSnapshot c
      SET c.status = io.github.sidussoftware.siduscontrol.container.ContainerStatus.UNKNOWN,
        c.statusSince = :since, c.cpuPercent = NULL, c.memoryBytes = NULL, c.updatedAt = :since
      WHERE c.serverId = :serverId
        AND c.status <> io.github.sidussoftware.siduscontrol.container.ContainerStatus.UNKNOWN
      """)
  void markUnknown(UUID serverId, Instant since);
}
