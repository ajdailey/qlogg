package io.github.ajdailey.qlogg.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class BootTest {
  @TempDir Path temp;

  @Test
  void aNativesFailureNamesThePathAndTheReason() {
    assertEquals(
        "/mock/cache: access denied", Boot.nativesReason(new AccessDeniedException("/mock/cache")));
    assertEquals(
        "/mock/cache: a file is in the folder's place",
        Boot.nativesReason(new FileAlreadyExistsException("/mock/cache")));
    assertEquals(
        "/mock/cache: a folder on this path is missing or is a file",
        Boot.nativesReason(new NoSuchFileException("/mock/cache")));
    assertEquals(
        "/mock/cache: not a folder", Boot.nativesReason(new NotDirectoryException("/mock/cache")));
    assertEquals(
        "/mock/cache: DirectoryNotEmptyException",
        Boot.nativesReason(new DirectoryNotEmptyException("/mock/cache")));
    assertEquals(
        "/mock/cache: No space left",
        Boot.nativesReason(new FileSystemException("/mock/cache", null, "No space left")));
    assertEquals("mock failure", Boot.nativesReason(new IOException("mock\nfailure")));
  }

  /** The real failures: a file in the folder's place, and one in place of a parent folder. */
  @Test
  void aFileInThePathOfTheNativesFolderGivesPlainWords() throws IOException {
    Path file = Files.createFile(temp.resolve("mock-file"));
    assertEquals(file + ": a file is in the folder's place", creationFailure(file));
    String below = creationFailure(file.resolve("cache").resolve("swt"));
    assertTrue(below.contains("mock-file"), below);
    assertFalse(below.contains("Exception"), below);
  }

  private static String creationFailure(Path dir) {
    IOException failure =
        assertThrows(
            IOException.class,
            new Executable() {
              @Override
              public void execute() throws IOException {
                Natives.createOwnerOnly(dir);
              }
            });
    return Boot.nativesReason(failure);
  }

  @Test
  void findsSettingsBeforeDoubleDash() {
    assertEquals("a", Boot.settingsArgument(new String[] {"-m", "--settings", "a", "f"}));
    assertEquals("b", Boot.settingsArgument(new String[] {"--settings=b"}));
    assertNull(Boot.settingsArgument(new String[] {"--", "--settings", "c"}));
    assertNull(Boot.settingsArgument(new String[] {"--settings"}));
  }

  @Test
  void homeIsParentOfLib() {
    Path lib = temp.resolve("qlogg").resolve("lib");
    assertEquals(temp.resolve("qlogg"), Boot.home(lib.resolve("qlogg.jar")));
    assertEquals(temp, Boot.home(temp.resolve("qlogg.jar")));
  }

  @Test
  void settingsDirectoryIsCreated() throws Exception {
    Path dir = Boot.settingsDirectory(temp.resolve("s").resolve("t").toString());
    assertTrue(Files.isDirectory(dir));
  }

  /** A --settings value that cannot be a folder prints the launcher's line, before any natives. */
  @Test
  void aSettingsValueThatCannotBeAFolderPrintsTheLaunchersLine() throws Exception {
    final Path file = Files.writeString(temp.resolve("file.txt"), "mock");
    IOException notFolder =
        assertThrows(
            IOException.class,
            new Executable() {
              @Override
              public void execute() throws Throwable {
                Boot.settingsDirectory(file.toString());
              }
            });
    assertEquals(
        "qlogg: --settings: " + file.toRealPath() + " is not a folder" + System.lineSeparator(),
        printed(notFolder));
    InvalidPathException empty =
        assertThrows(
            InvalidPathException.class,
            new Executable() {
              @Override
              public void execute() throws Throwable {
                Boot.settingsDirectory("");
              }
            });
    assertEquals(
        "qlogg: --settings is not a valid path"
            + System.lineSeparator()
            + "Try 'qlogg --help'."
            + System.lineSeparator(),
        printed(empty));
    assertEquals(
        "qlogg: --settings: IOException" + System.lineSeparator(), printed(new IOException()));
  }

  private static String printed(Exception failure) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    Boot.reportSettings(failure, new PrintStream(out, true, StandardCharsets.UTF_8));
    return out.toString(StandardCharsets.UTF_8);
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void missingSettingsDirectoryIsOwnerOnly() throws Exception {
    Path dir = Boot.settingsDirectory(temp.resolve("s").resolve("t").toString());
    assertEquals("rwx------", mode(dir));
    assertEquals("rwx------", mode(dir.getParent()));
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void existingSettingsDirectoryKeepsItsMode() throws Exception {
    Path dir = Files.createDirectory(temp.resolve("shared"));
    Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxrwxr-x"));
    Boot.settingsDirectory(dir.toString());
    assertEquals("rwxrwxr-x", mode(dir));
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void settingsDirectoryMayBeASymbolicLink() throws Exception {
    Path dir = Files.createDirectory(temp.resolve("real"));
    Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxr-xr-x"));
    Path link = Files.createSymbolicLink(temp.resolve("link"), dir);
    assertEquals(dir.toRealPath(), Boot.settingsDirectory(link.toString()));
    assertEquals("rwxr-xr-x", mode(dir));
  }

  private static String mode(Path dir) throws Exception {
    return PosixFilePermissions.toString(Files.getPosixFilePermissions(dir));
  }

  private NativesLocation located(Path home, Target target) {
    Map<String, String> env = Map.of("XDG_CACHE_HOME", temp.resolve("xdg").toString());
    return NativesLocation.resolve(home, target, "3.135.0", env, "/u");
  }

  @Test
  void theInstallationsNativesComeBeforeThePerUserCache() throws Exception {
    Path home = Files.createDirectory(temp.resolve("home"));
    NativesLocation user = located(home, Target.LINUX_X86_64);
    assertEquals(
        temp.resolve("xdg").resolve("qlogg").resolve("swt").resolve("3.135.0-linux-x86_64"),
        user.dir());
    assertTrue(user.writable());
    assertEquals(
        Path.of(
            "/u", "Library", "Caches", "io.github.ajdailey.qlogg", "swt", "3.135.0-macos-aarch64"),
        located(home, Target.MACOS_AARCH64).dir());

    Path bundled = Files.createDirectories(home.resolve("lib").resolve("swt"));
    Files.createDirectory(bundled.resolve("about_files"));
    assertEquals(new NativesLocation(bundled, false), located(home, Target.LINUX_X86_64));

    Path windows = Files.createDirectory(bundled.resolve("windows-x86_64"));
    assertEquals(new NativesLocation(windows, false), located(home, Target.WINDOWS_X86_64));
    assertEquals(user, located(home, Target.LINUX_X86_64), "another target's folder is not used");
  }

  /** Another account may be able to write a portable folder, so its natives go elsewhere. */
  @Test
  void aPortableFolderHoldsNoNatives() throws Exception {
    Path home = Files.createDirectory(temp.resolve("home"));
    NativesLocation user = located(home, Target.LINUX_X86_64);
    Files.createFile(home.resolve("portable.txt"));
    Files.createFile(home.resolve("qlogg.conf"));
    Path old = home.resolve("cache").resolve("swt").resolve("3.135.0-linux-x86_64");
    Files.createDirectories(old);
    assertEquals(user, located(home, Target.LINUX_X86_64));
  }

  @Test
  void relativeXdgCacheHomeIsIgnored() {
    Path dir =
        NativesLocation.resolve(
                temp, Target.LINUX_X86_64, "3", Map.of("XDG_CACHE_HOME", "rel"), "/u")
            .dir();
    assertEquals(Path.of("/u", ".cache", "qlogg", "swt", "3-linux-x86_64"), dir);
  }

  @Test
  void macRelaunchDecision() {
    Map<String, String> onMain = Map.of("JAVA_STARTED_ON_FIRST_THREAD_7", "1");
    assertEquals(
        MacRelaunch.Decision.PROCEED, MacRelaunch.decide(Target.LINUX_X86_64, Map.of(), 7, null));
    assertEquals(
        MacRelaunch.Decision.PROCEED, MacRelaunch.decide(Target.MACOS_AARCH64, onMain, 7, null));
    assertEquals(
        MacRelaunch.Decision.RELAUNCH, MacRelaunch.decide(Target.MACOS_AARCH64, Map.of(), 7, null));
    assertEquals(
        MacRelaunch.Decision.FAIL, MacRelaunch.decide(Target.MACOS_X86_64, Map.of(), 7, "true"));
  }

  @Test
  void relaunchCommandKeepsEachArgument() {
    assertEquals(
        List.of(
            "/j/bin/java",
            "-XstartOnFirstThread",
            "--enable-native-access=ALL-UNNAMED",
            "-Dqlogg.relaunched=true",
            "-Dqlogg.terminal=true",
            "-jar",
            Path.of("/q/lib/qlogg.jar").toString(),
            "a b",
            "; rm x"),
        MacRelaunch.command(
            "/j/bin/java", Path.of("/q/lib/qlogg.jar"), true, new String[] {"a b", "; rm x"}));
  }
}
