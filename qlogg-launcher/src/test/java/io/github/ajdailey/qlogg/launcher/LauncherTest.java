package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.cli.SessionMode;
import io.github.ajdailey.qlogg.app.cli.StartupRequest;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.ipc.InstanceClient;
import io.github.ajdailey.qlogg.app.ipc.InstanceServer;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.util.os.FileConfinement;
import io.github.ajdailey.qlogg.core.util.os.ForeignGroup;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import io.github.ajdailey.qlogg.ui.swt.platform.LaunchDocuments;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LauncherTest {
  private final ByteArrayOutputStream out = new ByteArrayOutputStream();
  private final ByteArrayOutputStream err = new ByteArrayOutputStream();

  @TempDir Path temp;

  private int run(String... args) {
    return new Launcher(
            new PrintStream(out, true, StandardCharsets.UTF_8),
            new PrintStream(err, true, StandardCharsets.UTF_8))
        .run(args);
  }

  static StartupRequest handoff(Path file) {
    return new StartupRequest(
        List.of(new FileRequest(file, 0)),
        false,
        SessionMode.DEFAULT,
        null,
        null,
        null,
        null,
        null,
        false);
  }

  private Launcher launcher() {
    return new Launcher(
        new PrintStream(out, true, StandardCharsets.UTF_8),
        new PrintStream(err, true, StandardCharsets.UTF_8));
  }

  /**
   * The primary closes while it delivers the launch's request, so the launch has failed its claim
   * and gets {@code ERR} after the lock is free; after a fixed delay instead, a slow launch claims
   * the free lock without a handoff.
   */
  @Test
  void aLaunchClaimsTheLockAPrimaryReleasedDuringItsHandoff() throws Exception {
    try (Workers workers = new Workers(1, new Launcher.FailureLogger())) {
      final InstanceServer ending = InstanceServer.claim(temp);
      assertNotNull(ending);
      assertTrue(ending.start(workers));
      ending.deliverTo(
          new InstanceServer.Receiver() {
            @Override
            public boolean deliver(List<FileRequest> files, boolean follow) {
              ending.close();
              return false;
            }
          });
      Launcher launcher = launcher();
      assertEquals(
          Launcher.Handoff.PRIMARY, launcher.handOff(temp, handoff(temp.resolve("a.log"))));
      assertNotNull(launcher.primary());
      launcher.primary().close();
    }
  }

  /**
   * Files from open-document events before a failed handoff go with the launch that becomes the
   * primary, and with one that runs alone. The primary closes once the launch reads the events, so
   * the launch has failed its claim first; after a fixed delay instead, a slow launch claims the
   * free lock and reads no events.
   */
  @Test
  void openDocumentFilesStayWithALaunchWhoseHandoffFailed() throws Exception {
    final Path sent = temp.resolve("sent.log");
    final CountDownLatch read = new CountDownLatch(1);
    LaunchDocuments events =
        new LaunchDocuments() {
          @Override
          public List<String> await(LaunchDocuments.Wait wait) {
            read.countDown();
            return List.of(sent.toString());
          }
        };
    StartupRequest empty =
        new StartupRequest(
            List.of(), false, SessionMode.DEFAULT, null, null, null, null, null, false);
    try (Workers workers = new Workers(1, new Launcher.FailureLogger())) {
      final InstanceServer ending = InstanceServer.claim(temp);
      assertNotNull(ending);
      assertTrue(ending.start(workers));
      workers.start(
          Workers.Kind.IPC,
          new Runnable() {
            @Override
            public void run() {
              try {
                read.await(10, TimeUnit.SECONDS);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              ending.close();
            }
          });
      Launcher primary = launcher().withDocumentEvents(events);
      assertEquals(Launcher.Handoff.PRIMARY, primary.handOff(temp, empty));
      primary.primary().close();
      assertEquals(List.of(new FileRequest(sent, 0)), primary.sent().files());
    }
    String user = System.getProperty("user.name");
    try (InstanceServer live = InstanceServer.claim(temp)) {
      assertNotNull(live);
      System.setProperty("user.name", "qlogg-mock-nobody");
      Launcher alone = launcher().withDocumentEvents(events);
      assertEquals(Launcher.Handoff.ALONE, alone.handOff(temp, empty));
      assertEquals(List.of(new FileRequest(sent, 0)), alone.sent().files());
    } finally {
      System.setProperty("user.name", user);
    }
  }

  /**
   * A user name that does not resolve fails the endpoint check on every attempt, so the launch runs
   * alone beside the primary without waiting for the endpoint or a successor.
   */
  @Test
  void aConfigurationFailureRunsAloneWithoutWaiting() throws Exception {
    String user = System.getProperty("user.name");
    try (InstanceServer live = InstanceServer.claim(temp)) {
      assertNotNull(live);
      System.setProperty("user.name", "qlogg-mock-nobody");
      long start = System.nanoTime();
      assertEquals(
          Launcher.Handoff.ALONE, launcher().handOff(temp, handoff(temp.resolve("a.log"))));
      long millis = (System.nanoTime() - start) / 1_000_000;
      assertTrue(millis < InstanceClient.ENDPOINT_WAIT.toMillis(), millis + " ms");
    } finally {
      System.setProperty("user.name", user);
    }
  }

  @Test
  void helpPrintsUsage() {
    assertEquals(0, run("-h"));
    assertTrue(out.toString(StandardCharsets.UTF_8).startsWith("Usage: qlogg"));
    assertTrue(out.toString(StandardCharsets.UTF_8).contains("--rotated"));
  }

  @Test
  void versionPrintsVersion() {
    assertEquals(0, run("--version"));
    assertTrue(out.toString(StandardCharsets.UTF_8).startsWith("qlogg "));
  }

  @Test
  void unknownOptionExits1() {
    assertEquals(1, run("--bogus"));
    assertTrue(err.toString(StandardCharsets.UTF_8).contains("Unknown option --bogus"));
  }

  @Test
  void settingsThatIsAFileExits1() throws Exception {
    Path file = Files.createFile(temp.resolve("file"));
    assertEquals(1, run("--settings", file.toString()));
  }

  @Test
  void aSettingsFolderOthersCanWriteTurnsTheHandoffOff() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX");
    Path dir = Files.createDirectory(temp.resolve("shared"));
    Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxrwxr-x"));
    ForeignGroup.apply(dir);
    assertEquals(Launcher.Handoff.ALONE, launcher().handOff(dir, handoff(dir.resolve("a.log"))));
    assertFalse(Files.exists(dir.resolve("instance.lock")));
  }

  @Test
  void explicitAndPortableSettingsOnLinuxMoveUserHome() {
    String home = System.getProperty("user.home");
    try {
      PlatformSetup.apply(
          OsTraits.of("Windows 11"), new SettingsLocation(SettingsMode.EXPLICIT, temp));
      PlatformSetup.apply(OsTraits.of("Linux"), new SettingsLocation(SettingsMode.PER_USER, temp));
      assertEquals(home, System.getProperty("user.home"));
      PlatformSetup.apply(OsTraits.of("Linux"), new SettingsLocation(SettingsMode.EXPLICIT, temp));
      assertEquals(temp.toString(), System.getProperty("user.home"));
      Path portable = temp.resolve("portable");
      PlatformSetup.apply(
          OsTraits.of("Linux"), new SettingsLocation(SettingsMode.PORTABLE, portable));
      assertEquals(portable.toString(), System.getProperty("user.home"));
    } finally {
      System.setProperty("user.home", home);
    }
  }

  /** Another account can put the link into a settings folder it can write. */
  @Test
  void aLinkedCacheFolderHoldsNoBrowserData() throws Exception {
    assumeTrue(File.separatorChar == '/', "symbolic links need privileges on Windows");
    Path settings = Files.createDirectory(temp.resolve("settings"));
    Path target = Files.createDirectories(temp.resolve("target").resolve("webview2")).getParent();
    Files.createSymbolicLink(settings.resolve("cache"), target);
    final List<String> reasons = new ArrayList<String>();
    FileConfinement asking =
        new FileConfinement() {
          @Override
          public void confineHome(boolean perUser, Path folder) {}

          @Override
          public boolean placeBrowserData(BrowserData data) {
            try {
              data.folder();
              return true;
            } catch (IOException e) {
              reasons.add(e.getMessage());
              return false;
            }
          }

          @Override
          public boolean embedsGuide(boolean perUser) {
            return true;
          }
        };
    assertFalse(PlatformSetup.apply(asking, new SettingsLocation(SettingsMode.EXPLICIT, settings)));
    assertEquals(
        List.of(settings.resolve("cache").resolve("webview2") + " leads through a link"), reasons);
  }

  @Test
  void onWindowsTheWebView2DataFolderIsInTheSettingsCache() throws Exception {
    String before = System.getProperty(FileConfinement.EDGE_DATA_DIR);
    String home = System.getProperty("user.home");
    try {
      System.clearProperty(FileConfinement.EDGE_DATA_DIR);
      PlatformSetup.apply(OsTraits.of("Linux"), new SettingsLocation(SettingsMode.PER_USER, temp));
      assertNull(System.getProperty(FileConfinement.EDGE_DATA_DIR));

      Path roaming = temp.resolve("roaming");
      SettingsLocation perUser =
          SettingsLocation.resolve(
              null, null, OsTraits.of("Windows 11"), Map.of("APPDATA", roaming.toString()), home);
      assertEquals(SettingsMode.PER_USER, perUser.mode());
      assertWebView2(roaming.resolve("QLogg"), perUser);

      Path installed = Files.createDirectories(temp.resolve("installed"));
      Files.writeString(installed.resolve(SettingsLocation.SETTINGS_FILE), "");
      SettingsLocation portable =
          SettingsLocation.resolve(
              null,
              installed.toString(),
              OsTraits.of("Windows 11"),
              Map.of("APPDATA", roaming.toString()),
              home);
      assertEquals(SettingsMode.PORTABLE, portable.mode());
      assertWebView2(installed, portable);

      Path explicit = temp.resolve("explicit");
      assertWebView2(explicit, new SettingsLocation(SettingsMode.EXPLICIT, explicit));
      assertEquals(home, System.getProperty("user.home"));
    } finally {
      if (before == null) {
        System.clearProperty(FileConfinement.EDGE_DATA_DIR);
      } else {
        System.setProperty(FileConfinement.EDGE_DATA_DIR, before);
      }
    }
  }

  @Test
  void aBrowserDataFolderThatCannotBePreparedReturnsFalse() {
    FileConfinement refused =
        new FileConfinement() {
          @Override
          public void confineHome(boolean perUser, Path settings) {}

          @Override
          public boolean placeBrowserData(BrowserData data) {
            return false;
          }

          @Override
          public boolean embedsGuide(boolean perUser) {
            return true;
          }
        };
    assertFalse(PlatformSetup.apply(refused, new SettingsLocation(SettingsMode.PER_USER, temp)));
    assertTrue(
        PlatformSetup.apply(
            OsTraits.of("Linux"), new SettingsLocation(SettingsMode.PER_USER, temp)));
  }

  /** A cleared WebView2 data folder logs one INFO line naming it. */
  @Test
  void aClearedBrowserDataFolderLogsOneInfoLine() {
    final Path folder = temp.resolve("cache").resolve("webview2");
    FileConfinement clearing =
        new FileConfinement() {
          @Override
          public void confineHome(boolean perUser, Path settings) {}

          @Override
          public boolean placeBrowserData(BrowserData data) {
            data.cleared(folder);
            return true;
          }

          @Override
          public boolean embedsGuide(boolean perUser) {
            return true;
          }
        };
    final List<String> records = new ArrayList<String>();
    Handler capture =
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
    Logger logger = Logger.getLogger(PlatformSetup.class.getName());
    logger.addHandler(capture);
    try {
      assertTrue(PlatformSetup.apply(clearing, new SettingsLocation(SettingsMode.PER_USER, temp)));
    } finally {
      logger.removeHandler(capture);
    }
    assertEquals(
        List.of("INFO Cleared WebView2 data folder " + folder + " to give the user write access"),
        records);
  }

  private static void assertWebView2(Path settings, SettingsLocation location) {
    assertTrue(PlatformSetup.apply(OsTraits.of("Windows 11"), location));
    assertEquals(
        settings.resolve("cache").resolve("webview2").toString(),
        System.getProperty(FileConfinement.EDGE_DATA_DIR));
  }
}
