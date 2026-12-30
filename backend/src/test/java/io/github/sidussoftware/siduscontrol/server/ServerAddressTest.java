package io.github.sidussoftware.siduscontrol.server;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ServerAddressTest {

  @ParameterizedTest
  @CsvSource({
    "10.0.0.5, 10.0.0.5",
    "2001:db8::1, 2001:db8::1",
    "2001:DB8:0:0:0:0:0:1, 2001:db8::1",
    "web-1.example.com, web-1.example.com",
    "Web-1.Example.COM., web-1.example.com",
    "localhost, localhost",
    "3com, 3com",
    "xn--bcher-kva.example, xn--bcher-kva.example",
    "' web ', web",
  })
  void theSameAddressIsAlwaysWrittenTheSameWay(String typed, String stored) {
    assertThat(ServerAddress.normalize(typed)).isEqualTo(stored);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        ".",
        "-oProxyCommand=x",
        "a b",
        "x;id",
        "$(id)",
        "a\nb",
        "a\u0000b",
        "root@web",
        "ssh://web",
        "web:22",
        "web/24", // ssh-keyscan would try the whole network
        "web,db",
        "web..example.com",
        "web..",
        "-web",
        "web-",
        "web.-x.com",
        "büchner.example",
        "fe80::1%eth0",
        "[2001:db8::1]",
        // Programs read these as IP addresses, each in its own way
        "10.1",
        "010.0.0.5",
        "10.0.0.256",
        "167772165",
        "0x0a000005",
        "10.0.0.0x5",
      })
  void refusesEverythingElse(String typed) {
    assertThat(ServerAddress.normalize(typed)).isNull();
  }

  @Test
  void limitsTheLength() {
    String longest = ("a".repeat(63) + ".").repeat(3) + "a".repeat(61);
    assertThat(ServerAddress.normalize(longest)).isEqualTo(longest);
    assertThat(ServerAddress.normalize(longest + "a")).isNull();
    assertThat(ServerAddress.normalize("a".repeat(64))).isNull();
    assertThat(ServerAddress.normalize("a.".repeat(100_000))).isNull();
    assertThat(ServerAddress.normalize(null)).isNull();
  }
}
