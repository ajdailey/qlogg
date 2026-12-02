package io.github.ajdailey.qlogg.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.core.util.os.DeviceNames;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.io.File;
import java.io.IOException;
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
            "lpt9.log")) {
      assertTrue(windows.opensDevice(path), path);
    }
    for (String path : List.of("C:\\logs\\console.log", "context", "COM10", "app.log")) {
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
