package io.github.sidussoftware.siduscontrol.container;

import java.time.Instant;
import java.util.UUID;

/**
 * A container as the pages show it.
 *
 * @param app the Compose project, or the container's name
 * @param container the Compose service, or the container's name
 * @param version null if the image does not say it
 * @param problem whether it is "to be checked"
 * @param statusSince while the containers of the server cannot be read, their last good reading
 * @param cpuPercent share of the whole server; null when it does not run or is not known, like
 *     memoryBytes
 */
record ContainerView(
    UUID id,
    UUID serverId,
    String serverName,
    String app,
    String container,
    String image,
    String version,
    ContainerStatus status,
    boolean problem,
    Instant statusSince,
    Instant startedAt,
    int exitCode,
    Double cpuPercent,
    Long memoryBytes) {}
