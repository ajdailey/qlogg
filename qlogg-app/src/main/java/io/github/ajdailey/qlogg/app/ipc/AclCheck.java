package io.github.ajdailey.qlogg.app.ipc;

import io.github.ajdailey.qlogg.core.util.os.AclTrust;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.util.Set;

/**
 * Checks {@code instance.endpoint} on a file system with ACLs and no POSIX permissions (Windows).
 * The file must be owned by the user, and every allow entry that applies to the file itself must be
 * for the user or one of {@link AclTrust#profileAccounts}. Deny, audit and alarm entries and
 * inherit-only entries give no account a right on the file, so they are accepted for any account.
 */
final class AclCheck {
  private AclCheck() {}

  /**
   * Returns the accounts trusted besides the user.
   *
   * @param profile the user's profile directory, from {@code USERPROFILE}
   * @return as {@link AclTrust#profileAccounts}
   * @throws HandoffConfigurationException when its ACL cannot be read, naming the directory and the
   *     exception
   */
  static Set<UserPrincipal> trusted(Path profile) throws HandoffConfigurationException {
    try {
      return AclTrust.profileAccounts(profile);
    } catch (IOException e) {
      throw new HandoffConfigurationException(
          "the ACL of the profile directory " + profile + " cannot be read: " + e, e);
    }
  }

  /**
   * Checks the endpoint file.
   *
   * @param file the endpoint file
   * @param user the current user
   * @param trusted the user and {@link #trusted}
   * @return null when the file is the user's and open to no other account, else the reason
   * @throws IOException when the ACL cannot be read
   */
  static String refusal(Path file, UserPrincipal user, Set<UserPrincipal> trusted)
      throws IOException {
    AclFileAttributeView view =
        Files.getFileAttributeView(file, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    UserPrincipal owner = view.getOwner();
    if (!owner.equals(user)) {
      return "the endpoint file belongs to " + owner.getName() + ", not the user";
    }
    for (AclEntry entry : view.getAcl()) {
      if (AclTrust.applies(entry) && !trusted.contains(entry.principal())) {
        return "the endpoint file is open to " + entry.principal().getName();
      }
    }
    return null;
  }
}
