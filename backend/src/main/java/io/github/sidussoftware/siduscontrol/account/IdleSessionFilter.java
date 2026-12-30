package io.github.sidussoftware.siduscontrol.account;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ends a session 12 hours after the last thing its owner did. The interface marks the requests it
 * sends on its own with {@code X-Background: true}: they do not count, or an open tab would keep
 * the session for ever.
 */
@Component
@Order(
    SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1) // before Spring Security reads the session
class IdleSessionFilter extends OncePerRequestFilter {

  static final String LAST_ACTIVITY = "lastActivity";

  private static final Duration LIMIT = Duration.ofHours(12);

  private final Clock clock;

  IdleSessionFilter(Clock clock) {
    this.clock = clock;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    var session = request.getSession(false);
    if (session != null) {
      Instant now = clock.instant();
      var lastActivity = (Instant) session.getAttribute(LAST_ACTIVITY);
      if (lastActivity == null || !lastActivity.plus(LIMIT).isAfter(now)) {
        session.invalidate();
      } else if (!"true".equals(request.getHeader("X-Background"))) {
        session.setAttribute(LAST_ACTIVITY, now);
      }
    }
    chain.doFilter(request, response);
  }
}
