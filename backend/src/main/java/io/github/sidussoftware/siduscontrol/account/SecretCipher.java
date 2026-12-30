package io.github.sidussoftware.siduscontrol.account;

import io.github.sidussoftware.siduscontrol.config.AppProperties;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Encrypts the secrets stored in the database with AES-256-GCM and the key from the environment, so
 * that a copy of the database alone does not reveal them.
 */
@Component
public class SecretCipher {

  private static final int IV_BYTES = 12;
  private static final int TAG_BITS = 128;

  private final SecretKey key;
  private final SecureRandom random = new SecureRandom();

  public SecretCipher(AppProperties properties) {
    key = new SecretKeySpec(HexFormat.of().parseHex(properties.encryptionKey()), "AES");
  }

  /** Base64 of a random IV followed by the ciphertext and its tag. */
  public String encrypt(byte[] plain) {
    byte[] iv = new byte[IV_BYTES];
    random.nextBytes(iv);
    try {
      byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, iv).doFinal(plain);
      byte[] all = Arrays.copyOf(iv, IV_BYTES + encrypted.length);
      System.arraycopy(encrypted, 0, all, IV_BYTES, encrypted.length);
      return Base64.getEncoder().encodeToString(all);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Cannot encrypt a secret", e);
    }
  }

  public byte[] decrypt(String text) {
    try {
      byte[] all = Base64.getDecoder().decode(text);
      if (all.length < IV_BYTES + TAG_BITS / 8) {
        throw new IllegalArgumentException("Too short");
      }
      return cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(all, IV_BYTES))
          .doFinal(all, IV_BYTES, all.length - IV_BYTES);
    } catch (IllegalArgumentException | GeneralSecurityException e) {
      throw new IllegalStateException(
          "Cannot decrypt a stored secret: it is damaged or APP_ENCRYPTION_KEY has changed", e);
    }
  }

  private Cipher cipher(int mode, byte[] iv) throws GeneralSecurityException {
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
    return cipher;
  }
}
