package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.Set;

/**
 * {@link FolderTrust} on Linux and macOS: a folder must be owned by the user and have no group or
 * other write permission; a link must be owned by the user. The user is {@code user.name}; when it
 * does not resolve, only the group and other write permissions are checked.
 */
final class PosixFolderTrust implements FolderTrust {
  static final PosixFolderTrust INSTANCE = new PosixFolderTrust();

  private PosixFolderTrust() {}

  @Override
  public String refusal(Path folder) {
    PosixFileAttributes attributes;
    try {
      attributes =
          Files.readAttributes(folder, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    } catch (IOException e) {
      return "the owner and permissions of " + folder + " cannot be read: " + e.getMessage();
    } catch (UnsupportedOperationException e) {
      return null;
    }
    if (!attributes.isDirectory()) {
      return folder + " is not a folder";
    }
    return refusal(
        folder, attributes.owner(), attributes.permissions(), user(folder.getFileSystem()));
  }

  @Override
  public String linkRefusal(Path link) {
    PosixFileAttributes attributes;
    try {
      attributes = Files.readAttributes(link, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    } catch (IOException e) {
      return "the owner of " + link + " cannot be read: " + e.getMessage();
    } catch (UnsupportedOperationException e) {
      return null;
    }
    return linkRefusal(link, attributes.owner(), user(link.getFileSystem()));
  }

  @Override
  public String userLookupFailure() {
    try {
      lookup(FileSystems.getDefault());
      return null;
    } catch (IOException e) {
      return "the user name " + System.getProperty("user.name") + " does not resolve: " + e;
    }
  }

  /**
   * Checks a folder's attributes.
   *
   * @param folder the folder, for the reason
   * @param owner its owner
   * @param permissions its permissions
   * @param me the current user; null when the name does not resolve, which skips the owner check
   * @return null when trusted, else the reason
   */
  static String refusal(
      Path folder, UserPrincipal owner, Set<PosixFilePermission> permissions, UserPrincipal me) {
    if (me != null && !owner.equals(me)) {
      return ownedBy(folder, owner);
    }
    if (permissions.contains(PosixFilePermission.OTHERS_WRITE)) {
      return "every account can write " + folder;
    }
    if (permissions.contains(PosixFilePermission.GROUP_WRITE)) {
      return "other accounts in its group can write " + folder;
    }
    return null;
  }

  /**
   * Checks a link's owner.
   *
   * @param link the link, for the reason
   * @param owner its owner
   * @param me the current user; null when the name does not resolve, which accepts any owner
   * @return null when trusted, else the reason
   */
  static String linkRefusal(Path link, UserPrincipal owner, UserPrincipal me) {
    return me == null || owner.equals(me) ? null : ownedBy(link, owner);
  }

  private static String ownedBy(Path path, UserPrincipal owner) {
    return path + " belongs to another account, " + owner.getName();
  }

  /** Returns the current user, or null when the name does not resolve. */
  private static UserPrincipal user(FileSystem system) {
    try {
      return lookup(system);
    } catch (IOException e) {
      return null;
    }
  }

  private static UserPrincipal lookup(FileSystem system) throws IOException {
    return system
        .getUserPrincipalLookupService()
        .lookupPrincipalByName(System.getProperty("user.name"));
  }
}
