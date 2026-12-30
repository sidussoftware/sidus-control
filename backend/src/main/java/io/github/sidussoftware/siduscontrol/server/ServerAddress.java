package io.github.sidussoftware.siduscontrol.server;

import io.github.sidussoftware.siduscontrol.config.IpAddresses;
import java.util.Locale;
import java.util.regex.Pattern;

/** The address of a server, as the owner types it. It ends up on the command line of ssh. */
final class ServerAddress {

  private static final String LABEL = "[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?";

  // Programs read a name whose last part is a number as an IP address, each in its own way.
  private static final Pattern DNS_NAME =
      Pattern.compile("(" + LABEL + "\\.)*(?!([0-9]+|0x[0-9a-f]*)$)" + LABEL);

  private ServerAddress() {}

  /**
   * The only way in which this address is stored, so that the same one is recognised.
   *
   * @return null if it is not an IPv4 address, an IPv6 address or a DNS name
   */
  static String normalize(String typed) {
    if (typed == null || typed.length() > 300) {
      return null;
    }
    String address = typed.strip().toLowerCase(Locale.ROOT);
    try {
      return IpAddresses.canonical(address);
    } catch (IllegalArgumentException e) {
      String name = address.endsWith(".") ? address.substring(0, address.length() - 1) : address;
      return name.length() <= 253 && DNS_NAME.matcher(name).matches() ? name : null;
    }
  }
}
