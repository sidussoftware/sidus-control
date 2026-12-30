package io.github.sidussoftware.siduscontrol.container;

/**
 * How many containers a server has.
 *
 * @param ok neither to be checked nor unknown
 */
public record ContainerCount(long total, long ok) {

  public static final ContainerCount NONE = new ContainerCount(0, 0);

  ContainerCount plus(ContainerCount other) {
    return new ContainerCount(total + other.total, ok + other.ok);
  }
}
