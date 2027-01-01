package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.cli.SessionMode;
import io.github.ajdailey.qlogg.app.cli.StartupRequest;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.ErrorExitMarker;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.Session;
import io.github.ajdailey.qlogg.app.config.SessionLock;
import io.github.ajdailey.qlogg.app.config.SessionStore;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.config.WindowState;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.testkit.Poll;
import io.github.ajdailey.qlogg.ui.swt.MainWindow;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Startup to shutdown through the composed application, on the test thread as UI thread. */
@Tag("swt")
class GuiTest {
  private static final long BOUND_NANOS = TimeUnit.SECONDS.toNanos(10);
  private final List<String> exitNotices = new ArrayList<String>();
  private Path crashNotice;

  @TempDir Path temp;

  @Test
  void theFirstWindowTakesItsSessionBoundsElseTheSettingsOnes() {
    WindowState conf = new WindowState(10, 20, 800, 600, false);
    WindowState own = new WindowState(78, 78, 900, 600, true);
    assertEquals(conf, Gui.firstWindow(List.of(), conf));
    assertEquals(conf, Gui.firstWindow(List.of(new Session(List.of(), -1)), conf));
    assertEquals(own, Gui.firstWindow(List.of(new Session(List.of(), -1, 0, false, own)), conf));
  }

