package io.github.sidussoftware.siduscontrol.config;

import jakarta.validation.constraints.NotBlank;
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
 * @param encryptionKey key for the secrets stored in the database, checked by SecretCipher
 * @param sshKeyDir directory holding the panel's SSH key
 * @param panelAddresses addresses and networks the panel connects from; the servers then accept its
 *     key only from there. Empty: from anywhere
 */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
    @NotBlank String baseUrl,
    String encryptionKey,
    @NotNull Path sshKeyDir,
    @DefaultValue List<String> panelAddresses) {

  // The installer refuses a configuration line of more than 4000 characters.
  private static final int MAX_PANEL_ADDRESSES_LENGTH = 2000;

  public AppProperties {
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
