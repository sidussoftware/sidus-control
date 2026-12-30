package io.github.sidussoftware.siduscontrol.account;

import static java.nio.charset.StandardCharsets.UTF_8;

import io.github.sidussoftware.siduscontrol.activity.ActivityService;
import io.github.sidussoftware.siduscontrol.activity.ActivityType;
import io.github.sidussoftware.siduscontrol.config.ApiException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalLong;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** First access and login. What people type to log in is never logged nor recorded. */
@Service
class AccountService {

  private final AccountRepository accounts;
  private final SetupCode setupCode;
  private final LoginThrottle throttle;
  private final PasswordEncoder passwords;
  private final SecretCipher cipher;
  private final ActivityService activities;
  private final Clock clock;

  AccountService(
      AccountRepository accounts,
      SetupCode setupCode,
      LoginThrottle throttle,
      PasswordEncoder passwords,
      SecretCipher cipher,
      ActivityService activities,
      Clock clock) {
    this.accounts = accounts;
    this.setupCode = setupCode;
    this.throttle = throttle;
    this.passwords = passwords;
    this.cipher = cipher;
    this.activities = activities;
    this.clock = clock;
  }

  Optional<Account> find() {
    return accounts.findFirstBy();
  }

  /** Lets only whoever can read the logs go on, and only while there is no account. */
  void checkSetupCode(String code, String ip) {
    if (accounts.count() > 0) {
      throw alreadySetUp();
    }
    throttle.count(ip);
    if (!setupCode.matches(code)) {
      throw new ApiException(HttpStatus.FORBIDDEN, "INVALID_SETUP_CODE", "Wrong setup code");
    }
    throttle.forgive(ip);
  }

  void setUp(SetupRequest request, String ip) {
    checkSetupCode(request.setupCode(), ip);
    byte[] secret = Totp.fromBase32(request.secret());
    Instant now = clock.instant();
    // Kept as the last step used, so that this code does not work for a login too.
    long step =
        Totp.matchingStep(secret, request.code(), now)
            .orElseThrow(AccountService::invalidCredentials);
    var account =
        new Account(
            request.username(),
            passwords.encode(request.password()),
            cipher.encrypt(secret),
            step,
            request.language(),
            now);
    try {
      accounts.saveAndFlush(account);
    } catch (DataIntegrityViolationException e) {
      throw alreadySetUp(); // someone else has just done it
    }
    setupCode.discard();
    activities.record(ActivityType.ACCOUNT_CREATED, null, ip);
  }

  void logIn(LoginRequest request, String ip) {
    // Without an account there is nothing to protect, and GET /setup says so to anyone.
    Account account = find().orElseThrow(AccountService::invalidCredentials);
    Instant now = clock.instant();
    if (account.getBlockedUntil() != null && account.getBlockedUntil().isAfter(now)) {
      throw LoginThrottle.tooManyAttempts(now, account.getBlockedUntil());
    }
    throttle.count(ip);
    // All three are always checked, so that the time taken does not tell which one is wrong.
    boolean rightUsername =
        MessageDigest.isEqual(
            request.username().getBytes(UTF_8), account.getUsername().getBytes(UTF_8));
    boolean rightPassword = passwords.matches(request.password(), account.getPasswordHash());
    OptionalLong step =
        Totp.matchingStep(cipher.decrypt(account.getEncryptedTotpSecret()), request.code(), now);

    boolean rightLogin = rightUsername && rightPassword;
    if (rightLogin
        && step.isPresent()
        && accounts.useCode(account.getId(), step.getAsLong(), now) == 1) {
      throttle.forgive(ip);
      activities.record(ActivityType.LOGIN_OK, null, ip);
      return;
    }
    boolean blocked =
        accounts
            .countFailure(account.getId(), rightLogin ? 1 : 0, now, now.plus(LoginThrottle.WINDOW))
            .orElse(false);
    activities.record(ActivityType.LOGIN_FAILED, null, ip);
    if (blocked) {
      activities.record(ActivityType.LOGIN_BLOCKED, null, ip);
    }
    throw invalidCredentials();
  }

  void changeLanguage(String language) {
    accounts.changeLanguage(language, clock.instant());
  }

  private static ApiException alreadySetUp() {
    return new ApiException(HttpStatus.CONFLICT, "ALREADY_SET_UP", "The account already exists");
  }

  private static ApiException invalidCredentials() {
    return new ApiException(
        HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Wrong username, password or code");
  }
}
