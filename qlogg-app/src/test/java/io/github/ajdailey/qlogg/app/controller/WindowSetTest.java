package io.github.ajdailey.qlogg.app.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.about.AboutInfo;
import io.github.ajdailey.qlogg.app.about.UserGuide;
import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.Session;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.config.WindowState;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.log.LogFiles;
import io.github.ajdailey.qlogg.app.log.RecentLog;
import io.github.ajdailey.qlogg.app.theme.ThemeListener;
import io.github.ajdailey.qlogg.app.theme.ThemeService;
import io.github.ajdailey.qlogg.app.view.ManualUiDispatcher;
import io.github.ajdailey.qlogg.app.view.SearchOptions;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.core.concurrent.MemoryBudget;
import io.github.ajdailey.qlogg.core.concurrent.MemoryShare;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.search.MatchMode;
import io.github.ajdailey.qlogg.core.testkit.Poll;
import io.github.ajdailey.qlogg.core.util.os.FileConfinement;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Several main windows over one {@link WindowSet}, the handoff target and the Help items. */
class WindowSetTest {
  private static final Duration BOUND = Duration.ofSeconds(20);

  @TempDir Path temp;

  private final ManualUiDispatcher ui = new ManualUiDispatcher();
  private final List<FakeView> views = new ArrayList<FakeView>();
  private final List<WindowState> created = new ArrayList<WindowState>();
  private final FakeLogFiles logFiles = new FakeLogFiles();
  private final RecentLog recent = new RecentLog(10, 200);
  private final MemoryBudget budget = MemoryBudget.of(1L << 28);
  private final GatedCharset gate = new GatedCharset();
  private Workers workers;
  private ConfigStore config;
  private WindowSet set;
  private ApplicationController first;
  private FakeView firstView;
  private final List<Boolean> preferred = new ArrayList<Boolean>();

  /** A log file that opens unless told to fail. */
  private final class FakeLogFiles implements LogFiles {
    volatile boolean attached;
    volatile boolean fail;
    volatile String failMessage = "mock failure";

    @Override
    public Path directory() {
      return temp.resolve("logs");
    }

    @Override
    public boolean attached() {
      return attached;
    }

    @Override
    public void attach() throws IOException {
      if (fail) {
        throw new IOException(failMessage);
      }
      attached = true;
    }

    @Override
    public void detach() {
      attached = false;
    }
  }

  @BeforeEach
  void setUp() {
    workers =
        new Workers(
            2,
            new Thread.UncaughtExceptionHandler() {
              @Override
              public void uncaughtException(Thread thread, Throwable error) {
                throw new AssertionError("worker failed", error);
              }
            });
    config = ApplicationControllerTest.config(temp);
    set =
        new WindowSet(
            workers,
            ui,
            ApplicationControllerTest.services(workers, budget, gate),
            config,
            Preferences.DEFAULTS,
            new ThemeService() {
              @Override
              public boolean systemDark() {
                return false;
              }

              @Override
              public void addListener(ThemeListener listener) {
                // The setting never changes.
              }

              @Override
              public void preferDark(boolean dark) {
                preferred.add(dark);
              }
            });
    set.setLogging(recent, logFiles);
    set.setFactory(
        new WindowSet.Factory() {
          @Override
          public ApplicationController create(
              WindowSet owner, WindowGeometry.Request at, boolean maximized) {
            created.add(new WindowState(at.x(), at.y(), at.width(), at.height(), maximized));
            FakeView view = new FakeView();
            views.add(view);
            return new ApplicationController(owner, view);
          }
        });
    firstView = new FakeView();
    views.add(firstView);
    first = new ApplicationController(set, firstView);
  }

