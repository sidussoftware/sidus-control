package io.github.sidussoftware.siduscontrol.ssh;

import static java.nio.charset.StandardCharsets.US_ASCII;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/** The ed25519 key with which a server proves who it is. */
public record HostKey(String base64) {

  /** An ed25519 public key, of a server or of the panel. */
  static final String FORMAT = "AAAAC3NzaC1lZDI1NTE5AAAAI[A-Za-z0-9+/]{43}";

  /** As OpenSSH and the installer print it. */
  public String fingerprint() {
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256")
              .digest(Base64.getDecoder().decode(base64.getBytes(US_ASCII)));
      return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e); // every Java has it
    }
  }
}
