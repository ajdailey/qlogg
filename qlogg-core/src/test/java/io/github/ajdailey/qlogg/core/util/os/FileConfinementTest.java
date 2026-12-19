package io.github.ajdailey.qlogg.core.util.os;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class FileConfinementTest {
  @TempDir Path temp;

  /** Fails the test on any call. */
  private static final class Untouched implements FileConfinement.BrowserData {
    @Override
    public Path folder() {
      throw new AssertionError("folder() called");
    }

    @Override
    public void failed(String reason) {
      throw new AssertionError("failed() called: " + reason);
    }
  }

  @Test
  void linuxAndMacPlaceNoBrowserData() {
    assertTrue(OsTraits.of("Linux").confinement().placeBrowserData(new Untouched()));
    assertTrue(OsTraits.of("Mac OS X").confinement().placeBrowserData(new Untouched()));
  }

  /**
   * A folder with inheritance removed and the user at read and execute, as under a protected
   * installation folder, gets one full-access entry for the user and becomes writable; a second
   * call leaves the ACL unchanged. CI runners are elevated, so the folder's owner is not the user.
   */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void windowsGrantsTheUserTheDataFolderOnce() throws Exception {
    final Path folder = Files.createDirectories(temp.resolve("settings").resolve("webview2"));
    AclFileAttributeView view = Files.getFileAttributeView(folder, AclFileAttributeView.class);
    UserPrincipal user = Accounts.user(folder.getFileSystem(), System.getProperty("user.name"));
    try {
      view.setAcl(
          List.of(
              AclEntry.newBuilder()
                  .setType(AclEntryType.ALLOW)
                  .setPrincipal(user)
                  .setPermissions(
                      AclEntryPermission.READ_DATA,
                      AclEntryPermission.READ_ATTRIBUTES,
                      AclEntryPermission.READ_NAMED_ATTRS,
                      AclEntryPermission.READ_ACL,
                      AclEntryPermission.EXECUTE,
                      AclEntryPermission.SYNCHRONIZE)
                  .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                  .build()));
      assertThrows(
          AccessDeniedException.class,
          new Executable() {
            @Override
            public void execute() throws IOException {
              Files.createFile(folder.resolve("before.txt"));
            }
          });
      final List<String> failures = new ArrayList<String>();
      FileConfinement.BrowserData data =
          new FileConfinement.BrowserData() {
            @Override
            public Path folder() {
              return folder;
            }

            @Override
            public void failed(String reason) {
              failures.add(reason);
            }
          };
      FileConfinement windows = OsTraits.of("Windows 11").confinement();
      assertTrue(windows.placeBrowserData(data), failures.toString());
      Files.writeString(
          Files.createDirectories(folder.resolve("EBWebView")).resolve("after.txt"), "mock");
      List<AclEntry> granted = view.getAcl();
      assertEquals(1, writeEntries(granted, user), granted.toString());

      assertTrue(windows.placeBrowserData(data), failures.toString());
      assertEquals(granted, view.getAcl());
      assertEquals(List.of(), failures);
    } finally {
      view.setAcl(
          List.of(
              AclEntry.newBuilder()
                  .setType(AclEntryType.ALLOW)
                  .setPrincipal(user)
                  .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                  .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                  .build()));
    }
  }

  private static int writeEntries(List<AclEntry> acl, UserPrincipal user) {
    int count = 0;
    for (AclEntry entry : acl) {
      if (entry.type() == AclEntryType.ALLOW
          && entry.principal().equals(user)
          && entry.permissions().contains(AclEntryPermission.WRITE_DATA)) {
        count++;
      }
    }
    return count;
  }
}
