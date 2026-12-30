package io.github.sidussoftware.siduscontrol.config;

import jakarta.validation.constraints.NotNull;
import java.nio.file.Path;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of this installation; the application does not start without the required ones.
 *
 * @param baseUrl public address of the panel
 * @param encryptionKey key for the secrets stored in the database, 64 hex digits
 * @param sshKeyDir directory holding the panel's SSH key
 * @param panelAddresses addresses and networks the panel connects from; the servers then accept its
 *     key only from there. Empty: from anywhere
 */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
    String baseUrl,
    String encryptionKey,
    @NotNull Path sshKeyDir,
    @DefaultValue List<String> panelAddresses) {

  // The installer refuses a configuration line of more than 4000 characters.
  private static final int MAX_PANEL_ADDRESSES_LENGTH = 2000;

  // Checked here, not by bean validation: this way Spring Boot's report names the variable to
  // correct, and does not print the key.
  public AppProperties {
    if (baseUrl == null || !baseUrl.matches("https?://[^/\\s]+/?")) {
      throw new IllegalArgumentException(
          "APP_URL: \"%s\" is not an address like https://panel.example.com".formatted(baseUrl));
    }
    if (encryptionKey == null || !encryptionKey.matches("[0-9a-fA-F]{64}")) {
      throw new IllegalArgumentException(
          "APP_ENCRYPTION_KEY must be 64 hex digits; make one with: openssl rand -hex 32");
    }
    panelAddresses = panelAddresses.stream().map(AppProperties::checkedPanelAddress).toList();
    if (String.join(",", panelAddresses).length() > MAX_PANEL_ADDRESSES_LENGTH) {
      throw new IllegalArgumentException(
          "PANEL_ADDRESSES is too long: at most " + MAX_PANEL_ADDRESSES_LENGTH + " characters");
    }
  }

  private static String checkedPanelAddress(String entry) {
    try {
      return IpAddresses.canonicalNetwork(entry);
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException(
          "PANEL_ADDRESSES: \"%s\" is not an IP address or a network like 192.0.2.0/24"
              .formatted(entry));
    }
  }

  // The default record output would put the key into any log that prints these settings.
  @Override
  public String toString() {
    return "AppProperties[baseUrl=" + baseUrl + ", sshKeyDir=" + sshKeyDir + "]";
  }
}
