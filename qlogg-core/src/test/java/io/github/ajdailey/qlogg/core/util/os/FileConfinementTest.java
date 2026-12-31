package io.github.ajdailey.qlogg.core.util.os;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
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
    public void cleared(Path folder) {
      throw new AssertionError("cleared() called");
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
   * installation folder, gets one full-access entry for the user and becomes writable, and no clear
   * is reported; a second call leaves the ACL unchanged. CI runners are elevated, so the folder's
   * owner is not the user.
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
      final List<Path> clears = new ArrayList<Path>();
      FileConfinement.BrowserData data =
          new FileConfinement.BrowserData() {
            @Override
            public Path folder() {
              return folder;
            }

            @Override
            public void cleared(Path cleared) {
              clears.add(cleared);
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
      // An empty folder (a first start) has nothing to clear.
      assertEquals(List.of(), clears);

      assertTrue(windows.placeBrowserData(data), failures.toString());
      assertEquals(granted, view.getAcl());
      assertEquals(List.of(), clears);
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

  /**
   * Existing WebView2 files without a write entry for the user, as after an installer resets the
   * tree: the call deletes them and adds the folder entry, so WebView2 recreates them writable; a
   * second call deletes nothing and leaves the ACL unchanged. Each parent's delete-child right
   * stands in for the Administrators entry the reset leaves.
   */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void windowsClearsUnwritableDataBeforeGranting() throws Exception {
    Path folder = Files.createDirectories(temp.resolve("settings").resolve("webview2"));
    UserPrincipal user = Accounts.user(folder.getFileSystem(), System.getProperty("user.name"));
    final Path sub = Files.createDirectories(folder.resolve("EBWebView").resolve("sub"));
    Path file = Files.writeString(sub.resolve("file.txt"), "mock");
    try {
      restrict(file, user, readOnly());
      restrict(sub, user, readAndDeleteChild());
      restrict(sub.getParent(), user, readAndDeleteChild());
      restrict(folder, user, readAndDeleteChild());
      assertThrows(
          AccessDeniedException.class,
          new Executable() {
            @Override
            public void execute() throws IOException {
              Files.createFile(sub.resolve("before.txt"));
            }
          });
      Recorder data = new Recorder(folder);
      FileConfinement windows = OsTraits.of("Windows 11").confinement();
      assertTrue(windows.placeBrowserData(data), data.failures.toString());
      assertEquals(List.of(), list(folder));
      AclFileAttributeView view = Files.getFileAttributeView(folder, AclFileAttributeView.class);
      List<AclEntry> granted = view.getAcl();
      assertEquals(1, writeEntries(granted, user), granted.toString());
      Path created = Files.writeString(Files.createDirectories(sub).resolve("new.txt"), "mock");
      assertEquals(List.of(folder), data.clears);

      assertTrue(windows.placeBrowserData(data), data.failures.toString());
      assertEquals(List.of(folder), data.clears);
      assertTrue(Files.exists(created));
      assertEquals(granted, view.getAcl());
      assertEquals(List.of(), data.failures);
    } finally {
      open(folder, user);
    }
  }

  /**
   * The folder already holds the user's entry but a directory inside lacks a write entry, as when
   * an earlier grant ran after WebView2 created it: the call deletes it and adds no second entry.
   */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void windowsClearsAnUnwritableChildOfAGrantedFolder() throws Exception {
    Path folder = Files.createDirectories(temp.resolve("settings").resolve("webview2"));
    UserPrincipal user = Accounts.user(folder.getFileSystem(), System.getProperty("user.name"));
    Path child = Files.createDirectories(folder.resolve("EBWebView"));
    Path file = Files.writeString(child.resolve("file.txt"), "mock");
    try {
      restrict(folder, user, EnumSet.allOf(AclEntryPermission.class));
      restrict(file, user, readOnly());
      restrict(child, user, readAndDeleteChild());
      Recorder data = new Recorder(folder);
      assertTrue(
          OsTraits.of("Windows 11").confinement().placeBrowserData(data), data.failures.toString());
      assertEquals(List.of(), list(folder));
      List<AclEntry> acl = Files.getFileAttributeView(folder, AclFileAttributeView.class).getAcl();
      assertEquals(1, writeEntries(acl, user), acl.toString());
      Files.writeString(Files.createDirectories(child).resolve("new.txt"), "mock");
      assertEquals(List.of(folder), data.clears);
      assertEquals(List.of(), data.failures);
    } finally {
      open(folder, user);
    }
  }

  /** A DENY write entry for the user fails the grant before anything inside is deleted. */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void windowsFailsOnADenyEntryForTheUser() throws Exception {
    Path folder = Files.createDirectories(temp.resolve("settings").resolve("webview2"));
    UserPrincipal user = Accounts.user(folder.getFileSystem(), System.getProperty("user.name"));
    Path file = Files.writeString(folder.resolve("file.txt"), "mock");
    AclFileAttributeView view = Files.getFileAttributeView(folder, AclFileAttributeView.class);
    try {
      view.setAcl(
          List.of(
              AclEntry.newBuilder()
                  .setType(AclEntryType.DENY)
                  .setPrincipal(user)
                  .setPermissions(AclEntryPermission.WRITE_DATA)
                  .build(),
              entry(user, EnumSet.allOf(AclEntryPermission.class))));
      Recorder data = new Recorder(folder);
      assertFalse(OsTraits.of("Windows 11").confinement().placeBrowserData(data));
      assertEquals(1, data.failures.size(), data.failures.toString());
      assertEquals(List.of(), data.clears);
      assertTrue(Files.exists(file));
    } finally {
      open(folder, user);
    }
  }

  /**
   * Regression: with a junction in the folder's place, which another account can put into a
   * settings folder it can write, the call emptied the folder the junction names.
   */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void windowsLeavesTheTargetOfAJunctionAlone() throws Exception {
    Path target = Files.createDirectories(temp.resolve("own"));
    UserPrincipal user = Accounts.user(target.getFileSystem(), System.getProperty("user.name"));
    Path file = Files.writeString(target.resolve("file.txt"), "mock");
    // Windows gives the junction's own ACL for the folder, so this folder asks for the clearing.
    Path sub = Files.createDirectory(target.resolve("sub"));
    Path folder = Files.createDirectories(temp.resolve("settings")).resolve("webview2");
    Process mklink =
        new ProcessBuilder("cmd", "/c", "mklink", "/J", folder.toString(), target.toString())
            .redirectErrorStream(true)
            .redirectOutput(temp.resolve("mklink.txt").toFile())
            .start();
    assertEquals(0, mklink.waitFor());
    try {
      restrict(sub, user, readAndDeleteChild());
      Recorder data = new Recorder(folder);
      boolean placed = OsTraits.of("Windows 11").confinement().placeBrowserData(data);
      assertTrue(Files.exists(file), "the target's file is gone");
      assertFalse(placed);
      assertEquals(List.of(), data.clears);
      assertEquals(1, data.failures.size(), data.failures.toString());
    } finally {
      open(target, user);
      Files.deleteIfExists(folder);
    }
  }

  /** Returns the folder and records each clear and failure. */
  private static final class Recorder implements FileConfinement.BrowserData {
    final List<String> failures = new ArrayList<String>();
    final List<Path> clears = new ArrayList<Path>();
    private final Path folder;

    Recorder(Path folder) {
      this.folder = folder;
    }

    @Override
    public Path folder() {
      return folder;
    }

    @Override
    public void cleared(Path cleared) {
      clears.add(cleared);
    }

    @Override
    public void failed(String reason) {
      failures.add(reason);
    }
  }

  private static Set<AclEntryPermission> readOnly() {
    return EnumSet.of(
        AclEntryPermission.READ_DATA,
        AclEntryPermission.READ_ATTRIBUTES,
        AclEntryPermission.READ_NAMED_ATTRS,
        AclEntryPermission.READ_ACL,
        AclEntryPermission.EXECUTE,
        AclEntryPermission.SYNCHRONIZE);
  }

  private static Set<AclEntryPermission> readAndDeleteChild() {
    Set<AclEntryPermission> rights = readOnly();
    rights.add(AclEntryPermission.DELETE_CHILD);
    return rights;
  }

  private static AclEntry entry(UserPrincipal user, Set<AclEntryPermission> rights) {
    return AclEntry.newBuilder()
        .setType(AclEntryType.ALLOW)
        .setPrincipal(user)
        .setPermissions(rights)
        .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
        .build();
  }

  /** Replaces a path's ACL with one entry for the user. */
  private static void restrict(Path path, UserPrincipal user, Set<AclEntryPermission> rights)
      throws IOException {
    Files.getFileAttributeView(path, AclFileAttributeView.class)
        .setAcl(List.of(entry(user, rights)));
  }

  /** Gives the user full access to a tree, parents first, so {@code @TempDir} can delete it. */
  private static void open(Path root, final UserPrincipal user) throws IOException {
    Files.walkFileTree(
        root,
        new SimpleFileVisitor<Path>() {
          @Override
          public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
              throws IOException {
            restrict(dir, user, EnumSet.allOf(AclEntryPermission.class));
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
              throws IOException {
            restrict(file, user, EnumSet.allOf(AclEntryPermission.class));
            return FileVisitResult.CONTINUE;
          }
        });
  }

  private static List<Path> list(Path folder) throws IOException {
    List<Path> paths = new ArrayList<Path>();
    try (DirectoryStream<Path> children = Files.newDirectoryStream(folder)) {
      for (Path child : children) {
        paths.add(child);
      }
    }
    return paths;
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
