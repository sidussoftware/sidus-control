package io.github.sidussoftware.siduscontrol.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.http.converter.autoconfigure.ServerHttpMessageConvertersCustomizer;
import org.springframework.boot.tomcat.TomcatConnectorCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.yaml.JacksonYamlHttpMessageConverter;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http, @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors)
      throws Exception {
    return http.authorizeHttpRequests(auth ->
            auth.requestMatchers(
                    "/actuator/health", "/api/v1/auth/login/**", "/api/v1/auth/setup/**")
                .permitAll()
                .requestMatchers("/api/**")
                .authenticated()
                // The app shell and static files: they contain no data.
                .anyRequest()
                .permitAll())
        // Token in the XSRF-TOKEN cookie, sent back by the SPA in the X-XSRF-TOKEN header.
        .csrf(csrf -> csrf.spa())
        // Answered by ApiExceptionHandler, like every other error.
        .exceptionHandling(e ->
            e.authenticationEntryPoint((request, response, cause) ->
                    errors.resolveException(
                        request,
                        response,
                        null,
                        new ErrorResponseException(HttpStatus.UNAUTHORIZED)))
                .accessDeniedHandler((request, response, cause) ->
                    errors.resolveException(
                        request, response, null, new ErrorResponseException(HttpStatus.FORBIDDEN))))
        // Nothing to redirect back to, and a refused call must not create a session.
        .requestCache(AbstractHttpConfigurer::disable)
        // AuthController has its own; the built-in one redirects to a page that does not exist.
        .logout(AbstractHttpConfigurer::disable)
        .headers(h ->
            h.contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'self'"))
                // Not a decision for the other names of the owner's domain.
                .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(false)))
        .build();
  }

  /** The API docs bring a parser of YAML, which ignores the limit of application.yml. */
  @Bean
  ServerHttpMessageConvertersCustomizer noYamlBodies() {
    return converters ->
        converters.configureMessageConvertersList(
            list -> list.removeIf(JacksonYamlHttpMessageConverter.class::isInstance));
  }

  /** Nothing uses forms here: refused like any other type, not read and then a server error. */
  @Bean
  TomcatConnectorCustomizer noForms() {
    return connector -> connector.setParseBodyMethods("");
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return PasswordEncoderFactories.createDelegatingPasswordEncoder();
  }
}
