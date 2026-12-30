package io.github.sidussoftware.siduscontrol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

  @ParameterizedTest
  @ValueSource(strings = {"/servers", "/servers/123", "/servers/123/edit", "/a/b/c/d"})
  void appRoutesOfAnyDepthServeTheSpa(String path) throws Exception {
    mvc.perform(get(path)).andExpect(forwardedUrl("/index.html"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/assets/missing.js",
        "/assets/missing",
        "/servers/123/missing.js",
        "/v3/api-docs"
      })
  void missingFilesAndDisabledApiDocsAreNotFound(String path) throws Exception {
    mvc.perform(get(path)).andExpect(status().isNotFound()).andExpect(forwardedUrl(null));
  }

  @Test
  void unknownApiPathIsNeverTheSpa() throws Exception {
    mvc.perform(get("/api/v1/servers/123/edit"))
        .andExpect(status().isUnauthorized())
        .andExpect(forwardedUrl(null));
    mvc.perform(get("/api/v1/servers/123/edit").with(user("owner")))
        .andExpect(status().isNotFound())
        .andExpect(forwardedUrl(null));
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
