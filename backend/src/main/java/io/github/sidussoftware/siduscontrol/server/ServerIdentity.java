package io.github.sidussoftware.siduscontrol.server;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.Range;

/** What can be edited without touching the server. The address is null if it was not valid. */
record ServerIdentity(
    @NotNull @Pattern(regexp = NAME, message = NAME_MESSAGE) String name,
    @NotNull(message = ADDRESS_MESSAGE) String address,
    @NotNull @Range(min = 1, max = 65535) Integer sshPort) {

  /** Everything that can be seen, and spaces in between. */
  static final String NAME = "[\\p{L}\\p{M}\\p{N}\\p{P}\\p{S} ]{1,64}";

  static final String NAME_MESSAGE = "must be 1 to 64 visible characters";
  static final String ADDRESS_MESSAGE = "must be an IPv4 address, an IPv6 address or a host name";

  ServerIdentity {
    name = name == null ? null : name.strip();
    address = ServerAddress.normalize(address);
  }
}
