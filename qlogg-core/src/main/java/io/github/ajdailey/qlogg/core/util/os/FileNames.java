package io.github.ajdailey.qlogg.core.util.os;

/** Linux: every path names a file, and {@code /net} is the automounter. */
final class FileNames implements DeviceNames {
  private static final String NET = "/net";

  @Override
  public boolean opensDevice(String path) {
    return false;
  }

  @Override
  public boolean onNetwork(String folder, String path) {
    String host = netHost(path, false);
    return host != null
        && (host.isEmpty() || folder == null || !host.equals(netHost(folder, false)));
  }

  /**
   * Returns the host an automounter path names, the first name after {@code /net}.
   *
   * @param path the path text
   * @param ignoreCase true to match {@code /net} in any case
   * @return the host as written; empty for {@code /net} itself; null for a path outside it
   */
  static String netHost(String path, boolean ignoreCase) {
    int start = NET.length();
    if (!path.regionMatches(ignoreCase, 0, NET, 0, start)) {
      return null;
    }
    if (path.length() == start) {
      return "";
    }
    if (path.charAt(start) != '/') {
      return null;
    }
    int end = path.indexOf('/', start + 1);
    return end < 0 ? path.substring(start + 1) : path.substring(start + 1, end);
  }
}
