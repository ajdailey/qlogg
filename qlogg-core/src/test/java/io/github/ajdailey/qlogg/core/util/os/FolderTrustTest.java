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
import java.nio.file.attribute.PosixFileAttributes;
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
  private static final UserPrincipal STAFF = principal("mock-staff");
  private static final UserPrincipal OWN_GROUP = principal("mock-user");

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
    assertNull(PosixFolderTrust.refusal(FOLDER, USER, STAFF, owner, USER));
    assertEquals(
        "mock-settings belongs to another account, mock-other",
        PosixFolderTrust.refusal(FOLDER, OTHER, STAFF, owner, USER));
    assertEquals(
        "other accounts in its group can write mock-settings",
        PosixFolderTrust.refusal(
            FOLDER, USER, STAFF, PosixFilePermissions.fromString("rwxrwx---"), USER));
    assertEquals(
        "every account can write mock-settings",
        PosixFolderTrust.refusal(
            FOLDER, USER, STAFF, PosixFilePermissions.fromString("rwx----w-"), USER));
  }

  @Test
  void posixChecksARealFolderAndLink() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"));
    Path folder = Files.createDirectory(temp.resolve("folder"));
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"));
    assertNull(PosixFolderTrust.INSTANCE.refusal(folder));
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxrwxr-x"));
    ForeignGroup.apply(folder);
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

  /** Windows names a well-known group with an empty domain {@code \Everyone}. */
  @Test
  void windowsNamesAWellKnownGroupWithoutTheBackslash() {
    UserPrincipal everyone = principal("\\Everyone");
    assertEquals(
        "Everyone can write mock-settings",
        WindowsFolderTrust.refusal(
            FOLDER,
            USER,
            List.of(entry(everyone, EnumSet.of(AclEntryPermission.WRITE_DATA))),
            Set.of(USER),
            true));
    assertEquals(
        "mock-settings belongs to another account, Everyone",
        WindowsFolderTrust.refusal(FOLDER, everyone, List.of(), Set.of(USER), true));
    Path child = Path.of("mock-settings", "child");
    assertEquals(
        "Everyone can rename entries in the parent folder mock-settings",
        WindowsFolderTrust.parentRefusal(
            FOLDER,
            USER,
            List.of(entry(everyone, EnumSet.of(AclEntryPermission.DELETE_CHILD))),
            child,
            List.of(),
            Set.of(USER),
            true));
    assertEquals(
        "Everyone can rename " + child,
        WindowsFolderTrust.parentRefusal(
            FOLDER,
            USER,
            List.of(),
            child,
            List.of(entry(everyone, EnumSet.of(AclEntryPermission.DELETE))),
            Set.of(USER),
            true));
    assertEquals(
        "the parent folder mock-settings belongs to another account, Everyone",
        WindowsFolderTrust.parentRefusal(
            FOLDER, everyone, List.of(), child, List.of(), Set.of(USER), true));
    assertEquals("MOCK\\mock-user", AclTrust.accountName(principal("MOCK\\mock-user")));
  }

  /**
   * A user name that does not resolve skips the owner part; who else can write is still checked.
   */
  @Test
  void aLookupFailureChecksOnlyWhoElseCanWrite() {
    assertNull(
        PosixFolderTrust.refusal(
            FOLDER, OTHER, STAFF, PosixFilePermissions.fromString("rwxr-xr-x"), null));
    assertEquals(
        "other accounts in its group can write mock-settings",
        PosixFolderTrust.refusal(
            FOLDER, OTHER, STAFF, PosixFilePermissions.fromString("rwxrwx---"), null));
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

  @Test
  void posixParentRefusesAnotherOwnerAndRenameByOthersUnlessSticky() {
    PosixFolderTrust.Owner user = new PosixFolderTrust.Owner(USER, 1000);
    PosixFolderTrust.Owner root = new PosixFolderTrust.Owner(principal("root"), 0);
    PosixFolderTrust.Owner other = new PosixFolderTrust.Owner(OTHER, 1001);
    assertNull(PosixFolderTrust.parentRefusal(FOLDER, root, STAFF, 0755, user, USER));
    assertNull(PosixFolderTrust.parentRefusal(FOLDER, user, STAFF, 0700, null, USER));
    assertEquals(
        "the parent folder mock-settings belongs to another account, mock-other",
        PosixFolderTrust.parentRefusal(FOLDER, other, STAFF, 0755, user, USER));
    assertEquals(
        "every account can rename entries in the parent folder mock-settings",
        PosixFolderTrust.parentRefusal(FOLDER, root, STAFF, 0777, user, USER));
    assertEquals(
        "other accounts in its group can rename entries in the parent folder mock-settings",
        PosixFolderTrust.parentRefusal(FOLDER, user, STAFF, 0770, null, USER));
    assertNull(PosixFolderTrust.parentRefusal(FOLDER, root, STAFF, 01777, user, USER));
    assertNull(PosixFolderTrust.parentRefusal(FOLDER, root, STAFF, 01777, root, USER));
    assertNull(PosixFolderTrust.parentRefusal(FOLDER, root, STAFF, 01777, null, USER));
    assertEquals(
        "every account can rename entries in the parent folder mock-settings",
        PosixFolderTrust.parentRefusal(FOLDER, root, STAFF, 01777, other, USER));
    assertNull(PosixFolderTrust.parentRefusal(FOLDER, other, STAFF, 0755, other, null));
  }

  @Test
  void windowsParentRefusesOnlyRenameRightsAndAnUntrustedOwner() {
    UserPrincipal everyone = principal("mock-authenticated");
    Path child = Path.of("mock-settings", "child");
    Set<UserPrincipal> trusted = Set.of(USER);
    // A drive root: others may create folders, which replaces no entry.
    List<AclEntry> root =
        List.of(
            entry(everyone, EnumSet.of(AclEntryPermission.APPEND_DATA)),
            entry(everyone, EnumSet.allOf(AclEntryPermission.class), AclEntryFlag.INHERIT_ONLY));
    assertNull(
        WindowsFolderTrust.parentRefusal(FOLDER, USER, root, child, List.of(), trusted, true));
    for (AclEntryPermission right : WindowsFolderTrust.RENAME) {
      assertEquals(
          "mock-authenticated can rename entries in the parent folder mock-settings",
          WindowsFolderTrust.parentRefusal(
              FOLDER,
              USER,
              List.of(entry(everyone, EnumSet.of(right))),
              child,
              List.of(),
              trusted,
              true));
    }
    assertEquals(
        "mock-authenticated can rename " + child,
        WindowsFolderTrust.parentRefusal(
            FOLDER,
            USER,
            List.of(),
            child,
            List.of(entry(everyone, EnumSet.of(AclEntryPermission.DELETE))),
            trusted,
            true));
    assertEquals(
        "the parent folder mock-settings belongs to another account, mock-other",
        WindowsFolderTrust.parentRefusal(
            FOLDER, OTHER, List.of(), child, List.of(), trusted, true));
    assertNull(
        WindowsFolderTrust.parentRefusal(
            FOLDER, OTHER, List.of(), child, List.of(), trusted, false));
  }

  /** Runs chmod, which sets the sticky bit that {@code setPosixFilePermissions} cannot. */
  private static void chmod(String mode, Path path) throws Exception {
    Process chmod = new ProcessBuilder("chmod", mode, path.toString()).inheritIO().start();
    assumeTrue(chmod.waitFor() == 0, "chmod failed");
  }

  @Test
  void posixWalksTheRealParentsAndLinksOfAPath() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX");
    FolderTrust trust = OsTraits.current().folderTrust();
    Path own = Files.createDirectory(temp.resolve("own"));
    Files.setPosixFilePermissions(own, PosixFilePermissions.fromString("rwx------"));
    assertNull(trust.ancestorRefusal(own.resolve("settings")));
    assertNull(trust.ancestorRefusal(own.resolve("missing").resolve("settings")));

    Path shared = Files.createDirectory(temp.resolve("shared"));
    chmod("777", shared);
    Path settings = Files.createDirectory(shared.resolve("settings"));
    assertEquals(
        "every account can rename entries in the parent folder " + shared.toRealPath(),
        trust.ancestorRefusal(settings));
    assertEquals(
        "every account can rename entries in the parent folder " + shared.toRealPath(),
        trust.ancestorRefusal(shared.resolve("missing")));

    chmod("1777", shared);
    assertNull(trust.ancestorRefusal(settings));

    chmod("777", shared);
    Path link = own.resolve("link");
    try {
      Files.createSymbolicLink(link, settings);
    } catch (UnsupportedOperationException e) {
      assumeTrue(false, "no symbolic links: " + e);
    }
    assertEquals(
        "every account can rename entries in the parent folder " + shared.toRealPath(),
        trust.ancestorRefusal(link.resolve("child")));
  }

  /**
   * Group write is trusted where the group has the user's name, as a per-user private group, and
   * only then: another group name, other write, or an unresolved user still refuses.
   */
  @Test
  void groupWriteIsTrustedForAGroupNamedLikeTheUser() {
    Set<PosixFilePermission> group = PosixFilePermissions.fromString("rwxrwxr-x");
    assertNull(PosixFolderTrust.refusal(FOLDER, USER, OWN_GROUP, group, USER));
    assertEquals(
        "other accounts in its group can write mock-settings",
        PosixFolderTrust.refusal(FOLDER, USER, STAFF, group, USER));
    assertEquals(
        "every account can write mock-settings",
        PosixFolderTrust.refusal(
            FOLDER, USER, OWN_GROUP, PosixFilePermissions.fromString("rwxrwxrwx"), USER));
    assertEquals(
        "other accounts in its group can write mock-settings",
        PosixFolderTrust.refusal(FOLDER, USER, OWN_GROUP, group, null));

    PosixFolderTrust.Owner user = new PosixFolderTrust.Owner(USER, 1000);
    assertNull(PosixFolderTrust.parentRefusal(FOLDER, user, OWN_GROUP, 0775, user, USER));
    assertEquals(
        "other accounts in its group can rename entries in the parent folder mock-settings",
        PosixFolderTrust.parentRefusal(FOLDER, user, STAFF, 0775, user, USER));
    assertEquals(
        "every account can rename entries in the parent folder mock-settings",
        PosixFolderTrust.parentRefusal(FOLDER, user, OWN_GROUP, 0777, user, USER));
    assertEquals(
        "other accounts in its group can rename entries in the parent folder mock-settings",
        PosixFolderTrust.parentRefusal(FOLDER, user, OWN_GROUP, 0775, user, null));
  }

  /** A real 775 folder whose group has the user's name passes, where the system makes one. */
  @Test
  void aRealFolderInTheUsersOwnGroupPasses() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX");
    Path folder = Files.createDirectory(temp.resolve("own-group"));
    assumeTrue(
        Files.readAttributes(folder, PosixFileAttributes.class)
            .group()
            .getName()
            .equals(System.getProperty("user.name")),
        "no private group named like the user on this system");
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxrwxr-x"));
    assertNull(PosixFolderTrust.INSTANCE.refusal(folder));
    assertNull(PosixFolderTrust.INSTANCE.ancestorRefusal(folder.resolve("settings")));
  }
}
