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
 * @param panelAddresses addresses the panel connects from, if the owner wants to declare them
 */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
    @NotBlank String baseUrl,
    String encryptionKey,
    @NotNull Path sshKeyDir,
    @DefaultValue List<String> panelAddresses) {

  // The default record output would put the key into any log that prints these settings.
  @Override
  public String toString() {
    return "AppProperties[baseUrl=" + baseUrl + ", sshKeyDir=" + sshKeyDir + "]";
  }
}
