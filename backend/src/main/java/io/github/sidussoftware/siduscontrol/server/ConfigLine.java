package io.github.sidussoftware.siduscontrol.server;

import io.github.sidussoftware.siduscontrol.ssh.PanelKey;
import java.util.List;
import java.util.Locale;

/** The line that the owner pastes into the installer. It holds nothing secret. */
final class ConfigLine {

  private ConfigLine() {}

  /**
   * @param settings already checked with {@link InstallerRules}
   * @param from addresses the panel connects from; empty for any
   */
  static String of(PanelKey key, ServerSettings settings, List<String> from) {
    var line = new StringBuilder("sidus1 key=").append(key.publicKeyBase64());
    line.append(" role=").append(word(settings.role()));
    line.append(" docker=").append(word(settings.docker()));
    if (settings.dockerUser() != null) {
      line.append(" docker-user=").append(settings.dockerUser());
    }
    if (settings.appsDir() != null) {
      line.append(" apps-dir=").append(settings.appsDir());
    }
    if (!from.isEmpty()) {
      line.append(" from=").append(String.join(",", from));
    }
    return line.toString();
  }

  /** READ_ONLY becomes read-only. */
  private static String word(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
