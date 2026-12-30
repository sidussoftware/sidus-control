package io.github.sidussoftware.siduscontrol.account;

import static java.nio.charset.StandardCharsets.UTF_8;

import io.github.sidussoftware.siduscontrol.config.AppProperties;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Proves that whoever creates the account can read the panel's logs. Made only at startup: if the
 * account is deleted while the panel runs, nobody can create another one until it restarts.
 */
@Component
class SetupCode {

  private static final Logger log = LoggerFactory.getLogger(SetupCode.class);

  private final AccountRepository accounts;
  private final AppProperties properties;
  private volatile String code;

  SetupCode(AccountRepository accounts, AppProperties properties) {
    this.accounts = accounts;
    this.properties = properties;
  }

  @EventListener(ApplicationReadyEvent.class)
  void announce() {
    if (accounts.count() > 0) {
      return;
    }
    byte[] random = new byte[16];
    new SecureRandom().nextBytes(random);
    code = HexFormat.of().formatHex(random);
    log.warn(
        "There is no account yet. Open {} and enter this setup code: {}",
        properties.baseUrl(),
        code);
  }

  boolean matches(String given) {
    String current = code;
    return current != null && MessageDigest.isEqual(current.getBytes(UTF_8), given.getBytes(UTF_8));
  }

  void discard() {
    code = null;
  }
}
