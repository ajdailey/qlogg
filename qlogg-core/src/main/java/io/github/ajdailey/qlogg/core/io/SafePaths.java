package io.github.ajdailey.qlogg.core.io;

import io.github.ajdailey.qlogg.core.util.os.FolderTrust;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import io.github.ajdailey.qlogg.core.util.os.ReparsePoints;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.regex.Pattern;

/**
 * Validation for every path that comes from outside the process. A log viewer opens whatever
 * readable file its user names, so a log path is canonicalized and its file type checked rather
 * than contained; files QLogg owns are contained in their directory.
 */
public final class SafePaths {
  private static final Pattern CHILD_NAME = Pattern.compile("[A-Za-z0-9._-]+");
  private static final Set<PosixFilePermission> OWNER_DIR =
      PosixFilePermissions.fromString("rwx------");

  /** Real paths {@link #settingsDirectory} accepts, with every folder under them, unchecked. */
  private static final Set<Path> ACCEPTED = new CopyOnWriteArraySet<Path>();

  /** Paths whose parent folders and links passed {@link FolderTrust#ancestorRefusal}. */
  private static final Set<Path> PARENTS_TRUSTED = new CopyOnWriteArraySet<Path>();

  private SafePaths() {}

  /**
   * A file an instance holds its lock on. The log path checks reject it under any name, hard links
   * included, so nothing reads or replaces it: a replace of the name leaves the lock on the old
   * file. Immutable; the instance that claims the lock creates it and passes it to the checks
   * through {@code DocumentServices}; {@link #both} joins the instance and session locks.
   */
  public static final class HeldLock {
    private final Path real;
    private final Object fileKey;
    private final String refusal;
    private final HeldLock next;

    private HeldLock(Path real, Object fileKey, String refusal, HeldLock next) {
      this.real = real;
      this.fileKey = fileKey;
      this.refusal = refusal;
      this.next = next;
    }

    /**
     * Joins two held locks, so the checks reject both files.
     *
     * @param first a held lock, or null
     * @param second a held lock, or null
     * @return the locks joined; the other one when either is null, null when both are
     */
    public static HeldLock both(HeldLock first, HeldLock second) {
      if (first == null) {
        return second;
      }
      if (second == null) {
        return first;
      }
      return new HeldLock(first.real, first.fileKey, first.refusal, both(first.next, second));
    }

    /**
     * Names a held lock file.
     *
     * @param file the lock file
     * @param refusal the message of the rejection, shown to the user
     * @return the held lock
     * @throws IOException when the file cannot be read
     */
    public static HeldLock of(Path file, String refusal) throws IOException {
      Object key = Files.readAttributes(file, BasicFileAttributes.class).fileKey();
      return new HeldLock(file.toRealPath(), key, refusal, null);
    }

    private void check(Path checked) throws IOException {
      if (checked.equals(real)
          || (fileKey != null
              && fileKey.equals(
                  Files.readAttributes(checked, BasicFileAttributes.class).fileKey()))) {
        throw new IOException(refusal);
      }
      if (next != null) {
        next.check(checked);
      }
    }
  }

  /**
   * A validated log path.
   *
   * @param given the path as given, absolute and normalized; symbolic links are kept
   * @param real the real path of an existing file, or the missing file under its parent's real path
   */
  public record LogPath(Path given, Path real) {}

  /**
   * Validates a log file path from the command line, a handoff, the recent list or a session. The
   * path is made absolute and normalized; an existing path resolves to its real path and must be a
   * regular file (a FIFO blocks the reader and a device never ends) and not the held lock file; a
   * missing path needs an existing parent directory, so a log that appears later can be watched.
   * Validate again on every open: a symbolic link can be retargeted between two opens.
   *
   * @param path the path as given; a relative path resolves against the working directory
   * @param held the lock file the process holds, or null when it holds none
   * @return the absolute path as given and the real path
   * @throws IOException naming the reason when the path is rejected
   */
  public static LogPath logPath(Path path, HeldLock held) throws IOException {
    checkForm(path.toString());
    Path absolute = path.toAbsolutePath().normalize();
    if (Files.exists(absolute)) {
      Path real = absolute.toRealPath();
      if (!OsTraits.current().regularOpen().isRegular(real)) {
        throw new IOException(real + " is not a regular file");
      }
      if (held != null) {
        held.check(real);
      }
      return new LogPath(absolute, real);
    }
    Path parent = absolute.getParent();
    Path name = absolute.getFileName();
    if (parent == null || name == null || !Files.isDirectory(parent)) {
      throw new IOException(absolute + " does not exist and has no parent folder");
    }
    return new LogPath(absolute, parent.toRealPath().resolve(name));
  }

