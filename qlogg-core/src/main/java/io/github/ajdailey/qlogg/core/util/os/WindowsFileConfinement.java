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
      grant(folder, System.getProperty("user.name"));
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
   * Gives a user full access to a folder, inherited by everything inside: adds one ALLOW entry
   * after the leading DENY entries, unless an ALLOW entry for the user already holds write data,
   * add-subdirectory and both inherit flags. A file system without ACLs leaves the folder as it is.
   *
   * @param folder the folder
   * @param name the user's account name, as in {@code user.name}; resolved through {@link
   *     Accounts#user}, never taken from the folder's owner, which is {@code
   *     BUILTIN\Administrators} for a folder an elevated process created
   * @throws IOException when the name does not resolve or the ACL cannot be read or written
   */
  static void grant(Path folder, String name) throws IOException {
    AclFileAttributeView view = Files.getFileAttributeView(folder, AclFileAttributeView.class);
    if (view == null) {
      return;
    }
    UserPrincipal user = Accounts.user(folder.getFileSystem(), name);
    List<AclEntry> acl = new ArrayList<AclEntry>(view.getAcl());
    for (AclEntry entry : acl) {
      if (entry.type() == AclEntryType.ALLOW
          && entry.principal().equals(user)
          && entry.permissions().containsAll(WRITES)
          && entry.flags().containsAll(INHERIT)) {
        return;
      }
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
  }
}
