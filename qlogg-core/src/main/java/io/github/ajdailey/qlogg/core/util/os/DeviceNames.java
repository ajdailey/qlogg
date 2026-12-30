package io.github.ajdailey.qlogg.core.util.os;

/** Path forms that open a device or reach another computer, one implementation per system. */
public interface DeviceNames {
  /**
   * Reports whether a path opens a device. On Windows that is a {@code \\.\} or {@code \\?\}
   * prefix, or a component that is a reserved device name such as {@code CON} or {@code COM1} (a
   * superscript 1, 2 or 3 is also a port number), with or without an extension or spaces before it;
   * elsewhere no form does.
   *
   * @param path the path text
   * @return true when the system would open a device rather than a file
   */
  boolean opensDevice(String path);

  /**
   * Reports whether reading a path connects to another computer: on Windows, a UNC path ({@code
   * \\server\share\...}) not on the folder's share, since opening it sends the user's credentials
   * to its host; on Linux and macOS, {@code /net} itself or a path under {@code /net/<host>} of
   * another host than the folder's, where the automounter mounts each host's exports on first
   * access. macOS also matches {@code /net} in another case and under {@code /System/Volumes/Data}.
   *
   * @param folder the folder the path was named from, as text; null for none
   * @param path the path text
   * @return true when a read would reach the network
   */
  boolean onNetwork(String folder, String path);
}
