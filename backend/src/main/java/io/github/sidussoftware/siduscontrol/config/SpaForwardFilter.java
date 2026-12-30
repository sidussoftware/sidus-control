package io.github.sidussoftware.siduscontrol.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lets the React app handle its own routes, at any depth. A filter, because a controller mapping
 * cannot exclude dots in every segment and would take files away from the static resource handler.
 */
@Component
class SpaForwardFilter extends OncePerRequestFilter {

  // v3 is where the API docs live in development.
  private static final Set<String> NOT_APP_ROUTES = Set.of("api", "actuator", "assets", "v3");

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    // A dot means a file; "/" is served as the welcome page.
    return !"GET".equals(request.getMethod())
        || path.equals("/")
        || path.contains(".")
        || NOT_APP_ROUTES.contains(path.split("/")[1]);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    request.getRequestDispatcher("/index.html").forward(request, response);
  }
}
