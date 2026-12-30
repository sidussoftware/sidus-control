package io.github.sidussoftware.siduscontrol.account;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Everything needed to create the account.
 *
 * @param password at most 72 bytes, because bcrypt ignores the rest
 * @param secret the one returned when the setup started, stored nowhere until now
 */
record SetupRequest(
    @NotNull String setupCode,
    @NotNull
        @Pattern(
            regexp = "[\\p{L}\\p{N}._@-]{1,64}",
            message = "must be 1 to 64 letters, digits or . _ @ -")
        String username,
    @NotNull @Size(min = 12) @MaxBytes(72) String password,
    @NotNull @Pattern(regexp = "[A-Z2-7]{32}") String secret,
    @NotNull String code,
    @NotNull @Pattern(regexp = "en|it") String language) {}
