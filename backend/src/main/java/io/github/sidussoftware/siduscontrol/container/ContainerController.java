package io.github.sidussoftware.siduscontrol.container;

import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/containers")
class ContainerController {

  private final ContainerService containers;

  ContainerController(ContainerService containers) {
    this.containers = containers;
  }

  @GetMapping
  List<ContainerView> list(@RequestParam(required = false) UUID serverId) {
    return containers.list(serverId);
  }
}
