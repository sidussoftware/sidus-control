package io.github.sidussoftware.siduscontrol.activity;

import java.time.Instant;

record ActivityResponse(Instant at, ActivityType type, String detail, String ip) {

  ActivityResponse(Activity activity) {
    this(activity.getCreatedAt(), activity.getType(), activity.getDetail(), activity.getIp());
  }
}
