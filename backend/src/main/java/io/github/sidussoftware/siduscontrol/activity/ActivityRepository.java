package io.github.sidussoftware.siduscontrol.activity;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

interface ActivityRepository extends JpaRepository<Activity, UUID> {

  @Transactional
  @Modifying
  @Query("DELETE FROM Activity a WHERE a.createdAt < :limit")
  void deleteOlderThan(Instant limit);
}
