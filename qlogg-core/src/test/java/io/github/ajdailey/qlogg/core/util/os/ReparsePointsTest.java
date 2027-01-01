package io.github.ajdailey.qlogg.core.util.os;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.core.io.SafePaths;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Entries that lead away and entries that only lie below a link. */
class ReparsePointsTest {
  @TempDir Path temp;
  private Path folder;
  private Path file;

  @BeforeEach
  void create() throws IOException {
    folder = Files.createDirectory(temp.resolve("folder"));
    file = Files.writeString(folder.resolve("a.txt"), "mock");
  }

  private static void link(Path link, Path target) {
    try {
      Files.createSymbolicLink(link, target);
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "no symbolic links here");
    }
  }

  private static void junction(Path junction, Path target) throws Exception {
    Process process =
        new ProcessBuilder("cmd", "/c", "mklink", "/J", junction.toString(), target.toString())
            .inheritIO()
            .start();
    assertEquals(0, process.waitFor());
  }

  @Test
  void anEntryInItsOwnPlaceLeadsNowhere() {
    assertFalse(ReparsePoints.leadsAway(folder));
    assertFalse(ReparsePoints.leadsAway(file));
    assertTrue(ReparsePoints.leadsAway(temp.resolve("missing")));
  }

  @Test
  void aLinkLeadsAwayAndAnEntryBelowOneDoesNot() throws Exception {
    Path link = temp.resolve("link");
    link(link, folder);
    Path same = Files.createDirectory(temp.resolve("other")).resolve("folder");
    link(same, folder);
    assertTrue(ReparsePoints.leadsAway(link));
    assertTrue(ReparsePoints.leadsAway(same), "the same name in another folder");
    assertFalse(ReparsePoints.leadsAway(link.resolve("a.txt")));
  }

  /**
   * Regression: Windows paths compare without case, so the junction counted as in its own place.
   */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void aJunctionToASiblingThatDiffersInCaseOnlyLeadsAway() throws Exception {
    Path sensitive = Files.createDirectory(temp.resolve("sensitive"));
    Process process =
        new ProcessBuilder("fsutil", "file", "setCaseSensitiveInfo", sensitive.toString(), "enable")
            .inheritIO()
            .start();
    assumeTrue(process.waitFor() == 0, "case-sensitive folders are off here");
    Path target = Files.createDirectory(sensitive.resolve("mock"));
    Path junction = sensitive.resolve("MOCK");
    junction(junction, target);
    assertTrue(ReparsePoints.leadsAway(junction));
    assertFalse(ReparsePoints.leadsAway(target));
    Path logs =
        Files.createDirectory(Files.createDirectory(sensitive.resolve("a")).resolve("logs"));
    Path upper = Files.createDirectory(sensitive.resolve("A"));
    Path beside = upper.resolve("logs");
    junction(beside, logs);
    assertTrue(ReparsePoints.leadsAway(beside), "the folders differ in case only");
    assertFalse(ReparsePoints.leadsAway(logs));
    assertTrue(SafePaths.passesLink(sensitive, junction));
    assertTrue(SafePaths.passesLink(sensitive, beside));
    assertFalse(SafePaths.passesLink(sensitive, logs));
  }

  @Test
  void aLinkToASiblingThatDiffersInCaseOnlyLeadsAway() throws Exception {
    Path target = Files.createDirectory(temp.resolve("mock"));
    Path link = temp.resolve("MOCK");
    assumeTrue(Files.notExists(link), "names here ignore case");
    link(link, target);
    assertTrue(ReparsePoints.leadsAway(link));
  }

  /** Attributes as the JDK gives them on Windows for a reparse point that is no symbolic link. */
  private static final class Reparse implements BasicFileAttributes {
    private final boolean directory;

    Reparse(boolean directory) {
      this.directory = directory;
    }

    @Override
    public boolean isDirectory() {
      return directory;
    }

    @Override
    public boolean isOther() {
      return true;
    }

    @Override
    public boolean isRegularFile() {
      return false;
    }

    @Override
    public boolean isSymbolicLink() {
      return false;
    }

    @Override
    public long size() {
      return 0;
    }

    @Override
    public Object fileKey() {
      return null;
    }

    @Override
    public FileTime lastModifiedTime() {
      return FileTime.fromMillis(0);
    }

    @Override
    public FileTime lastAccessTime() {
      return FileTime.fromMillis(0);
    }

    @Override
    public FileTime creationTime() {
      return FileTime.fromMillis(0);
    }
  }

  @Test
  void aReparsePointInItsOwnPlaceIsTheFileAndOneThatLeadsAwayIsNot() throws Exception {
    assertTrue(WindowsRegularOpen.inPlace(file, new Reparse(false)));
    assertFalse(WindowsRegularOpen.inPlace(folder, new Reparse(true)));
    Path link = temp.resolve("link.txt");
    link(link, file);
    assertFalse(WindowsRegularOpen.inPlace(link, new Reparse(false)));
  }

  /** On POSIX the same attributes are a FIFO's or a device's. */
  @Test
  void onlyOnWindowsDoesAnEntryThatIsOtherCountAsAFile() {
    assertTrue(WindowsRegularOpen.INSTANCE.isRegular(file, new Reparse(false)));
    RegularOpen posix = new PosixRegularOpen(PosixRegularOpen.Constants.LINUX, "no.such.package.");
    assertFalse(posix.isRegular(file, new Reparse(false)));
  }

  @Test
  void onlyARegularFileItselfIsRegular() throws Exception {
    RegularOpen open = OsTraits.current().regularOpen();
    assertTrue(open.isRegular(file));
    assertFalse(open.isRegular(folder));
    assertFalse(open.isRegular(temp.resolve("missing")));
    Path link = temp.resolve("link.txt");
    link(link, file);
    assertFalse(open.isRegular(link));
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void aJunctionLeadsAwayAndAnEntryBelowOneDoesNot() throws Exception {
    Path junction = temp.resolve("junction");
    Path same = Files.createDirectory(temp.resolve("other")).resolve("folder");
    junction(junction, folder);
    try {
      junction(same, folder);
      assertTrue(ReparsePoints.leadsAway(junction));
      assertTrue(ReparsePoints.leadsAway(same), "the same name in another folder");
      assertFalse(ReparsePoints.leadsAway(junction.resolve("a.txt")));
    } finally {
      // Deletes the junctions, not the folder.
      Files.deleteIfExists(junction);
      Files.deleteIfExists(same);
    }
  }
}
