package io.github.ajdailey.qlogg.core.io;

import io.github.ajdailey.qlogg.core.util.os.DeviceNames;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.io.IOException;
import java.nio.file.Path;

/**
 * The link check of one rotated set's members. Every access that follows a member's path calls
 * {@link #local} directly before it and uses the path returned; {@link #open} does both. The check
 * goes by name: the path the user opened is exempt, whatever file has that name, and a member
 * renamed from it is checked under its new name. Immutable.
 */
public final class MemberLinks {
  private final Path given;
  private final Path folder;
  private final Path realFolder;
  private final SafePaths.HeldLock held;
  private final DeviceNames devices;

  private MemberLinks(
      Path given, Path folder, Path realFolder, SafePaths.HeldLock held, DeviceNames devices) {
    this.given = given;
    this.folder = folder;
    this.realFolder = realFolder;
    this.held = held;
    this.devices = devices;
  }

  /**
   * Validates the path the user opened through {@link SafePaths#logPath} and creates the check of
   * its set. Blocking.
   *
   * @param given any member's path, or the base path
   * @param held the lock file the process holds, or null
   * @return the check
   * @throws IOException when the path is rejected or names no file in a folder
   */
  public static MemberLinks of(Path given, SafePaths.HeldLock held) throws IOException {
    return of(given, held, OsTraits.current().deviceNames());
  }

  /**
   * Creates the check as {@link #of(Path, SafePaths.HeldLock)}, with given device names.
   *
   * @param given any member's path, or the base path
   * @param held the lock file the process holds, or null
   * @param devices the device names links are checked with
   * @return the check
   * @throws IOException when the path is rejected or names no file in a folder
   */
  public static MemberLinks of(Path given, SafePaths.HeldLock held, DeviceNames devices)
      throws IOException {
    Path absolute = SafePaths.logPath(given, held).given();
    Path folder = absolute.getParent();
    if (folder == null || absolute.getFileName() == null) {
      throw new IOException(absolute + " names no file in a folder");
    }
    return new MemberLinks(absolute, folder, folder.toRealPath(), held, devices);
  }

  /**
   * Returns the path the user opened.
   *
   * @return the path, absolute and normalized; symbolic links are kept
   */
  public Path given() {
    return given;
  }

  /**
   * Returns the file name of {@link #given}.
   *
   * @return the name
   */
  public String name() {
    return folder.relativize(given).toString();
  }

  /**
   * Returns the set's folder.
   *
   * @return the parent of {@link #given}
   */
  public Path folder() {
    return folder;
  }

  /**
   * Checks where a member's path leads. Reads one directory entry for a file in the set's folder
   * that is no link, and none for {@link #given}. Blocking.
   *
   * @param file a member's path, or the real path one led to
   * @return the path to use: the file itself, or where its link leads
   * @throws IOException when it leads to another computer or a device, or a link cannot be read
   */
  public Path local(Path file) throws IOException {
    if (file.equals(given)) {
      return file;
    }
    Path parent = file.getParent();
    LinkHops.Reach reach =
        folder.equals(parent) || realFolder.equals(parent)
            ? FolderLinks.reach(file, devices)
            : LinkHops.follow(file, devices);
    if (reach.kind() != LinkHops.Kind.LOCAL) {
      throw new IOException(file + " leads to another computer or a device");
    }
    return reach.path();
  }

  /**
   * Returns the real path of a member that need not exist.
   *
   * @param file a path in the set's folder
   * @return the real path, or the name in the folder's real path for a file {@link #local} refuses
   * @throws IOException when {@link SafePaths#logPath} rejects it
   */
  public Path real(Path file) throws IOException {
    Path local;
    try {
      local = local(file);
    } catch (IOException e) {
      return realFolder.resolve(folder.relativize(file));
    }
    return SafePaths.logPath(local, held).real();
  }

  /**
   * Opens a member's file. Blocking.
   *
   * @param file the member's path
   * @return the open file; the caller closes it
   * @throws IOException when {@link #local} refuses it or it cannot be opened
   */
  public FileByteSource open(Path file) throws IOException {
    return FileByteSource.open(local(file), held);
  }

  /**
   * Opens a member's file for reads that each open it again, checked before each one unless it is
   * {@link #given}. Blocking.
   *
   * @param file the member's path
   * @return the source; the caller closes it
   * @throws IOException when {@link #local} refuses it or it cannot be opened
   */
  public ReopeningByteSource openReopening(Path file) throws IOException {
    try (FileByteSource opened = open(file)) {
      return ReopeningByteSource.of(opened, file.equals(given) ? null : this);
    }
  }
}
