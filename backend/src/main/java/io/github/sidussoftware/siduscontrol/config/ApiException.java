package io.github.sidussoftware.siduscontrol.config;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** An error the API reports to the client, with a stable code that the interface translates. */
public final class ApiException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  public ApiException(HttpStatus status, String code, String detail) {
    super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    getBody().setProperty("code", code);
  }
}
