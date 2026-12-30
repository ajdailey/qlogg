package io.github.ajdailey.qlogg.core.io;

import io.github.ajdailey.qlogg.core.util.os.DeviceNames;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Where the symbolic links found in a listed folder lead. {@link LinkHops} answers before anything
 * reads a link's target, since reading one on another computer connects to it. In a folder on the
 * network, one the user chose to list, a link that stays on the folder's own share or {@code /net}
 * host is {@link LinkHops.Kind#LOCAL}, and one to another is {@link LinkHops.Kind#NETWORK}.
 */
public final class FolderLinks {
  private FolderLinks() {}

  /**
   * Finds where an entry of a listed folder leads. Reads only link entries; blocking. Call it
   * directly before each open and open the path returned.
   *
   * @param entry the folder's entry
   * @param names the system's device names
   * @return where it leads; the entry itself, {@link LinkHops.Kind#LOCAL}, when it is no link
   * @throws IOException when the folder or a link cannot be read, or past {@value
   *     LinkHops#MAX_HOPS} links
   */
  public static LinkHops.Reach reach(Path entry, DeviceNames names) throws IOException {
    Path parent = entry.toAbsolutePath().normalize().getParent();
    if (parent == null || !Files.isSymbolicLink(entry)) {
      return new LinkHops.Reach(LinkHops.Kind.LOCAL, entry);
    }
    Path folder = parent.toRealPath();
    return LinkHops.follow(folder.resolve(entry.getFileName()), names);
  }
}
