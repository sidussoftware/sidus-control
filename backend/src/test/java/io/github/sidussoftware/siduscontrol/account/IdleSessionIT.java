package io.github.sidussoftware.siduscontrol.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;

class IdleSessionIT extends AccountTestBase {

  private void request(Cookie session, boolean background, int expected) throws Exception {
    var request = get("/api/v1/auth/me").cookie(session);
    if (background) {
      request.header("X-Background", "true");
    }
    mvc.perform(request).andExpect(status().is(expected));
  }

  private int sessions() {
    return db.sql("SELECT count(*) FROM spring_session").query(Integer.class).single();
  }

  @Test
  void backgroundRequestsDoNotKeepTheSession(CapturedOutput output) throws Exception {
    var session = createAccount(output);
    clock.advance(Duration.ofHours(11));
    request(session, true, 200);
    clock.advance(Duration.ofHours(1).minusMillis(1));
    request(session, true, 200);

    clock.advance(Duration.ofMillis(1));
    request(session, true, 401);
    request(session, false, 401);
    assertThat(sessions()).isZero();
  }

  @Test
  void otherRequestsKeepTheSession(CapturedOutput output) throws Exception {
    var session = createAccount(output);
    for (int i = 0; i < 3; i++) {
      clock.advance(Duration.ofHours(11));
      request(session, false, 200);
    }

    clock.advance(Duration.ofHours(12));
    request(session, false, 401);
  }

  // Spring Session counts background requests too, so its own limit may only come later than ours.
  @Test
  void springSessionDoesNotEndItEarlier(CapturedOutput output) throws Exception {
    createAccount(output);

    assertThat(
            db.sql("SELECT max_inactive_interval FROM spring_session")
                .query(Integer.class)
                .single())
        .isGreaterThan((int) Duration.ofHours(12).toSeconds());
  }

  @Test
  void sessionIdChangesAtLogin(CapturedOutput output) throws Exception {
    var before = createAccount(output);
    var body = "{\"username\":\"ana\",\"password\":\"%s\",\"code\":\"%s\"}";

    var after =
        mvc.perform(
                json(
                        post("/api/v1/auth/login"),
                        newAddress(),
                        body.formatted(PASSWORD, freshCode()))
                    .cookie(before))
            .andExpect(status().isNoContent())
            .andReturn()
            .getResponse()
            .getCookie("SESSION");

    assertThat(after.getValue()).isNotEqualTo(before.getValue());
    request(before, false, 401);
    request(after, false, 200);
  }

  @Test
  void onlyLoginOpensASession() throws Exception {
    for (var path : new String[] {"/", "/api/v1/auth/setup", "/api/v1/auth/me"}) {
      mvc.perform(get(path)).andExpect(cookie().doesNotExist("SESSION"));
      mvc.perform(get(path).header("X-Background", "true"))
          .andExpect(cookie().doesNotExist("SESSION"));
    }
    assertThat(sessions()).isZero();
  }
}
