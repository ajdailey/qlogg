package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * Tells a Windows junction from the other entries whose attributes report {@code isOther}: a file
 * on a deduplicated volume, a folder of a cloud client. All are reparse points, but only a junction
 * leads to another place.
 */
public final class ReparsePoints {
  private ReparsePoints() {}

  /**
   * Reports whether an entry leads to another place than its own name in its own folder. A link, a
   * substituted or a mapped drive above the entry does not count.
   *
   * @param entry an entry
   * @return true for a link or a junction, and for an entry that cannot be followed
   */
  public static boolean leadsAway(Path entry) {
    try {
      Path own = entry.toRealPath(LinkOption.NOFOLLOW_LINKS);
      Path real = entry.toRealPath();
      if (real.equals(own)) {
        return false;
      }
      Path name = own.getFileName();
      Path from = own.getParent();
      Path to = real.getParent();
      return name == null
          || from == null
          || to == null
          || !name.equals(real.getFileName())
          || !Files.isSameFile(from, to);
    } catch (IOException e) {
      return true;
    }
  }
}