  @AfterEach
  void tearDown() throws InterruptedException {
    set.quit();
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            for (FakeView view : views) {
              if (!view.disposed) {
                return false;
              }
            }
            return true;
          }
        });
    assertTrue(
        Poll.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return workers.liveThreads() == 0;
              }
            },
            BOUND));
    for (FakeView view : views) {
      view.assertConfined();
    }
  }

  private void runUntil(BooleanSupplier condition) throws InterruptedException {
    assertTrue(ui.runUntil(condition, BOUND));
  }

  private Path log(String name) throws IOException {
    return Files.writeString(temp.resolve(name), "one\ntwo\n");
  }

  private void openIn(final ApplicationController window, Path file) throws InterruptedException {
    final int before = window.documents().size();
    window.open(List.of(new FileRequest(file, 0)), false);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return window.documents().size() == before + 1;
          }
        });
  }

  @Test
  void aThemeSwitchReachesNativeControlsWithoutANotice() {
    first.execute(CommandId.THEME_DARK);
    first.execute(CommandId.THEME_LIGHT);
    assertEquals(List.of(true, false), preferred);
    assertEquals(List.of(), firstView.infos);
  }

  @Test
  void aSaveOverAFileOpenInAnotherWindowIsRefused() throws Exception {
    openIn(first, log("source.log"));
    first.execute(CommandId.NEW_WINDOW);
    ApplicationController second = set.windows().get(1);
    Path other = log("other.log");
    openIn(second, other);
    firstView.saveTarget = other;
    first.execute(CommandId.SAVE_SELECTION);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return !firstView.errors.isEmpty();
          }
        });
    assertTrue(firstView.errors.get(0).contains(UiText.SAVE_OPEN_FILE.text()));
    assertEquals("one\ntwo\n", Files.readString(other));
  }

  @Test
  void handedFilesGoToTheWindowActivatedLast() throws Exception {
    first.execute(CommandId.NEW_WINDOW);
    assertEquals(2, set.windows().size());
    final ApplicationController second = set.windows().get(1);
    assertSame(second, set.target());
    set.openHandoff(List.of(new FileRequest(log("a.log"), 0)), false);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return second.documents().size() == 1;
          }
        });
    assertEquals(1, views.get(1).raised);
    assertTrue(first.documents().isEmpty());

    first.windowActivated();
    set.openHandoff(List.of(new FileRequest(log("b.log"), 0)), true);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return first.documents().size() == 1;
          }
        });
    assertTrue(first.documents().get(0).following());
    assertEquals(1, firstView.raised);
  }

  private void awaitWorkers() throws InterruptedException {
    assertTrue(
        Poll.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return workers.liveThreads() == 0;
              }
            },
            BOUND));
  }

  @Test
  void aFailedSettingsSaveIsRetriedByTheNextSave() throws Exception {
    // A non-empty folder where the save moves its file makes the move fail on every OS. Held
    // timers keep the retry's save from racing the folder's removal.
    ui.holdTimers(ManualUiDispatcher.EVERY_DELAY);
    Path blocker = Files.createDirectories(temp.resolve(SettingsLocation.SETTINGS_FILE));
    Files.writeString(blocker.resolve("keep.txt"), "mock\n");
    set.preferencesChanged(Preferences.DEFAULTS.withSplitPercent(42));
    set.flushSettings();
    awaitWorkers();
    ui.runPending();
    Files.delete(blocker.resolve("keep.txt"));
    Files.delete(blocker);
    set.flushSettings();
    awaitWorkers();
    assertEquals(42, config.load().splitPercent());
  }

  @Test
  void quitSavesEveryWindowsTabs() throws Exception {
    first.setSessionOwner(true);
    first.execute(CommandId.NEW_WINDOW);
    ApplicationController second = set.windows().get(1);
    openIn(first, log("a.log"));
    openIn(second, log("b.log"));
    final List<String> order = new ArrayList<String>();
    set.addQuitListener(
        new Runnable() {
          @Override
          public void run() {
            order.add("quit");
          }
        });
    set.addFinishListener(
        new Runnable() {
          @Override
          public void run() {
            order.add("finish");
          }
        });
    first.execute(CommandId.QUIT);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return views.get(0).disposed && views.get(1).disposed;
          }
        });
    assertEquals(List.of("quit", "finish"), order);
    List<Session> saved = config.sessions().loadWindows();
    assertEquals(2, saved.size());
    assertTrue(saved.get(0).tabs().get(0).path().endsWith("a.log"));
    assertTrue(saved.get(1).tabs().get(0).path().endsWith("b.log"));
  }

  /**
   * The quit listener closes the handoff listener and releases the instance lock, so a launch that
   * then becomes the primary must find the session written.
   */
  @Test
  void theQuitListenersRunAfterTheSessionIsWritten() throws Exception {
    first.setSessionOwner(true);
    openIn(first, log("a.log"));
    final List<Integer> written = new ArrayList<Integer>();
    set.addQuitListener(
        new Runnable() {
          @Override
          public void run() {
            written.add(config.sessions().loadWindows().size());
          }
        });
    first.execute(CommandId.QUIT);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return views.get(0).disposed;
          }
        });
    assertEquals(List.of(1), written);
  }

  @Test
  void eachWindowsBoundsAreSavedAndASessionWindowOpensAtItsOwn() throws Exception {
    first.setSessionOwner(true);
    assertNotNull(set.openWindow(new WindowState(130, 130, 700, 500, true)));
    assertNotNull(set.openWindow());
    assertEquals(
        List.of(
            new WindowState(130, 130, 700, 500, true),
            new WindowState(null, null, null, null, false)),
        created);
    firstView.window = new WindowState(78, 78, 900, 600, false);
    views.get(1).window = new WindowState(130, 130, 700, 500, true);
    views.get(2).window = WindowState.UNKNOWN;
    first.execute(CommandId.QUIT);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return views.get(0).disposed && views.get(1).disposed && views.get(2).disposed;
          }
        });
    List<Session> saved = config.sessions().loadWindows();
    assertEquals(new WindowState(78, 78, 900, 600, false), saved.get(0).window());
    assertEquals(new WindowState(130, 130, 700, 500, true), saved.get(1).window());
    assertEquals(WindowState.UNKNOWN, saved.get(2).window());
  }

  @Test
  void searchTogglesSetInOneWindowSeedADocumentOpenedInAnother() throws Exception {
    first.execute(CommandId.NEW_WINDOW);
    ApplicationController second = set.windows().get(1);
    openIn(first, log("a.log"));
    SearchOptions used =
        SearchOptions.DEFAULTS
            .withMode(MatchMode.LITERAL)
            .withCaseSensitive(false)
            .withWholeWord(true)
            .withKeepResults(true);
    first.documents().get(0).search().run("two", used.withInSelection(true));

    openIn(second, log("b.log"));
    assertEquals(used, second.documents().get(0).search().options());
    openIn(first, log("c.log"));
    assertEquals(used, first.documents().get(1).search().options());
  }

  /** The settings are shared by the windows, so the open tabs of each window follow a toggle. */
  @Test
  void whitespaceAndAnsiTogglesReachTheOpenTabsOfEveryWindow() throws Exception {
    first.execute(CommandId.NEW_WINDOW);
    ApplicationController second = set.windows().get(1);
    openIn(first, log("a.log"));
    openIn(second, log("b.log"));
    DocumentController other = first.documents().get(0);
    second.execute(CommandId.HIDE_ANSI);
    second.execute(CommandId.TOGGLE_WHITESPACE);
    assertTrue(other.document().hideAnsi());
    assertTrue(other.whitespace());
    assertTrue(other.filtered().whitespace());
  }

  private static Session.Tab entry(Path file, Session.Derived derived) {
    return new Session.Tab(
        file.toString(), "", false, new long[0], List.of(), 0, 0, false, List.of(), derived);
  }

  private static Session.Derived derivedFrom(int window, int tab) {
    return new Session.Derived(
        window, tab, "two", RememberedState.toggles(SearchOptions.DEFAULTS), -1, -1, "");
  }

  private static BooleanSupplier tabs(final ApplicationController window, final int count) {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return window.documents().size() == count;
      }
    };
  }

  /** Regression: the filter tab was looked for only in the window that restored its parent. */
  @Test
  void aParentMovedDuringTheRestoreKeepsItsFilterTab() throws Exception {
    Path parent = log("a.log");
    Path held = latin1("held.log");
    gate.arm();
    first.restoreSession(
        new Session(
            List.of(entry(parent, null), entry(held, null), entry(parent, derivedFrom(0, 0))), 0));
    assertTrue(gate.awaitHeld());
    runUntil(tabs(first, 1));
    first.moveToNewWindow(first.documents().get(0), null, null);
    final ApplicationController second = set.windows().get(1);
    runUntil(tabs(second, 1));
    gate.release();
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return first.documents().size() + second.documents().size() == 3;
          }
        });
  }

  /** Regression: a finished window's shown filter tab was saved as another tab's place. */
  @Test
  void aSaveKeepsTheShownFilterTabWhoseParentsWindowStillRestores() throws Exception {
    first.execute(CommandId.NEW_WINDOW);
    final ApplicationController second = set.windows().get(1);
    Path held = latin1("held.log");
    Path other = log("b.log");
    gate.arm();
    first.restoreSession(new Session(List.of(entry(log("a.log"), null), entry(held, null)), 0));
    second.restoreSession(
        new Session(List.of(entry(other, null), entry(log("a.log"), derivedFrom(0, 0))), 1));
    assertTrue(gate.awaitHeld());
    runUntil(tabs(first, 1));
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return !second.restoring();
          }
        });
    assertTrue(first.restoring());
    set.flushSettings();
    awaitWorkersSaved();
    List<Session> saved = config.sessions().loadWindows();
    gate.release();
    assertEquals(2, saved.get(0).tabs().size());
    assertEquals(1, saved.get(1).active());
    assertEquals(0, saved.get(1).tabs().get(1).derived().parentWindow());
  }

  /** Regression: the last file delivered replaced the filter tab the session showed. */
  @Test
  void aFilterTabOfAnotherWindowsFileStaysTheShownTab() throws Exception {
    first.execute(CommandId.NEW_WINDOW);
    final ApplicationController second = set.windows().get(1);
    Path parent = log("a.log");
    gate.arm();
    first.restoreSession(new Session(List.of(entry(parent, null)), 0));
    second.restoreSession(
        new Session(
            List.of(
                entry(log("b.log"), null),
                entry(latin1("held.log"), null),
                entry(parent, derivedFrom(0, 0))),
            2));
    assertTrue(gate.awaitHeld());
    runUntil(tabs(second, 2));
    assertFalse(second.activeDocument().ownsDocument());
    gate.release();
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return !second.restoring() && second.documents().size() == 3;
          }
        });
    assertFalse(second.activeDocument().ownsDocument());
  }

  private void awaitWorkersSaved() throws InterruptedException {
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return !workers.liveThreadNames().contains(Workers.Kind.LIFECYCLE.prefix());
          }
        });
  }

  /** A log that is not valid UTF-8, so its open falls back to the gated charset. */
  private Path latin1(String name) throws IOException {
    return Files.write(temp.resolve(name), new byte[] {'o', 'n', 'e', (byte) 0xE9, '\n'});
  }

  private static FileRequest request(Path file) {
    return new FileRequest(file, 0);
  }

  /**
   * Closes the second window while the gate holds an open, lets the open finish, and checks that no
   * index reservation survives the open worker.
   */
  private void closeWhileHeld(ApplicationController window) throws InterruptedException {
    assertTrue(gate.awaitHeld());
    window.closeWindow();
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return views.get(1).disposed;
          }
        });
    gate.release();
    assertTrue(
        Poll.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return !workers.liveThreadNames().contains(Workers.Kind.INDEX.prefix());
              }
            },
            BOUND));
    assertEquals(0, budget.reserved(MemoryShare.LINE_INDEX));
  }

  @Test
  void closingAWindowDuringAnOpenClosesTheFileAndSkipsTheRest() throws Exception {
    first.execute(CommandId.NEW_WINDOW);
    ApplicationController second = set.windows().get(1);
    gate.arm();
    second.open(
        List.of(request(latin1("a.log")), request(latin1("b.log")), request(latin1("c.log"))),
        false);
    closeWhileHeld(second);
    assertEquals(1, gate.opens());
  }

  @Test
  void closingAWindowDuringAReloadClosesTheReloadedFile() throws Exception {
    first.execute(CommandId.NEW_WINDOW);
    ApplicationController second = set.windows().get(1);
    openIn(second, latin1("a.log"));
    gate.arm();
    second.reload(second.documents().get(0));
    closeWhileHeld(second);
  }

  @Test
  void closingAWindowDuringASessionRestoreClosesTheFileAndSkipsTheRest() throws Exception {
    first.execute(CommandId.NEW_WINDOW);
    ApplicationController second = set.windows().get(1);
    List<Session.Tab> tabs = new ArrayList<Session.Tab>();
    for (String name : List.of("a.log", "b.log", "c.log")) {
      tabs.add(new Session.Tab(latin1(name).toString(), "", false, new long[0]));
    }
    gate.arm();
    second.restoreSession(new Session(tabs, 0));
    closeWhileHeld(second);
    assertEquals(1, gate.opens());
  }

  // Last tab.

  @Test
  void theLastTabClosesToAnEmptyWindowUnlessTheWindowClosesWithIt() throws Exception {
    openIn(first, log("a.log"));
    first.closeDocument(first.documents().get(0));
    assertTrue(first.documents().isEmpty());
    assertEquals(List.of(first), set.windows());
    assertFalse(set.isQuitting());
    assertFalse(firstView.hidden);

    first.setOptions(first.preferences().options().withCloseWindowWithLastTab(true));
    first.execute(CommandId.CLOSE_ALL);
    assertFalse(set.isQuitting(), "Close All in an empty window keeps it");
    first.execute(CommandId.NEW_WINDOW);
    final ApplicationController second = set.windows().get(1);
    openIn(second, log("b.log"));
    openIn(second, log("c.log"));
    second.closeDocument(second.documents().get(0));
    assertEquals(2, set.windows().size(), "a tab left keeps the window");
    second.execute(CommandId.CLOSE);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return views.get(1).disposed;
          }
        });
    assertEquals(List.of(first), set.windows());
    assertFalse(set.isQuitting());

    openIn(first, log("d.log"));
    openIn(first, log("e.log"));
    first.execute(CommandId.CLOSE_ALL);
    assertTrue(set.isQuitting(), "the last window quits");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aTabMovedOutOfItsWindowFollowsTheRuleAsAClose(boolean option) throws Exception {
    first.setOptions(first.preferences().options().withCloseWindowWithLastTab(option));
    first.execute(CommandId.NEW_WINDOW);
    final ApplicationController second = set.windows().get(1);
    openIn(second, log("a.log"));
    DocumentController moved = second.activeDocument();
    assertSame(
        first, set.moveDocument(second, moved, first, new WindowSet.Placement(0, null, null)));
    ui.runPending();
    assertEquals(List.of(moved), first.documents());
    assertFalse(set.isQuitting());
    assertTrue(second.documents().isEmpty());
    assertEquals(option ? List.of(first) : List.of(first, second), set.windows());
    assertEquals(option, views.get(1).hidden);
  }

  @Test
  void closingOneWindowKeepsTheOthersAndDropsItsTabs() throws Exception {
    first.setSessionOwner(true);
    first.execute(CommandId.NEW_WINDOW);
    final ApplicationController second = set.windows().get(1);
    openIn(first, log("a.log"));
    openIn(second, log("b.log"));
    second.closeWindow();
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return views.get(1).disposed;
          }
        });
    assertFalse(firstView.hidden);
    assertEquals(List.of(first), set.windows());
    assertSame(first, set.target());
    assertTrue(
        Poll.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return config.sessions().loadWindows().size() == 1;
              }
            },
            BOUND));

    first.closeWindow();
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.disposed;
          }
        });
    assertTrue(set.isQuitting());
    assertEquals(1, config.sessions().loadWindows().size());
  }

  @Test
  void showLogListsTheLinesAndClearsTheWarningMarker() throws Exception {
    recent.append("2026-11-02 INFO started");
    assertEquals(null, firstView.warningMarker);
    recent.append("2026-11-02 WARN mock warning", true);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return Boolean.TRUE.equals(firstView.warningMarker);
          }
        });
    assertTrue(first.newWarnings());
    first.execute(CommandId.SHOW_LOG);
    assertEquals(1, firstView.logs.size());
    assertTrue(firstView.logs.get(0).contains("INFO started"));
    assertTrue(firstView.logs.get(0).contains("WARN mock warning"));
    assertEquals(Boolean.FALSE, firstView.warningMarker);
    assertFalse(first.newWarnings());
  }

  @Test
  void debugLogFileFollowsTheFileAndIsSaved() throws Exception {
    first.execute(CommandId.DEBUG_LOG_FILE);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.notices.contains(
                UiText.NOTICE_LOG_FILE_ON.format(logFiles.directory()));
          }
        });
    assertTrue(first.debugLogFile());
    assertTrue(first.preferences().options().debugLogFile());

    first.execute(CommandId.DEBUG_LOG_FILE);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.notices.contains(UiText.NOTICE_LOG_FILE_OFF.text());
          }
        });
    assertFalse(first.debugLogFile());
    assertFalse(first.preferences().options().debugLogFile());

    logFiles.fail = true;
    first.execute(CommandId.DEBUG_LOG_FILE);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.notices.contains(UiText.NOTICE_LOG_FILE_FAILED.format("mock failure"));
          }
        });
    assertFalse(first.debugLogFile());
  }

  @Test
  void aDebugLogFileFailureWithoutAMessageNamesTheFailureClass() throws Exception {
    logFiles.fail = true;
    logFiles.failMessage = null;
    first.execute(CommandId.DEBUG_LOG_FILE);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.notices.contains(UiText.NOTICE_LOG_FILE_FAILED.format("IOException"));
          }
        });
    assertFalse(first.debugLogFile());
  }

  @Test
  void folderItemsCreateTheFolderAndOpenIt() throws Exception {
    first.execute(CommandId.OPEN_LOG_FOLDER);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.launched.size() == 1;
          }
        });
    assertTrue(Files.isDirectory(logFiles.directory()));
    assertEquals(logFiles.directory().toRealPath(), firstView.launched.get(0));
    first.execute(CommandId.OPEN_SETTINGS_FOLDER);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.launched.size() == 2;
          }
        });
    assertEquals(temp.toRealPath(), firstView.launched.get(1));
  }

  @Test
  void reportAnIssueCopiesTheDetailsThenOpensTheIssuePage() throws Exception {
    first.execute(CommandId.REPORT_ISSUE);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return !firstView.urls.isEmpty();
          }
        });
    assertEquals(List.of(AboutInfo.ISSUES_URL), firstView.urls);
    assertNotNull(firstView.clipboard);
    assertTrue(firstView.clipboard.contains("Fake toolkit"), firstView.clipboard);
    assertEquals(UiText.NOTICE_ISSUE_DETAILS.text(), firstView.lastNotice());
  }

  @Test
  void checkForUpdatesOpensTheLatestReleasePage() {
    first.execute(CommandId.CHECK_FOR_UPDATES);
    assertEquals(List.of(AboutInfo.RELEASES_URL), firstView.urls);
    assertTrue(firstView.notices.isEmpty());
  }

  // User guide.

  @Test
  void documentationWritesTheGuideThenShowsItOrNamesTheFile() throws Exception {
    final Path copy = temp.toRealPath().resolve("cache").resolve("guide.html");
    firstView.browser = true;
    first.execute(CommandId.USER_GUIDE);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.guides.size() == 1;
          }
        });
    assertEquals(copy, firstView.guides.get(0));
    assertTrue(Files.readString(copy).startsWith("<!DOCTYPE html>"));
    assertTrue(firstView.launched.isEmpty());

    firstView.browser = false;
    first.execute(CommandId.USER_GUIDE);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.launched.size() == 1;
          }
        });
    assertEquals(copy, firstView.launched.get(0));

    firstView.launchResult = false;
    first.execute(CommandId.USER_GUIDE);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.launched.size() == 2;
          }
        });
    assertEquals(UiText.NOTICE_GUIDE_AT.format(copy), firstView.lastNotice());
  }

  /** Without the embedded guide, User Guide opens the copy elsewhere though the view has one. */
  @Test
  void documentationWithoutTheEmbeddedGuideOpensItElsewhere() throws Exception {
    final Path copy = temp.toRealPath().resolve("cache").resolve("guide.html");
    set.setEmbeddedGuide(false);
    firstView.browser = true;
    first.execute(CommandId.USER_GUIDE);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.launched.size() == 1;
          }
        });
    assertEquals(List.of(copy), firstView.launched);
    assertTrue(firstView.guides.isEmpty());
  }

  /** A browser data folder that cannot be prepared sends User Guide to the copy elsewhere. */
  @Test
  void noBrowserDataFolderOpensTheGuideElsewhereWithoutABrowser() throws Exception {
    final Path copy = temp.toRealPath().resolve("cache").resolve("guide.html");
    FileConfinement refused =
        new FileConfinement() {
          @Override
          public void confineHome(boolean perUser, Path settings) {}

          @Override
          public boolean placeBrowserData(BrowserData data) {
            data.failed("mock refusal");
            return false;
          }

          @Override
          public boolean embedsGuide(boolean perUser) {
            return true;
          }
        };
    final List<String> failures = new ArrayList<String>();
    boolean placed =
        refused.placeBrowserData(
            new FileConfinement.BrowserData() {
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
                failures.add(reason);
              }
            });
    assertEquals(List.of("mock refusal"), failures);
    set.setEmbeddedGuide(
        UserGuide.embedded(SettingsMode.PER_USER, OsTraits.of("Windows 11"), placed));
    firstView.browser = true;
    first.execute(CommandId.USER_GUIDE);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.launched.size() == 1;
          }
        });
    assertEquals(List.of(copy), firstView.launched);
    assertTrue(firstView.guides.isEmpty());
  }

  @Test
  void aGuideWindowFailingLaterOpensTheGuideElsewhere() {
    Path copy = temp.resolve("guide.html");
    first.showGuideElsewhere(copy);
    assertEquals(List.of(copy), firstView.launched);

    firstView.launchResult = false;
    first.showGuideElsewhere(copy);
    assertEquals(2, firstView.launched.size());
    assertEquals(UiText.NOTICE_GUIDE_AT.format(copy), firstView.lastNotice());
  }

  // Handed files already open.

  @Test
  void aHandedFileOpenInAnotherWindowActivatesItsTab() throws Exception {
    StringBuilder text = new StringBuilder();
    for (int i = 1; i <= 50; i++) {
      text.append("line ").append(i).append('\n');
    }
    Path file = Files.writeString(temp.resolve("handed.log"), text.toString());
    openIn(first, file);
    final DocumentController shown = first.documents().get(0);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return !shown.state().indexing();
          }
        });
    first.execute(CommandId.NEW_WINDOW);
    final ApplicationController second = set.windows().get(1);
    assertSame(second, set.target());

    set.openHandoff(List.of(new FileRequest(file, 30)), false);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.raised == 1;
          }
        });
    assertTrue(second.documents().isEmpty());
    assertEquals(1, first.documents().size());
    assertSame(shown, first.activeDocument());
    assertEquals(29, shown.sourceLine(shown.selection().caret().line()));
    assertFalse(shown.following());

    set.openHandoff(List.of(new FileRequest(file, 0)), true);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return firstView.raised == 2;
          }
        });
    assertTrue(second.documents().isEmpty());
    assertTrue(shown.following());
  }
}
