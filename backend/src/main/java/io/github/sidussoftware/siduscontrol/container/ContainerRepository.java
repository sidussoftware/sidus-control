package io.github.sidussoftware.siduscontrol.container;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface ContainerRepository extends JpaRepository<ContainerSnapshot, UUID> {

  /** The stored status, or UNKNOWN if the panel cannot see the containers of that server now. */
  String SHOWN_STATUS =
      """
      CASE WHEN s.status = io.github.sidussoftware.siduscontrol.server.ServerStatus.OK
          AND s.dockerError IS NULL
        THEN c.status
        ELSE io.github.sidussoftware.siduscontrol.container.ContainerStatus.UNKNOWN END
      """;

  record Found(ContainerSnapshot snapshot, ContainerStatus shownStatus, String serverName) {}

  record StatusCount(UUID serverId, ContainerStatus status, long containers) {}

  List<ContainerSnapshot> findByServerId(UUID serverId);

  /**
   * @param serverId null for all the servers
   */
  @Query(
      "SELECT new io.github.sidussoftware.siduscontrol.container.ContainerRepository$Found(c, "
          + SHOWN_STATUS
          + """
          , s.name)
          FROM ContainerSnapshot c JOIN Server s ON s.id = c.serverId
          WHERE c.serverId = coalesce(:serverId, c.serverId)
          ORDER BY s.name, coalesce(c.project, c.name), c.name, c.id
          """)
  List<Found> findForView(UUID serverId);

  @Query(
      "SELECT new io.github.sidussoftware.siduscontrol.container.ContainerRepository$StatusCount("
          + "c.serverId, "
          + SHOWN_STATUS
          + """
          , count(c))
          FROM ContainerSnapshot c JOIN Server s ON s.id = c.serverId
          GROUP BY c.serverId, c.status, s.status, s.dockerError
          """)
  List<StatusCount> countByShownStatus();

  @Query("SELECT count(s) > 0 FROM Server s WHERE s.id = :serverId")
  boolean serverExists(UUID serverId);
}
