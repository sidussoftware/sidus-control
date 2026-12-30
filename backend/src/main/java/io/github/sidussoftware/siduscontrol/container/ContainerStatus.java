package io.github.sidussoftware.siduscontrol.container;

public enum ContainerStatus {
  OK,
  STARTING,
  FINISHED,
  PAUSED,
  UNHEALTHY,
  STOPPED,
  RESTARTING,
  UNKNOWN;

  /** Whether the container is "to be checked", shown in red. */
  public boolean isProblem() {
    return this == UNHEALTHY || this == STOPPED || this == RESTARTING;
  }
}
