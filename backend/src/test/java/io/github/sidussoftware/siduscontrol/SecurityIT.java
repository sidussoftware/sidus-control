package io.github.sidussoftware.siduscontrol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.session.Session;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.web.filter.FormContentFilter;

class SecurityIT extends IntegrationTest {

  @Autowired ApplicationContext context;
  @Autowired JdbcIndexedSessionRepository sessions;

  @Test
  void healthIsPublic() throws Exception {
    mvc.perform(get("/actuator/health")).andExpect(status().isOk());
  }

  @Test
  void apiIsClosedByDefault() throws Exception {
    mvc.perform(get("/api/v1/anything"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(401))
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  void postWithoutCsrfIsRefused() throws Exception {
    mvc.perform(post("/api/v1/auth/login"))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  void postWithCsrfTokenPasses() throws Exception {
    mvc.perform(post("/api/v1/anything").with(owner())).andExpect(status().isNotFound());
  }

  // Errors raised outside Spring MVC (filters, request firewall) reach the client through /error.
  @Test
  void containerErrorsAreProblemDetails() throws Exception {
    mvc.perform(
            get("/error")
                .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/api/v1/anything")
                .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));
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
    mvc.perform(get("/api/v1/servers/123/edit").with(owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"))
        .andExpect(forwardedUrl(null));
  }

  @Test
  void cspIsSent() throws Exception {
    mvc.perform(get("/"))
        .andExpect(
            header().string("Content-Security-Policy", containsString("default-src 'self'")));
  }

  // The other names under the owner's domain may not have HTTPS.
  @Test
  void hstsIsOnlyForThePanel() throws Exception {
    mvc.perform(get("/").secure(true))
        .andExpect(header().string("Strict-Transport-Security", "max-age=31536000"));
  }

  @Test
  void thereIsNoDefaultUser() {
    assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
  }

  // It reads the whole body of a PUT, before the login and without a limit.
  @Test
  void noFilterReadsForms() {
    assertThat(context.getBeansOfType(FormContentFilter.class)).isEmpty();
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
