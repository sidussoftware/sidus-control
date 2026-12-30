package io.github.sidussoftware.siduscontrol.config;

import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns {@link ApiException} and Spring MVC errors into Problem Details. */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {}
