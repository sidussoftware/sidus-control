package io.github.sidussoftware.siduscontrol.config;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Replaces Boot's error page for what fails outside Spring MVC (a filter, the request firewall), so
 * that {@link ApiExceptionHandler} answers those too.
 */
@RestController
class ApiErrorController implements ErrorController {

  @RequestMapping("/error")
  void error(HttpServletRequest request) {
    var status = (Integer) request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
    throw new ErrorResponseException(
        status == null ? HttpStatus.NOT_FOUND : HttpStatus.valueOf(status));
  }
}