  /**
   * Validates a log file path as {@link #logPath} does.
   *
   * @param path the path as given; a relative path resolves against the working directory
   * @param held the lock file the process holds, or null when it holds none
   * @return the real path of an existing file, or the absolute path of a missing one under its
   *     parent's real path
   * @throws IOException naming the reason when the path is rejected
   */
  public static Path logFile(Path path, HeldLock held) throws IOException {
    return logPath(path, held).real();
  }

  /**
   * Validates a log file path given as text.
   *
   * @param path the path as given
   * @param held the lock file the process holds, or null when it holds none
   * @return as {@link #logFile(Path, HeldLock)}
   * @throws IOException when the text is not a path or the path is rejected
   */
  public static Path logFile(String path, HeldLock held) throws IOException {
    checkForm(path);
    try {
      return logFile(Path.of(path), held);
    } catch (InvalidPathException e) {
      throw new PathFormException(
          PathFormException.Reason.INVALID, "Not a valid path: " + e.getReason(), e);
    }
  }

  /**
   * Validates a folder of logs to search: checked as {@link #logFile(String, HeldLock)} checks a
   * path's form, made absolute and normalized, then resolved to its real path, which must be a
   * directory.
   *
   * @param path the folder as given; a relative path resolves against the working directory
   * @return the real path of the directory
   * @throws IOException when the text is not a path, the folder does not exist or is not a
   *     directory
   */
  public static Path logDirectory(String path) throws IOException {
    checkForm(path);
    Path absolute;
    try {
      absolute = Path.of(path).toAbsolutePath().normalize();
    } catch (InvalidPathException e) {
      throw new PathFormException(
          PathFormException.Reason.INVALID, "Not a valid path: " + e.getReason(), e);
    }
    if (!Files.isDirectory(absolute)) {
      throw new IOException(absolute + " is not a folder");
    }
    return absolute.toRealPath();
  }

  /**
   * Validates a settings directory, or a folder inside one that QLogg writes into: made absolute
   * and normalized, created with owner-only permissions where the file system supports POSIX
   * permissions, then resolved to its real path, which must be a folder no other account can change
   * ({@link FolderTrust#refusal}), under parent folders and links no other account can rename or
   * replace ({@link FolderTrust#ancestorRefusal}, on the path as given and on the real path),
   * unless it lies under a folder named to {@link #acceptUntrusted}. A path whose parents passed is
   * not walked again.
   *
   * @param path the directory as given
   * @return the real path of the directory
   * @throws ParentFolderException when only a parent folder or link is refused
   * @throws IOException when it cannot be created, is not a directory, or another account owns it
   *     or can write it; the message names the reason
   */
  public static Path settingsDirectory(Path path) throws IOException {
    return settingsDirectory(path, OsTraits.current().folderTrust());
  }

  /**
   * Validates a settings directory as {@link #settingsDirectory(Path)}, with a given check.
   *
   * @param path the directory as given
   * @param trust the folder check
   * @return the real path of the directory
   * @throws IOException as {@link #settingsDirectory(Path)}
   */
  static Path settingsDirectory(Path path, FolderTrust trust) throws IOException {
    checkForm(path.toString());
    Path absolute = path.toAbsolutePath().normalize();
    if (Files.exists(absolute) && !Files.isDirectory(absolute)) {
      throw new IOException(absolute.toRealPath() + " is not a folder");
    }
    if (absolute.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      Files.createDirectories(absolute, PosixFilePermissions.asFileAttribute(OWNER_DIR));
    } else {
      Files.createDirectories(absolute);
    }
    Path real = absolute.toRealPath();
    if (!Files.isDirectory(real)) {
      throw new IOException(real + " is not a folder");
    }
    if (accepted(real)) {
      return real;
    }
    String refusal = trust.refusal(real);
    if (refusal != null) {
      throw new IOException(refusal);
    }
    refusal = parentRefusal(absolute, trust);
    if (refusal == null && !real.equals(absolute)) {
      refusal = parentRefusal(real, trust);
    }
    if (refusal != null) {
      throw new ParentFolderException(refusal);
    }
    return real;
  }

