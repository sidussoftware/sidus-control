package io.github.sidussoftware.siduscontrol.server;

import java.util.UUID;

/**
 * A server to read, as it was when the reading started. If any of this has changed at the end, what
 * was read is not about the same server any more.
 *
 * @param hostKey null until it is confirmed
 */
public record ReadingTarget(
    UUID id, String address, int sshPort, String hostKey, ServerStatus status) {}
