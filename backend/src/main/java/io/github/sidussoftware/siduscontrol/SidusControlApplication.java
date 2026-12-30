package io.github.sidussoftware.siduscontrol;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

// Excluded so that no default user with a generated password is ever created.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
public class SidusControlApplication {

  public static void main(String[] args) {
    SpringApplication.run(SidusControlApplication.class, args);
  }
}
