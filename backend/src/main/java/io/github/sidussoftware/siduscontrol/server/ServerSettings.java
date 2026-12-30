package io.github.sidussoftware.siduscontrol.server;

import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.Role;
import jakarta.validation.constraints.NotNull;

/**
 * What the owner chooses for the configuration line. Once the script is installed, what the server
 * reports counts.
 *
 * @param dockerUser only with ROOTLESS
 * @param appsDir only with APPS
 */
@InstallerRules
record ServerSettings(
    @NotNull Role role, @NotNull DockerMode docker, String dockerUser, String appsDir)
    implements InstallerRules.Fields {

  ServerSettings {
    // Like the installer.
    if (appsDir != null && appsDir.endsWith("/")) {
      appsDir = appsDir.substring(0, appsDir.length() - 1);
    }
  }
}
