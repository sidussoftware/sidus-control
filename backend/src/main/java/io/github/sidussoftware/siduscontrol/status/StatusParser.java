package io.github.sidussoftware.siduscontrol.status;

import io.github.sidussoftware.siduscontrol.ssh.SshException;
import jakarta.validation.Validator;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.MutableCoercionConfig;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.type.LogicalType;

/**
 * Reads the answer of {@code status}, trusting nothing in it. Fields it does not know are ignored:
 * the script may be newer than the panel.
 */
@Component
public class StatusParser {

  private static final Instant YEAR_2000 = Instant.parse("2000-01-01T00:00:00Z");
  private static final Instant YEAR_3000 = Instant.parse("3000-01-01T00:00:00Z");

  private final JsonMapper json =
      JsonMapper.builder()
          .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
          .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
          .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
          .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
          .withCoercionConfigDefaults(StatusParser::refuseOtherTypes)
          // jq 1.6 writes 12345.00 as 12345.
          .withCoercionConfig(
              LogicalType.Float,
              config -> config.setCoercion(CoercionInputShape.Integer, CoercionAction.TryConvert))
          .addModule(
              new SimpleModule()
                  .addDeserializer(Long.TYPE, new WholeNumber())
                  .addDeserializer(Long.class, new WholeNumber())
                  .addDeserializer(Instant.class, new Timestamp()))
          .build();

  private final Validator validator;

  public StatusParser(Validator validator) {
    this.validator = validator;
  }

  /**
   * @throws SshException INVALID_RESPONSE, naming the wrong field but not its value
   */
  public StatusReport parse(String answer) {
    StatusReport report;
    try {
      report = json.readValue(answer, StatusReport.class);
    } catch (JacksonException e) {
      throw invalid(path(e));
    }
    if (report == null) {
      throw invalid("");
    }
    validator.validate(report).stream()
        .findFirst()
        .ifPresent(violation -> {
          throw invalid(violation.getPropertyPath().toString());
        });
    if ((report.role() == Role.APPS) != (report.appsDir() != null)) {
      throw invalid("appsDir");
    }
    var ids = new HashSet<String>();
    for (ContainerReport container : report.containers()) {
      if (!ids.add(container.id())) {
        throw invalid("containers: the same id twice");
      }
      Instant startedAt = container.startedAt();
      // PostgreSQL cannot store every Instant.
      if (startedAt != null && (startedAt.isBefore(YEAR_2000) || startedAt.isAfter(YEAR_3000))) {
        throw invalid("containers: startedAt");
      }
    }
    return report;
  }

  /** Without the names of the classes, which Jackson would add. */
  private static String path(JacksonException e) {
    return e.getPath().stream()
        .map(step ->
            step.getPropertyName() == null ? "[" + step.getIndex() + "]" : step.getPropertyName())
        .collect(Collectors.joining("."));
  }

  private static SshException invalid(String where) {
    return new SshException(
        SshException.Reason.INVALID_RESPONSE,
        "The server's answer is not a valid status" + (where.isEmpty() ? "" : ": " + where));
  }

  /** Jackson would read 5 as "5", and 0 as the first value of an enum. */
  private static void refuseOtherTypes(MutableCoercionConfig config) {
    for (CoercionInputShape shape : CoercionInputShape.values()) {
      config.setCoercion(shape, CoercionAction.Fail);
    }
  }

  /** Only ISO 8601: Jackson also reads numbers as seconds. */
  private static final class Timestamp extends ValueDeserializer<Instant> {

    @Override
    public Instant deserialize(JsonParser parser, DeserializationContext context) {
      if (parser.currentToken() != JsonToken.VALUE_STRING) {
        return (Instant) context.handleUnexpectedToken(Instant.class, parser);
      }
      try {
        return Instant.parse(parser.getString());
      } catch (DateTimeParseException e) {
        return context.reportInputMismatch(Instant.class, "Not a timestamp");
      }
    }
  }

  /** Also accepts 1e+17, as jq 1.6 writes large integers, but no fraction. */
  private static final class WholeNumber extends ValueDeserializer<Long> {

    @Override
    public Long deserialize(JsonParser parser, DeserializationContext context) {
      if (!parser.currentToken().isNumeric()) {
        return (Long) context.handleUnexpectedToken(Long.class, parser);
      }
      try {
        return parser.getDecimalValue().longValueExact();
      } catch (ArithmeticException e) {
        return context.reportInputMismatch(Long.class, "Not a whole number");
      }
    }
  }
}
