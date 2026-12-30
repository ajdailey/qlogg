package io.github.ajdailey.qlogg.core.util.os;

/** Linux and macOS: every path names a file, and {@code /net} is the automounter. */
final class FileNames implements DeviceNames {
  @Override
  public boolean opensDevice(String path) {
    return false;
  }

  @Override
  public boolean onNetwork(String folder, String path) {
    return path.equals("/net") || path.startsWith("/net/");
  }
}
