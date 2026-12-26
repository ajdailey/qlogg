package io.github.ajdailey.qlogg.core.util.os;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The folder checks on injected owners, permissions and ACLs, since a folder another account owns
 * cannot be made without root, and on real folders where the host has POSIX permissions.
 */
class FolderTrustTest {
  private static final Path FOLDER = Path.of("mock-settings");
  private static final UserPrincipal USER = principal("mock-user");
  private static final UserPrincipal OTHER = principal("mock-other");

  @TempDir Path temp;

  private static UserPrincipal principal(final String name) {
    return new UserPrincipal() {
      @Override
      public String getName() {
        return name;
      }
    };
  }

  private static AclEntry entry(
      UserPrincipal principal, Set<AclEntryPermission> permissions, AclEntryFlag... flags) {
    return AclEntry.newBuilder()
        .setType(AclEntryType.ALLOW)
        .setPrincipal(principal)
        .setPermissions(permissions)
        .setFlags(flags)
        .build();
  }

  @Test
  void eachSystemHasItsCheck() {
    assertSame(WindowsFolderTrust.INSTANCE, OsTraits.of("Windows 11").folderTrust());
    assertSame(PosixFolderTrust.INSTANCE, OsTraits.of("Mac OS X").folderTrust());
    assertSame(PosixFolderTrust.INSTANCE, OsTraits.of("Linux").folderTrust());
  }

  @Test
  void posixRefusesAnotherOwnerAndGroupOrOtherWrite() {
    Set<PosixFilePermission> owner = PosixFilePermissions.fromString("rwxr-xr-x");
    assertNull(PosixFolderTrust.refusal(FOLDER, USER, owner, USER));
    assertEquals(
        "mock-settings belongs to another account, mock-other",
        PosixFolderTrust.refusal(FOLDER, OTHER, owner, USER));
    assertEquals(
        "other accounts in its group can write mock-settings",
        PosixFolderTrust.refusal(FOLDER, USER, PosixFilePermissions.fromString("rwxrwx---"), USER));
    assertEquals(
        "every account can write mock-settings",
        PosixFolderTrust.refusal(FOLDER, USER, PosixFilePermissions.fromString("rwx----w-"), USER));
  }

  @Test
  void posixChecksARealFolderAndLink() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"));
    Path folder = Files.createDirectory(temp.resolve("folder"));
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"));
    assertNull(PosixFolderTrust.INSTANCE.refusal(folder));
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxrwxr-x"));
    assertEquals(
        "other accounts in its group can write " + folder,
        PosixFolderTrust.INSTANCE.refusal(folder));
    Path link = Files.createSymbolicLink(temp.resolve("link"), folder);
    assertNull(PosixFolderTrust.INSTANCE.linkRefusal(link));
    assertEquals(link + " is not a folder", PosixFolderTrust.INSTANCE.refusal(link));
  }

  @Test
  void windowsRefusesAnUntrustedOwnerOrWriter() {
    Set<UserPrincipal> trusted = Set.of(USER);
    Set<AclEntryPermission> all = EnumSet.allOf(AclEntryPermission.class);
    Set<AclEntryPermission> read =
        EnumSet.of(AclEntryPermission.READ_DATA, AclEntryPermission.READ_ATTRIBUTES);
    assertNull(WindowsFolderTrust.refusal(FOLDER, USER, List.of(entry(USER, all)), trusted, true));
    assertEquals(
        "mock-settings belongs to another account, mock-other",
        WindowsFolderTrust.refusal(FOLDER, OTHER, List.of(), trusted, true));
    assertEquals(
        "mock-other can write mock-settings",
        WindowsFolderTrust.refusal(
            FOLDER,
            USER,
            List.of(entry(USER, all), entry(OTHER, EnumSet.of(AclEntryPermission.APPEND_DATA))),
            trusted,
            true));
    assertNull(
        WindowsFolderTrust.refusal(FOLDER, USER, List.of(entry(OTHER, read)), trusted, true),
        "read access for another account");
    assertNull(
        WindowsFolderTrust.refusal(
            FOLDER, USER, List.of(entry(OTHER, all, AclEntryFlag.INHERIT_ONLY)), trusted, true),
        "an inherit-only entry");
  }

  /**
   * A user name that does not resolve skips the owner part; who else can write is still checked.
   */
  @Test
  void aLookupFailureChecksOnlyWhoElseCanWrite() {
    assertNull(
        PosixFolderTrust.refusal(
            FOLDER, OTHER, PosixFilePermissions.fromString("rwxr-xr-x"), null));
    assertEquals(
        "other accounts in its group can write mock-settings",
        PosixFolderTrust.refusal(
            FOLDER, OTHER, PosixFilePermissions.fromString("rwxrwx---"), null));
    assertNull(PosixFolderTrust.linkRefusal(FOLDER, OTHER, null));
    assertEquals(
        "mock-settings belongs to another account, mock-other",
        PosixFolderTrust.linkRefusal(FOLDER, OTHER, USER));
    Set<AclEntryPermission> all = EnumSet.allOf(AclEntryPermission.class);
    assertNull(
        WindowsFolderTrust.refusal(FOLDER, OTHER, List.of(entry(OTHER, all)), Set.of(), false));
    assertEquals(
        "mock-user can write mock-settings",
        WindowsFolderTrust.refusal(
            FOLDER, OTHER, List.of(entry(OTHER, all), entry(USER, all)), Set.of(), false));
  }

  @Test
  void theUserResolvesOnThisHost() {
    assertNull(OsTraits.current().folderTrust().userLookupFailure());
  }

  /** With {@code user.name} naming no account, a real folder is checked for others' write only. */
  @Test
  void anUnresolvedUserNameChecksARealFolderForWriteOnly() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"));
    Path folder = Files.createDirectory(temp.resolve("folder"));
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"));
    String user = System.getProperty("user.name");
    System.setProperty("user.name", "qlogg-mock-nobody");
    try {
      assertTrue(
          PosixFolderTrust.INSTANCE.userLookupFailure().contains("qlogg-mock-nobody"),
          PosixFolderTrust.INSTANCE.userLookupFailure());
      assertNull(PosixFolderTrust.INSTANCE.refusal(folder));
      Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx---rwx"));
      assertEquals("every account can write " + folder, PosixFolderTrust.INSTANCE.refusal(folder));
    } finally {
      System.setProperty("user.name", user);
    }
  }

  /**
   * A dangling link is read for itself, not its target: {@code Files.getFileStore} follows links
   * and fails on a missing target. Where the file store has no ACLs, as here off Windows, the check
   * then accepts the link.
   */
  @Test
  void aDanglingLinkIsCheckedWithoutItsTarget() throws Exception {
    Path link = temp.resolve("link");
    try {
      Files.createSymbolicLink(link, temp.resolve("missing").resolve("qlogg.conf"));
    } catch (java.io.IOException | UnsupportedOperationException e) {
      assumeTrue(false, "no symbolic links: " + e);
    }
    assumeTrue(!Files.getFileStore(temp).supportsFileAttributeView("acl"));
    assertNull(WindowsFolderTrust.INSTANCE.linkRefusal(link));
    assertNull(PosixFolderTrust.INSTANCE.linkRefusal(link));
  }
}
