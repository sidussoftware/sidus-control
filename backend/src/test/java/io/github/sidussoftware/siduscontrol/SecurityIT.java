package io.github.sidussoftware.siduscontrol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.session.Session;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;

class SecurityIT extends IntegrationTest {

  @Autowired ApplicationContext context;
  @Autowired JdbcIndexedSessionRepository sessions;

  @Test
  void healthIsPublic() throws Exception {
    mvc.perform(get("/actuator/health")).andExpect(status().isOk());
  }

  @Test
  void apiIsClosedByDefault() throws Exception {
    mvc.perform(get("/api/v1/anything")).andExpect(status().isUnauthorized());
  }

  @Test
  void postWithoutCsrfIsRefused() throws Exception {
    mvc.perform(post("/api/v1/auth/login")).andExpect(status().isForbidden());
  }

  @Test
  void csrfTokenIsReadableByTheSpa() throws Exception {
    mvc.perform(get("/")).andExpect(cookie().httpOnly("XSRF-TOKEN", false));
  }

  @Test
  void appRoutesServeTheSpa() throws Exception {
    mvc.perform(get("/servers/123")).andExpect(forwardedUrl("/index.html"));
  }

  @Test
  void filesAreNotReplacedByTheSpa() throws Exception {
    mvc.perform(get("/assets/index.js"))
        .andExpect(status().isNotFound())
        .andExpect(forwardedUrl(null));
  }

  @Test
  void apiDocsAreOffOutsideDev() throws Exception {
    mvc.perform(get("/v3/api-docs")).andExpect(forwardedUrl("/index.html"));
  }

  @Test
  void cspIsSent() throws Exception {
    mvc.perform(get("/"))
        .andExpect(
            header().string("Content-Security-Policy", containsString("default-src 'self'")));
  }

  @Test
  void thereIsNoDefaultUser() {
    assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
  }

  @Test
  void sessionsAreStoredInTheDatabase() {
    assertThat(save(sessions)).isTrue();
  }

  private static <S extends Session> boolean save(
      org.springframework.session.SessionRepository<S> repository) {
    var session = repository.createSession();
    repository.save(session);
    return repository.findById(session.getId()) != null;
  }
}
