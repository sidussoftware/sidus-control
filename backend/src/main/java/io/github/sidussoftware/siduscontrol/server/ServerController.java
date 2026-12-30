package io.github.sidussoftware.siduscontrol.server;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/servers")
class ServerController {

  record Added(UUID id, String configLine) {}

  record Line(String configLine) {}

  record Fingerprint(@NotNull String fingerprint) {}

  private final ServerService servers;

  ServerController(ServerService servers) {
    this.servers = servers;
  }

  @GetMapping
  List<ServerView> list() {
    return servers.list();
  }

  @GetMapping("/{id}")
  ServerView get(@PathVariable UUID id) {
    return servers.get(id);
  }

  @PostMapping
  ResponseEntity<Added> add(@Valid @RequestBody NewServer body, HttpServletRequest request) {
    UUID id = servers.add(body, request.getRemoteAddr());
    return ResponseEntity.created(URI.create("/api/v1/servers/" + id))
        .body(new Added(id, servers.configLine(body.settings())));
  }

  @PutMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void edit(
      @PathVariable UUID id, @Valid @RequestBody ServerIdentity body, HttpServletRequest request) {
    servers.changeIdentity(id, body, request.getRemoteAddr());
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void remove(@PathVariable UUID id, HttpServletRequest request) {
    servers.remove(id, request.getRemoteAddr());
  }

  @PostMapping("/{id}/config-line")
  Line newConfigLine(
      @PathVariable UUID id, @Valid @RequestBody ServerSettings body, HttpServletRequest request) {
    servers.changeSettings(id, body, request.getRemoteAddr());
    return new Line(servers.configLine(body));
  }

  @PostMapping("/{id}/probe")
  Fingerprint probe(@PathVariable UUID id) {
    return new Fingerprint(servers.probe(id));
  }

  @PostMapping("/{id}/confirm")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void confirm(
      @PathVariable UUID id, @Valid @RequestBody Fingerprint body, HttpServletRequest request) {
    servers.confirm(id, body.fingerprint(), request.getRemoteAddr());
  }
}
