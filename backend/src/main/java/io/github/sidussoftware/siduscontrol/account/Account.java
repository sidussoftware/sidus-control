package io.github.sidussoftware.siduscontrol.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * The only account. It has no setters: changes go through the queries of {@link AccountRepository},
 * because saving a copy read earlier would undo what parallel logins have written.
 */
@Entity
@Table(name = "accounts")
class Account {

  @Id
  @GeneratedValue
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  @Column(nullable = false)
  private String username;

  @Column(name = "password_hash", nullable = false)
  private String passwordHash;

  @Column(name = "totp_secret", nullable = false)
  private String encryptedTotpSecret;

  @Column(name = "last_totp_step", nullable = false)
  private long lastTotpStep;

  @Column(name = "wrong_codes", nullable = false)
  private int wrongCodes;

  @Column(name = "blocked_until")
  private Instant blockedUntil;

  @Column(nullable = false)
  private String language;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected Account() {}

  Account(
      String username,
      String passwordHash,
      String encryptedTotpSecret,
      long lastTotpStep,
      String language,
      Instant now) {
    this.username = username;
    this.passwordHash = passwordHash;
    this.encryptedTotpSecret = encryptedTotpSecret;
    this.lastTotpStep = lastTotpStep;
    this.language = language;
    this.createdAt = now;
    this.updatedAt = now;
  }

  UUID getId() {
    return id;
  }

  String getUsername() {
    return username;
  }

  String getPasswordHash() {
    return passwordHash;
  }

  String getEncryptedTotpSecret() {
    return encryptedTotpSecret;
  }

  Instant getBlockedUntil() {
    return blockedUntil;
  }

  String getLanguage() {
    return language;
  }
}
