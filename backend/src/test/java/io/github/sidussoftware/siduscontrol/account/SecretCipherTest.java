package io.github.sidussoftware.siduscontrol.account;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.sidussoftware.siduscontrol.config.AppProperties;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;

@ExtendWith(OutputCaptureExtension.class)
class SecretCipherTest {

  private static final String KEY =
      "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
  private static final byte[] SECRET = "12345678901234567890".getBytes(US_ASCII);

  @EnableConfigurationProperties(AppProperties.class)
  @Import(SecretCipher.class)
  static class Config {}

  private static SecretCipher cipher(String key) {
    return new SecretCipher(new AppProperties("http://localhost", key, Path.of("keys"), List.of()));
  }

  @Test
  void encryptIsRandomAndReversible() {
    SecretCipher cipher = cipher(KEY);

    String first = cipher.encrypt(SECRET);
    String second = cipher.encrypt(SECRET);

    assertThat(first).isNotEqualTo(second);
    assertThat(cipher.decrypt(first)).isEqualTo(SECRET);
    assertThat(cipher.decrypt(second)).isEqualTo(SECRET);
    // 12 bytes of IV, the ciphertext, 16 bytes of tag
    assertThat(Base64.getDecoder().decode(first)).hasSize(12 + SECRET.length + 16);
  }

  @Test
  void tamperedTextIsRefused() {
    SecretCipher cipher = cipher(KEY);
    String text = cipher.encrypt(SECRET);

    for (int i = 0; i < text.length(); i++) {
      char other = text.charAt(i) == 'A' ? 'B' : 'A';
      assertRefused(cipher, text.substring(0, i) + other + text.substring(i + 1));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "AAAA", "not base64!", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"})
  void textThatIsNotCipherTextIsRefused(String text) {
    assertRefused(cipher(KEY), text);
  }

  @Test
  void truncatedTextAndAnotherKeyAreRefused() {
    String text = cipher(KEY).encrypt(SECRET);

    assertRefused(cipher(KEY), text.substring(0, text.length() - 4));
    assertRefused(cipher("f".repeat(64)), text);
  }

  private static void assertRefused(SecretCipher cipher, String text) {
    assertThatThrownBy(() -> cipher.decrypt(text))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage(
            "Cannot decrypt a stored secret: it is damaged or APP_ENCRYPTION_KEY has changed");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "c0ffee",
        "c0ffeec0ffeec0ffeec0ffeec0ffeec0ffeec0ffeec0ffeec0ffeec0ffeec0f",
        "c0ffeec0ffeec0ffeec0ffeec0ffeec0ffeec0ffeec0ffeec0ffeec0ffeec0ffee",
        "zz11223344556677889900112233445566778899001122334455667788990011"
      })
  void keyMustBe32Bytes(String key, CapturedOutput output) {
    var application = new SpringApplicationBuilder(Config.class).web(WebApplicationType.NONE);

    assertThatThrownBy(() ->
            application
                .run(
                    "--app.base-url=http://localhost",
                    "--app.ssh-key-dir=keys",
                    "--app.encryption-key=" + key)
                .close())
        .hasStackTraceContaining("APP_ENCRYPTION_KEY")
        .satisfies(failure -> assertNoValue(stackTrace(failure), key));

    // what the person starting the panel reads
    assertThat(output)
        .contains("APPLICATION FAILED TO START", "APP_ENCRYPTION_KEY", "openssl rand -hex 32")
        .doesNotContain("\tat ");
    assertNoValue(output.toString(), key);
  }

  private static void assertNoValue(String text, String key) {
    if (!key.isEmpty()) {
      assertThat(text).doesNotContain(key);
    }
  }

  private static String stackTrace(Throwable failure) {
    var writer = new java.io.StringWriter();
    failure.printStackTrace(new java.io.PrintWriter(writer));
    return writer.toString();
  }
}
