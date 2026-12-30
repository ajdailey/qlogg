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
import java.util.Map;
import java.util.Set;

/**
 * {@link FolderTrust} on Linux and macOS: a folder must be owned by the user and have no group or
 * other write permission; a link must be owned by the user. A parent folder ({@link
 * #ancestorRefusal}) and a link above the settings folder may also be owned by root (uid 0), and a
 * parent with group or other write passes when its sticky bit is set and the next entry is owned by
 * the user or root, since only that owner can then rename it.
 *
 * <p>Group write is trusted where the folder's group has the user's name, as the private group
 * Ubuntu and other Linux systems give each user, whose default umask 002 makes the user's folders
 * group-writable. The group is trusted by name; its members are not checked. The user is {@code
 * user.name}; when it does not resolve, the owner is not checked and group write is never trusted.
 *
 * <p>ACLs are not read. On Linux the mode shows an ACL's mask as the group permissions, so write
 * access an ACL grants is refused as group write, except in a folder whose group has the user's
 * name. On macOS the mode does not show it.
 */
final class PosixFolderTrust implements FolderTrust {
  static final PosixFolderTrust INSTANCE = new PosixFolderTrust();

  /** The attributes {@link #ancestorRefusal} reads. */
  private static final String UNIX = "unix:owner,group,uid,mode";

  private static final int STICKY = 01000;
  private static final int GROUP_WRITE = 020;
  private static final int OTHER_WRITE = 02;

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
        folder,
        attributes.owner(),
        attributes.group(),
        attributes.permissions(),
        user(folder.getFileSystem()));
  }

  @Override
  public String ancestorRefusal(Path path) {
    final UserPrincipal me = user(path.getFileSystem());
    return AncestorWalk.refusal(
        path,
        new AncestorWalk.Checks() {
          @Override
          public String parentRefusal(Path parent, Path child, boolean childExists) {
            Map<String, Object> folder;
            Map<String, Object> entry = null;
            Path reading = parent;
            try {
              folder = Files.readAttributes(parent, UNIX, LinkOption.NOFOLLOW_LINKS);
              if (childExists) {
                reading = child;
                entry = Files.readAttributes(child, UNIX, LinkOption.NOFOLLOW_LINKS);
              }
            } catch (IOException e) {
              return "the owner and permissions of "
                  + reading
                  + " cannot be read: "
                  + e.getMessage();
            } catch (UnsupportedOperationException | IllegalArgumentException e) {
              return null;
            }
            return PosixFolderTrust.parentRefusal(
                parent,
                Owner.of(folder),
                (UserPrincipal) folder.get("group"),
                (Integer) folder.get("mode"),
                entry == null ? null : Owner.of(entry),
                me);
          }

          @Override
          public String linkRefusal(Path link) {
            Map<String, Object> attributes;
            try {
              attributes = Files.readAttributes(link, UNIX, LinkOption.NOFOLLOW_LINKS);
            } catch (IOException e) {
              return "the owner of the link " + link + " cannot be read: " + e.getMessage();
            } catch (UnsupportedOperationException | IllegalArgumentException e) {
              return null;
            }
            Owner owner = Owner.of(attributes);
            return owner.trusted(me)
                ? null
                : "the link "
                    + link
                    + " belongs to another account, "
                    + owner.principal().getName();
          }
        });
  }

  /**
   * An owner as the {@code unix} attribute view gives it.
   *
   * @param principal the owner
   * @param uid its user id
   */
  record Owner(UserPrincipal principal, int uid) {
    static Owner of(Map<String, Object> attributes) {
      return new Owner((UserPrincipal) attributes.get("owner"), (Integer) attributes.get("uid"));
    }

    /** True for root or the user; any owner when the user does not resolve. */
    boolean trusted(UserPrincipal me) {
      return uid == 0 || me == null || principal.equals(me);
    }
  }

  /**
   * Checks a parent folder's attributes.
   *
   * @param parent the folder, for the reason
   * @param owner its owner
   * @param group its group
   * @param mode its {@code st_mode}
   * @param child the owner of the next entry; null when it is missing
   * @param me the current user; null when the name does not resolve, which accepts any owner and
   *     trusts no group
   * @return null when trusted, else the reason
   */
  static String parentRefusal(
      Path parent, Owner owner, UserPrincipal group, int mode, Owner child, UserPrincipal me) {
    if (!owner.trusted(me)) {
      return "the parent folder "
          + parent
          + " belongs to another account, "
          + owner.principal().getName();
    }
    boolean otherWrite = (mode & OTHER_WRITE) != 0;
    if (!otherWrite && ((mode & GROUP_WRITE) == 0 || ownGroup(group, me))) {
      return null;
    }
    if ((mode & STICKY) != 0 && (child == null || child.trusted(me))) {
      return null;
    }
    return (otherWrite ? "every account" : "other accounts in its group")
        + " can rename entries in the parent folder "
        + parent;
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
   * @param group its group
   * @param permissions its permissions
   * @param me the current user; null when the name does not resolve, which skips the owner check
   *     and trusts no group
   * @return null when trusted, else the reason
   */
  static String refusal(
      Path folder,
      UserPrincipal owner,
      UserPrincipal group,
      Set<PosixFilePermission> permissions,
      UserPrincipal me) {
    if (me != null && !owner.equals(me)) {
      return ownedBy(folder, owner);
    }
    if (permissions.contains(PosixFilePermission.OTHERS_WRITE)) {
      return "every account can write " + folder;
    }
    if (permissions.contains(PosixFilePermission.GROUP_WRITE) && !ownGroup(group, me)) {
      return "other accounts in its group can write " + folder;
    }
    return null;
  }

  /** True when a group has the user's name; false when the user does not resolve. */
  private static boolean ownGroup(UserPrincipal group, UserPrincipal me) {
    return me != null && group != null && group.getName().equals(me.getName());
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
