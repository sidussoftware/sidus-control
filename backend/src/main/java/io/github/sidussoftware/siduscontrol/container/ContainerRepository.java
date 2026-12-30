package io.github.sidussoftware.siduscontrol.container;

import io.github.sidussoftware.siduscontrol.server.ServerStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface ContainerRepository extends JpaRepository<ContainerSnapshot, UUID> {

  /** What decides whether the panel sees the containers of a server now. */
  record ServerState(ServerStatus status, Instant lastContactAt, String dockerError) {}

  String SERVER_STATE =
      """
      new io.github.sidussoftware.siduscontrol.container.ContainerRepository$ServerState(
        s.status, s.lastContactAt, s.dockerError)
      """;

  record Found(ContainerSnapshot snapshot, String serverName, ServerState server) {}

  record StatusCount(UUID serverId, ContainerStatus status, long containers, ServerState server) {}

  List<ContainerSnapshot> findByServerId(UUID serverId);

  /**
   * @param serverId null for all the servers
   */
  @Query(
      "SELECT new io.github.sidussoftware.siduscontrol.container.ContainerRepository$Found("
          + "c, s.name, "
          + SERVER_STATE
          + """
          )
          FROM ContainerSnapshot c JOIN Server s ON s.id = c.serverId
          WHERE c.serverId = coalesce(:serverId, c.serverId)
          ORDER BY s.name, coalesce(c.project, c.name), c.name, c.id
          """)
  List<Found> findForView(UUID serverId);

  @Query(
      "SELECT new io.github.sidussoftware.siduscontrol.container.ContainerRepository$StatusCount("
          + "c.serverId, c.status, count(c), "
          + SERVER_STATE
          + """
          )
          FROM ContainerSnapshot c JOIN Server s ON s.id = c.serverId
          GROUP BY c.serverId, c.status, s.status, s.lastContactAt, s.dockerError
          """)
  List<StatusCount> countByStatus();

  @Query("SELECT count(s) > 0 FROM Server s WHERE s.id = :serverId")
  boolean serverExists(UUID serverId);
}
