package io.github.sidussoftware.siduscontrol.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Lets the React app handle its own routes. */
@Controller
class SpaController {

  private static final String FIRST = "/{first:^(?!api$|actuator$)[^.]*}";

  // A segment with a dot is a file and is left to the static resource handler.
  // shortcut: app routes of at most two segments; add a mapping when a deeper one appears.
  @GetMapping({FIRST, FIRST + "/{second:[^.]*}"})
  String index() {
    return "forward:/index.html";
  }
}
