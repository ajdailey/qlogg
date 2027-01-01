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
      Path name = own.getFileName();
      Path realName = real.getFileName();
      Path from = own.getParent();
      Path to = real.getParent();
      if (name == null || realName == null || from == null || to == null) {
        return !real.equals(own);
      }
      // As text: Windows paths ignore case, but a folder there can hold both A and a.
      return !name.toString().equals(realName.toString()) || !Files.isSameFile(from, to);
    } catch (IOException e) {
      return true;
    }
  }
}
