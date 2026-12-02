package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.cli.SessionMode;
import io.github.ajdailey.qlogg.app.cli.StartupRequest;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.ipc.InstanceServer;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.testkit.Poll;
import io.github.ajdailey.qlogg.core.util.os.FileConfinement;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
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

  private static StartupRequest handoff(Path file) {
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

  @Test
  void aLaunchClaimsTheLockAPrimaryReleasedDuringItsHandoff() throws Exception {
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
                Thread.sleep(200);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              ending.close();
            }
          });
      Launcher launcher = launcher();
      assertEquals(
          Launcher.Handoff.PRIMARY, launcher.handOff(temp, handoff(temp.resolve("a.log"))));
      assertNotNull(launcher.primary());
      launcher.primary().close();
    }
  }

  @Test
  void sixteenLaunchesOfAnEndingPrimaryLeaveOnePrimaryAndTheRestHanded() throws Exception {
    final List<Launcher.Handoff> outcomes = new CopyOnWriteArrayList<Launcher.Handoff>();
    final List<FileRequest> received = new CopyOnWriteArrayList<FileRequest>();
    final List<InstanceServer> successors = new CopyOnWriteArrayList<InstanceServer>();
    final InstanceServer.Receiver receiver =
        new InstanceServer.Receiver() {
          @Override
          public boolean deliver(List<FileRequest> files, boolean follow) {
            received.addAll(files);
            return true;
          }
        };
    final int launches = 16;
    try (Workers workers = new Workers(1, new Launcher.FailureLogger())) {
      InstanceServer ending = InstanceServer.claim(temp);
      assertNotNull(ending);
      assertTrue(ending.start(workers));
      for (int i = 0; i < launches; i++) {
        final StartupRequest request = handoff(temp.resolve("launch" + i + ".log"));
        final Workers threads = workers;
        workers.start(
            Workers.Kind.IPC,
            new Runnable() {
              @Override
              public void run() {
                Launcher launcher = launcher();
                Launcher.Handoff outcome = launcher.handOff(temp, request);
                if (outcome == Launcher.Handoff.PRIMARY) {
                  successors.add(launcher.primary());
                  launcher.primary().start(threads);
                  launcher.primary().deliverTo(receiver);
                }
                outcomes.add(outcome);
              }
            });
      }
      Thread.sleep(200);
      ending.close();
      boolean ended =
          Poll.until(
              new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                  return outcomes.size() == launches;
                }
              },
              Duration.ofSeconds(30));
      for (InstanceServer successor : successors) {
        successor.close();
      }
      assertTrue(ended, outcomes.toString());
    }
    assertEquals(1, Collections.frequency(outcomes, Launcher.Handoff.PRIMARY), outcomes.toString());
    assertEquals(
        launches - 1,
        Collections.frequency(outcomes, Launcher.Handoff.HANDED),
        outcomes.toString());
    assertEquals(launches - 1, received.size());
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

  private static void assertWebView2(Path settings, SettingsLocation location) {
    PlatformSetup.apply(OsTraits.of("Windows 11"), location);
    assertEquals(
        settings.resolve("cache").resolve("webview2").toString(),
        System.getProperty(FileConfinement.EDGE_DATA_DIR));
  }
}
