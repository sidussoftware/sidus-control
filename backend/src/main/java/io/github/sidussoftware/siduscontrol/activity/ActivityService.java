package io.github.sidussoftware.siduscontrol.activity;

import io.github.sidussoftware.siduscontrol.config.IpAddresses;
import java.time.Clock;
import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

@Service
public class ActivityService {

  private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

  private final ActivityRepository activities;
  private final Clock clock;

  ActivityService(ActivityRepository activities, Clock clock) {
    this.activities = activities;
    this.clock = clock;
  }

  /**
   * Adds a line to the activity log.
   *
   * @param detail a name the interface puts into its sentence, or null; never what someone typed to
   *     log in, because passwords end up in the wrong field
   * @param ip address of the client, as the request gives it
   */
  public void record(ActivityType type, String detail, String ip) {
    activities.save(new Activity(type, detail, addressOrNull(ip), clock.instant()));
  }

  public void deleteOlderThan(Instant limit) {
    activities.deleteOlderThan(limit);
  }

  Page<ActivityResponse> list(Pageable page) {
    return activities
        .findAll(PageRequest.of(page.getPageNumber(), page.getPageSize(), NEWEST_FIRST))
        .map(ActivityResponse::new);
  }

  /** Behind a proxy the address comes from a header, which can contain anything. */
  private static String addressOrNull(String ip) {
    try {
      return IpAddresses.canonical(ip);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
