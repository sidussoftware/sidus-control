package io.github.sidussoftware.siduscontrol.activity;

/** What the activity log records; the interface has a sentence for each. */
public enum ActivityType {
  LOGIN_OK,
  LOGIN_FAILED,
  LOGIN_BLOCKED,
  ACCOUNT_CREATED,
  SERVER_ADDED,
  SERVER_CHANGED,
  SERVER_REMOVED,
  HOST_KEY_CONFIRMED
}
