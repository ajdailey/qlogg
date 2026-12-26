package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * {@link FolderTrust} on Windows: the owner of a folder or link, and every account an allow entry
 * on the folder gives a right in {@link AclTrust#WRITE}, must be the user or one of {@link
 * AclTrust#profileAccounts}. When the user name or {@code USERPROFILE} does not resolve, the owner
 * is not checked and is trusted with whichever of those accounts resolved. A folder on a file
 * system without ACLs, such as FAT, is accepted.
 */
final class WindowsFolderTrust implements FolderTrust {
  static final WindowsFolderTrust INSTANCE = new WindowsFolderTrust();

  private WindowsFolderTrust() {}

  @Override
  public String refusal(Path folder) {
    return check(folder, true);
  }

  @Override
  public String linkRefusal(Path link) {
    return check(link, false);
  }

  @Override
  public String userLookupFailure() {
    try {
      trusted(FileSystems.getDefault());
      return null;
    } catch (IOException e) {
      return e.getMessage();
    }
  }

  private static String check(Path path, boolean folder) {
    UserPrincipal owner;
    List<AclEntry> acl;
    try {
      if (!Files.getFileStore(storeOf(path, folder))
          .supportsFileAttributeView(AclFileAttributeView.class)) {
        return null;
      }
      AclFileAttributeView view =
          Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
      if (view == null) {
        return null;
      }
      owner = view.getOwner();
      acl = folder ? view.getAcl() : List.<AclEntry>of();
    } catch (IOException e) {
      return "the owner and ACL of " + path + " cannot be read: " + e.getMessage();
    }
    Set<UserPrincipal> trusted;
    boolean resolved;
    try {
      trusted = trusted(path.getFileSystem());
      resolved = true;
    } catch (IOException e) {
      trusted = resolvable(path.getFileSystem());
      resolved = false;
    }
    return refusal(path, owner, acl, trusted, resolved);
  }

  /**
   * Returns a path whose file store is the entry's own: a link's folder, since {@code
   * Files.getFileStore} follows a link and fails when its target is missing.
   */
  private static Path storeOf(Path path, boolean folder) {
    Path parent = path.toAbsolutePath().getParent();
    return folder || parent == null ? path : parent;
  }

  /**
   * Checks an owner and ACL.
   *
   * @param path the folder or link, for the reason
   * @param owner its owner
   * @param acl its entries; empty for a link
   * @param trusted the accounts that may own or write it
   * @param resolved false when the user or profile accounts did not resolve: the owner is then not
   *     checked and is trusted as a writer
   * @return null when trusted, else the reason
   */
  static String refusal(
      Path path,
      UserPrincipal owner,
      List<AclEntry> acl,
      Set<UserPrincipal> trusted,
      boolean resolved) {
    Set<UserPrincipal> writers = new HashSet<UserPrincipal>(trusted);
    if (!resolved) {
      writers.add(owner);
    } else if (!trusted.contains(owner)) {
      return path + " belongs to another account, " + owner.getName();
    }
    for (AclEntry entry : acl) {
      if (AclTrust.writes(entry) && !writers.contains(entry.principal())) {
        return entry.principal().getName() + " can write " + path;
      }
    }
    return null;
  }

  /** The user and the profile accounts; throws naming the first that does not resolve. */
  private static Set<UserPrincipal> trusted(FileSystem system) throws IOException {
    Path profile = EnvPaths.absolute(System.getenv("USERPROFILE"));
    if (profile == null) {
      throw new IOException("USERPROFILE is not an absolute path");
    }
    Set<UserPrincipal> trusted;
    try {
      trusted = AclTrust.profileAccounts(profile);
    } catch (IOException e) {
      throw new IOException(
          "the ACL of the profile directory " + profile + " cannot be read: " + e);
    }
    String name = System.getProperty("user.name");
    try {
      trusted.add(Accounts.user(system, name));
    } catch (IOException e) {
      throw new IOException("the user name " + name + " does not resolve: " + e);
    }
    return trusted;
  }

  /** Whichever of the user and the profile accounts resolve. */
  private static Set<UserPrincipal> resolvable(FileSystem system) {
    Set<UserPrincipal> accounts = new HashSet<UserPrincipal>();
    Path profile = EnvPaths.absolute(System.getenv("USERPROFILE"));
    if (profile != null) {
      try {
        accounts.addAll(AclTrust.profileAccounts(profile));
      } catch (IOException e) {
        // The folder's owner is trusted instead.
      }
    }
    try {
      accounts.add(Accounts.user(system, System.getProperty("user.name")));
    } catch (IOException e) {
      // As above.
    }
    return accounts;
  }
}
