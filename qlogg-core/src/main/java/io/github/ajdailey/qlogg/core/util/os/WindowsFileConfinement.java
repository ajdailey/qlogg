package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Windows: WebView2 keeps a user data folder, written as the unelevated user. */
final class WindowsFileConfinement implements FileConfinement {
  /** The rights an existing entry must hold for the user to write the folder. */
  private static final Set<AclEntryPermission> WRITES =
      EnumSet.of(AclEntryPermission.WRITE_DATA, AclEntryPermission.ADD_SUBDIRECTORY);

  /** The flags that pass an entry to every file and folder inside. */
  private static final Set<AclEntryFlag> INHERIT =
      EnumSet.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT);

  @Override
  public void confineHome(boolean perUser, Path settings) {}

  @Override
  public boolean placeBrowserData(BrowserData data) {
    try {
      Path folder = data.folder();
      System.setProperty(EDGE_DATA_DIR, folder.toString());
      if (grant(folder, System.getProperty("user.name"))) {
        data.cleared(folder);
      }
      return true;
    } catch (IOException | UnsupportedOperationException | SecurityException e) {
      data.failed(e.toString());
      return false;
    }
  }

  @Override
  public boolean embedsGuide(boolean perUser) {
    return true;
  }

  /**
   * Gives a user full access to a folder, inherited by everything inside. When the folder lacks an
   * ALLOW entry for the user holding write data, add-subdirectory and both inherit flags, or a
   * directory directly inside lacks an ALLOW entry (inherited or not) for the user holding write
   * data and add-subdirectory, deletes everything inside the folder and adds the entry after the
   * leading DENY entries if it is missing. Windows does not pass a new inheritable entry to
   * existing children, so WebView2 recreates its files under the folder's entry. A file system
   * without ACLs leaves the folder as it is.
   *
   * <p>A DENY entry on the folder naming the user that covers write data or add-subdirectory fails
   * the grant before anything is deleted, and stays in place. DENY entries for a group (Everyone,
   * Users) are not checked: Java cannot test the process token's group membership.
   *
   * @param folder the folder
   * @param name the user's account name, as in {@code user.name}; resolved through {@link
   *     Accounts#user}, never taken from the folder's owner, which is {@code
   *     BUILTIN\Administrators} for a folder an elevated process created
   * @return true when at least one entry inside the folder was deleted
   * @throws IOException when the folder is a link, the name does not resolve, a DENY entry names
   *     the user, an entry inside cannot be deleted, or an ACL cannot be read or written
   */
  static boolean grant(Path folder, String name) throws IOException {
    AclFileAttributeView view = Files.getFileAttributeView(folder, AclFileAttributeView.class);
    if (view == null) {
      return false;
    }
    refuseLink(
        folder, Files.readAttributes(folder, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS));
    UserPrincipal user = Accounts.user(folder.getFileSystem(), name);
    List<AclEntry> acl = new ArrayList<AclEntry>(view.getAcl());
    for (AclEntry entry : acl) {
      if (entry.type() == AclEntryType.DENY
          && entry.principal().equals(user)
          && (entry.permissions().contains(AclEntryPermission.WRITE_DATA)
              || entry.permissions().contains(AclEntryPermission.ADD_SUBDIRECTORY))) {
        throw new IOException(
            folder + ": a DENY entry stops " + AclTrust.accountName(user) + " writing it");
      }
    }
    boolean granted = false;
    for (AclEntry entry : acl) {
      if (allowsWrites(entry, user) && entry.flags().containsAll(INHERIT)) {
        granted = true;
      }
    }
    if (granted && childrenWritable(folder, user)) {
      return false;
    }
    boolean cleared = clear(folder);
    if (granted) {
      return cleared;
    }
    int at = 0;
    while (at < acl.size() && acl.get(at).type() == AclEntryType.DENY) {
      at++;
    }
    acl.add(
        at,
        AclEntry.newBuilder()
            .setType(AclEntryType.ALLOW)
            .setPrincipal(user)
            .setPermissions(EnumSet.allOf(AclEntryPermission.class))
            .setFlags(INHERIT)
            .build());
    view.setAcl(acl);
    return cleared;
  }

  /** Fails for a symbolic link or a junction, whose target is not the browser's to change. */
  private static void refuseLink(Path folder, BasicFileAttributes attributes) throws IOException {
    if (attributes.isSymbolicLink() || (attributes.isOther() && ReparsePoints.leadsAway(folder))) {
      throw new IOException(folder + " is a link");
    }
  }

  private static boolean allowsWrites(AclEntry entry, UserPrincipal user) {
    return entry.type() == AclEntryType.ALLOW
        && entry.principal().equals(user)
        && entry.permissions().containsAll(WRITES);
  }

  /**
   * Reports whether every directory directly inside a folder holds an ALLOW entry for the user with
   * write data and add-subdirectory. A directory without an ACL view counts as writable.
   */
  private static boolean childrenWritable(Path folder, UserPrincipal user) throws IOException {
    try (DirectoryStream<Path> children = Files.newDirectoryStream(folder)) {
      for (Path child : children) {
        if (!Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
          continue;
        }
        AclFileAttributeView view =
            Files.getFileAttributeView(
                child, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
          continue;
        }
        boolean writable = false;
        for (AclEntry entry : view.getAcl()) {
          if (allowsWrites(entry, user)) {
            writable = true;
          }
        }
        if (!writable) {
          return false;
        }
      }
    } catch (DirectoryIteratorException e) {
      throw e.getCause();
    }
    return true;
  }

  /**
   * Deletes everything inside a folder, children before parents, keeping the folder. Links are
   * deleted, never followed: a junction reports itself as a directory, so it is deleted before the
   * walk would enter it. A folder that is itself a link is refused.
   *
   * @param folder the folder
   * @return true when at least one entry was deleted
   * @throws IOException when the folder is a link, or an entry cannot be read or deleted
   */
  private static boolean clear(final Path folder) throws IOException {
    final boolean[] deleted = new boolean[1];
    Files.walkFileTree(
        folder,
        new SimpleFileVisitor<Path>() {
          @Override
          public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
              throws IOException {
            if (dir.equals(folder)) {
              refuseLink(folder, attrs);
              return FileVisitResult.CONTINUE;
            }
            if (attrs.isOther() && ReparsePoints.leadsAway(dir)) {
              Files.delete(dir);
              deleted[0] = true;
              return FileVisitResult.SKIP_SUBTREE;
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
              throws IOException {
            if (file.equals(folder)) {
              refuseLink(folder, attrs);
            }
            Files.delete(file);
            deleted[0] = true;
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult postVisitDirectory(Path dir, IOException failure)
              throws IOException {
            if (failure != null) {
              throw failure;
            }
            if (!dir.equals(folder)) {
              Files.delete(dir);
              deleted[0] = true;
            }
            return FileVisitResult.CONTINUE;
          }
        });
    return deleted[0];
  }
}
