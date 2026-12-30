package io.github.sidussoftware.siduscontrol.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.RequestDispatcher;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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

@ExtendWith(OutputCaptureExtension.class)
class ApiExceptionHandlerTest {

  record Named(@NotBlank String name) {}

  public static class Unwritable {
    public String getName() {
      throw new IllegalStateException("internal-secret-detail");
    }
  }

  @RestController
  static class Failing {
    @GetMapping("/conflict")
    void conflict() {
      throw new ApiException(HttpStatus.CONFLICT, "NAME_TAKEN", "Name already in use");
    }

    @GetMapping("/unreachable")
    void unreachable() {
      throw new ApiException(HttpStatus.BAD_GATEWAY, "UNREACHABLE", "SSH does not answer there");
    }

    @GetMapping("/crash")
    void crash() {
      throw new IllegalStateException("internal-secret-detail");
    }

    @GetMapping("/unwritable")
    Unwritable unwritable() {
      return new Unwritable();
    }

    @GetMapping("/denied")
    void denied() {
      throw new AccessDeniedException("no");
    }

    @PostMapping("/named")
    void named(@Valid @RequestBody Named body) {}
  }

  private final MockMvc mvc =
      MockMvcBuilders.standaloneSetup(new Failing(), new ApiErrorController())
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
  void invalidBodyNamesTheField() throws Exception {
    var request = post("/named").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}");

    var result = mvc.perform(request);

    expectProblem(result, 400, "BAD_REQUEST");
    result
        .andExpect(jsonPath("$.detail").value("Validation failed"))
        .andExpect(jsonPath("$.errors[0].field").value("name"))
        .andExpect(jsonPath("$.errors[0].message").value("must not be blank"));
  }

  // /crash reaches the catch-all, /unwritable one of the handlers inherited from Spring.
  @ParameterizedTest
  @ValueSource(strings = {"/crash", "/unwritable"})
  void serverErrorIsLoggedOnceAndRevealsNothing(String path, CapturedOutput output)
      throws Exception {
    var result = mvc.perform(get(path));

    expectProblem(result, 500, "INTERNAL_SERVER_ERROR");
    result.andExpect(content().string(not(containsString("internal-secret-detail"))));
    assertThat(output).containsOnlyOnce("Server error").contains("internal-secret-detail");
  }

  // It is the server that fails, not the panel.
  @Test
  void anApiExceptionIsNotLoggedAsAServerError(CapturedOutput output) throws Exception {
    expectProblem(mvc.perform(get("/unreachable")), 502, "UNREACHABLE");
    assertThat(output).doesNotContain("Server error");
  }

  @Test
  void errorTheContainerAlreadyLoggedIsNotLoggedAgain(CapturedOutput output) throws Exception {
    var request =
        get("/error")
            .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
            .requestAttr(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException("boom"));

    expectProblem(mvc.perform(request), 500, "INTERNAL_SERVER_ERROR");
    assertThat(output).doesNotContain("Server error");
  }

  // Spring Security answers these; the catch-all must not turn them into a 500.
  @Test
  void securityExceptionsAreLeftToSpringSecurity() {
    assertThatThrownBy(() -> mvc.perform(get("/denied")))
        .hasRootCauseInstanceOf(AccessDeniedException.class);
  }
}
