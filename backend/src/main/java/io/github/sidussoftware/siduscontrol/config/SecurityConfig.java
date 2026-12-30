package io.github.sidussoftware.siduscontrol.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

  @Bean
  SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    return http.authorizeHttpRequests(auth ->
            auth.requestMatchers("/actuator/health", "/api/v1/auth/login", "/api/v1/auth/setup/**")
                .permitAll()
                .requestMatchers("/api/**")
                .authenticated()
                // The app shell and static files: they contain no data.
                .anyRequest()
                .permitAll())
        // Token in the XSRF-TOKEN cookie, sent back by the SPA in the X-XSRF-TOKEN header.
        .csrf(csrf -> csrf.spa())
        .exceptionHandling(
            e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
        // Nothing to redirect back to, and a refused call must not create a session.
        .requestCache(AbstractHttpConfigurer::disable)
        // The built-in /logout redirects to a login page that does not exist.
        .logout(AbstractHttpConfigurer::disable)
        .headers(h -> h.contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'self'")))
        .build();
  }
}
