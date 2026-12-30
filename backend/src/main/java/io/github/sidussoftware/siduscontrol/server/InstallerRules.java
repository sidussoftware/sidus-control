package io.github.sidussoftware.siduscontrol.server;

import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.Role;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.regex.Pattern;

/**
 * The rules of server/sidus-setup.sh for the configuration line, except those that only the server
 * can check. Each error names its field.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = InstallerRules.Validator.class)
@interface InstallerRules {

  String message() default "";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  /** The settings, alone or among the other fields of a request. */
  interface Fields {
    Role role();

    DockerMode docker();

    String dockerUser();

    String appsDir();
  }

  class Validator implements ConstraintValidator<InstallerRules, Fields> {

    private static final Pattern USER = Pattern.compile("(?!(root|sidus)$)[a-z_][a-z0-9_-]{0,31}");
    private static final int MAX_FOLDER_LENGTH = 512; // of a line of 4000
    private static final Pattern FOLDER =
        Pattern.compile(
            "(?!.*\\.\\.)"
                + "(?!/(etc|usr|bin|sbin|lib|lib64|boot|dev|proc|sys|run|root|tmp)/)"
                + "(/(?!\\.(/|$))[A-Za-z0-9._-]+){2,}");

    @Override
    public boolean isValid(Fields settings, ConstraintValidatorContext context) {
      context.disableDefaultConstraintViolation();
      boolean valid = true;
      if (settings.role() == Role.APPS && settings.docker() == DockerMode.NONE) {
        valid = refuse(context, "docker", "cannot be NONE when the role is APPS");
      }
      if (settings.docker() != DockerMode.ROOTLESS) {
        if (settings.dockerUser() != null) {
          valid = refuse(context, "dockerUser", "is only allowed when docker is ROOTLESS");
        }
      } else if (settings.dockerUser() == null || !USER.matcher(settings.dockerUser()).matches()) {
        valid = refuse(context, "dockerUser", "must be a user of the server, not root or sidus");
      }
      if (settings.role() != Role.APPS) {
        if (settings.appsDir() != null) {
          valid = refuse(context, "appsDir", "is only allowed when the role is APPS");
        }
      } else if (settings.appsDir() == null
          || settings.appsDir().length() > MAX_FOLDER_LENGTH
          || !FOLDER.matcher(settings.appsDir()).matches()) {
        valid =
            refuse(
                context,
                "appsDir",
                "must be a full path like /srv/apps, with only letters, digits and . _ - /,"
                    + " and not in a system folder");
      }
      return valid;
    }

    private static boolean refuse(ConstraintValidatorContext context, String field, String why) {
      context
          .buildConstraintViolationWithTemplate(why)
          .addPropertyNode(field)
          .addConstraintViolation();
      return false;
    }
  }
}
