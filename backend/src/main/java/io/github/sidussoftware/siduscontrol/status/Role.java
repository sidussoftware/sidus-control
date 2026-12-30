package io.github.sidussoftware.siduscontrol.status;

import com.fasterxml.jackson.annotation.JsonAlias;

/** What the panel may do on a server, as chosen when the script was installed. */
public enum Role {
  APPS,
  @JsonAlias("read-only") // as the script writes it
  READ_ONLY
}
