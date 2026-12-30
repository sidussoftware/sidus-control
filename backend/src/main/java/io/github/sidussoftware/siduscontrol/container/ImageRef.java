package io.github.sidussoftware.siduscontrol.container;

import java.util.regex.Pattern;

/** Reads the name of an image, like {@code registry:5000/app:1.2@sha256:…}. */
public final class ImageRef {

  /** An optional name with an optional tag, then an optional digest. */
  private static final Pattern REFERENCE =
      Pattern.compile("(?:(?<name>[^@]*)@)?(?<digest>sha256:\\p{XDigit}+)|(?<plain>[^@]+)");

  private ImageRef() {}

  /** The tag, or else the start of the digest, or else null. */
  public static String version(String image) {
    var reference = REFERENCE.matcher(image);
    if (!reference.matches()) {
      return null;
    }
    String digest = reference.group("digest");
    String name = digest == null ? reference.group("plain") : reference.group("name");
    if (name != null) {
      // A colon before the last slash belongs to the registry's port.
      int colon = name.lastIndexOf(':');
      if (colon > name.lastIndexOf('/') && colon < name.length() - 1) {
        return name.substring(colon + 1);
      }
    }
    return digest == null ? null : digest.substring(0, Math.min(digest.length(), 15));
  }
}
