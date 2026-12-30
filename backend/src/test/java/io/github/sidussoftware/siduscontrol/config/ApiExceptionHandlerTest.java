package io.github.sidussoftware.siduscontrol.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class ApiExceptionHandlerTest {

  @RestController
  static class Failing {
    @GetMapping("/fail")
    void fail() {
      throw new ApiException(HttpStatus.CONFLICT, "NAME_TAKEN", "Name already in use");
    }
  }

  @Test
  void apiExceptionBecomesProblemDetailsWithCode() throws Exception {
    var mvc =
        MockMvcBuilders.standaloneSetup(new Failing())
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    mvc.perform(get("/fail"))
        .andExpect(status().isConflict())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("NAME_TAKEN"))
        .andExpect(jsonPath("$.detail").value("Name already in use"));
  }
}
