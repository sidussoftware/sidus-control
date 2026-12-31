package io.github.sidussoftware.siduscontrol.account;

import io.github.sidussoftware.siduscontrol.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Clock;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

  record SetupStatus(boolean required) {}

  record SetupStart(@NotNull String setupCode) {}

  record NewSecret(String secret, String otpauthUri) {}

  record LoginStart(@NotNull String username, @NotNull @MaxBytes(72) String password) {}

  record Me(String username, String language) {}

  record LanguageChange(@NotNull @Pattern(regexp = "en|it") String language) {}

  private final AccountService accounts;
  private final AppProperties properties;
  private final Clock clock;

  AuthController(AccountService accounts, AppProperties properties, Clock clock) {
    this.accounts = accounts;
    this.properties = properties;
    this.clock = clock;
  }

  @GetMapping("/setup")
  SetupStatus setupStatus() {
    return new SetupStatus(accounts.find().isEmpty());
  }

  @PostMapping("/setup/start")
  NewSecret startSetup(@Valid @RequestBody SetupStart body, HttpServletRequest request) {
    accounts.checkSetupCode(body.setupCode(), request.getRemoteAddr());
    byte[] secret = Totp.newSecret();
    // The username is not known yet: the panel's address tells one panel from another.
    String panel = properties.baseUrl().replaceAll("^https?://|/+$", "");
    return new NewSecret(Totp.base32(secret), Totp.uri(panel, secret));
  }

  @PostMapping("/setup")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void setUp(
      @Valid @RequestBody SetupRequest body,
      HttpServletRequest request,
      HttpServletResponse response) {
    accounts.setUp(body, request.getRemoteAddr());
    openSession(body.username(), request, response);
  }

  /** Only says whether to ask for the code: the session needs all three, in {@link #logIn}. */
  @PostMapping("/login/start")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void startLogin(@Valid @RequestBody LoginStart body, HttpServletRequest request) {
    accounts.checkPassword(body.username(), body.password(), request.getRemoteAddr());
  }

  @PostMapping("/login")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void logIn(
      @Valid @RequestBody LoginRequest body,
      HttpServletRequest request,
      HttpServletResponse response) {
    accounts.logIn(body, request.getRemoteAddr());
    openSession(body.username(), request, response);
  }

  // Not Spring Security's logout, which also drops the CSRF token the login page needs next.
  @PostMapping("/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void logOut(HttpServletRequest request) {
    request.getSession().invalidate();
  }

  @GetMapping("/me")
  Me me() {
    return accounts
        .find()
        .map(account -> new Me(account.getUsername(), account.getLanguage()))
        .orElseThrow(() -> new ErrorResponseException(HttpStatus.UNAUTHORIZED));
  }

  @PutMapping("/me/language")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeLanguage(@Valid @RequestBody LanguageChange body) {
    accounts.changeLanguage(body.language());
  }

  private void openSession(
      String username, HttpServletRequest request, HttpServletResponse response) {
    var session = request.getSession();
    request.changeSessionId(); // an id known before the login must not become a logged-in one
    session.setAttribute(IdleSessionFilter.LAST_ACTIVITY, clock.instant());
    var login = UsernamePasswordAuthenticationToken.authenticated(username, null, List.of());
    new HttpSessionSecurityContextRepository()
        .saveContext(new SecurityContextImpl(login), request, response);
  }
}