  @Test
  void opensFileAtRequestedSizeThenShutsDownWithoutLeakingThreads() throws Exception {
    Path log = Files.createFile(temp.resolve("app.log"));
    StartupRequest request =
        new StartupRequest(
            List.of(new FileRequest(log, 0)),
            false,
            SessionMode.DEFAULT,
            900,
            600,
            50,
            40,
            null,
            true);
    final List<String> observed = new ArrayList<String>();
    final Workers[] owned = new Workers[1];
    Gui.Observer observer =
        new Gui.Observer() {
          @Override
          public void opened(
              final MainWindow window, final ApplicationController controller, Workers workers) {
            owned[0] = workers;
            final Display display = window.shell().getDisplay();
            final long deadline = System.nanoTime() + BOUND_NANOS;
            display.timerExec(
                20,
                new Runnable() {
                  @Override
                  public void run() {
                    Rectangle area = window.shell().getClientArea();
                    boolean ready =
                        window.shell().getText().equals("app.log - QLogg")
                            && area.width == 900
                            && area.height == 600;
                    if (ready || System.nanoTime() > deadline) {
                      observed.add(window.shell().getText());
                      observed.add(area.width + "x" + area.height);
                      observed.add(window.shell().getLocation().toString());
                      controller.shutdown();
                    } else {
                      display.timerExec(20, this);
                    }
                  }
                });
          }
        };
    PrintStream err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
    assertEquals(
        0,
        new Gui(
                request,
                new ConfigStore(
                    new SettingsLocation(SettingsMode.EXPLICIT, temp.resolve("settings"))),
                Preferences.DEFAULTS,
                err,
                observer,
                new RecordingPrograms())
            .run());
    assertEquals(3, observed.size(), observed.toString());
    assertEquals(List.of("app.log - QLogg", "900x600"), observed.subList(0, 2));
    // GTK 4 has no API to move a toplevel window; the shell reads 0,0 there.
    if (!"1".equals(System.getenv("SWT_GTK4"))) {
      assertEquals("Point {50, 40}", observed.get(2));
    }

    assertTrue(
        Poll.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return owned[0].liveThreads() == 0;
              }
            },
            Duration.ofSeconds(10)));
    for (Thread thread : Thread.getAllStackTraces().keySet()) {
      assertTrue(!thread.getName().startsWith("qlogg-") || !thread.isAlive(), thread.getName());
    }
  }

  @Test
  void theFirstWindowShowsWhatTheStartScriptSaid() {
    final String said = "QLogg does not use /mock/qlogg.vmoptions: mock.";
    StartupRequest request =
        new StartupRequest(List.of(), false, SessionMode.NEW, 900, 480, null, null, null, true);
    final List<Boolean> shown = new ArrayList<Boolean>();
    Gui.Observer observer =
        new Gui.Observer() {
          @Override
          public void opened(
              final MainWindow window, final ApplicationController controller, Workers workers) {
            final Display display = window.shell().getDisplay();
            final long deadline = System.nanoTime() + BOUND_NANOS;
            display.timerExec(
                20,
                new Runnable() {
                  @Override
                  public void run() {
                    boolean found = showsText(window.shell(), said);
                    if (found || System.nanoTime() > deadline) {
                      shown.add(found);
                      controller.shutdown();
                    } else {
                      display.timerExec(20, this);
                    }
                  }
                });
          }
        };
    ConfigStore config =
        new ConfigStore(new SettingsLocation(SettingsMode.EXPLICIT, temp.resolve("settings")));
    PrintStream err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
    assertEquals(
        0,
        new Gui(request, config, Preferences.DEFAULTS, err, observer, new RecordingPrograms())
            .withScriptNotice(said)
            .run());
    assertEquals(List.of(Boolean.TRUE), shown);
  }

  @Test
  void aFailingUiTaskIsLoggedAndTheWindowStaysOpen() {
    StartupRequest request =
        new StartupRequest(List.of(), false, SessionMode.NEW, 640, 480, null, null, null, true);
    final List<Boolean> open = new ArrayList<Boolean>();
    Gui.Observer observer =
        new Gui.Observer() {
          @Override
          public void opened(
              final MainWindow window, final ApplicationController controller, Workers workers) {
            final Display display = window.shell().getDisplay();
            display.asyncExec(new Failure(new IllegalStateException("mock listener failure")));
            // The second hop runs after any task the failure's handling queued.
            display.asyncExec(
                new Runnable() {
                  @Override
                  public void run() {
                    display.asyncExec(
                        new Runnable() {
                          @Override
                          public void run() {
                            open.add(!window.shell().isDisposed());
                            controller.shutdown();
                          }
                        });
                  }
                });
          }
        };
    assertEquals(0, run(request, observer));
    assertEquals(List.of(Boolean.TRUE), open);
  }

  @Test
  void moreThanTenUiFailuresInOneSecondQuitWithTheSessionSaved() throws Exception {
    run(UiFailures.LIMIT + 1, new IllegalStateException("mock listener failure"));
  }

  @Test
  void aUiErrorQuitsWithTheSessionSaved() throws Exception {
    run(1, new Error("mock error"));
  }

  /**
   * Opens a file as the session owner, posts {@code failures} tasks that throw {@code thrown}, and
   * checks the quit status and the saved session.
   */
  private void run(final int failures, final Throwable thrown) throws Exception {
    Files.createDirectories(temp.resolve("settings"));
    final Path log = temp.resolve("app.log");
    Files.writeString(log, "one\ntwo\n", StandardCharsets.US_ASCII);
    StartupRequest request =
        new StartupRequest(
            List.of(new FileRequest(log, 0)),
            false,
            SessionMode.LOAD,
            640,
            480,
            null,
            null,
            null,
            false);
    final int[] ran = new int[1];
    Gui.Observer observer =
        new Gui.Observer() {
          @Override
          public void opened(
              final MainWindow window, final ApplicationController controller, Workers workers) {
            final Display display = window.shell().getDisplay();
            final long deadline = System.nanoTime() + BOUND_NANOS;
            display.timerExec(
                20,
                new Runnable() {
                  @Override
                  public void run() {
                    boolean opened =
                        controller.documents().size() == 1
                            && !controller.documents().get(0).state().indexing();
                    if (!opened && System.nanoTime() < deadline) {
                      display.timerExec(20, this);
                      return;
                    }
                    for (int i = 0; i < failures; i++) {
                      display.asyncExec(
                          new Runnable() {
                            @Override
                            public void run() {
                              ran[0]++;
                              new Failure(thrown).run();
                            }
                          });
                    }
                  }
                });
          }
        };
    ConfigStore config = settings();
    assertEquals(Launcher.EXIT_UI_FAILURE, run(request, observer));
    assertEquals(failures, ran[0]);
    List<Session> saved = config.sessions().loadWindows();
    assertEquals(1, saved.size());
    assertEquals(1, saved.get(0).tabs().size());
    assertEquals(log.toString(), saved.get(0).tabs().get(0).path());
    assertEquals(ErrorExitMarker.State.PENDING, marker().read());
    List<Path> crashes = crashFiles();
    assertEquals(1, crashes.size());
    Path crash = crashes.get(0);
    assertTrue(Files.readString(crash).contains(thrown.toString()));
    assertEquals(String.valueOf(crash.getFileName()), marker().crashFile());
    assertEquals(1, exitNotices.size(), exitNotices.toString());
    assertTrue(exitNotices.get(0).endsWith(String.valueOf(crash.toRealPath())), exitNotices.get(0));
  }

  /** Returns the crash files in the settings directory's logs folder. */
  private List<Path> crashFiles() throws IOException {
    List<Path> found = new ArrayList<Path>();
    Path logs = temp.resolve("settings").resolve(FileLog.FOLDER);
    if (!Files.isDirectory(logs)) {
      return found;
    }
    try (DirectoryStream<Path> files = Files.newDirectoryStream(logs, "crash-*.log")) {
      for (Path file : files) {
        found.add(file);
      }
    }
    return found;
  }

  /** {@link UiFailures} over the test's settings directory, ignoring browser failures. */
  private UiFailures failures(Runnable quit) {
    return new UiFailures(
        System::nanoTime,
        quit,
        marker(),
        new CrashLog(temp.resolve("settings")),
        new UiFailures.BrowserFailures() {
          @Override
          public void fail(String reason) {
            // No guide window.
          }
        });
  }

  @Test
  void aFailureOutOfTheEventLoopGoesToUiFailures() throws IOException {
    Files.createDirectories(temp.resolve("settings"));
    Display display = new Display();
    try {
      final Shell shell = new Shell(display);
      final int[] quits = new int[1];
      UiFailures failures =
          failures(
              new Runnable() {
                @Override
                public void run() {
                  quits[0]++;
                  shell.dispose();
                }
              });
      // No handlers on the Display: SWT rethrows out of readAndDispatch, an asyncExec failure
      // wrapped in an SWTException and a timer task's Error as thrown.
      final Display current = display;
      display.asyncExec(new Failure(new IllegalStateException("mock loop failure")));
      display.asyncExec(
          new Runnable() {
            @Override
            public void run() {
              current.timerExec(0, new Failure(new Error("mock loop error")));
            }
          });
      display.timerExec(
          (int) TimeUnit.NANOSECONDS.toMillis(BOUND_NANOS),
          new Runnable() {
            @Override
            public void run() {
              shell.dispose();
            }
          });
      assertEquals(Launcher.EXIT_UI_FAILURE, Gui.loop(display, failures, openWhile(shell)));
      assertEquals(1, quits[0]);
      assertTrue(shell.isDisposed());
      assertEquals(ErrorExitMarker.State.PENDING, marker().read());
    } finally {
      display.dispose();
    }
  }

  @Test
  void aQuitThatThrowsEndsTheEventLoopWithExit4() throws IOException {
    Files.createDirectories(temp.resolve("settings"));
    Display display = new Display();
    try {
      final Shell shell = new Shell(display);
      UiFailures failures =
          failures(
              new Runnable() {
                @Override
                public void run() {
                  throw new IllegalStateException("mock quit failure");
                }
              });
      display.setErrorHandler(failures::error);
      display.asyncExec(new Failure(new Error("mock error")));
      // Ends a loop that does not stop, so the assertions fail instead of the run hanging.
      display.timerExec(
          (int) TimeUnit.NANOSECONDS.toMillis(BOUND_NANOS),
          new Runnable() {
            @Override
            public void run() {
              shell.dispose();
            }
          });
      assertEquals(Launcher.EXIT_UI_FAILURE, Gui.loop(display, failures, openWhile(shell)));
      assertTrue(failures.quitFailed());
      assertFalse(shell.isDisposed());
      assertEquals(ErrorExitMarker.State.PENDING, marker().read());
      assertEquals(1, crashFiles().size());
    } finally {
      display.dispose();
    }
  }

  @Test
  void aRestoringLaunchAfterAnErrorExitSkipsTheSessionTabsOnceAndShowsTheNotice() throws Exception {
    Path named = errorExit();
    List<String> first = launch(SessionMode.LOAD, List.of(new FileRequest(named, 0)));
    assertEquals(List.of("notice", "named.log"), first);
    assertEquals(ErrorExitMarker.State.ABSENT, marker().read());

    List<String> second = launch(SessionMode.LOAD, List.of());
    assertEquals(List.of("named.log"), second);
  }

  /** Regression: the quit of the start that skipped the session replaced its tabs and marks. */
  @Test
  void theSessionAnErrorExitSkipsIsKeptAndRestoresOnceCopiedBack() throws Exception {
    Path named = errorExit();
    Path session = temp.resolve("settings").resolve(SessionStore.FILE);
    String before = Files.readString(session);
    launch(SessionMode.LOAD, List.of(new FileRequest(named, 0)));
    assertNotEquals(before, Files.readString(session));
    List<Path> copies = sessionCopies();
    assertEquals(1, copies.size());
    assertEquals(before, Files.readString(copies.get(0)));

    Files.copy(copies.get(0), session, StandardCopyOption.REPLACE_EXISTING);
    List<String> titles = launch(SessionMode.LOAD, List.of());
    assertFalse(titles.contains("named.log"), titles.toString());
    assertFalse(titles.isEmpty());
    assertEquals(1, sessionCopies().size());
  }

  @Test
  void aSessionThatCannotBeCopiedIsNotReplaced() throws Exception {
    Path named = errorExit();
    Path session = temp.resolve("settings").resolve(SessionStore.FILE);
    String before = Files.readString(session);
    Files.writeString(temp.resolve("settings").resolve(FileLog.FOLDER), "mock");
    launch(SessionMode.LOAD, List.of(new FileRequest(named, 0)));
    assertEquals(before, Files.readString(session));
    assertEquals(ErrorExitMarker.State.ABSENT, marker().read());
  }

  private List<Path> sessionCopies() throws IOException {
    List<Path> copies = new ArrayList<Path>();
    try (DirectoryStream<Path> files =
        Files.newDirectoryStream(
            temp.resolve("settings").resolve(FileLog.FOLDER), "session-*.conf")) {
      for (Path file : files) {
        copies.add(file);
      }
    }
    return copies;
  }

  @Test
  void aLaunchWithoutRestoreShowsTheNoticeOnceAndTheNextRestoreSkipsTheTabs() throws Exception {
    Path named = errorExit();
    List<String> first = launch(SessionMode.DEFAULT, List.of(new FileRequest(named, 0)));
    assertEquals(List.of("noticeLog", "named.log"), first);
    assertEquals(ErrorExitMarker.State.SHOWN, marker().read());

    List<String> second = launch(SessionMode.DEFAULT, List.of(new FileRequest(named, 0)));
    assertEquals(List.of("named.log"), second);
    assertEquals(ErrorExitMarker.State.SHOWN, marker().read());

    List<String> restoring = launch(SessionMode.LOAD, List.of(new FileRequest(named, 0)));
    assertEquals(List.of("named.log"), restoring);
    assertEquals(ErrorExitMarker.State.ABSENT, marker().read());
  }

  @Test
  void theNoticeNamesTheCrashFileTheMarkerRecords() throws Exception {
    Path named = errorExit();
    String name = CrashLog.fileName(Instant.EPOCH, 7);
    assertTrue(marker().write(name));
    crashNotice = temp.resolve("settings").resolve(FileLog.FOLDER).resolve(name);
    List<String> first = launch(SessionMode.DEFAULT, List.of(new FileRequest(named, 0)));
    assertEquals(List.of("noticeLogFile", "named.log"), first);
  }

  @Test
  void aMarkerNamingAnotherFileShowsTheNoticeWithoutAFile() throws Exception {
    Path named = errorExit();
    assertTrue(marker().write("../qlogg.conf"));
    List<String> first = launch(SessionMode.LOAD, List.of(new FileRequest(named, 0)));
    assertEquals(List.of("notice", "named.log"), first);
  }

  /**
   * Saves a session holding {@code restored.log}, writes the marker as {@link UiFailures} does when
   * no crash file was written, and returns {@code named.log} for the command line.
   */
  private Path errorExit() throws Exception {
    Files.createDirectories(temp.resolve("settings"));
    Path restored = temp.resolve("restored.log");
    Path named = temp.resolve("named.log");
    Files.writeString(restored, "one\n", StandardCharsets.US_ASCII);
    Files.writeString(named, "two\n", StandardCharsets.US_ASCII);
    assertTrue(
        settings()
            .sessions()
            .save(
                new Session(
                    List.of(new Session.Tab(restored.toString(), "", false, new long[0])), 0)));
    assertTrue(marker().write());
    return named;
  }

  // Remembered window state.

  @Test
  void aCommandLineSizeIsNotSavedBackAndTheSessionKeepsItsBounds() throws Exception {
    WindowState conf = new WindowState(10, 20, 800, 500, true);
    WindowState own = new WindowState(30, 40, 700, 400, false);
    Preferences saved = remembering(conf);
    Path restored = Files.writeString(temp.resolve("restored.log"), "one\n");
    assertTrue(
        settings()
            .sessions()
            .save(
                new Session(
                    List.of(new Session.Tab(restored.toString(), "", false, new long[0])),
                    0,
                    0,
                    false,
                    own)));
    StartupRequest request =
        new StartupRequest(List.of(), false, SessionMode.LOAD, 900, 600, null, null, null, false);
    assertEquals(List.of("restored.log"), launch(request, saved, false));
    Preferences after = settings().load();
    assertEquals(conf, after.state().window());
    assertEquals(saved.state().split(), after.state().split());
    assertEquals(own, settings().sessions().loadWindows().get(0).window());
  }

  @Test
  void aMultipleInstanceWindowIsNotSavedBack() throws Exception {
    WindowState conf = new WindowState(10, 20, 800, 500, true);
    Preferences saved = remembering(conf);
    Path log = Files.writeString(temp.resolve("m.log"), "one\n");
    StartupRequest request =
        new StartupRequest(
            List.of(new FileRequest(log, 0)),
            false,
            SessionMode.DEFAULT,
            null,
            null,
            null,
            null,
            null,
            true);
    assertEquals(List.of("m.log"), launch(request, saved, true));
    Preferences after = settings().load();
    assertEquals(conf, after.state().window());
    assertEquals(saved.state().split(), after.state().split());
  }

  /**
   * A launch whose handoff failed while another instance holds the session lock restores no session
   * and saves neither the session nor its window placement.
   */
  @Test
  void aLaunchWithoutTheSessionLockRestoresAndSavesNothing() throws Exception {
    WindowState conf = new WindowState(10, 20, 800, 500, true);
    WindowState own = new WindowState(30, 40, 700, 400, false);
    Preferences saved = remembering(conf);
    Path restored = Files.writeString(temp.resolve("restored.log"), "one\n");
    assertTrue(
        settings()
            .sessions()
            .save(
                new Session(
                    List.of(new Session.Tab(restored.toString(), "", false, new long[0])),
                    0,
                    0,
                    false,
                    own)));
    Path log = Files.writeString(temp.resolve("alone.log"), "two\n");
    StartupRequest request =
        new StartupRequest(
            List.of(new FileRequest(log, 0)),
            false,
            SessionMode.LOAD,
            null,
            null,
            null,
            null,
            null,
            false);
    try (SessionLock held = SessionLock.acquire(settings().location())) {
      assertNotNull(held);
      assertEquals(List.of("alone.log"), launch(request, saved, true));
    }
    Preferences after = settings().load();
    assertEquals(conf, after.state().window());
    assertEquals(saved.state().split(), after.state().split());
    List<Session> session = settings().sessions().loadWindows();
    assertEquals(1, session.size());
    assertEquals(restored.toString(), session.get(0).tabs().get(0).path());
    assertEquals(own, session.get(0).window());
  }

  /**
   * A launch that becomes the primary while the old one quits takes the session lock at once: the
   * quit releases it after the session save, not when the process ends.
   */
  @Test
  void theQuitReleasesTheSessionLockAfterTheSave() throws Exception {
    Files.createDirectories(temp.resolve("settings"));
    StartupRequest request =
        new StartupRequest(List.of(), false, SessionMode.LOAD, 640, 480, null, null, null, false);
    final List<Object> taken = new ArrayList<Object>();
    Gui.Observer observer =
        new Gui.Observer() {
          @Override
          public void opened(
              MainWindow window, final ApplicationController controller, Workers workers) {
            controller
                .windowSet()
                .addQuitListener(
                    new Runnable() {
                      @Override
                      public void run() {
                        long start = System.nanoTime();
                        try (SessionLock lock = SessionLock.acquire(settings().location())) {
                          taken.add(lock != null);
                          taken.add(System.nanoTime() - start < SessionLock.WAIT.toNanos());
                        } catch (IOException e) {
                          taken.add(e);
                        }
                      }
                    });
            window
                .shell()
                .getDisplay()
                .asyncExec(
                    new Runnable() {
                      @Override
                      public void run() {
                        controller.shutdown();
                      }
                    });
          }
        };
    assertEquals(0, run(request, observer));
    assertEquals(List.of(Boolean.TRUE, Boolean.TRUE), taken);
  }

  /** Saves and returns settings holding a remembered window and split. */
  private Preferences remembering(WindowState window) throws IOException {
    Files.createDirectories(temp.resolve("settings"));
    Preferences saved =
        Preferences.DEFAULTS.withState(Preferences.DEFAULTS.state().withWindow(window, 40));
    assertTrue(settings().save(Preferences.DEFAULTS, saved));
    return settings().load();
  }

  /**
   * Runs a launch with the files, waits until one tab is indexed and no index thread runs, so the
   * launch's opens have ended, and returns "notice" or "noticeLog" when an error-exit notice showed
   * at open, then the tab titles.
   */
  private List<String> launch(SessionMode mode, List<FileRequest> files) {
    return launch(
        new StartupRequest(files, false, mode, 640, 480, null, null, null, false),
        Preferences.DEFAULTS,
        false);
  }

  /**
   * Runs a launch as {@link #launch(SessionMode, List)} does, with the settings given; with {@code
   * resize}, the window is resized before the shutdown.
   */
  private List<String> launch(
      StartupRequest request, Preferences preferences, final boolean resize) {
    final List<String> observed = new ArrayList<String>();
    Gui.Observer observer =
        new Gui.Observer() {
          @Override
          public void opened(
              final MainWindow window, final ApplicationController controller, Workers workers) {
            if (showsText(window.shell(), UiText.NOTICE_ERROR_EXIT.text())) {
              observed.add("notice");
            }
            if (showsText(window.shell(), UiText.NOTICE_ERROR_EXIT_LOG.text())) {
              observed.add("noticeLog");
            }
            if (crashNotice != null
                && showsText(
                    window.shell(), UiText.NOTICE_ERROR_EXIT_LOG_FILE.format(crashNotice))) {
              observed.add("noticeLogFile");
            }
            final Display display = window.shell().getDisplay();
            final long deadline = System.nanoTime() + BOUND_NANOS;
            display.timerExec(
                20,
                new Runnable() {
                  @Override
                  public void run() {
                    // The launch opens its files in order on one index thread.
                    boolean opened =
                        !controller.documents().isEmpty()
                            && !controller.documents().get(0).state().indexing()
                            && !workers.liveThreadNames().contains(Workers.Kind.INDEX.prefix());
                    if (!opened && System.nanoTime() < deadline) {
                      display.timerExec(20, this);
                      return;
                    }
                    // Runs after the openings the ended thread posted.
                    display.asyncExec(
                        new Runnable() {
                          @Override
                          public void run() {
                            for (int i = 0; i < controller.documents().size(); i++) {
                              observed.add(controller.documents().get(i).state().title());
                            }
                            if (resize) {
                              window.shell().setMaximized(false);
                              window.shell().setSize(520, 410);
                            }
                            controller.shutdown();
                          }
                        });
                  }
                });
          }
        };
    assertEquals(0, run(request, preferences, observer));
    return observed;
  }

  private static boolean showsText(Control control, String text) {
    if (control instanceof Label label && text.equals(label.getText())) {
      return true;
    }
    if (control instanceof Composite composite) {
      for (Control child : composite.getChildren()) {
        if (showsText(child, text)) {
          return true;
        }
      }
    }
    return false;
  }

  private ErrorExitMarker marker() {
    return new ErrorExitMarker(
        new SettingsLocation(SettingsMode.EXPLICIT, temp.resolve("settings")));
  }

  private ConfigStore settings() {
    return new ConfigStore(new SettingsLocation(SettingsMode.EXPLICIT, temp.resolve("settings")));
  }

  private int run(StartupRequest request, Gui.Observer observer) {
    return run(request, Preferences.DEFAULTS, observer);
  }

  private int run(StartupRequest request, Preferences preferences, Gui.Observer observer) {
    PrintStream err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
    return new Gui(request, settings(), preferences, err, observer, new RecordingPrograms())
        .withExitNotice(
            new ExitNotice() {
              @Override
              public void show(String text) {
                exitNotices.add(text);
              }
            })
        .run();
  }

  /** A UI task that throws. */
  private static final class Failure implements Runnable {
    private final Throwable thrown;

    Failure(Throwable thrown) {
      this.thrown = thrown;
    }

    @Override
    public void run() {
      if (thrown instanceof Error error) {
        throw error;
      }
      throw (RuntimeException) thrown;
    }
  }

  private static BooleanSupplier openWhile(final Shell shell) {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return !shell.isDisposed();
      }
    };
  }
}
