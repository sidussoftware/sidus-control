package io.github.sidussoftware.siduscontrol.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;

class AppPropertiesTest {

  @EnableConfigurationProperties(AppProperties.class)
  static class Config {}

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
          .withUserConfiguration(Config.class)
          .withPropertyValues("app.base-url=http://localhost", "app.ssh-key-dir=keys");

  @Test
  void panelAddressesDefaultToNoneAndTheKeyStaysOutOfToString() {
    runner
        .withPropertyValues("app.encryption-key=not-a-real-key")
        .run(context -> {
          var properties = context.getBean(AppProperties.class);
          assertThat(properties.panelAddresses()).isEmpty();
          assertThat(properties.toString()).doesNotContain("not-a-real-key");
        });
  }

  @Test
  void startupFailsWithoutTheEncryptionKey() {
    runner
        .withPropertyValues("app.encryption-key=")
        .run(context -> assertThat(context).hasFailed());
  }
}
