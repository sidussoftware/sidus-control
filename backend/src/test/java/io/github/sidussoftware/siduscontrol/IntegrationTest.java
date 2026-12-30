package io.github.sidussoftware.siduscontrol;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.util.ObjectUtils;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Base class for tests that need the whole application and a real database. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(IntegrationTest.Config.class)
public abstract class IntegrationTest {

  @Autowired protected MockMvc mvc;
  @Autowired protected TestClock clock;

  @BeforeEach
  void resetClock() {
    clock.reset();
  }

  /** Makes a request come from the logged-in owner, with a CSRF token. */
  protected static RequestPostProcessor owner() {
    return request -> csrfToken().postProcessRequest(user("owner").postProcessRequest(request));
  }

  /**
   * Sends a CSRF token as the SPA does. Not Spring's csrf(), which replaces the application's token
   * repository with one that opens sessions, for all the tests that follow.
   */
  protected static RequestPostProcessor csrfToken() {
    return request -> {
      var token = new Cookie("XSRF-TOKEN", "token");
      request.setCookies(ObjectUtils.addObjectToArray(request.getCookies(), token));
      request.addHeader("X-XSRF-TOKEN", "token");
      return request;
    };
  }

  // A bean, so the container lives as long as the cached application context.
  @TestConfiguration(proxyBeanMethods = false)
  static class Config {

    @Bean
    @Primary
    TestClock testClock() {
      return new TestClock();
    }

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
      return new PostgreSQLContainer("postgres:17");
    }
  }
}
