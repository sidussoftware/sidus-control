package io.github.sidussoftware.siduscontrol.account;

import jakarta.validation.constraints.NotNull;

/** The password has the limit of bcrypt, which ignores what comes after 72 bytes. */
record LoginRequest(
    @NotNull String username, @NotNull @MaxBytes(72) String password, @NotNull String code) {}
