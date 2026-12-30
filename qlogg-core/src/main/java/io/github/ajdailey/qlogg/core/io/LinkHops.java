package io.github.ajdailey.qlogg.core.io;

import io.github.ajdailey.qlogg.core.util.os.DeviceNames;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Finds whether reading a file stays on this computer through every symbolic link on its path. The
 * path is walked one name at a time; each name is checked with {@link DeviceNames#opensDevice} and
 * {@link DeviceNames#onNetwork} before it is examined, so the walk ends at a link to another share
 * or to another host under {@code /net} before anything under it is touched. A file on the network
 * is walked past its own share or {@code /net/<host>}.
 */
public final class LinkHops {
  /** The most links followed, as Linux allows. */
  static final int MAX_HOPS = 40;

  private LinkHops() {}

  /** Where a path leads. */
  public enum Kind {
    /** A path on this computer, or on the file's own share or {@code /net} host. */
    LOCAL,
    /** A path whose read connects to another computer. */
    NETWORK,
    /** A path that opens a device. */
    DEVICE
  }

  /**
   * The end of a walk.
   *
   * @param kind where the path leads
   * @param path the path with its links followed; for {@link Kind#NETWORK} and {@link Kind#DEVICE},
   *     followed up to the first such name, with the names after it as written
   */
  public record Reach(Kind kind, Path path) {}

  /**
   * Follows a file's path to where it leads, stopping at the first name that is a device or on the
   * network. Reads only link entries; blocking.
   *
   * @param file an absolute, normalized path
   * @param names the system's device names
   * @return where it leads; a path that names no file is {@link Kind#LOCAL}
   * @throws IOException after {@value #MAX_HOPS} links, or when a link cannot be read
   */
  public static Reach follow(Path file, DeviceNames names) throws IOException {
    Path built = file.getRoot();
    if (built == null) {
      throw new IOException(file + " is not absolute");
    }
    String origin = file.toString();
    Deque<String> rest = new ArrayDeque<String>(parts(file));
    int hops = 0;
    while (!rest.isEmpty()) {
      String name = rest.removeFirst();
      if (name.equals(".")) {
        continue;
      }
      if (name.equals("..")) {
        Path parent = built.getParent();
        built = parent == null ? built : parent;
        continue;
      }
      Path next = built.resolve(name);
      String text = next.toString();
      if (names.opensDevice(text)) {
        return new Reach(Kind.DEVICE, join(next, rest));
      }
      if (names.onNetwork(origin, text) && !ownHost(origin, next, rest, names)) {
        return new Reach(Kind.NETWORK, join(next, rest));
      }
      if (!Files.isSymbolicLink(next)) {
        built = next;
        continue;
      }
      if (++hops > MAX_HOPS) {
        throw new IOException(file + " has more than " + MAX_HOPS + " links");
      }
      Path target = Files.readSymbolicLink(next);
      List<String> hop = parts(target);
      for (int i = hop.size() - 1; i >= 0; i--) {
        rest.addFirst(hop.get(i));
      }
      // Windows: a target such as \dir has the root \ and stays on the link's drive.
      Path root = target.getRoot() == null ? null : built.resolve(target).getRoot();
      if (root != null) {
        built = root;
        if (names.onNetwork(origin, built.toString())) {
          return new Reach(Kind.NETWORK, join(built, rest));
        }
      }
    }
    return new Reach(Kind.LOCAL, built);
  }

  /**
   * Reports whether a network name is passed on the way to the file's own host: {@code /net} before
   * {@code /net/<host>}.
   */
  private static boolean ownHost(String origin, Path next, Deque<String> rest, DeviceNames names) {
    return !rest.isEmpty() && !names.onNetwork(origin, next.resolve(rest.peekFirst()).toString());
  }

  private static Path join(Path start, Deque<String> rest) {
    Path path = start;
    for (String name : rest) {
      path = path.resolve(name);
    }
    return path;
  }

  private static List<String> parts(Path path) {
    List<String> out = new ArrayList<String>();
    for (Path name : path) {
      out.add(name.toString());
    }
    return out;
  }
}
