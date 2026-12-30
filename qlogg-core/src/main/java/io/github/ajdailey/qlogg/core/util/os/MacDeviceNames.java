package io.github.ajdailey.qlogg.core.util.os;

/**
 * macOS: every path names a file, and {@code /net} is the automounter where one is set up. File
 * names ignore case, and {@code /System/Volumes/Data/net} names the same folder.
 */
final class MacDeviceNames implements DeviceNames {
  private static final String DATA = "/System/Volumes/Data";

  @Override
  public boolean opensDevice(String path) {
    return false;
  }

  /**
   * Compares hosts by {@link WindowsDeviceNames#sameShare}, so only ASCII letters match in case.
   */
  @Override
  public boolean onNetwork(String folder, String path) {
    String host = netHost(path);
    return host != null
        && (host.isEmpty()
            || folder == null
            || !WindowsDeviceNames.sameShare(host, netHost(folder)));
  }

  private static String netHost(String path) {
    int prefix = DATA.length();
    boolean data = path.regionMatches(true, 0, DATA, 0, prefix) && path.startsWith("/", prefix);
    return FileNames.netHost(data ? path.substring(prefix) : path, true);
  }
}
