package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

/**
 * The accounts an ACL check trusts on a file system with ACLs and no POSIX permissions (Windows):
 * the owner of the user's profile directory and every account its allow entries give a right in
 * {@link #WRITE}. On a default profile those are the user, {@code SYSTEM} and {@code
 * Administrators}, whose names Windows localizes, so they are not looked up by name. Callers pass
 * the profile from {@code USERPROFILE}, not {@code user.home}, which a launcher or test can set to
 * any directory.
 */
public final class AclTrust {
  /** Rights that make an account a writer of a file or folder. */
  public static final Set<AclEntryPermission> WRITE =
      Collections.unmodifiableSet(
          EnumSet.of(
              AclEntryPermission.WRITE_DATA,
              AclEntryPermission.APPEND_DATA,
              AclEntryPermission.DELETE,
              AclEntryPermission.DELETE_CHILD,
              AclEntryPermission.WRITE_ACL,
              AclEntryPermission.WRITE_OWNER));

  private AclTrust() {}

  /**
   * Returns the profile directory's owner and writers.
   *
   * @param profile the user's profile directory
   * @return a new set the caller may add to
   * @throws IOException when the profile's ACL cannot be read
   */
  public static Set<UserPrincipal> profileAccounts(Path profile) throws IOException {
    AclFileAttributeView view = Files.getFileAttributeView(profile, AclFileAttributeView.class);
    if (view == null) {
      throw new IOException("no ACL view");
    }
    Set<UserPrincipal> accounts = new HashSet<UserPrincipal>();
    for (AclEntry entry : view.getAcl()) {
      if (writes(entry)) {
        accounts.add(entry.principal());
      }
    }
    accounts.add(view.getOwner());
    return accounts;
  }

  /**
   * Returns an account's name for a message. A well-known group with an empty domain, such as
   * {@code \Everyone}, comes back without its leading backslash.
   *
   * @param account the account
   * @return the name
   */
  public static String accountName(UserPrincipal account) {
    String name = account.getName();
    return name.startsWith("\\") ? name.substring(1) : name;
  }

  /**
   * Reports whether an entry is an allow entry that applies to the object itself; deny, audit and
   * alarm entries and inherit-only entries give no account a right on it.
   *
   * @param entry the entry
   * @return true for an allow entry that is not inherit-only
   */
  public static boolean applies(AclEntry entry) {
    return entry.type() == AclEntryType.ALLOW && !entry.flags().contains(AclEntryFlag.INHERIT_ONLY);
  }

  /**
   * Reports whether an entry gives its account a right in {@link #WRITE} on the object itself.
   *
   * @param entry the entry
   * @return true when it {@linkplain #applies applies} and holds a write right
   */
  public static boolean writes(AclEntry entry) {
    return applies(entry) && !Collections.disjoint(entry.permissions(), WRITE);
  }
}
