package io.github.sidussoftware.siduscontrol.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

class ApiExceptionHandlerTest {

  record Named(@NotBlank String name) {}

  @RestController
  static class Failing {
    @GetMapping("/conflict")
    void conflict() {
      throw new ApiException(HttpStatus.CONFLICT, "NAME_TAKEN", "Name already in use");
    }

    @GetMapping("/crash")
    void crash() {
      throw new IllegalStateException("internal-secret-detail");
    }

    @GetMapping("/denied")
    void denied() {
      throw new AccessDeniedException("no");
    }

    @PostMapping("/named")
    void named(@Valid @RequestBody Named body) {}
  }

  private final MockMvc mvc =
      MockMvcBuilders.standaloneSetup(new Failing())
          .setControllerAdvice(new ApiExceptionHandler())
          .build();

  private static void expectProblem(ResultActions result, int status, String code)
      throws Exception {
    result
        .andExpect(status().is(status))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value(code));
  }

  @Test
  void apiExceptionKeepsItsOwnCode() throws Exception {
    var result = mvc.perform(get("/conflict"));

    expectProblem(result, 409, "NAME_TAKEN");
    result.andExpect(jsonPath("$.detail").value("Name already in use"));
  }

  @Test
  void unknownPathHasACode() throws Exception {
    expectProblem(mvc.perform(get("/nowhere")), 404, "NOT_FOUND");
  }

  @Test
  void wrongMethodHasACode() throws Exception {
    expectProblem(mvc.perform(post("/conflict")), 405, "METHOD_NOT_ALLOWED");
  }

  @Test
  void invalidBodyHasACode() throws Exception {
    var request = post("/named").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}");

    expectProblem(mvc.perform(request), 400, "BAD_REQUEST");
  }

  @Test
  void unexpectedErrorRevealsNothing() throws Exception {
    var result = mvc.perform(get("/crash"));

    expectProblem(result, 500, "INTERNAL_SERVER_ERROR");
    result.andExpect(content().string(not(containsString("internal-secret-detail"))));
  }

  // Spring Security answers these; the catch-all must not turn them into a 500.
  @Test
  void securityExceptionsAreLeftToSpringSecurity() {
    assertThatThrownBy(() -> mvc.perform(get("/denied")))
        .hasRootCauseInstanceOf(AccessDeniedException.class);
  }
}
