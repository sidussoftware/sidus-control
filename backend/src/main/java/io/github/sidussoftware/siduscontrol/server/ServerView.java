package io.github.sidussoftware.siduscontrol.server;

import io.github.sidussoftware.siduscontrol.metrics.SampleCalculator.HostSample;
import io.github.sidussoftware.siduscontrol.ssh.SshException;
import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.Role;
import java.time.Instant;
import java.util.UUID;

/**
 * A server as the pages show it. Unless the status is OK, the values are those of lastContactAt.
 *
 * @param confirmed whether a host key has been confirmed: without one the server is never read
 * @param lastError why the server could not be read, or null; if it is null with UNREACHABLE, there
 *     are just no recent readings
 * @param dockerError why the containers could not be read, or null
 * @param current null if there is no reading in the last 30 days
 * @param containersOk those that run or ended well, among containersTotal
 */
record ServerView(
    UUID id,
    String name,
    String address,
    int sshPort,
    boolean confirmed,
    ServerStatus status,
    Instant statusSince,
    Instant lastContactAt,
    SshException.Reason lastError,
    String dockerError,
    boolean scriptOutdated,
    Role role,
    DockerMode docker,
    String dockerUser,
    String appsDir,
    String hostname,
    Integer cores,
    Long uptimeSeconds,
    HostSample current,
    long containersTotal,
    long containersOk) {}
