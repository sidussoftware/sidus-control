package io.github.sidussoftware.siduscontrol.activity;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/activities")
class ActivityController {

  private final ActivityService activities;

  ActivityController(ActivityService activities) {
    this.activities = activities;
  }

  @GetMapping
  Page<ActivityResponse> list(Pageable page) {
    return activities.list(page);
  }
}
