package io.github.sidussoftware.siduscontrol.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class IpAddressesTest {

  @ParameterizedTest
  @CsvSource({
    "10.0.0.5, 10.0.0.5",
    "2001:DB8:0:0::1, 2001:db8::1",
    "::1, ::1",
    "2001:db8:0:1:1:1:1:1, 2001:db8:0:1:1:1:1:1",
    "::ffff:10.0.0.5, 10.0.0.5",
  })
  void everyAddressHasOneText(String text, String canonical) {
    assertThat(IpAddresses.canonical(text)).isEqualTo(canonical);
  }

  // 10.1 and 010.0.0.5 are read in different ways by different programs.
  @ParameterizedTest
  @ValueSource(
      strings = {"", " 10.0.0.5", "10.1", "1", "010.0.0.5", "10.0.0.256", "[::1]", "::1%1", "web"})
  void refusesWhatIsNotAnAddress(String text) {
    assertThatIllegalArgumentException().isThrownBy(() -> IpAddresses.canonical(text));
  }

  @ParameterizedTest
  @CsvSource({
    "192.0.2.0/24, 192.0.2.0/24",
    "192.0.2.7/32, 192.0.2.7/32",
    "2001:DB8::/32, 2001:db8::/32",
    "0.0.0.0/0, 0.0.0.0/0",
  })
  void acceptsRealNetworks(String text, String canonical) {
    assertThat(IpAddresses.canonicalNetwork(text)).isEqualTo(canonical);
  }

  // sshd refuses the whole key when a network has bits set after its prefix.
  @ParameterizedTest
  @ValueSource(
      strings = {
        "192.0.2.7/24",
        "2001:db8::1/64",
        "192.0.2.0/33",
        "0.0.0.0/-1",
        "192.0.2.0/",
        "192.0.2.0/24/1",
        "192.0.2.0/x",
        "/24",
      })
  void refusesWhatSshdRefuses(String text) {
    assertThatIllegalArgumentException().isThrownBy(() -> IpAddresses.canonicalNetwork(text));
  }

  @Test
  void aNetworkCanBeASingleAddress() {
    assertThat(IpAddresses.canonicalNetwork("2001:DB8::1")).isEqualTo("2001:db8::1");
  }
}
