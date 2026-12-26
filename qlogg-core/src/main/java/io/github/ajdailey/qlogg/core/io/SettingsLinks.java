package io.github.ajdailey.qlogg.core.io;

import io.github.ajdailey.qlogg.core.util.os.FolderTrust;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.io.IOException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Resolves a file in the settings folder before it is read or written. A symbolic link is followed
 * only when the user owns it and no other account can change the folder that holds it or the folder
 * of its final target ({@link FolderTrust}); folders further up are not checked. A link another
 * account planted, or one into a folder another account can write, is refused, so a settings save
 * never overwrites a file through it. A settings folder another account can write is itself refused
 * by {@link SafePaths#settingsDirectory}.
 *
 * <p>Read the resolved path through {@code PropertiesFiles} and write it with {@link
 * AtomicFiles#writeReplacingLink}, so a link swapped in after the check is replaced, not followed.
 */
public final class SettingsLinks {
  /** Most symbolic links {@link #resolve} follows. */
  private static final int MAX_LINKS = 40;

  private SettingsLinks() {}

  /**
   * Resolves a settings file.
   *
   * @param file the file in the settings folder, which need not exist
   * @return the file, or where its links end
   * @throws IOException naming the link or folder when a link is refused or cannot be read; {@link
   *     FileSystemLoopException} past {@value #MAX_LINKS} links
   */
  public static Path resolve(Path file) throws IOException {
    return resolve(file, OsTraits.current().folderTrust());
  }

  /**
   * Resolves a settings file as {@link #resolve(Path)}, with a given check.
   *
   * @param file the file
   * @param trust the folder and link check
   * @return the file, or where its links end
   * @throws IOException as {@link #resolve(Path)}
   */
  static Path resolve(Path file, FolderTrust trust) throws IOException {
    Path end = file.toAbsolutePath();
    boolean followed = false;
    for (int links = 0; Files.isSymbolicLink(end); links++) {
      if (links == MAX_LINKS) {
        throw new FileSystemLoopException(file.toString());
      }
      refuse(trust.linkRefusal(end));
      refuse(trust.refusal(realParent(end)));
      end = end.resolveSibling(Files.readSymbolicLink(end));
      followed = true;
    }
    if (followed) {
      refuse(trust.refusal(realParent(end)));
    }
    return end;
  }

  private static Path realParent(Path file) throws IOException {
    Path parent = file.getParent();
    if (parent == null) {
      throw new IOException("No parent folder: " + file);
    }
    return parent.toRealPath();
  }

  private static void refuse(String refusal) throws IOException {
    if (refusal != null) {
      throw new IOException("Symbolic link not followed: " + refusal);
    }
  }
}
