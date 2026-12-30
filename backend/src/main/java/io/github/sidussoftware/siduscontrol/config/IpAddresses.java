package io.github.sidussoftware.siduscontrol.config;

import java.math.BigInteger;
import java.net.InetAddress;
import org.apache.tomcat.util.net.IPv6Utils;

/** Checks IP addresses and networks, and gives each one text only, so that they can be compared. */
public final class IpAddresses {

  private IpAddresses() {}

  /**
   * The usual text of an address: {@code 10.0.0.5}, {@code 2001:db8::1}.
   *
   * @throws IllegalArgumentException if it is not a complete address, without brackets or zone
   */
  public static String canonical(String text) {
    return text(parse(text));
  }

  /**
   * The usual text of an address or of a network like {@code 192.0.2.0/24}.
   *
   * @throws IllegalArgumentException also when bits are set after the prefix: sshd refuses those
   */
  static String canonicalNetwork(String text) {
    int slash = text.indexOf('/');
    if (slash < 0) {
      return canonical(text);
    }
    InetAddress network = parse(text.substring(0, slash));
    int prefix = Integer.parseInt(text.substring(slash + 1));
    byte[] bytes = network.getAddress();
    int freeBits = bytes.length * 8 - prefix;
    var number = new BigInteger(1, bytes);
    if (prefix < 0
        || freeBits < 0
        || (number.signum() != 0 && number.getLowestSetBit() < freeBits)) {
      throw new IllegalArgumentException("Not a network");
    }
    return text(network) + "/" + prefix;
  }

  private static InetAddress parse(String text) {
    InetAddress address = InetAddress.ofLiteral(text);
    // Java also takes 10.1 and 010.0.0.5, which other programs read in another way.
    boolean complete =
        text.contains(":") ? !text.matches(".*[%\\[].*") : address.getHostAddress().equals(text);
    if (!complete) {
      throw new IllegalArgumentException("Not a complete address");
    }
    return address;
  }

  private static String text(InetAddress address) {
    return IPv6Utils.canonize(address.getHostAddress());
  }
}
