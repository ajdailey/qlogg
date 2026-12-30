package io.github.ajdailey.qlogg.core.util.os;

import java.util.regex.Pattern;

/** Windows reserved device names, namespace prefixes and UNC shares. */
final class WindowsDeviceNames implements DeviceNames {
  private static final Pattern RESERVED =
      Pattern.compile(
          "(CON|PRN|AUX|NUL|(COM|LPT)[0-9\\u00B9\\u00B2\\u00B3]|CONIN\\$|CONOUT\\$) *(\\..*)?",
          Pattern.CASE_INSENSITIVE);

  @Override
  public boolean opensDevice(String path) {
    String text = path.replace('/', '\\');
    if (text.startsWith("\\\\.\\") || text.startsWith("\\\\?\\")) {
      return true;
    }
    for (String part : text.split("[\\\\:]")) {
      if (RESERVED.matcher(part.strip()).matches()) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the {@code \\server\share} prefix of a UNC path, with either separator.
   *
   * @param path the path text
   * @return the prefix with backslashes; the whole text when it starts with two separators but
   *     names no share; null when it does not start with two separators
   */
  static String uncShare(String path) {
    String text = path.replace('/', '\\');
    if (!text.startsWith("\\\\")) {
      return null;
    }
    int server = text.indexOf('\\', 2);
    int share = server < 0 ? -1 : text.indexOf('\\', server + 1);
    return share < 0 ? text : text.substring(0, share);
  }

  /**
   * Compares two share prefixes or host names, ignoring the case of ASCII letters only: a Unicode
   * case mapping could match a different host's name.
   *
   * @param a a prefix or host
   * @param b a prefix or host, or null
   * @return true when they name the same share or host
   */
  static boolean sameShare(String a, String b) {
    if (b == null || a.length() != b.length()) {
      return false;
    }
    for (int i = 0; i < a.length(); i++) {
      if (asciiLower(a.charAt(i)) != asciiLower(b.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  private static char asciiLower(char c) {
    return c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c;
  }

  @Override
  public boolean onNetwork(String folder, String path) {
    String share = uncShare(path);
    return share != null && (folder == null || !sameShare(share, uncShare(folder)));
  }
}
