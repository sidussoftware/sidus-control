package io.github.sidussoftware.siduscontrol.account;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.time.Instant.ofEpochSecond;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class TotpTest {

  private static final byte[] SECRET = "12345678901234567890".getBytes(US_ASCII);

  @ParameterizedTest
  @CsvSource({
    "59,287082",
    "1111111109,081804",
    "1111111111,050471",
    "1234567890,005924",
    "2000000000,279037",
    "20000000000,353130"
  })
  void rfc6238(long time, String code) {
    assertThat(Totp.matchingStep(SECRET, code, ofEpochSecond(time))).hasValue(time / 30);
  }

  @Test
  void acceptsOneStepOfDriftNotTwo() {
    // 081804 belongs to the step of second 1111111109
    long step = 1111111109L / 30;
    for (int drift : new int[] {-30, 30}) {
      assertThat(Totp.matchingStep(SECRET, "081804", ofEpochSecond(1111111109L + drift)))
          .hasValue(step);
    }
    for (int drift : new int[] {-60, 60}) {
      assertThat(Totp.matchingStep(SECRET, "081804", ofEpochSecond(1111111109L + drift))).isEmpty();
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "12345", "1234567", "12a456", " 28708", "287082 ", "２８７０８２", "٢٨٧٠٨٢"})
  void refusesMalformedCodes(String code) {
    assertThat(Totp.matchingStep(SECRET, code, ofEpochSecond(59))).isEmpty();
  }

  @Test
  void secretsAreTwentyRandomBytes() {
    assertThat(Totp.newSecret()).hasSize(20).isNotEqualTo(Totp.newSecret());
  }

  @ParameterizedTest
  @CsvSource({
    "f,MY",
    "fo,MZXQ",
    "foo,MZXW6",
    "foob,MZXW6YQ",
    "fooba,MZXW6YTB",
    "foobar,MZXW6YTBOI"
  })
  void base32WithoutPadding(String text, String encoded) {
    assertThat(Totp.base32(text.getBytes(US_ASCII))).isEqualTo(encoded);
    assertThat(Totp.fromBase32(encoded)).asString(US_ASCII).isEqualTo(text);
  }

  @Test
  void uriForAuthenticatorApps() {
    String uri = Totp.uri("Ana María@home", SECRET);

    assertThat(uri)
        .isEqualTo(
            "otpauth://totp/Sidus%20Control:Ana%20Mar%C3%ADa%40home"
                + "?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
                + "&issuer=Sidus%20Control&algorithm=SHA1&digits=6&period=30");
    assertThat(URI.create(uri).getPath()).isEqualTo("/Sidus Control:Ana María@home");
  }
}
