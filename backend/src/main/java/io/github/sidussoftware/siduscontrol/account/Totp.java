package io.github.sidussoftware.siduscontrol.account;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.OptionalLong;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.web.util.UriUtils;

/** Time-based one-time codes (RFC 6238): HMAC-SHA-1, 30 second steps, 6 digits. */
public final class Totp {

  private static final String ISSUER = "Sidus Control";
  private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  private static final int PERIOD = 30;
  private static final SecureRandom RANDOM = new SecureRandom();

  private Totp() {}

  public static byte[] newSecret() {
    byte[] secret = new byte[20];
    RANDOM.nextBytes(secret);
    return secret;
  }

  /** RFC 4648 Base32 without padding, the form authenticator apps read. */
  public static String base32(byte[] bytes) {
    var text = new StringBuilder();
    int buffer = 0;
    int bits = 0;
    for (byte b : bytes) {
      buffer = (buffer << 8) | (b & 0xff);
      bits += 8;
      while (bits >= 5) {
        bits -= 5;
        text.append(BASE32.charAt((buffer >> bits) & 31));
      }
    }
    if (bits > 0) {
      text.append(BASE32.charAt((buffer << (5 - bits)) & 31));
    }
    return text.toString();
  }

  /** The bytes of a text made by {@link #base32}; it must contain only its characters. */
  public static byte[] fromBase32(String text) {
    var bytes = ByteBuffer.allocate(text.length() * 5 / 8);
    int buffer = 0;
    int bits = 0;
    for (char c : text.toCharArray()) {
      buffer = (buffer << 5) | BASE32.indexOf(c);
      bits += 5;
      if (bits >= 8) {
        bits -= 8;
        bytes.put((byte) (buffer >> bits));
      }
    }
    return bytes.array();
  }

  /**
   * The time step whose code this is, among the current one and its two neighbours; empty if none.
   */
  public static OptionalLong matchingStep(byte[] secret, String code, Instant now) {
    if (!code.matches("[0-9]{6}")) {
      return OptionalLong.empty();
    }
    byte[] given = code.getBytes(US_ASCII);
    long current = Math.floorDiv(now.getEpochSecond(), PERIOD);
    OptionalLong match = OptionalLong.empty();
    // All three are always compared, so that the time taken says nothing.
    for (long step = current - 1; step <= current + 1; step++) {
      if (MessageDigest.isEqual(given, code(secret, step))) {
        match = OptionalLong.of(step);
      }
    }
    return match;
  }

  /** The otpauth address that authenticator apps read, usually from a QR code. */
  public static String uri(String username, byte[] secret) {
    String issuer = UriUtils.encode(ISSUER, UTF_8);
    return "otpauth://totp/%s:%s?secret=%s&issuer=%s&algorithm=SHA1&digits=6&period=%d"
        .formatted(issuer, UriUtils.encode(username, UTF_8), base32(secret), issuer, PERIOD);
  }

  static byte[] code(byte[] secret, long step) {
    try {
      Mac mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(secret, "HmacSHA1"));
      byte[] hash = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(step).array());
      int offset = hash[hash.length - 1] & 0x0f;
      int number = (ByteBuffer.wrap(hash, offset, Integer.BYTES).getInt() & 0x7fffffff) % 1_000_000;
      // Not String.format: its digits follow the default locale.
      return Integer.toString(1_000_000 + number).substring(1).getBytes(US_ASCII);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HMAC-SHA-1 is not available", e);
    }
  }
}
