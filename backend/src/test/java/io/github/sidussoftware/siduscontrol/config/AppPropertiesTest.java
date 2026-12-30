package io.github.sidussoftware.siduscontrol.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;

class AppPropertiesTest {

  private static final String KEY = "0f".repeat(32);

  @EnableConfigurationProperties(AppProperties.class)
  static class Config {}

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
          .withUserConfiguration(Config.class)
          .withPropertyValues(
              "app.base-url=http://localhost", "app.encryption-key=" + KEY, "app.ssh-key-dir=keys");

  @Test
  void panelAddressesDefaultToNoneAndTheKeyStaysOutOfToString() {
    runner.run(context -> {
      var properties = context.getBean(AppProperties.class);
      assertThat(properties.panelAddresses()).isEmpty();
      assertThat(properties.toString()).doesNotContain(KEY);
    });
  }

  @Test
  void panelAddressesAreWrittenAsSshdWantsThem() {
    runner
        .withPropertyValues("app.panel-addresses=192.0.2.0/24, 2001:DB8::1")
        .run(context ->
            assertThat(context.getBean(AppProperties.class).panelAddresses())
                .containsExactly("192.0.2.0/24", "2001:db8::1"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "panel.example.com", "https://", "https://panel.example.com/sidus"})
  void aWrongAddressOfThePanelStopsTheStart(String address) {
    runner
        .withPropertyValues("app.base-url=" + address)
        .run(context ->
            assertThat(context.getStartupFailure())
                .rootCause()
                .hasMessageContainingAll("APP_URL", '"' + address + '"'));
  }

  @ParameterizedTest
  @ValueSource(strings = {"192.0.2.7/24", "panel.example.com", "*"})
  void aWrongPanelAddressStopsTheStart(String entry) {
    runner
        .withPropertyValues("app.panel-addresses=192.0.2.1," + entry)
        .run(context ->
            assertThat(context.getStartupFailure())
                .rootCause()
                .hasMessageContainingAll("PANEL_ADDRESSES", '"' + entry + '"'));
  }

  // The installer refuses a configuration line of more than 4000 characters.
  @Test
  void tooManyPanelAddressesStopTheStart() {
    runner
        .withPropertyValues("app.panel-addresses=" + "192.0.2.1,".repeat(300) + "192.0.2.1")
        .run(context ->
            assertThat(context.getStartupFailure())
                .rootCause()
                .hasMessageContaining("PANEL_ADDRESSES is too long"));
  }
}
