package io.github.sidussoftware.siduscontrol.server;

import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.Role;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.Range;

/** A {@link ServerIdentity} and {@link ServerSettings} in one flat object. */
@InstallerRules
record NewServer(
    @NotNull @Pattern(regexp = ServerIdentity.NAME, message = ServerIdentity.NAME_MESSAGE)
        String name,
    @NotNull(message = ServerIdentity.ADDRESS_MESSAGE) String address,
    @NotNull @Range(min = 1, max = 65535) Integer sshPort,
    @NotNull Role role,
    @NotNull DockerMode docker,
    String dockerUser,
    String appsDir)
    implements InstallerRules.Fields {

  NewServer {
    var identity = new ServerIdentity(name, address, sshPort);
    name = identity.name();
    address = identity.address();
    appsDir = new ServerSettings(role, docker, dockerUser, appsDir).appsDir();
  }

  ServerSettings settings() {
    return new ServerSettings(role, docker, dockerUser, appsDir);
  }
}
