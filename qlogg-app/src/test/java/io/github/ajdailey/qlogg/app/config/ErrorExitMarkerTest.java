package io.github.ajdailey.qlogg.app.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ErrorExitMarkerTest {
  @TempDir Path temp;

  @Test
  void writeCreatesAPerUserDirectoryThenMarkShownAndClear() {
    Path dir = temp.resolve("per-user");
    ErrorExitMarker marker = new ErrorExitMarker(new SettingsLocation(SettingsMode.PER_USER, dir));
    assertEquals(ErrorExitMarker.State.ABSENT, marker.read());
    assertTrue(marker.write());
    assertTrue(Files.isRegularFile(dir.resolve(ErrorExitMarker.FILE)));
    assertEquals(ErrorExitMarker.State.PENDING, marker.read());
    assertTrue(marker.markShown());
    assertEquals(ErrorExitMarker.State.SHOWN, marker.read());
    assertTrue(marker.write());
    assertEquals(ErrorExitMarker.State.PENDING, marker.read());
    marker.clear();
    assertEquals(ErrorExitMarker.State.ABSENT, marker.read());
    marker.clear();
  }

  @Test
  void aPendingMarkerHoldsTheCrashFileUntilShown() {
    ErrorExitMarker marker = new ErrorExitMarker(new SettingsLocation(SettingsMode.EXPLICIT, temp));
    assertNull(marker.crashFile());
    assertTrue(marker.write("crash-mock.log"));
    assertEquals(ErrorExitMarker.State.PENDING, marker.read());
    assertEquals("crash-mock.log", marker.crashFile());
    assertTrue(marker.markShown());
    assertNull(marker.crashFile());
    assertTrue(marker.write());
    assertNull(marker.crashFile());
  }

  @Test
  void otherContentReadsAsPending() throws Exception {
    Files.writeString(
        temp.resolve(ErrorExitMarker.FILE), "noticeShownLater\n", StandardCharsets.US_ASCII);
    ErrorExitMarker marker = new ErrorExitMarker(new SettingsLocation(SettingsMode.EXPLICIT, temp));
    assertEquals(ErrorExitMarker.State.PENDING, marker.read());
  }

  @Test
  void aFailedWriteReturnsFalse() throws Exception {
    Path notDirectory = Files.createFile(temp.resolve("file"));
    ErrorExitMarker marker =
        new ErrorExitMarker(new SettingsLocation(SettingsMode.EXPLICIT, notDirectory));
    assertFalse(marker.write());
    assertEquals(ErrorExitMarker.State.ABSENT, marker.read());
  }

  /**
   * A marker linked into a folder every account can write is neither read nor written through; a
   * link the user owns into the user's own folder is followed and stays a link.
   */
  @Test
  void aMarkerLinkIsFollowedOnlyIntoTheUsersOwnFolder() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX");
    Path shared = Files.createDirectory(temp.resolve("shared"));
    Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString("rwxrwxrwx"));
    Path victim = Files.writeString(shared.resolve("victim.txt"), "mock-private\n");
    Path settings = Files.createDirectory(temp.resolve("settings"));
    Path link = settings.resolve(ErrorExitMarker.FILE);
    try {
      Files.createSymbolicLink(link, victim);
    } catch (UnsupportedOperationException | FileSystemException e) {
      assumeTrue(false, "no symbolic links here: " + e);
    }
    ErrorExitMarker marker =
        new ErrorExitMarker(new SettingsLocation(SettingsMode.EXPLICIT, settings));
    assertEquals(ErrorExitMarker.State.ABSENT, marker.read());
    assertFalse(marker.write());
    assertEquals("mock-private\n", Files.readString(victim));
    Path own = Files.createDirectory(temp.resolve("own"));
    Files.setPosixFilePermissions(own, PosixFilePermissions.fromString("rwx------"));
    Path target = Files.writeString(own.resolve("marker"), "crash-mock.log\n");
    Files.delete(link);
    Files.createSymbolicLink(link, target);
    assertEquals("crash-mock.log", marker.crashFile());
    assertTrue(marker.markShown());
    assertTrue(Files.isSymbolicLink(link));
    assertEquals(ErrorExitMarker.State.SHOWN, marker.read());
  }
}