  /**
   * Reports whether a name below a folder is a symbolic link or, on Windows, a junction. QLogg
   * deletes nothing by itself behind one: whoever can write the settings folder can put it there.
   *
   * @param base the folder, which can be reached through links itself
   * @param path a path below it
   * @return true when a name of {@code path} after {@code base} leads elsewhere
   * @throws IOException when a name does not exist or cannot be read
   */
  public static boolean passesLink(Path base, Path path) throws IOException {
    Path from = base.toAbsolutePath().normalize();
    Path at = from.toRealPath();
    for (Path name : from.relativize(path.toAbsolutePath().normalize())) {
      Path entry = at.resolve(name);
      at = entry.toRealPath();
      if (ReparsePoints.leadsAway(entry)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Checks the parent folders and links of a settings directory that need not exist yet, as {@link
   * #settingsDirectory} does.
   *
   * @param folder the directory as given
   * @return null when they pass or the directory is under one named to {@link #acceptUntrusted},
   *     else the reason
   * @throws IOException when the path text is rejected
   */
  public static String parentRefusal(Path folder) throws IOException {
    checkForm(folder.toString());
    Path absolute = folder.toAbsolutePath().normalize();
    if (accepted(namedPath(absolute))) {
      return null;
    }
    return parentRefusal(absolute, OsTraits.current().folderTrust());
  }

  private static String parentRefusal(Path path, FolderTrust trust) {
    if (PARENTS_TRUSTED.contains(path)) {
      return null;
    }
    String refusal = trust.ancestorRefusal(path);
    if (refusal == null) {
      PARENTS_TRUSTED.add(path);
    }
    return refusal;
  }

  /**
   * Returns a path with its existing part resolved to a real path and its missing names appended.
   */
  private static Path namedPath(Path absolute) throws IOException {
    Path existing = absolute;
    while (existing != null && !Files.exists(existing)) {
      existing = existing.getParent();
    }
    if (existing == null) {
      throw new IOException("No part of " + absolute + " exists");
    }
    return existing.toRealPath().resolve(existing.relativize(absolute));
  }

  /**
   * Makes {@link #settingsDirectory} skip the folder and parent checks for a folder and every
   * folder under it: a refused portable or {@code --settings} folder, or a folder with a refused
   * parent, runs with a WARN, and the subfolders it creates inherit the folder's access on Windows.
   * {@link SettingsLinks} still checks each folder a link passes through. A missing folder is named
   * by the real path of its nearest existing parent and the names below it.
   *
   * @param folder the folder
   * @throws IOException when no part of it exists
   */
  public static void acceptUntrusted(Path folder) throws IOException {
    ACCEPTED.add(namedPath(folder.toAbsolutePath().normalize()));
  }

  private static boolean accepted(Path real) {
    for (Path folder : ACCEPTED) {
      if (real.startsWith(folder)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Resolves a fixed file name inside a directory QLogg owns.
   *
   * @param base the directory
   * @param name a name matching {@code [A-Za-z0-9._-]+}
   * @return the file, which lies inside base
   * @throws IOException when the name is not a plain name or resolves outside base
   */
  public static Path child(Path base, String name) throws IOException {
    if (name == null
        || !CHILD_NAME.matcher(name).matches()
        || name.equals(".")
        || name.equals("..")) {
      throw new IOException("Not a plain file name");
    }
    Path normalized = base.toAbsolutePath().normalize();
    Path file = normalized.resolve(name).normalize();
    if (!file.startsWith(normalized) || file.equals(normalized)) {
      throw new IOException("File name resolves outside " + normalized);
    }
    return file;
  }

  private static void checkForm(String path) throws IOException {
    checkForm(path, OsTraits.current());
  }

  /**
   * Rejects an empty path, a NUL character, and a Windows device form where names open devices.
   *
   * @param path the path text
   * @param os the system the path is for
   * @throws PathFormException naming the reason
   */
  public static void checkForm(String path, OsTraits os) throws PathFormException {
    if (path == null || path.isEmpty()) {
      throw new PathFormException(PathFormException.Reason.EMPTY, "Empty path", null);
    }
    if (path.indexOf('\0') >= 0) {
      throw new PathFormException(
          PathFormException.Reason.NUL, "Path contains a NUL character", null);
    }
    if (os.deviceNames().opensDevice(path)) {
      throw new PathFormException(
          PathFormException.Reason.DEVICE, "Path names a Windows device", null);
    }
  }
}
