package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.util.os.FolderTrust;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class SettingsFolderCheckTest {
  @TempDir Path temp;

  private final ByteArrayOutputStream err = new ByteArrayOutputStream();

  private final PrintStream errStream = new PrintStream(err, true, StandardCharsets.UTF_8);

  private final List<String> records = new ArrayList<String>();

  private final List<String> notices = new ArrayList<String>();

  private final StartNotice notice =
      new StartNotice() {
        @Override
        public void show(String text) {
          notices.add(text);
        }
      };

  private final Handler capture =
      new Handler() {
        @Override
        public void publish(LogRecord record) {
          records.add(record.getLevel().getName() + " " + record.getMessage());
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
      };

  private final Logger logger = Logger.getLogger(SettingsFolderCheck.class.getName());

  private Level level;

  @BeforeEach
  void listen() {
    // The test logging configuration sets the root level to SEVERE.
    level = logger.getLevel();
    logger.setLevel(Level.INFO);
    logger.addHandler(capture);
  }

  @AfterEach
  void stopListening() {
    logger.removeHandler(capture);
    logger.setLevel(level);
  }

  private boolean check(SettingsMode mode, Path dir) {
    return SettingsFolderCheck.check(new SettingsLocation(mode, dir), errStream, notice);
  }

  private Path shared(String name) throws IOException {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX");
    Path dir = Files.createDirectory(temp.resolve(name));
    Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxrwxrwx"));
    return dir;
  }

  private static void assertRefused(final Path dir) {
    assertThrows(
        IOException.class,
        new Executable() {
          @Override
          public void execute() throws IOException {
            SafePaths.settingsDirectory(dir);
          }
        });
  }

  /** The reason goes to standard error and, in the message box text, to the notice. */
  @Test
  void aPerUserFolderOthersCanWriteEndsTheLaunch() throws Exception {
    Path dir = shared("per-user");
    assertFalse(check(SettingsMode.PER_USER, dir));
    assertEquals(
        "qlogg: every account can write " + dir.toRealPath() + System.lineSeparator(),
        err.toString(StandardCharsets.UTF_8));
    assertEquals(
        List.of(
            "QLogg did not start because it cannot use its settings folder:\n"
                + "every account can write "
                + dir.toRealPath()
                + "\n\nThe folder must belong to your account, and no other account may write to"
                + " it."),
        notices);
  }

  @Test
  void aPortableFolderOthersCanWriteStartsWithOneWarnAndItsTreeIsAccepted() throws IOException {
    Path dir = shared("portable");
    assertTrue(check(SettingsMode.PORTABLE, dir));
    assertEquals(
        List.of(
            "WARNING Portable folder in use although every account can write "
                + dir.toRealPath()
                + "; symbolic links in it are not followed"),
        records);
    assertEquals(dir.toRealPath(), SafePaths.settingsDirectory(dir));
    Path cache = shared("portable/cache");
    assertEquals(cache.toRealPath(), SafePaths.settingsDirectory(cache));
    assertRefused(shared("other"));
    assertEquals(List.of(), notices);
  }

  /** A --settings folder others can write is accepted as a portable folder is. */
  @Test
  void aSettingsFolderOthersCanWriteStartsWithOneWarn() throws IOException {
    Path dir = shared("explicit");
    assertEquals(dir.toRealPath(), SettingsFolderCheck.explicit(dir, errStream));
    assertEquals("", err.toString(StandardCharsets.UTF_8));
    assertEquals(
        List.of(
            "WARNING --settings folder in use although every account can write "
                + dir.toRealPath()
                + "; symbolic links in it are not followed"),
        records);
    Path logs = shared("explicit/logs");
    assertEquals(logs.toRealPath(), SafePaths.settingsDirectory(logs));
    assertRefused(shared("elsewhere"));
  }

  @Test
  void aSettingsPathThatIsAFileEndsTheLaunch() throws IOException {
    Path file = Files.createFile(temp.resolve("file"));
    assertNull(SettingsFolderCheck.explicit(file, errStream));
    assertEquals(
        "qlogg: --settings: " + file.toRealPath() + " is not a folder" + System.lineSeparator(),
        err.toString(StandardCharsets.UTF_8));
    assertEquals(List.of(), records);
  }

  /**
   * A per-user folder whose parent others can rename entries in starts with one WARN naming the
   * parent, since its permissions are often outside the user's control, and its tree is accepted as
   * a portable folder's is.
   */
  @Test
  void aPerUserFolderUnderAParentOthersCanWriteStartsWithOneWarn() throws IOException {
    Path parent = shared("parent");
    Path dir = Files.createDirectory(parent.resolve("qlogg"));
    Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
    assertTrue(check(SettingsMode.PER_USER, dir));
    assertEquals("", err.toString(StandardCharsets.UTF_8));
    assertEquals(
        List.of(
            "WARNING Settings folder in use although every account can rename entries in the"
                + " parent folder "
                + parent.toRealPath()
                + "; symbolic links in it are not followed"),
        records);
    assertEquals(dir.toRealPath(), SafePaths.settingsDirectory(dir));
    assertEquals(1, records.size());
  }

  /** A missing per-user folder under such a parent is created and accepted with one WARN. */
  @Test
  void aMissingPerUserFolderUnderAParentOthersCanWriteIsCreatedWithOneWarn() throws IOException {
    Path parent = shared("parent");
    Path dir = parent.resolve("qlogg");
    assertTrue(check(SettingsMode.PER_USER, dir));
    assertEquals(1, records.size());
    assertTrue(
        records.get(0).startsWith("WARNING Settings folder in use although"), records.get(0));
    assertTrue(Files.isDirectory(dir));
    assertEquals(dir.toRealPath(), SafePaths.settingsDirectory(dir.resolve("logs")).getParent());
  }

  @Test
  void aTrustedOrMissingFolderPasses() {
    assertTrue(check(SettingsMode.PER_USER, temp));
    assertTrue(check(SettingsMode.PER_USER, temp.resolve("missing")));
    assertEquals(List.of(), records);
    assertEquals(List.of(), notices);
  }

  @Test
  void aUserLookupFailureLogsOneWarn() {
    FolderTrust failing =
        new FolderTrust() {
          @Override
          public String refusal(Path folder) {
            return null;
          }

          @Override
          public String ancestorRefusal(Path path) {
            return null;
          }

          @Override
          public String linkRefusal(Path link) {
            return null;
          }

          @Override
          public String userLookupFailure() {
            return "the user name mock does not resolve";
          }
        };
    SettingsFolderCheck.warnOnLookupFailure(failing);
    assertEquals(
        List.of(
            "WARNING Settings folder owners not checked: the user name mock does not resolve;"
                + " only other accounts' write access is"),
        records);
  }
}
