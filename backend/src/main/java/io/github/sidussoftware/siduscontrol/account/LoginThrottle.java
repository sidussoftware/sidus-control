package io.github.sidussoftware.siduscontrol.account;

import io.github.sidussoftware.siduscontrol.config.ApiException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** At most 5 failed attempts in 15 minutes from the same address. */
@Component
public class LoginThrottle {

  static final Duration WINDOW = Duration.ofMinutes(15);

  private static final int LIMIT = 5;
  // Beyond this the oldest is forgotten: refusing new addresses would lock the owner out.
  private static final int MAX_ADDRESSES = 10_000;

  private final Clock clock;
  // shortcut: lost on restart, move to the database if more than one instance runs
  private final LinkedHashMap<String, Deque<Instant>> attempts = new LinkedHashMap<>();

  LoginThrottle(Clock clock) {
    this.clock = clock;
  }

  /**
   * Counts an attempt as failed before its outcome is known, so that parallel ones cannot exceed
   * the limit; {@link #forgive} takes it back.
   */
  synchronized void count(String address) {
    Instant now = clock.instant();
    var recent = attempts.computeIfAbsent(client(address), key -> new ArrayDeque<>());
    recent.removeIf(attempt -> !attempt.plus(WINDOW).isAfter(now));
    if (recent.size() >= LIMIT) {
      throw tooManyAttempts(now, recent.getFirst().plus(WINDOW));
    }
    recent.add(now);
    if (attempts.size() > MAX_ADDRESSES) {
      attempts.pollFirstEntry();
    }
  }

  /** Takes back the last attempt counted for this address, because it did not fail. */
  synchronized void forgive(String address) {
    var recent = attempts.get(client(address));
    if (recent != null) {
      recent.pollLast();
    }
  }

  /** For the nightly cleanup: addresses without failures in the last 15 minutes. */
  public synchronized void forgetOldAddresses() {
    Instant now = clock.instant();
    attempts
        .values()
        .removeIf(recent -> recent.isEmpty() || !recent.getLast().plus(WINDOW).isAfter(now));
  }

  static ApiException tooManyAttempts(Instant now, Instant end) {
    var error =
        new ApiException(
            HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS", "Too many failed attempts");
    long seconds = Math.ceilDiv(Duration.between(now, end).toNanos(), 1_000_000_000L);
    error.getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
    return error;
  }

  /** One client has a whole /64 of IPv6; what is not an address counts as a single client. */
  private static String client(String address) {
    try {
      var ip = InetAddress.ofLiteral(address);
      return ip instanceof Inet6Address
          ? HexFormat.of().formatHex(ip.getAddress(), 0, 8)
          : ip.getHostAddress();
    } catch (IllegalArgumentException e) {
      return "unknown";
    }
  }
}
