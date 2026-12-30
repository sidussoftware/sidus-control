package io.github.sidussoftware.siduscontrol.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * What a server says about itself (see server/status.schema.json). The server may be compromised:
 * {@link StatusParser} checks these limits, but the numbers can still contradict each other, like
 * more memory available than there is.
 *
 * @param appsDir null unless the role is APPS
 * @param containersError a code that says why the containers are missing, or null
 */
public record StatusReport(
    @Positive int scriptVersion,
    @NotNull Role role,
    @NotNull DockerMode docker,
    @Pattern(regexp = TEXT) String appsDir,
    @NotNull @Pattern(regexp = TEXT) String hostname,
    @NotNull @Pattern(regexp = TEXT) String bootId,
    @Min(1) @Max(10_000) int cores,
    @PositiveOrZero @Max(10_000_000_000L) double uptimeSeconds,
    @NotNull @Valid Cpu cpu,
    @NotNull @Valid Memory memory,
    @NotNull @Valid Disk disk,
    @NotNull @Valid Network network,
    @NotNull @Size(max = 1000) List<@NotNull @Valid ContainerReport> containers,
    @Pattern(regexp = "[A-Z_]{1,64}") String containersError) {

  /** No control characters and no halves of characters, which PostgreSQL refuses. */
  static final String TEXT = "[^\\p{Cc}\\p{Cs}]{0,512}";

  public record Cpu(@PositiveOrZero long totalTicks, @PositiveOrZero long idleTicks) {}

  public record Memory(@PositiveOrZero long totalBytes, @PositiveOrZero long availableBytes) {}

  public record Disk(@PositiveOrZero long totalBytes, @PositiveOrZero long usedBytes) {}

  public record Network(@PositiveOrZero long rxBytes, @PositiveOrZero long txBytes) {}
}
