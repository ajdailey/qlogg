package io.github.ajdailey.qlogg.core.io;

import io.github.ajdailey.qlogg.core.util.os.DeviceNames;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Where the symbolic links found in a listed folder lead. {@link LinkHops} answers before anything
 * reads a link's target, since reading one on another computer connects to it. In a folder on the
 * network, one the user chose to list, a link that stays there is {@link LinkHops.Kind#LOCAL}.
 */
public final class FolderLinks {
  private FolderLinks() {}

  /**
   * Finds where an entry of a listed folder leads. Reads only link entries; blocking.
   *
   * @param entry the folder's entry
   * @param names the system's device names
   * @return {@link LinkHops.Kind#LOCAL} for an entry that is no link
   * @throws IOException when the folder or a link cannot be read, or past {@value
   *     LinkHops#MAX_HOPS} links
   */
  public static LinkHops.Kind reach(Path entry, DeviceNames names) throws IOException {
    Path parent = entry.toAbsolutePath().normalize().getParent();
    if (parent == null || !Files.isSymbolicLink(entry)) {
      return LinkHops.Kind.LOCAL;
    }
    Path folder = parent.toRealPath();
    if (names.onNetwork(folder.toString(), folder.toString())) {
      return LinkHops.Kind.LOCAL;
    }
    return LinkHops.follow(folder.resolve(entry.getFileName()), names).kind();
  }
}
