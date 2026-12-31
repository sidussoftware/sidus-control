package io.github.sidussoftware.siduscontrol.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class AuthIT extends AccountTestBase {

  private ResultActions expectSetupRequired(boolean required) throws Exception {
    return mvc.perform(get("/api/v1/auth/setup"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.required").value(required));
  }

  private static void expectError(ResultActions result, int status, String code) throws Exception {
    result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
  }

  private int accounts() {
    return db.sql("SELECT count(*) FROM accounts").query(Integer.class).single();
  }

  private List<String> activityTypes() {
    return db.sql("SELECT type FROM activities ORDER BY created_at, id").query(String.class).list();
  }

  /** The statuses of the same request sent by several clients at the same moment. */
  private static List<Integer> inParallel(int times, Callable<ResultActions> request)
      throws Exception {
    var statuses = new ArrayList<Integer>();
    try (var threads = Executors.newFixedThreadPool(times)) {
      Callable<Integer> call = () -> request.call().andReturn().getResponse().getStatus();
      for (var result : threads.invokeAll(Collections.nCopies(times, call))) {
        statuses.add(result.get());
      }
    }
    return statuses;
  }

  @Test
  void firstAccessNeedsTheCodeFromTheLogs(CapturedOutput output) throws Exception {
    expectSetupRequired(true);
    String code = restart(output);

    expectError(startSetup("0".repeat(32), newAddress()), 403, "INVALID_SETUP_CODE");
    var started =
        startSetup(code, newAddress())
            .andExpect(status().isOk())
            .andExpect(
                jsonPath("$.otpauthUri").value(startsWith("otpauth://totp/Sidus%20Control:")))
            .andReturn();
    secret = JsonPath.read(started.getResponse().getContentAsString(), "$.secret");

    expectError(
        finishSetup("0".repeat(32), PASSWORD, freshCode(), newAddress()),
        403,
        "INVALID_SETUP_CODE");
    expectError(finishSetup(code, PASSWORD, wrongCode(), newAddress()), 401, "INVALID_CREDENTIALS");
    assertThat(accounts()).isZero();

    var session =
        finishSetup(code, PASSWORD, freshCode(), newAddress())
            .andExpect(status().isNoContent())
            .andReturn()
            .getResponse()
            .getCookie("SESSION");
    mvc.perform(get("/api/v1/auth/me").cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("ana"))
        .andExpect(jsonPath("$.language").value("it"));
    expectSetupRequired(false);
    assertThat(activityTypes()).containsExactly("ACCOUNT_CREATED");
  }

  @Test
  void failedSetupCodesCountForTheLimitOfTheAddress(CapturedOutput output) throws Exception {
    String code = restart(output);
    String address = newAddress();
    for (int i = 0; i < 5; i++) {
      expectError(startSetup("wrong", address), 403, "INVALID_SETUP_CODE");
    }

    expectError(startSetup(code, address), 429, "TOO_MANY_ATTEMPTS");
    startSetup(code, newAddress()).andExpect(status().isOk());
  }

  @Test
  void onlyOneAccountCanExist(CapturedOutput output) throws Exception {
    createAccount(output);
    String oldCode = output.toString().replaceAll("(?s).*setup code: ([0-9a-f]{32}).*", "$1");

    expectError(startSetup(oldCode, newAddress()), 409, "ALREADY_SET_UP");
    expectError(finishSetup(oldCode, PASSWORD, freshCode(), newAddress()), 409, "ALREADY_SET_UP");
    assertThat(restart(output)).as("setup code logged with an account").isNull();
    assertThat(accounts()).isOne();
  }

  @Test
  void parallelSetupsCreateOneAccount(CapturedOutput output) throws Exception {
    String code = restart(output);
    secret = Totp.base32(Totp.newSecret());
    String totp = freshCode();

    var statuses = inParallel(4, () -> finishSetup(code, PASSWORD, totp, newAddress()));

    // The code dies with the first success, the database refuses those already past that check.
    assertThat(statuses).containsOnlyOnce(204);
    assertThat(statuses).allMatch(s -> s == 204 || s == 403 || s == 409);
    assertThat(accounts()).isOne();
  }

  @ParameterizedTest
  @CsvSource({
    "elevenchars, 400",
    "twelve chars, 204",
    // 72 bytes, bcrypt's limit, then 73; é is two bytes
    "éééééééééééééééééééééééééééééééééééé, 204",
    "éééééééééééééééééééééééééééééééééééé!, 400"
  })
  void passwordHas12CharactersTo72Bytes(String password, int status, CapturedOutput output)
      throws Exception {
    String code = restart(output);
    secret = Totp.base32(Totp.newSecret());

    var result =
        finishSetup(code, password, freshCode(), newAddress()).andExpect(status().is(status));

    if (status == 400) {
      result
          .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
          .andExpect(jsonPath("$.errors[0].field").value("password"));
      assertThat(accounts()).isZero();
    }
  }

  @Test
  void sameErrorForWrongUserPasswordOrCode(CapturedOutput output) throws Exception {
    createAccount(output);

    var user = login("eve", PASSWORD, freshCode(), newAddress());
    var password = login("ana", "wrong password", freshCode(), newAddress());
    var code = login("ana", PASSWORD, wrongCode(), newAddress());

    expectError(user, 401, "INVALID_CREDENTIALS");
    String body = user.andReturn().getResponse().getContentAsString();
    for (var other : List.of(password, code)) {
      assertThat(other.andReturn().getResponse().getContentAsString()).isEqualTo(body);
      assertThat(other.andReturn().getResponse().getStatus()).isEqualTo(401);
    }
  }

  @Test
  void theFirstStepOfTheLoginChecksUsernameAndPasswordOnly(CapturedOutput output) throws Exception {
    createAccount(output);

    startLogin("ana", PASSWORD, newAddress())
        .andExpect(status().isNoContent())
        .andExpect(cookie().doesNotExist("SESSION"));
    assertThat(activityTypes()).containsExactly("ACCOUNT_CREATED");

    var user = startLogin("eve", PASSWORD, newAddress());
    var password = startLogin("ana", "wrong password", newAddress());
    expectError(user, 401, "INVALID_CREDENTIALS");
    expectError(password, 401, "INVALID_CREDENTIALS");
    assertThat(user.andReturn().getResponse().getContentAsString())
        .isEqualTo(password.andReturn().getResponse().getContentAsString());
    assertThat(activityTypes()).containsExactly("ACCOUNT_CREATED", "LOGIN_FAILED", "LOGIN_FAILED");
  }

  @Test
  void theFirstStepOfTheLoginHasTheSameLimits(CapturedOutput output) throws Exception {
    createAccount(output);
    String address = newAddress();
    for (int i = 0; i < 6; i++) { // the right ones do not count
      startLogin("ana", PASSWORD, address).andExpect(status().isNoContent());
    }
    for (int i = 0; i < 5; i++) {
      expectError(startLogin("ana", "wrong password", address), 401, "INVALID_CREDENTIALS");
    }
    expectError(startLogin("ana", PASSWORD, address), 429, "TOO_MANY_ATTEMPTS");
    expectError(login("ana", PASSWORD, freshCode(), address), 429, "TOO_MANY_ATTEMPTS");

    // A right first step in between does not make the wrong codes start again.
    for (int i = 0; i < 5; i++) {
      startLogin("ana", PASSWORD, newAddress()).andExpect(status().isNoContent());
      login("ana", PASSWORD, wrongCode(), newAddress()).andExpect(status().isUnauthorized());
    }
    expectError(startLogin("ana", PASSWORD, newAddress()), 429, "TOO_MANY_ATTEMPTS");
  }

  @Test
  void aCodeWorksOnce(CapturedOutput output) throws Exception {
    createAccount(output);
    String before = freshCode();
    String code = freshCode();

    login("ana", PASSWORD, code, newAddress()).andExpect(status().isNoContent());
    expectError(login("ana", PASSWORD, code, newAddress()), 401, "INVALID_CREDENTIALS");
    // Never used and still within the accepted drift, but older than the last one used.
    expectError(login("ana", PASSWORD, before, newAddress()), 401, "INVALID_CREDENTIALS");
  }

  @Test
  void aCodeWorksOnceAlsoInParallel(CapturedOutput output) throws Exception {
    createAccount(output);
    String code = freshCode();

    assertThat(inParallel(4, () -> login("ana", PASSWORD, code, newAddress())))
        .containsExactlyInAnyOrder(204, 401, 401, 401);
  }

  @Test
  void theCodeOfTheSetupDoesNotWorkForLogin(CapturedOutput output) throws Exception {
    String setupCode = restart(output);
    secret = Totp.base32(Totp.newSecret());
    String code = freshCode();
    finishSetup(setupCode, PASSWORD, code, newAddress()).andExpect(status().isNoContent());

    expectError(login("ana", PASSWORD, code, newAddress()), 401, "INVALID_CREDENTIALS");
  }

  @Test
  void fiveFailuresBlockTheAddressFor15Minutes(CapturedOutput output) throws Exception {
    createAccount(output);
    String address = newAddress();
    for (int i = 0; i < 5; i++) {
      expectError(login("ana", "wrong password", "123456", address), 401, "INVALID_CREDENTIALS");
    }

    var blocked = login("ana", PASSWORD, freshCode(), address);
    expectError(blocked, 429, "TOO_MANY_ATTEMPTS");
    assertThat(Integer.parseInt(blocked.andReturn().getResponse().getHeader("Retry-After")))
        .isBetween(1, 900);
    login();

    clock.advance(Duration.ofMinutes(15));
    login("ana", PASSWORD, freshCode(), address).andExpect(status().isNoContent());
  }

  @Test
  void parallelAttemptsDoNotExceedTheLimit(CapturedOutput output) throws Exception {
    createAccount(output);
    String address = newAddress();

    var statuses = inParallel(12, () -> login("ana", "wrong password", "123456", address));

    assertThat(statuses).filteredOn(s -> s == 401).hasSize(5);
    assertThat(statuses).filteredOn(s -> s == 429).hasSize(7);
  }

  @Test
  void fiveWrongCodesWithRightPasswordBlockAll(CapturedOutput output) throws Exception {
    createAccount(output);
    for (int i = 0; i < 5; i++) {
      expectError(login("ana", PASSWORD, wrongCode(), newAddress()), 401, "INVALID_CREDENTIALS");
    }

    // From addresses never seen before, so what refuses them is in the database. Right or wrong
    // credentials get the same answer.
    var right = login("ana", PASSWORD, freshCode(), newAddress());
    var wrong = login("eve", "wrong password", "123456", newAddress());
    for (var refused : List.of(right, wrong)) {
      expectError(refused, 429, "TOO_MANY_ATTEMPTS");
      refused.andExpect(header().string("Retry-After", "870"));
    }
    assertThat(right.andReturn().getResponse().getContentAsString())
        .isEqualTo(wrong.andReturn().getResponse().getContentAsString());
    assertThat(activityTypes()).containsOnlyOnce("LOGIN_BLOCKED").endsWith("LOGIN_BLOCKED");

    // After the block it takes five more.
    clock.advance(Duration.ofMinutes(15));
    login("ana", PASSWORD, wrongCode(), newAddress()).andExpect(status().isUnauthorized());
    login();
  }

  @Test
  void onlyConsecutiveWrongCodesWithTheRightPasswordBlockAll(CapturedOutput output)
      throws Exception {
    createAccount(output);
    for (int round = 0; round < 2; round++) {
      for (int i = 0; i < 4; i++) {
        login("ana", PASSWORD, wrongCode(), newAddress()).andExpect(status().isUnauthorized());
        login("ana", "wrong password", wrongCode(), newAddress())
            .andExpect(status().isUnauthorized());
        login("eve", PASSWORD, wrongCode(), newAddress()).andExpect(status().isUnauthorized());
      }
      login();
    }
  }

  @Test
  void parallelWrongCodesBlockAllOnce(CapturedOutput output) throws Exception {
    createAccount(output);
    String wrong = wrongCode();

    inParallel(12, () -> login("ana", PASSWORD, wrong, newAddress()));

    expectError(login("ana", PASSWORD, freshCode(), newAddress()), 429, "TOO_MANY_ATTEMPTS");
    assertThat(activityTypes()).containsOnlyOnce("LOGIN_BLOCKED");
  }

  @Test
  void deletingTheAccountRestoresFirstAccess(CapturedOutput output) throws Exception {
    var session = createAccount(output);
    String oldCode = output.toString().replaceAll("(?s).*setup code: ([0-9a-f]{32}).*", "$1");
    removeAccount();

    mvc.perform(get("/api/v1/auth/me").cookie(session)).andExpect(status().isUnauthorized());
    expectSetupRequired(true);
    // Until the restart there is no valid setup code at all.
    expectError(startSetup(oldCode, newAddress()), 403, "INVALID_SETUP_CODE");

    createAccount(output);
    login();
  }

  @Test
  void passwordAndCodeNeverReachLogsOrActivities(CapturedOutput output) throws Exception {
    int start = output.length();
    createAccount(output);
    String right = freshCode();
    login("ana", PASSWORD, right, newAddress()).andExpect(status().isNoContent());
    // Typed into the wrong field, refused by validation, not even JSON.
    login(PASSWORD, "typed-password", "918273", newAddress()).andExpect(status().isUnauthorized());
    login("ana", "typed-password".repeat(6), "918273", newAddress())
        .andExpect(status().isBadRequest());
    login("ana", "typed-password\"", "918273", newAddress()).andExpect(status().isBadRequest());
    startLogin(PASSWORD, "typed-password", newAddress()).andExpect(status().isUnauthorized());

    var written = new ArrayList<>(List.of(output.toString().substring(start)));
    db.sql("SELECT activities::text FROM activities")
        .query(String.class)
        .list()
        .forEach(written::add);
    assertThat(written)
        .hasSizeGreaterThan(3)
        .allSatisfy(text ->
            assertThat(text).doesNotContain(PASSWORD, "typed-password", right, "918273", secret));
  }

  // A proxy may put anything into the address, also what PostgreSQL does not store.
  @ParameterizedTest
  @ValueSource(strings = {"", "unknown", "not an address\0", "203.0.113.1:4711"})
  void anAddressThatIsNotOneIsRecordedAsMissing(String address, CapturedOutput output)
      throws Exception {
    createAccount(output);

    login("ana", "wrong password", "123456", address).andExpect(status().isUnauthorized());

    var recorded = "SELECT count(*) FROM activities WHERE type = 'LOGIN_FAILED' AND ip IS NULL";
    assertThat(db.sql(recorded).query(Integer.class).single()).isOne();
  }

  @Test
  void activitiesAreListedNewestFirst(CapturedOutput output) throws Exception {
    var session = createAccount(output);
    login("ana", "wrong password", "123456", "2001:DB8::1").andExpect(status().isUnauthorized());
    clock.advance(Duration.ofSeconds(1));
    login();

    mvc.perform(get("/api/v1/activities").cookie(session))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[*].type")
                .value(contains("LOGIN_OK", "LOGIN_FAILED", "ACCOUNT_CREATED")))
        .andExpect(jsonPath("$.content[1].ip").value("2001:db8::1"))
        .andExpect(jsonPath("$.content[1].detail").isEmpty())
        .andExpect(jsonPath("$.content[1].at").isString())
        .andExpect(jsonPath("$.page.totalElements").value(3));
    mvc.perform(get("/api/v1/activities?page=1&sort=nothing").cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isEmpty());
  }

  @Test
  void languageCanBeChanged(CapturedOutput output) throws Exception {
    var session = createAccount(output);
    var path = "/api/v1/auth/me/language";

    mvc.perform(json(put(path), newAddress(), "{\"language\":\"en\"}").cookie(session))
        .andExpect(status().isNoContent());
    mvc.perform(json(put(path), newAddress(), "{\"language\":\"xx\"}").cookie(session))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("language"));

    mvc.perform(get("/api/v1/auth/me").cookie(session))
        .andExpect(jsonPath("$.language").value("en"));
  }

  @Test
  void everythingButLoginAndSetupNeedsASession() throws Exception {
    for (var path : List.of("/api/v1/auth/me", "/api/v1/activities")) {
      mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }
    mvc.perform(json(post("/api/v1/auth/logout"), newAddress(), ""))
        .andExpect(status().isUnauthorized());
    mvc.perform(json(put("/api/v1/auth/me/language"), newAddress(), "{\"language\":\"en\"}"))
        .andExpect(status().isUnauthorized());
  }

  // As the SPA does it: one token from the cookie, across login and logout.
  @Test
  void theCsrfTokenOfTheSpaWorksAcrossLoginAndLogout(CapturedOutput output) throws Exception {
    createAccount(output);
    var token = mvc.perform(get("/")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    var body = "{\"username\":\"ana\",\"password\":\"%s\",\"code\":\"%s\"}";

    for (int i = 0; i < 2; i++) {
      var session =
          mvc.perform(
                  post("/api/v1/auth/login")
                      .cookie(token)
                      .header("X-XSRF-TOKEN", token.getValue())
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(body.formatted(PASSWORD, freshCode())))
              .andExpect(status().isNoContent())
              .andExpect(cookie().doesNotExist("XSRF-TOKEN"))
              .andReturn()
              .getResponse()
              .getCookie("SESSION");
      mvc.perform(post("/api/v1/auth/logout").cookie(token, session))
          .andExpect(status().isForbidden());
      mvc.perform(
              post("/api/v1/auth/logout")
                  .cookie(token, session)
                  .header("X-XSRF-TOKEN", token.getValue()))
          .andExpect(status().isNoContent())
          .andExpect(cookie().doesNotExist("XSRF-TOKEN"))
          .andExpect(cookie().maxAge("SESSION", 0));
      expectLoggedOut(session);
    }
  }

  private void expectLoggedOut(Cookie session) throws Exception {
    mvc.perform(get("/api/v1/auth/me").cookie(session)).andExpect(status().isUnauthorized());
    assertThat(db.sql("SELECT count(*) FROM spring_session").query(Integer.class).single())
        .as("the other session of createAccount")
        .isOne();
  }
}
