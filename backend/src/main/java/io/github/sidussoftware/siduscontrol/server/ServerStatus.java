package io.github.sidussoftware.siduscontrol.server;

import java.time.Duration;
import java.time.Instant;

/** What the panel knows about a server. */
public enum ServerStatus {
  /** Not read yet: its host key has not been confirmed, or it has just been. */
  PENDING,
  OK,
  UNREACHABLE,
  /** Not read any more until the owner confirms the new host key. */
  HOST_KEY_CHANGED;

  /** A reading a minute, that takes up to 20 seconds: one that fails is not enough to get here. */
  private static final Duration OK_LASTS = Duration.ofMinutes(3);

  /**
   * The status to show. An OK that no reading has repeated for too long says nothing about now: the
   * panel was off, or cannot read any more.
   */
  public ServerStatus shownAt(Instant now, Instant lastContactAt) {
    return this == OK && lastContactAt.isBefore(now.minus(OK_LASTS)) ? UNREACHABLE : this;
  }
}
