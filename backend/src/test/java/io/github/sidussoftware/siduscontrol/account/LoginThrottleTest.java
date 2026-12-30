package io.github.sidussoftware.siduscontrol.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.github.sidussoftware.siduscontrol.TestClock;
import io.github.sidussoftware.siduscontrol.config.ApiException;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LoginThrottleTest {

  private final TestClock clock = new TestClock();
  private final LoginThrottle throttle = new LoginThrottle(clock);

  private void count(String address, int times) {
    for (int i = 0; i < times; i++) {
      throttle.count(address);
    }
  }

  private void assertAllowed(String address) {
    assertThatCode(() -> throttle.count(address)).doesNotThrowAnyException();
  }

  private void assertBlocked(String address, String retryAfter) {
    var refusal = catchThrowableOfType(ApiException.class, () -> throttle.count(address));
    assertThat(refusal).as("refusal of %s", address).isNotNull();
    assertThat(refusal.getStatusCode().value()).isEqualTo(429);
    assertThat(refusal.getHeaders().getFirst("Retry-After")).isEqualTo(retryAfter);
  }

  @Test
  void theSixthAttemptInFifteenMinutesIsRefused() {
    count("203.0.113.1", 1);
    clock.advance(Duration.ofMinutes(10));
    count("203.0.113.1", 4);

    assertBlocked("203.0.113.1", "300");
    assertAllowed("203.0.113.2");

    // The first attempt is now 15 minutes old: room for one, and refusals were not counted.
    clock.advance(Duration.ofMinutes(5));
    assertAllowed("203.0.113.1");
    assertBlocked("203.0.113.1", "600");
  }

  @Test
  void theWaitIsRoundedUpToAWholeSecond() {
    count("203.0.113.1", 5);
    clock.advance(Duration.ofMinutes(15).minusMillis(1));

    assertBlocked("203.0.113.1", "1");
  }

  @Test
  void aSuccessGivesBackOnlyItsOwnAttempt() {
    count("203.0.113.1", 5);
    throttle.forgive("203.0.113.1");

    assertAllowed("203.0.113.1");
    assertBlocked("203.0.113.1", "900");
  }

  @ParameterizedTest
  @CsvSource({
    // the same /64, however it is written
    "2001:db8:0:1::1, 2001:0DB8:0000:0001:ffff::2, true",
    "2001:db8:0:1::1, 2001:db8:0:2::1, false",
    // IPv4 written as IPv6
    "203.0.113.1, ::ffff:203.0.113.1, true",
    "::ffff:203.0.113.1, ::ffff:203.0.113.2, false",
    // what is not an address cannot be used to get new attempts
    "garbage-1, garbage-2, true",
  })
  void addressesOfOneClientCountTogether(String first, String second, boolean together) {
    count(first, 5);

    if (together) {
      assertBlocked(second, "900");
    } else {
      assertAllowed(second);
    }
  }

  @Test
  void remembersALimitedNumberOfAddresses() {
    count("203.0.113.1", 5);
    for (int i = 0; i < 9_999; i++) {
      throttle.count("10.0." + i / 256 + "." + i % 256);
    }
    assertBlocked("203.0.113.1", "900");

    throttle.count("10.1.0.0");
    assertAllowed("203.0.113.1");
  }

  @Test
  void theCleanupForgetsAddressesWithoutRecentFailures() {
    count("203.0.113.1", 1);
    for (int i = 0; i < 5_000; i++) {
      throttle.count("10.0." + i / 256 + "." + i % 256);
    }
    clock.advance(Duration.ofMinutes(15));
    for (int i = 0; i < 4_999; i++) {
      throttle.count("10.1." + i / 256 + "." + i % 256);
      throttle.forgive("10.1." + i / 256 + "." + i % 256);
    }
    count("203.0.113.1", 5);

    throttle.forgetOldAddresses();

    // Still blocked. If the others were still remembered, one more would push the first one out.
    throttle.count("10.2.0.0");
    assertBlocked("203.0.113.1", "900");
  }
}
