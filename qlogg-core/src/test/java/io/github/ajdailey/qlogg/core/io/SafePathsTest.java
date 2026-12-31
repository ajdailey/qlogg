package io.github.ajdailey.qlogg.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.core.util.os.DeviceNames;
import io.github.ajdailey.qlogg.core.util.os.ForeignGroup;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class SafePathsTest {
  @TempDir Path temp;

  @Test
  void rejectsTheHeldLockFileOnlyWhenTheLockIsGiven() throws Exception {
    final Path lock = Files.createFile(temp.resolve("instance.lock"));
    final SafePaths.HeldLock held = SafePaths.HeldLock.of(lock, "mock refusal");
    IOException refused =
        assertThrows(
            IOException.class,
            new Executable() {
              @Override
              public void execute() throws IOException {
                SafePaths.logPath(lock, held);
              }
            });
    assertEquals("mock refusal", refused.getMessage());
    assertEquals(lock.toRealPath(), SafePaths.logFile(lock, null));
  }

  @Test
  void rejectsALinkToTheHeldLockFile() throws Exception {
    Path lock = Files.createFile(temp.resolve("instance.lock"));
    assumeTrue(Files.readAttributes(lock, BasicFileAttributes.class).fileKey() != null);
    final Path hard = Files.createLink(temp.resolve("hard"), lock);
    final Path soft = Files.createSymbolicLink(temp.resolve("soft"), lock);
    final SafePaths.HeldLock held = SafePaths.HeldLock.of(lock, "mock refusal");
    for (final Path link : List.of(hard, soft)) {
      assertThrows(
          IOException.class,
          new Executable() {
            @Override
            public void execute() throws IOException {
              SafePaths.logFile(link, held);
            }
          });
    }
  }

  @Test
  void joinedHeldLocksRejectEachFileWithItsOwnRefusal() throws Exception {
    Path instance = Files.createFile(temp.resolve("instance.lock"));
    Path session = Files.createFile(temp.resolve("session.lock"));
    SafePaths.HeldLock first = SafePaths.HeldLock.of(instance, "mock instance");
    SafePaths.HeldLock second = SafePaths.HeldLock.of(session, "mock session");
    final SafePaths.HeldLock both = SafePaths.HeldLock.both(first, second);
    for (final Path lock : List.of(instance, session)) {
      IOException refused =
          assertThrows(
              IOException.class,
              new Executable() {
                @Override
                public void execute() throws IOException {
                  SafePaths.logPath(lock, both);
                }
              });
      assertEquals(lock == instance ? "mock instance" : "mock session", refused.getMessage());
    }
    Path other = Files.createFile(temp.resolve("mock.log"));
    assertEquals(other.toRealPath(), SafePaths.logFile(other, both));
    assertNull(SafePaths.HeldLock.both(null, null));
    assertSame(first, SafePaths.HeldLock.both(first, null));
  }

  @Test
  void acceptsOtherFilesWhileALockIsHeld() throws Exception {
    Path other = Files.createFile(temp.resolve("mock.log"));
    SafePaths.HeldLock held =
        SafePaths.HeldLock.of(Files.createFile(temp.resolve("instance.lock")), "mock refusal");
    assertEquals(other.toRealPath(), SafePaths.logFile(other, held));
  }

  private static void rejects(final String path) {
    assertThrows(
        IOException.class,
        new Executable() {
          @Override
          public void execute() throws Throwable {
            SafePaths.logFile(path, null);
          }
        },
        path);
  }

  @Test
  void existingFileResolvesToRealPath() throws Exception {
    Path file = Files.createFile(temp.resolve("app.log"));
    Path dotted = temp.resolve("sub").resolve("..").resolve("app.log");
    assertEquals(file.toRealPath(), SafePaths.logFile(dotted.toString(), null));
  }

  @Test
  void aSymbolicLinkIsKeptAsGivenAndResolvedForTheRealPath() throws Exception {
    assumeTrue(File.separatorChar == '/', "symbolic links need privileges on Windows");
    Path target = Files.createFile(temp.resolve("app-1.log"));
    Path link = Files.createSymbolicLink(temp.resolve("app.log"), target);
    SafePaths.LogPath checked = SafePaths.logPath(link, null);
    assertEquals(link.toAbsolutePath().normalize(), checked.given());
    assertEquals(target.toRealPath(), checked.real());
    Path dir = Files.createDirectory(temp.resolve("dir"));
    Files.delete(link);
    Files.createSymbolicLink(link, dir);
    rejects(link.toString());
  }

  // Search in a folder.

  @Test
  void aLogDirectoryResolvesToItsRealPathAndMustBeADirectory() throws Exception {
    Path dir = Files.createDirectory(temp.resolve("logs"));
    Path dotted = dir.resolve("..").resolve("logs");
    assertEquals(dir.toRealPath(), SafePaths.logDirectory(dotted.toString()));
    final Path file = Files.createFile(dir.resolve("app.log"));
    for (final String bad :
        List.of(file.toString(), dir.resolve("missing").toString(), "a\0b", "")) {
      assertThrows(
          IOException.class,
          new Executable() {
            @Override
            public void execute() throws Throwable {
              SafePaths.logDirectory(bad);
            }
          },
          bad);
    }
  }

  @Test
  void missingFileNeedsParentDirectory() throws Exception {
    assertEquals(
        temp.toRealPath().resolve("later.log"),
        SafePaths.logFile(temp.resolve("later.log").toString(), null));
    rejects(temp.resolve("nodir").resolve("x.log").toString());
  }

  @Test
  void rejectsDirectoryNulAndEmpty() {
    rejects(temp.toString());
    rejects("a\0b");
    rejects("");
  }

  /** Each rejection of a path's text carries its reason, which the open notice names. */
  @Test
  void aRejectedFormCarriesItsReason() {
    assertEquals(PathFormException.Reason.EMPTY, formReason(""));
    assertEquals(PathFormException.Reason.NUL, formReason("a\0b"));
    if (File.separatorChar == '\\') {
      assertEquals(PathFormException.Reason.INVALID, formReason("C:\\logs\\a<b.log"));
    }
  }

  private static PathFormException.Reason formReason(final String path) {
    return assertThrows(
            PathFormException.class,
            new Executable() {
              @Override
              public void execute() throws IOException {
                SafePaths.logFile(path, null);
              }
            },
            path)
        .reason();
  }

  @Test
  void rejectsFifo() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX");
    Path fifo = temp.resolve("pipe");
    Process mkfifo;
    try {
      mkfifo = new ProcessBuilder("mkfifo", fifo.toString()).inheritIO().start();
    } catch (IOException e) {
      assumeTrue(false, "no mkfifo");
      return;
    }
    assumeTrue(mkfifo.waitFor() == 0 && Files.exists(fifo), "mkfifo failed");
    rejects(fifo.toString());
  }

  @Test
  void rejectsDevice() {
    Path device = Path.of("/dev/null");
    assumeTrue(Files.exists(device), "no /dev/null");
    rejects(device.toString());
  }

  @Test
  void windowsDeviceForms() {
    DeviceNames windows = OsTraits.of("Windows 11").deviceNames();
    for (String path :
        List.of(
            "CON",
            "nul.txt",
            "C:\\logs\\COM1",
            "\\\\.\\PhysicalDrive0",
            "\\\\?\\GLOBALROOT\\x",
            "lpt9.log",
            "COM\u00B9",
            "com\u00B3.log",
            "LPT\u00B2.log",
            "CON .txt",
            "C:\\logs\\com1  .log")) {
      assertTrue(windows.opensDevice(path), path);
    }
    for (String path :
        List.of(
            "C:\\logs\\console.log", "context", "COM10", "COM\u2074", "con man.log", "app.log")) {
      assertFalse(windows.opensDevice(path), path);
    }
  }

  @Test
  void deviceNamesAreRefusedOnWindowsOnly() {
    IOException refused =
        assertThrows(
            IOException.class,
            new Executable() {
              @Override
              public void execute() throws IOException {
                SafePaths.logDirectory("CON");
              }
            });
    assertEquals(
        File.separatorChar == '\\',
        refused.getMessage().contains("Windows device"),
        refused.getMessage());
  }

  @Test
  void deviceFormsFollowTheSystem() throws IOException {
    PathFormException refused =
        assertThrows(
            PathFormException.class,
            new Executable() {
              @Override
              public void execute() throws IOException {
                SafePaths.checkForm("logs\\nul.txt", OsTraits.of("Windows 11"));
              }
            });
    assertEquals(PathFormException.Reason.DEVICE, refused.reason());
    assertEquals("Path names a Windows device", refused.getMessage());
    SafePaths.checkForm("logs\\nul.txt", OsTraits.of("Linux"));
    SafePaths.checkForm("logs\\nul.txt", OsTraits.of("Mac OS X"));
  }

  @Test
  void settingsDirectoryIsOwnerOnly() throws Exception {
    Path dir = SafePaths.settingsDirectory(temp.resolve("a").resolve("settings"));
    assertTrue(Files.isDirectory(dir));
    assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
    assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir)));
  }

  @Test
  void aSettingsPathThatIsAFileIsNotAFolder() throws Exception {
    final Path file = Files.writeString(temp.resolve("file.txt"), "mock");
    IOException refused =
        assertThrows(
            IOException.class,
            new Executable() {
              @Override
              public void execute() throws Throwable {
                SafePaths.settingsDirectory(file);
              }
            });
    assertEquals(file.toRealPath() + " is not a folder", refused.getMessage());
  }

  @Test
  void anExistingSettingsFolderOthersCanWriteIsRefused() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX");
    for (String mode : List.of("rwxrwxr-x", "rwxr-xrwx")) {
      final Path dir = Files.createDirectory(temp.resolve(mode));
      String who = mode.equals("rwxrwxr-x") ? "other accounts in its group" : "every account";
      Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString(mode));
      ForeignGroup.apply(dir);
      IOException refused =
          assertThrows(
              IOException.class,
              new Executable() {
                @Override
                public void execute() throws IOException {
                  SafePaths.settingsDirectory(dir);
                }
              });
      assertEquals(who + " can write " + dir.toRealPath(), refused.getMessage());
    }
    Path shared = Files.createDirectory(temp.resolve("readable"));
    Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString("rwxr-xr-x"));
    assertEquals(shared.toRealPath(), SafePaths.settingsDirectory(shared));
  }

  @Test
  void aSettingsFolderUnderAParentOthersCanWriteFailsUntilAccepted() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX");
    Path parent = Files.createDirectory(temp.resolve("parent"));
    Files.setPosixFilePermissions(parent, PosixFilePermissions.fromString("rwxrwxrwx"));
    final Path dir = parent.resolve("settings");
    ParentFolderException refused =
        assertThrows(
            ParentFolderException.class,
            new Executable() {
              @Override
              public void execute() throws Throwable {
                SafePaths.settingsDirectory(dir);
              }
            });
    assertEquals(
        "every account can rename entries in the parent folder " + parent.toRealPath(),
        refused.getMessage());
    assertEquals(
        "every account can rename entries in the parent folder " + parent.toRealPath(),
        SafePaths.parentRefusal(dir));
    SafePaths.acceptUntrusted(dir);
    assertEquals(dir.toRealPath(), SafePaths.settingsDirectory(dir));
    assertNull(SafePaths.parentRefusal(dir));
  }

  @Test
  void aLinkBelowTheBaseIsFoundAndOneAboveItIsNot() throws Exception {
    assumeTrue(File.separatorChar == '/', "symbolic links need privileges on Windows");
    Path real = Files.createDirectories(temp.resolve("real").resolve("cache").resolve("data"));
    Path base = Files.createSymbolicLink(temp.resolve("base"), temp.resolve("real"));
    final Path cache = base.resolve("cache");
    assertFalse(SafePaths.passesLink(base, cache.resolve("data")));
    Files.createSymbolicLink(cache.resolve("last"), real);
    assertTrue(SafePaths.passesLink(base, cache.resolve("last")));
    Files.createSymbolicLink(temp.resolve("real").resolve("logs"), real.getParent());
    assertTrue(SafePaths.passesLink(base, base.resolve("logs").resolve("data")));
    assertThrows(
        IOException.class,
        new Executable() {
          @Override
          public void execute() throws IOException {
            SafePaths.passesLink(temp.resolve("base"), cache.resolve("missing"));
          }
        });
  }

  @Test
  void anAcceptedFolderAndItsTreeAreExemptAndALinkInItIsStillRefused() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX");
    Path portable = Files.createDirectory(temp.resolve("portable"));
    Files.setPosixFilePermissions(portable, PosixFilePermissions.fromString("rwxrwxrwx"));
    SafePaths.acceptUntrusted(portable);
    assertEquals(portable.toRealPath(), SafePaths.settingsDirectory(portable));
    Path cache = Files.createDirectory(portable.resolve("cache"));
    Files.setPosixFilePermissions(cache, PosixFilePermissions.fromString("rwxrwxrwx"));
    assertEquals(cache.toRealPath(), SafePaths.settingsDirectory(cache));
    final Path outside = Files.createDirectory(temp.resolve("outside"));
    Files.setPosixFilePermissions(outside, PosixFilePermissions.fromString("rwxrwxrwx"));
    assertThrows(
        IOException.class,
        new Executable() {
          @Override
          public void execute() throws IOException {
            SafePaths.settingsDirectory(outside);
          }
        });
    Path target =
        Files.writeString(Files.createDirectory(temp.resolve("own")).resolve("real"), "x");
    final Path link;
    try {
      link = Files.createSymbolicLink(cache.resolve("qlogg.conf"), target);
    } catch (UnsupportedOperationException | FileSystemException e) {
      assumeTrue(false, "no symbolic links here: " + e);
      return;
    }
    IOException refused =
        assertThrows(
            IOException.class,
            new Executable() {
              @Override
              public void execute() throws IOException {
                SettingsLinks.resolve(link);
              }
            });
    assertEquals(
        "Symbolic link not followed: every account can write " + cache.toRealPath(),
        refused.getMessage());
  }

  @Test
  void childStaysInside() throws Exception {
    assertEquals(temp.resolve("qlogg.conf"), SafePaths.child(temp, "qlogg.conf"));
    for (final String name : List.of("..", "../x", "a/b", "", ".")) {
      assertThrows(
          IOException.class,
          new Executable() {
            @Override
            public void execute() throws Throwable {
              SafePaths.child(temp, name);
            }
          },
          name);
    }
  }
}
