package io.github.sidussoftware.siduscontrol;

import java.time.Clock;
import java.time.ZoneOffset;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.context.annotation.Bean;

// Excluded so that no default user with a generated password is ever created.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
public class SidusControlApplication {

  public static void main(String[] args) {
    SpringApplication.run(SidusControlApplication.class, args);
  }

  // Not nanoseconds: PostgreSQL would give back a rounded time, not the one it was given.
  @Bean
  Clock clock() {
    return Clock.tickMillis(ZoneOffset.UTC);
  }
}
