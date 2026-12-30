package io.github.sidussoftware.siduscontrol.server;

/** What the panel knows about a server. */
public enum ServerStatus {
  /** Not read yet: its host key has not been confirmed, or it has just been. */
  PENDING,
  OK,
  UNREACHABLE,
  /** Not read any more until the owner confirms the new host key. */
  HOST_KEY_CHANGED
}
