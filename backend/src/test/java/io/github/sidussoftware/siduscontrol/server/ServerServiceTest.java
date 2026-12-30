package io.github.sidussoftware.siduscontrol.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.sidussoftware.siduscontrol.activity.ActivityService;
import io.github.sidussoftware.siduscontrol.config.ApiException;
import io.github.sidussoftware.siduscontrol.ssh.HostKey;
import io.github.sidussoftware.siduscontrol.ssh.SshClient;
import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.Role;
import io.github.sidussoftware.siduscontrol.status.StatusParser;
import jakarta.validation.Validation;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.ErrorResponseException;

/** What needs a moment, or an answer, that a real server gives only by chance. */
@ExtendWith(OutputCaptureExtension.class)
class ServerServiceTest {

  private static final UUID ID = UUID.randomUUID();

  private final ServerRepository servers = mock();
  private final SshClient ssh = mock();
  private final ActivityService activities = mock();
  private final ServerService service =
      new ServerService(
          servers,
          ssh,
          new StatusParser(Validation.buildDefaultValidatorFactory().getValidator()),
          null,
          null,
          activities,
          null,
          null,
          null,
          Clock.systemUTC());

  @BeforeEach
  void addServer() {
    var added = new NewServer("web", "10.0.0.5", 22, Role.READ_ONLY, DockerMode.NONE, null, null);
    var server = new Server(added, Instant.now());
    ReflectionTestUtils.setField(server, "id", ID);
    when(servers.findById(ID)).thenReturn(Optional.of(server));
  }

  @Test
  void settingsOfAServerRemovedInTheMeantimeAreNotChanged() {
    when(servers.changeSettings(any(), any(), any(), any(), any(), any())).thenReturn(0);
    var settings = new ServerSettings(Role.READ_ONLY, DockerMode.ROOT, null, null);

    assertThatExceptionOfType(ErrorResponseException.class)
        .isThrownBy(() -> service.changeSettings(ID, settings, "192.0.2.1"))
        .returns(HttpStatus.NOT_FOUND, ErrorResponseException::getStatusCode);
    verifyNoInteractions(activities);
  }

  @Test
  void aRefusedAnswerIsLoggedWithoutItsContent(CapturedOutput output) {
    when(ssh.scan(any(), anyInt())).thenReturn(new HostKey("key"));
    when(ssh.status(any(), any(), anyInt(), any()))
        .thenReturn("{\"scriptVersion\":1,\"role\":\"TOPSECRET\"}");

    assertThatExceptionOfType(ApiException.class)
        .isThrownBy(() -> service.probe(ID))
        .returns(HttpStatus.BAD_GATEWAY, ApiException::getStatusCode);

    assertThat(output.toString().lines().filter(line -> line.contains("WARN")))
        .singleElement()
        .asString()
        .contains(ID.toString(), "role")
        .doesNotContain("TOPSECRET");
  }
}
