package io.github.sidussoftware.siduscontrol.status;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Instant;

/**
 * One container, inside a {@link StatusReport}.
 *
 * @param project from the labels of Compose, or null; the same for service
 * @param health null if the image has no health check
 * @param startedAt null if it never started
 * @param cpuNanos null when it does not run or is not known; the same for memoryBytes
 */
public record ContainerReport(
    @NotNull @Pattern(regexp = StatusReport.TEXT) String id,
    @NotNull @Pattern(regexp = StatusReport.TEXT) String name,
    @Pattern(regexp = StatusReport.TEXT) String project,
    @Pattern(regexp = StatusReport.TEXT) String service,
    @NotNull @Pattern(regexp = StatusReport.TEXT) String image,
    @NotNull @Pattern(regexp = StatusReport.TEXT) String state,
    @Pattern(regexp = StatusReport.TEXT) String health,
    int exitCode,
    @NotNull @Pattern(regexp = StatusReport.TEXT) String restartPolicy,
    @PositiveOrZero int restartCount,
    Instant startedAt,
    @PositiveOrZero Long cpuNanos,
    @PositiveOrZero Long memoryBytes) {}
