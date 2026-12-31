package io.github.ajdailey.qlogg.app.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.FontSettings;
import io.github.ajdailey.qlogg.app.config.PositionStore;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.Session;
import io.github.ajdailey.qlogg.app.config.SessionStore;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.config.UiState;
import io.github.ajdailey.qlogg.app.config.WindowState;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.view.ManualUiDispatcher;
import io.github.ajdailey.qlogg.app.view.SearchOptions;
import io.github.ajdailey.qlogg.app.view.SearchViewState;
import io.github.ajdailey.qlogg.core.concurrent.MemoryBudget;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.model.MarkComments;
import io.github.ajdailey.qlogg.core.model.Selection;
import io.github.ajdailey.qlogg.core.model.TextPosition;
import io.github.ajdailey.qlogg.core.testkit.Poll;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Settings, the session, positions and UI state written by one run and read by the next. */
class RememberedStateTest {
  private static final Duration BOUND = Duration.ofSeconds(20);

  /** A charset that decodes but cannot encode. */
  private static final Charset DECODE_ONLY = Charset.forName("x-JISAutoDetect");

  @TempDir Path temp;

  /** One run of the application over the settings directory. */
  private final class Run implements AutoCloseable {
    final ConfigStore config =
        new ConfigStore(new SettingsLocation(SettingsMode.EXPLICIT, temp.resolve("settings")));
    final FakeView view = new FakeView();
    final ManualUiDispatcher ui = new ManualUiDispatcher();
    final Workers workers =
        new Workers(
            2,
            new Thread.UncaughtExceptionHandler() {
              @Override
              public void uncaughtException(Thread thread, Throwable error) {
                throw new AssertionError("worker failed", error);
              }
            });
    final ApplicationController application;

    Run() throws IOException {
      this(StandardCharsets.ISO_8859_1);
    }

    Run(Charset fallback) throws IOException {
      Files.createDirectories(temp.resolve("settings"));
      Preferences preferences = config.load();
      config.positions().load();
      application =
          new ApplicationController(
              workers,
              ui,
              view,
              ApplicationControllerTest.services(workers, MemoryBudget.of(1L << 28), fallback),
              config,
              preferences);
    }

    void until(BooleanSupplier condition) throws InterruptedException {
      assertTrue(ui.runUntil(condition, BOUND));
    }

    void untilOpen(final int count) throws InterruptedException {
      until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              if (application.documents().size() != count) {
                return false;
              }
              for (DocumentController document : application.documents()) {
                if (document.state().indexing()) {
                  return false;
                }
              }
              return true;
            }
          });
    }

    DocumentController tab(String title) {
      for (DocumentController document : application.documents()) {
        if (document.state().title().equals(title)) {
          return document;
        }
      }
      throw new AssertionError("no tab " + title);
    }

    @Override
    public void close() throws InterruptedException {
      ApplicationControllerTest.shutDown(application, ui, view, workers);
    }
  }

  /** Saves a session of three tabs with the last one active. */
  private List<Path> saveThreeTabSession() throws Exception {
    List<Path> files =
        List.of(lines("svc-a.log", 20_000), lines("svc-b.log", 20_000), lines("svc-c.log", 20_000));
    try (Run run = new Run()) {
      run.application.restoreSession(Session.EMPTY);
      List<FileRequest> requests = new ArrayList<FileRequest>();
      for (Path file : files) {
        requests.add(new FileRequest(file, 0));
      }
      run.application.open(requests);
      run.untilOpen(3);
      run.application.activate(run.tab("svc-c.log"));
    }
    return files;
  }

  /** Regression: the quit saved the tabs open so far, none here, over the whole session. */
  @Test
  void aQuitWhileTheSessionIsRestoredLeavesTheSavedSession() throws Exception {
    saveThreeTabSession();
    Path saved = temp.resolve("settings").resolve(SessionStore.FILE);
    String before = Files.readString(saved);
    try (Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      assertEquals(0, run.application.documents().size());
    }
    assertEquals(before, Files.readString(saved));
    try (Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.untilOpen(3);
    }
  }

  /** A save whose delay passes during the restore writes no session; one after it does. */
  @Test
  void aChangeDuringTheRestoreIsSavedWithoutAQuit() throws Exception {
    List<Path> files = saveThreeTabSession();
    try (Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.untilOpen(3);
      run.application.activate(run.tab("svc-a.log"));
    }
    // Not valid UTF-8: the open falls back to the gated charset and waits there.
    Files.write(files.get(2), new byte[] {'o', 'n', 'e', (byte) 0xE9, '\n'});
    final Path saved = temp.resolve("settings").resolve(SessionStore.FILE);
    GatedCharset gate = new GatedCharset();
    gate.arm();
    try (final Run run = new Run(gate)) {
      try {
        run.ui.holdTimers(ApplicationController.SAVE_DELAY_MILLIS);
        run.application.restoreSession(run.config.sessions().load());
        assertTrue(gate.awaitHeld());
        run.untilOpen(2);
        run.application.setTabName(run.tab("svc-a.log"), "mock name");
        run.ui.runHeldTimers();
        run.ui.runPending();
        assertTrue(run.application.restoring());
      } finally {
        gate.release();
      }
      run.untilOpen(3);
      run.ui.runHeldTimers();
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              try {
                return Files.readString(saved).contains("mock name");
              } catch (IOException e) {
                return false;
              }
            }
          });
    }
  }

  /**
   * A file that does not answer, as on a hung network share: the others open in order, the user's
   * tab stays shown, a save keeps the waiting entry with its mark in its place, and the file takes
   * its place without the focus once it answers.
   */
  @Test
  void aFileThatDoesNotAnswerHoldsUpNoOtherTabAndKeepsItsEntry() throws Exception {
    List<Path> files = saveThreeTabSession();
    try (Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.untilOpen(3);
      run.tab("svc-b.log").document().marks().add(0);
      run.application.setTabName(run.tab("svc-b.log"), "mock name");
      final DocumentController root = run.tab("svc-b.log");
      root.search().run("line", root.search().options());
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return root.search().state().phase() == SearchViewState.Phase.DONE;
            }
          });
      run.application.filterToTab(root);
      run.untilOpen(4);
      run.application.activate(root);
    }
    final Path saved = temp.resolve("settings").resolve(SessionStore.FILE);
    String before = Files.readString(saved);
    Files.write(files.get(1), new byte[] {'o', 'n', 'e', (byte) 0xE9, '\n'});
    GatedCharset gate = new GatedCharset();
    gate.arm();
    try (final Run run = new Run(gate)) {
      try {
        run.application.restoreSession(run.config.sessions().load());
        run.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return !run.application.restoring();
              }
            });
        assertEquals(List.of("svc-a.log", "svc-c.log"), titles(run));
        assertEquals(UiText.NOTICE_OPEN_WAITING.format("svc-b.log"), run.view.resting);
        run.application.activate(run.tab("svc-a.log"));
        final List<String> kept = before.replace("active=1", "active=0").lines().sorted().toList();
        run.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                try {
                  return Files.readString(saved).lines().sorted().toList().equals(kept);
                } catch (IOException e) {
                  return false;
                }
              }
            });
      } finally {
        gate.release();
      }
      run.untilOpen(4);
      List<DocumentController> tabs = run.application.documents();
      assertEquals("svc-a.log", tabs.get(0).state().title());
      assertEquals("svc-b.log", tabs.get(1).state().title());
      assertFalse(tabs.get(2).ownsDocument(), "the filter tab right of its parent");
      assertEquals("svc-c.log", tabs.get(3).state().title());
      assertEquals("svc-a.log", run.application.activeDocument().state().title());
      assertTrue(run.tab("svc-b.log").document().marks().contains(0));
      assertEquals("mock name", run.application.tabTitle(run.tab("svc-b.log")));
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return run.view.resting.isEmpty();
            }
          });
    }
  }

  /** Regression: the second open had no marks, and the restored document with them was dropped. */
  @Test
  void aWaitingFileTheUserOpensAgainKeepsItsMarks() throws Exception {
    List<Path> files = saveThreeTabSession();
    try (Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.untilOpen(3);
      DocumentController marked = run.tab("svc-b.log");
      marked.document().marks().add(0);
      marked.setMarkComment(0, "mock note");
      run.application.activate(run.tab("svc-a.log"));
    }
    final Path saved = temp.resolve("settings").resolve(SessionStore.FILE);
    Files.write(files.get(1), new byte[] {'o', 'n', 'e', (byte) 0xE9, '\n', 't', 'w', 'o', '\n'});
    GatedCharset gate = new GatedCharset();
    gate.arm();
    try (final Run run = new Run(gate)) {
      try {
        run.application.restoreSession(run.config.sessions().load());
        run.until(ended(run));
        // The gate holds one open only, so this one gets through first.
        run.application.open(List.of(new FileRequest(files.get(1), 0)));
        run.untilOpen(3);
        assertEquals(0, run.tab("svc-b.log").marks().size());
        run.tab("svc-b.log").document().marks().add(1);
        run.application.setTabName(run.tab("svc-a.log"), "mock name");
        run.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                try {
                  String text = Files.readString(saved);
                  return text.contains("mock name") && text.contains("mock note");
                } catch (IOException e) {
                  return false;
                }
              }
            });
      } finally {
        gate.release();
      }
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return run.tab("svc-b.log").marks().size() == 2;
            }
          });
      run.untilOpen(3);
      assertEquals("mock note", run.tab("svc-b.log").markComment(0));
    }
    assertTrue(Files.readString(saved).contains("mock note"));
  }

  /** Regression: the second entry's marks arrived, but the first one waited for the whole run. */
  @Test
  void twoEntriesOfOneOpenFileJoinItsTab() throws Exception {
    Path file = lines("svc-a.log", 20);
    Path saved = temp.resolve("settings").resolve(SessionStore.FILE);
    try (final Run run = new Run()) {
      run.application.open(List.of(new FileRequest(file, 0)));
      run.untilOpen(1);
      run.application.restoreSession(
          new Session(
              List.of(
                  new Session.Tab(file.toString(), "", false, new long[] {1, 1}, List.of()),
                  new Session.Tab(file.toString(), "", false, new long[] {3, 3}, List.of())),
              0));
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return !run.application.restoring()
                  && run.application.documents().size() == 1
                  && run.application.documents().get(0).marks().size() == 2;
            }
          });
      run.untilOpen(1);
    }
    String text = Files.readString(saved);
    assertEquals(text.indexOf(".path="), text.lastIndexOf(".path="), text);
  }

  /**
   * A file whose folder does not answer keeps its entry with its marks; one missing from its folder
   * leaves the session. Closing the tab once it opened removes a kept entry.
   */
  @Test
  void anUnreachableFileStaysInTheSessionAndAMissingOneGoes() throws Exception {
    Path folder = Files.createDirectories(temp.resolve("share"));
    Path away = Files.writeString(folder.resolve("away.log"), "one\ntwo\n");
    Path missing = temp.resolve("missing.log");
    final Path saved = temp.resolve("settings").resolve(SessionStore.FILE);
    Path moved = temp.resolve("moved");
    Files.move(folder, moved);
    // A drive that is not mounted leaves its empty folder on Linux.
    Path unmounted = Files.createDirectories(temp.resolve("mount")).resolve("unmounted.log");
    try (Run run = new Run()) {
      run.application.restoreSession(
          new Session(
              List.of(
                  new Session.Tab(
                      away.toString(), "mock name", false, new long[] {1, 1}, List.of()),
                  new Session.Tab(missing.toString(), "", false, new long[] {1, 1}, List.of()),
                  new Session.Tab(unmounted.toString(), "", false, new long[0], List.of()),
                  new Session.Tab(
                      lines("svc-a.log", 3).toString(), "", false, new long[0], List.of())),
              3));
      run.until(ended(run));
    }
    String text = Files.readString(saved);
    assertTrue(text.contains("away.log") && text.contains(".marks=1"), text);
    assertFalse(text.contains("missing.log"), text);
    assertTrue(text.contains("unmounted.log"), text);
    // The share comes back during the run: the file the user opens takes the entry's marks.
    try (final Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.until(ended(run));
      run.untilOpen(1);
      Files.writeString(unmounted.resolveSibling("other.log"), "x\n");
      Files.move(moved, folder);
      run.application.open(List.of(new FileRequest(away, 0)));
      run.untilOpen(2);
      assertTrue(run.tab("away.log").marks().contains(1));
      assertEquals("mock name", run.application.tabTitle(run.tab("away.log")));
      assertTrue(new CommandStates(run.application).enabled(CommandId.FORGET_UNREACHABLE));
    }
    text = Files.readString(saved);
    assertEquals(text.indexOf("away.log"), text.lastIndexOf("away.log"), text);
    assertTrue(text.contains(".marks=1"), text);
    // A file that cannot open again leaves the session through the command only.
    Files.move(folder, moved);
    try (Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.until(ended(run));
      run.untilOpen(1);
      assertTrue(new CommandStates(run.application).enabled(CommandId.FORGET_UNREACHABLE));
      run.application.execute(CommandId.FORGET_UNREACHABLE);
      assertTrue(run.view.question.contains(away.toString()), run.view.question);
    }
    assertFalse(Files.readString(saved).contains("away.log"));
  }

  /**
   * A kept entry's parts reach a tab that is open already, and the request's line counts as in any
   * open. A kept set's filter tab stays with its entry when the file opens alone, and goes with it.
   */
  @Test
  void keptEntriesJoinAnOpenTabAndKeepTheirFilterTabs() throws Exception {
    Path folder = Files.createDirectories(temp.resolve("share"));
    Path file = Files.writeString(folder.resolve("svc.log"), "one\ntwo\nthree\nfour\n");
    Path moved = temp.resolve("moved");
    Files.move(folder, moved);
    final Path saved = temp.resolve("settings").resolve(SessionStore.FILE);
    Session.Derived filter =
        new Session.Derived(
            0, 0, "two", RememberedState.toggles(SearchOptions.DEFAULTS), -1, -1, "");
    List<Session.Tab> entries =
        List.of(
            new Session.Tab(
                file.toString(), "", false, new long[0], List.of(), 0, 0, true, List.of(), null),
            new Session.Tab(file.toString(), "", false, new long[] {1, 1}, List.of()),
            new Session.Tab(file.toString(), "", false, new long[] {2, 2}, List.of()),
            new Session.Tab(
                file.toString(),
                "",
                false,
                new long[0],
                List.of(),
                0,
                0,
                false,
                List.of(),
                filter));
    try (final Run run = new Run()) {
      run.application.restoreSession(new Session(entries, 0));
      run.until(ended(run));
      Files.move(moved, folder);
      run.application.open(List.of(new FileRequest(file, 0)));
      run.untilOpen(1);
      run.application.open(List.of(new FileRequest(file, 4)));
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return run.tab("svc.log").marks().size() == 2
                  && run.tab("svc.log").selection().caret().line() == 3;
            }
          });
      run.untilOpen(1);
      assertTrue(new CommandStates(run.application).enabled(CommandId.FORGET_UNREACHABLE));
    }
    String text = Files.readString(saved);
    assertTrue(text.contains(".rotated=1") && text.contains("two"), text);
    Files.move(folder, moved);
    try (final Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.until(ended(run));
      run.application.execute(CommandId.FORGET_UNREACHABLE);
      Files.move(moved, folder);
      run.application.open(List.of(new FileRequest(file, 0)));
      run.untilOpen(1);
    }
    text = Files.readString(saved);
    assertFalse(text.contains(".rotated=1") || text.contains("two"), text);
  }

  /** The path as a properties file holds it. */
  private static String saved(Path path) {
    return path.toString().replace("\\", "\\\\").replace(":", "\\:");
  }

  /** A file the user opened and QLogg waits for is saved in the place its tab will take. */
  @Test
  void aFileTheUserOpenedIsSavedWhileItIsWaitedFor() throws Exception {
    Path late = Files.write(temp.resolve("late.log"), new byte[] {'o', (byte) 0xE9, '\n'});
    final Path saved = temp.resolve("settings").resolve(SessionStore.FILE);
    GatedCharset gate = new GatedCharset();
    try (final Run run = new Run(gate)) {
      try {
        run.application.restoreSession(Session.EMPTY);
        run.application.open(List.of(new FileRequest(lines("one.log", 3), 0)));
        run.untilOpen(1);
        gate.arm();
        run.application.open(
            List.of(
                new FileRequest(lines("two.log", 3), 0),
                new FileRequest(late, 0),
                new FileRequest(lines("three.log", 3), 0)));
        run.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                try {
                  if (!Files.exists(saved)) {
                    return false;
                  }
                  String text = Files.readString(saved);
                  return text.contains("tab.2.path=" + saved(late)) && text.contains("three.log");
                } catch (IOException e) {
                  return false;
                }
              }
            });
      } finally {
        gate.release();
      }
      run.untilOpen(4);
    }
    String text = Files.readString(saved);
    assertEquals(text.indexOf("late.log"), text.lastIndexOf("late.log"), text);
  }

  /** Regression: a late session file without marks moved the user's tab and made it follow. */
  @Test
  void aLateSessionFileLeavesTheTabTheUserOpenedAsItIs() throws Exception {
    Path held = lines("held.log", 50);
    byte[] text = Files.readAllBytes(held);
    text[0] = (byte) 0xE9;
    Files.write(held, text);
    GatedCharset gate = new GatedCharset();
    gate.arm();
    try (final Run run = new Run(gate)) {
      try {
        run.application.restoreSession(
            new Session(
                List.of(new Session.Tab(held.toString(), "", true, new long[0], List.of())), 0));
        run.until(ended(run));
        run.application.open(List.of(new FileRequest(held, 7)));
        run.untilOpen(1);
        run.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return run.tab("held.log").selection().caret().line() == 6;
              }
            });
      } finally {
        gate.release();
      }
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return run.view.resting.isEmpty()
                  && !run.workers.liveThreadNames().contains(Workers.Kind.INDEX.prefix())
                  && run.ui.queued() == 0;
            }
          });
      assertEquals(6, run.tab("held.log").selection().caret().line());
      assertFalse(run.tab("held.log").following());
    }
  }

  /** The filter tab the session showed is a late file's: it opens without the focus. */
  @Test
  void aLateFilesFilterTabDoesNotTakeTheFocus() throws Exception {
    List<Path> files = saveThreeTabSession();
    try (Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.untilOpen(3);
      filterTab(run, run.tab("svc-b.log"));
      assertFalse(run.application.activeDocument().ownsDocument());
    }
    // A healthy start shows it.
    try (Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.untilOpen(4);
      assertFalse(run.application.activeDocument().ownsDocument());
    }
    Files.write(files.get(1), new byte[] {'o', 'n', 'e', (byte) 0xE9, '\n'});
    GatedCharset gate = new GatedCharset();
    gate.arm();
    try (final Run run = new Run(gate)) {
      try {
        run.application.restoreSession(run.config.sessions().load());
        run.until(ended(run));
        run.application.activate(run.tab("svc-a.log"));
      } finally {
        gate.release();
      }
      run.untilOpen(4);
      assertEquals("svc-a.log", run.application.activeDocument().state().title());
    }
  }

  /** One file the user opened: shown when late only while the user stayed on the same tab. */
  @Test
  void aLateSingleFileIsShownWhenTheUserStayed() throws Exception {
    Path late = Files.write(temp.resolve("late.log"), new byte[] {'o', (byte) 0xE9, '\n'});
    for (boolean stayed : new boolean[] {true, false}) {
      GatedCharset gate = new GatedCharset();
      try (final Run run = new Run(gate)) {
        try {
          run.application.open(
              List.of(
                  new FileRequest(lines("one.log", 3), 0),
                  new FileRequest(lines("two.log", 3), 0)));
          run.untilOpen(2);
          run.application.activate(run.tab("one.log"));
          gate.arm();
          run.application.open(List.of(new FileRequest(late, 0)));
          run.until(
              new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                  return run.view.resting.equals(UiText.NOTICE_OPEN_WAITING.format("late.log"));
                }
              });
          if (!stayed) {
            run.application.activate(run.tab("two.log"));
          }
        } finally {
          gate.release();
        }
        run.untilOpen(3);
        assertEquals(
            stayed ? "late.log" : "two.log", run.application.activeDocument().state().title());
      }
    }
  }

  /** Stop gives up a waiting file only when nothing else runs; its entry leaves the session. */
  @Test
  void stopGivesUpAFileThatDoesNotAnswer() throws Exception {
    List<Path> files = saveThreeTabSession();
    final Path saved = temp.resolve("settings").resolve(SessionStore.FILE);
    Files.write(files.get(1), new byte[] {'o', 'n', 'e', (byte) 0xE9, '\n'});
    GatedCharset gate = new GatedCharset();
    gate.arm();
    try (final Run run = new Run(gate)) {
      try {
        run.application.restoreSession(run.config.sessions().load());
        run.until(ended(run));
        untilSettled(run);
        DocumentController shown = run.application.activeDocument();
        shown.activity().setActive();
        run.application.execute(CommandId.STOP);
        assertFalse(run.view.notices.contains(UiText.NOTICE_OPEN_DROPPED.format("svc-b.log")));
        shown.activity().setIdle();
        run.application.execute(CommandId.STOP);
        assertTrue(run.view.notices.contains(UiText.NOTICE_OPEN_DROPPED.format("svc-b.log")));
        run.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                try {
                  String text = Files.readString(saved);
                  return text.contains("svc-c.log") && !text.contains("svc-b.log");
                } catch (IOException e) {
                  return false;
                }
              }
            });
      } finally {
        gate.release();
      }
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return !run.workers.liveThreadNames().contains(Workers.Kind.INDEX.prefix())
                  && run.ui.queued() == 0;
            }
          });
      assertEquals(List.of("svc-a.log", "svc-c.log"), titles(run));
    }
  }

  private static void untilSettled(final Run run) throws InterruptedException {
    run.until(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            for (DocumentController document : run.application.documents()) {
              if (document.state().indexing() || document.busy()) {
                return false;
              }
            }
            return true;
          }
        });
  }

  private static void filterTab(final Run run, final DocumentController root) throws Exception {
    root.search().run("line", root.search().options());
    run.until(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return root.search().state().phase() == SearchViewState.Phase.DONE;
          }
        });
    int tabs = run.application.documents().size();
    run.application.filterToTab(root);
    run.untilOpen(tabs + 1);
  }

  private static BooleanSupplier ended(final Run run) {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return !run.application.restoring();
      }
    };
  }

  private static List<String> titles(Run run) {
    List<String> titles = new ArrayList<String>();
    for (DocumentController document : run.application.documents()) {
      titles.add(document.state().title());
    }
    return titles;
  }

  /** Restores the saved session with a file named at the launch and waits for every open. */
  private String restoreWithLaunchFile(final Run run, Path named, final int tabs) throws Exception {
    return restoreWithLaunchFiles(run, List.of(named), tabs);
  }

  /** Restores the saved session with files named at the launch and waits for every open. */
  private String restoreWithLaunchFiles(final Run run, List<Path> named, final int tabs)
      throws Exception {
    run.application.restoreSession(run.config.sessions().load());
    List<FileRequest> requests = new ArrayList<FileRequest>();
    for (Path path : named) {
      requests.add(new FileRequest(path, 0));
    }
    run.application.openAtLaunch(requests, false);
    untilSettled(run, tabs);
    return run.application.activeDocument().state().title();
  }

  /** Runs the UI queue until {@code tabs} tabs are indexed, no open runs and the queue is empty. */
  private static void untilSettled(final Run run, int tabs) throws InterruptedException {
    run.untilOpen(tabs);
    run.until(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return !run.workers.liveThreadNames().contains(Workers.Kind.INDEX.prefix())
                && run.ui.queued() == 0;
          }
        });
  }

  /** True once more than {@code queued} tasks wait on the UI queue and no open runs. */
  private static BooleanSupplier opensQueued(final Run run, final int queued) {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return run.ui.queued() > queued
            && !run.workers.liveThreadNames().contains(Workers.Kind.INDEX.prefix());
      }
    };
  }

  @Test
  void aFileNamedAtTheLaunchIsInFrontAfterTheSessionRestore() throws Exception {
    List<Path> files = saveThreeTabSession();
    try (Run run = new Run()) {
      assertEquals("svc-b.log", restoreWithLaunchFile(run, files.get(1), 3));
    }
    Path added = lines("svc-d.log", 10);
    try (Run run = new Run()) {
      assertEquals("svc-d.log", restoreWithLaunchFile(run, added, 4));
    }
  }

  @Test
  void theTitleNamesNoRestoredTabWhileAFileNamedAtTheLaunchWaits() throws Exception {
    String front = UiText.WINDOW_TITLE_FILE.format("svc-c.log");
    assertEquals(
        List.of(UiText.WINDOW_TITLE_FILE.format("svc-d.log")),
        titlesAtRestore(lines("svc-d.log", 10), 4));
    assertEquals(
        List.of(UiText.WINDOW_TITLE_FILE.format("svc-b.log")),
        titlesAtRestore(temp.resolve("svc-b.log"), 3));
    // The named file is the restored front tab, so showing it again changes no tab.
    assertEquals(List.of(front), titlesAtRestore(temp.resolve("svc-c.log"), 3));
    assertEquals(List.of(front), titlesAtRestore(temp.resolve("absent.log"), 3));
  }

  // Regression: an earlier launch file that did not open wrote the restored front tab's title.
  @Test
  void theTitleNamesOnlyTheFinalTabOfALaunchNamingTwoFiles() throws Exception {
    String added = UiText.WINDOW_TITLE_FILE.format("svc-d.log");
    Path absent = temp.resolve("absent.log");
    Path present = lines("svc-d.log", 10);
    List<List<String>> titles = new ArrayList<List<String>>();
    titles.add(titlesAtRestore(List.of(absent, present), 4));
    titles.add(titlesAtRestore(List.of(present, absent), 4));
    titles.add(titlesAtRestore(List.of(absent, temp.resolve("absent-2.log")), 3));
    assertEquals(
        List.of(
            List.of(added), List.of(added), List.of(UiText.WINDOW_TITLE_FILE.format("svc-c.log"))),
        titles);
  }

  // Regression: a File > Open or a handoff that ended before the launch open ended the title hold,
  // so the title named its tab until the launch's file opened.
  @Test
  void anOpenThatEndsBeforeTheLaunchOpenLeavesTheTitleHeld() throws Exception {
    String added = UiText.WINDOW_TITLE_FILE.format("svc-d.log");
    Path other = lines("other.log", 10);
    List<List<String>> titles = new ArrayList<List<String>>();
    titles.add(titlesWithOpenBeforeLaunchEnds(other, false));
    titles.add(titlesWithOpenBeforeLaunchEnds(other, true));
    assertEquals(List.of(List.of(added), List.of(added)), titles);
  }

  /**
   * Restores the three-tab session with svc-d.log named at the launch, delivering {@code other}
   * from File > Open or a handoff after the restore ends and before the launch open's file; returns
   * each title set.
   */
  private List<String> titlesWithOpenBeforeLaunchEnds(Path other, boolean handed) throws Exception {
    saveThreeTabSession();
    Path named = lines("svc-d.log", 10);
    try (Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.application.openAtLaunch(List.of(new FileRequest(named, 0)), false);
      // The restore's deliveries wait on the UI queue, its restoreFinished call last.
      assertTrue(Poll.until(opensQueued(run, 0), BOUND), "the restore opened");
      int queued = run.ui.queued();
      List<FileRequest> requests = List.of(new FileRequest(other, 0));
      if (handed) {
        run.application.openHanded(requests, false);
      } else {
        run.application.open(requests);
      }
      assertTrue(Poll.until(opensQueued(run, queued), BOUND), "the other file opened");
      // restoreFinished starts the launch open, so its delivery runs after the other file's.
      untilSettled(run, 5);
      return List.copyOf(run.view.titles);
    }
  }

  private List<String> titlesAtRestore(Path named, int tabs) throws Exception {
    return titlesAtRestore(List.of(named), tabs);
  }

  /** Restores the three-tab session with files named at the launch; returns each title set. */
  private List<String> titlesAtRestore(List<Path> named, int tabs) throws Exception {
    saveThreeTabSession();
    try (Run run = new Run()) {
      restoreWithLaunchFiles(run, named, tabs);
      return List.copyOf(run.view.titles);
    }
  }

  private Path lines(String name, int count) throws IOException {
    Path file = temp.resolve(name);
    try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.US_ASCII)) {
      for (int i = 0; i < count; i++) {
        out.write("line " + i + "\n");
      }
    }
    return file;
  }

  @Test
  void commentsPastTheCapShowOneNoticeAtTheNextStartAndTheNextSaveClearsTheCount()
      throws Exception {
    Path first = lines("first.log", MarkComments.MAX_COMMENTS);
    Path second = lines("second.log", 5);
    try (Run run = new Run()) {
      run.application.restoreSession(Session.EMPTY);
      run.application.open(List.of(new FileRequest(first, 0), new FileRequest(second, 0)));
      run.untilOpen(2);
      for (int i = 0; i < MarkComments.MAX_COMMENTS; i++) {
        run.tab("first.log").setMarkComment(i, "flagword");
      }
      for (int i = 0; i < 3; i++) {
        run.tab("second.log").setMarkComment(i, "flagword");
      }
    }
    final String notice = UiText.NOTICE_COMMENTS_DROPPED.format(3L, MarkComments.MAX_COMMENTS);
    try (Run opened = new Run()) {
      final Run run = opened;
      Session session = run.config.sessions().load();
      assertEquals(3, session.droppedComments());
      run.application.restoreSession(session);
      run.untilOpen(2);
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return run.view.notices.contains(notice);
            }
          });
      assertEquals(1, Collections.frequency(run.view.notices, notice));
    }
    try (Run run = new Run()) {
      Session session = run.config.sessions().load();
      assertEquals(0, session.droppedComments(), "the save after the notice clears the count");
      run.application.restoreSession(session);
      run.untilOpen(2);
      assertFalse(run.view.notices.contains(notice));
    }
  }

  @Test
  void aRunThatChangesNothingRewritesAnAbsolutePathUnderTheBaseOnce() throws Exception {
    Path settings = Files.createDirectories(temp.resolve("settings"));
    Path log = Files.writeString(settings.resolve("a.log"), "a");
    Path conf = settings.resolve(SettingsLocation.SETTINGS_FILE);
    // The first run saves the window state, so the next run starts with nothing to change.
    try (Run run = new Run()) {
      assertFalse(run.config.pathsStale());
    }
    Files.writeString(
        conf,
        "recent.0=" + log.toString().replace("\\", "\\\\") + "\n",
        StandardCharsets.ISO_8859_1,
        StandardOpenOption.APPEND);
    try (Run run = new Run()) {
      assertTrue(run.config.pathsStale());
    }
    assertTrue(Files.readString(conf, StandardCharsets.ISO_8859_1).contains("recent.0=a.log\n"));
    // A save drops comment lines, so the comment stays only while nothing rewrites the file.
    Files.writeString(conf, "#mock\n", StandardCharsets.ISO_8859_1, StandardOpenOption.APPEND);
    try (Run run = new Run()) {
      assertFalse(run.config.pathsStale());
    }
    assertTrue(Files.readString(conf, StandardCharsets.ISO_8859_1).contains("#mock\n"));
  }

  @Test
  void aTabsTimeOffsetComesBackWithTheSession() throws Exception {
    Path file = lines("offset.log", 10);
    try (Run run = new Run()) {
      run.application.restoreSession(Session.EMPTY);
      run.application.open(List.of(new FileRequest(file, 0)));
      run.untilOpen(1);
      run.tab("offset.log").time().setOffset(-90_000_000_000L);
    }
    try (Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.untilOpen(1);
      assertEquals(-90_000_000_000L, run.tab("offset.log").time().offset());
    }
  }

  /** Regression: the second entry of a file lost its follow state. */
  @Test
  void aFileTwiceInASessionKeepsFollowing() throws Exception {
    String path = lines("twice.log", 5).toString();
    try (final Run run = new Run()) {
      run.application.restoreSession(
          new Session(
              List.of(
                  new Session.Tab(path, "", false, new long[0], List.of()),
                  new Session.Tab(path, "", true, new long[0], List.of())),
              0));
      run.until(ended(run));
      assertEquals(1, run.application.documents().size());
      assertTrue(run.tab("twice.log").following());
    }
  }

  @Test
  void sessionPositionsAndStateRoundTripThroughRestart() throws Exception {
    Path alpha = lines("alpha.log", 40);
    Path beta = lines("beta.log", 40);
    try (Run run = new Run()) {
      run.application.restoreSession(Session.EMPTY);
      run.application.open(List.of(new FileRequest(alpha, 0), new FileRequest(beta, 0)));
      run.untilOpen(2);
      final DocumentController a = run.tab("alpha.log");
      final DocumentController b = run.tab("beta.log");
      run.application.setTabName(a, "Alpha");
      a.setFollowing(true);
      b.select(Selection.caretAt(new TextPosition(3, 0)));
      b.toggleMarks();
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return b.marks().contains(3) && !b.markingRunning();
            }
          });
      b.setMarkComment(9, "mock note");
      b.goToLine(21);
      run.application.activate(a);
      run.application.execute(CommandId.ADD_FAVORITE);
      run.application.activate(b);
      run.application.execute(CommandId.ZOOM_IN);
      run.application.execute(CommandId.TOGGLE_LINE_NUMBERS);
      run.view.window = new WindowState(30, 40, 700, 500, true);
    }
    Path settings = temp.resolve("settings");
    assertTrue(Files.isRegularFile(settings.resolve(SessionStore.FILE)));
    assertTrue(Files.isRegularFile(settings.resolve(PositionStore.FILE)));

    try (Run run = new Run()) {
      Preferences loaded = run.application.preferences();
      assertEquals(11, loaded.options().font().zoom());
      assertEquals(new WindowState(30, 40, 700, 500, true), loaded.state().window());
      assertFalse(loaded.state().lineNumbers());
      assertEquals(
          List.of(alpha.toAbsolutePath().normalize().toString()), loaded.options().favorites());
      assertEquals(2, loaded.state().recentFiles().size());
      Session session = run.config.sessions().load();
      assertEquals(2, session.tabs().size());
      assertEquals(1, session.active());
      run.application.restoreSession(session);
      run.untilOpen(2);
      final DocumentController b = run.tab("beta.log");
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return run.application.activeDocument() == b;
            }
          });
      final DocumentController a = run.tab("alpha.log");
      final Session restored = session;
      run.ui.runUntil(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return "Alpha".equals(run.application.tabTitle(a));
            }
          },
          BOUND);
      assertEquals(
          "Alpha",
          run.application.tabTitle(a),
          new Supplier<String>() {
            @Override
            public String get() {
              return "session " + restored.tabs() + ", document " + a.document().path();
            }
          });
      assertTrue(a.following());
      assertTrue(b.marks().contains(3));
      assertEquals(2, b.marks().size());
      assertEquals("mock note", b.markComment(9));
      assertNull(b.markComment(3));
      assertEquals(20, b.selection().caret().line());
      assertFalse(b.lineNumbers());
    }
  }

  @Test
  void openAtLineOverridesTheRememberedPosition() throws Exception {
    Path file = lines("app.log", 40);
    try (Run run = new Run()) {
      run.application.open(List.of(new FileRequest(file, 0)));
      run.untilOpen(1);
      run.application.activeDocument().goToLine(31);
      run.application.closeAll();
    }
    try (Run run = new Run()) {
      run.application.open(List.of(new FileRequest(file, 0)));
      run.untilOpen(1);
      assertEquals(30, run.application.activeDocument().selection().caret().line());
      run.application.closeAll();
      run.application.open(List.of(new FileRequest(file, 5)));
      run.untilOpen(1);
      assertEquals(4, run.application.activeDocument().selection().caret().line());
    }
  }

  @Test
  void anEncodingOverrideReindexesAndIsRememberedPerFile() throws Exception {
    Path file = temp.resolve("wide.log");
    Files.write(file, "one\ntwo\nthree\n".getBytes(StandardCharsets.UTF_16LE));
    try (Run run = new Run()) {
      run.application.open(List.of(new FileRequest(file, 0)));
      run.untilOpen(1);
      final DocumentController before = run.application.activeDocument();
      run.application.setEncoding(before, StandardCharsets.ISO_8859_1);
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              DocumentController now = run.application.activeDocument();
              return now != before
                  && now.state().encodingForced()
                  && !now.state().indexing()
                  && now.state().encodingName().equals("ISO-8859-1");
            }
          });
      assertEquals(4, run.application.activeDocument().state().lineCount());
    }
    try (Run run = new Run()) {
      run.application.open(List.of(new FileRequest(file, 0)));
      run.untilOpen(1);
      DocumentController reopened = run.application.activeDocument();
      assertTrue(reopened.state().encodingForced());
      assertEquals("ISO-8859-1", reopened.state().encodingName());
      run.application.execute(CommandId.ENCODING_AUTO);
      final DocumentController forced = reopened;
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              DocumentController now = run.application.activeDocument();
              return now != forced && !now.state().encodingForced() && !now.state().indexing();
            }
          });
      assertEquals("UTF-16LE", run.application.activeDocument().state().encodingName());
    }
  }

  /** Records the WARN records {@code DocumentOpener} logs while open. */
  private static final class OpenerWarnings extends Handler implements AutoCloseable {
    final List<String> records = new ArrayList<String>();
    final Logger logger = Logger.getLogger(DocumentOpener.class.getName());

    OpenerWarnings() {
      logger.addHandler(this);
      logger.setLevel(Level.WARNING);
    }

    @Override
    public void publish(LogRecord record) {
      synchronized (records) {
        records.add(record.getMessage());
      }
    }

    @Override
    public void flush() {
      // Nothing is buffered.
    }

    List<String> messages() {
      synchronized (records) {
        return new ArrayList<String>(records);
      }
    }

    @Override
    public void close() {
      logger.removeHandler(this);
      logger.setLevel(null);
    }
  }

  @Test
  void anUnsupportedRememberedEncodingWarnsAndFallsBackToDetection() throws Exception {
    Path file = temp.resolve("wide.log");
    Files.write(file, "one\ntwo\nthree\n".getBytes(StandardCharsets.UTF_16LE));
    try (OpenerWarnings warnings = new OpenerWarnings()) {
      try (Run run = new Run()) {
        run.application.open(List.of(new FileRequest(file, 0)));
        run.untilOpen(1);
        final DocumentController detected = run.application.activeDocument();
        run.application.setEncoding(detected, StandardCharsets.ISO_8859_1);
        run.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                DocumentController now = run.application.activeDocument();
                return now != detected && now.state().encodingForced() && !now.state().indexing();
              }
            });
      }
      try (Run run = new Run()) {
        run.application.open(List.of(new FileRequest(file, 0)));
        run.untilOpen(1);
        assertEquals("ISO-8859-1", run.application.activeDocument().state().encodingName());
      }
      assertEquals(List.of(), warnings.messages());

      Path positions = temp.resolve("settings").resolve(PositionStore.FILE);
      Files.writeString(
          positions, Files.readString(positions).replace("ISO-8859-1", "x-mock-unsupported"));
      try (Run run = new Run()) {
        run.application.open(List.of(new FileRequest(file, 0)));
        run.untilOpen(1);
        DocumentController reopened = run.application.activeDocument();
        assertFalse(reopened.state().encodingForced());
        assertEquals("UTF-16LE", reopened.state().encodingName());
      }
      List<String> logged = warnings.messages();
      assertEquals(1, logged.size(), logged.toString());
      assertTrue(logged.get(0).contains("x-mock-unsupported"), logged.get(0));
    }
  }

  /**
   * Regression: a decode-only charset passed to {@code setEncoding} was stored for the file and the
   * tab reopened, with the choice then ignored as unsupported.
   */
  @Test
  void aDecodeOnlyEncodingChoiceIsRefusedWithANotice() throws Exception {
    assertFalse(DECODE_ONLY.canEncode());
    Path file = lines("plain.log", 3);
    try (Run run = new Run()) {
      run.application.open(List.of(new FileRequest(file, 0)));
      run.untilOpen(1);
      DocumentController before = run.application.activeDocument();
      run.application.setEncoding(before, DECODE_ONLY);
      assertEquals(
          UiText.NOTICE_ENCODING_UNSUPPORTED.format(DECODE_ONLY.name()),
          run.view.notices.get(run.view.notices.size() - 1));
      assertFalse(run.application.isReopening(before));
      assertSame(before, run.application.activeDocument());
      assertEquals("", run.config.positions().get(file).encoding());
    }
  }

  @Test
  void aRememberedDecodeOnlyEncodingOpensWithDetectionAndKeepsTheSession() throws Exception {
    Path first = lines("first.log", 3);
    Path second = lines("second.log", 3);
    try (Run run = new Run()) {
      run.application.restoreSession(Session.EMPTY);
      run.application.open(List.of(new FileRequest(first, 0), new FileRequest(second, 0)));
      run.untilOpen(2);
      final DocumentController detected = run.tab("first.log");
      run.application.setEncoding(detected, StandardCharsets.ISO_8859_1);
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              DocumentController now = run.tab("first.log");
              return now != detected && now.state().encodingForced() && !now.state().indexing();
            }
          });
    }
    Path positions = temp.resolve("settings").resolve(PositionStore.FILE);
    Files.writeString(
        positions, Files.readString(positions).replace("ISO-8859-1", DECODE_ONLY.name()));
    try (Run run = new Run()) {
      run.application.restoreSession(run.config.sessions().load());
      run.untilOpen(2);
      assertFalse(run.tab("first.log").state().encodingForced());
    }
  }

  @Test
  void aDecodeOnlyFallbackEncodingReportsTheFailedOpen() throws Exception {
    Path file = temp.resolve("latin1.log");
    Files.write(file, new byte[] {'c', 'a', 'f', (byte) 0xE9, '\n'});
    try (Run run = new Run(DECODE_ONLY)) {
      final FakeView view = run.view;
      run.application.open(List.of(new FileRequest(file, 0)));
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return !view.errors.isEmpty();
            }
          });
      assertTrue(view.errors.toString().contains(DECODE_ONLY.name()), view.errors.toString());
      assertTrue(run.application.documents().isEmpty());
    }
  }

  @Test
  void zoomStaysInRangeAndResetReturnsToTheOptionsSize() throws Exception {
    try (Run run = new Run()) {
      for (int i = 0; i < 100; i++) {
        run.application.execute(CommandId.ZOOM_IN);
      }
      assertEquals(FontSettings.MAX_SIZE, run.application.preferences().options().font().zoom());
      for (int i = 0; i < 200; i++) {
        run.application.zoomFont(-1);
      }
      assertEquals(FontSettings.MIN_SIZE, run.application.preferences().options().font().zoom());
      run.application.execute(CommandId.ZOOM_RESET);
      assertEquals(0, run.application.preferences().options().font().zoom());
      assertEquals(10, run.application.preferences().options().font().effectiveSize(10));
    }
  }

  @Test
  void anInstanceThatDidNotLoadTheSessionLeavesItAlone() throws Exception {
    Path file = lines("app.log", 5);
    try (Run run = new Run()) {
      run.application.open(List.of(new FileRequest(file, 0)));
      run.untilOpen(1);
    }
    assertFalse(Files.exists(temp.resolve("settings").resolve(SessionStore.FILE)));
  }

  @Test
  void cleanUpDropsMissingRecentFiles() throws Exception {
    final Path gone = lines("gone.log", 3);
    Path kept = lines("kept.log", 3);
    try (final Run run = new Run()) {
      run.application.open(List.of(new FileRequest(gone, 0), new FileRequest(kept, 0)));
      run.untilOpen(2);
      run.application.closeAll();
      Files.delete(gone);
      run.application.execute(CommandId.CLEAN_RECENT);
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return run.application.preferences().state().recentFiles().size() == 1;
            }
          });
      assertEquals(
          List.of(kept.toAbsolutePath().normalize().toString()),
          run.application.preferences().state().recentFiles());
    }
  }

  // Clear Recent Files.

  @Test
  void clearRecentFilesEmptiesTheSavedList() throws Exception {
    Path one = lines("one.log", 3);
    try (Run run = new Run()) {
      CommandStates states = new CommandStates(run.application);
      assertFalse(states.enabled(CommandId.CLEAR_RECENT));
      run.application.open(List.of(new FileRequest(one, 0)));
      run.untilOpen(1);
      assertTrue(states.enabled(CommandId.CLEAR_RECENT));
      run.application.execute(CommandId.CLEAR_RECENT);
      assertEquals(List.of(), run.application.preferences().state().recentFiles());
      assertFalse(states.enabled(CommandId.CLEAR_RECENT));
    }
    try (Run run = new Run()) {
      assertEquals(List.of(), run.application.preferences().state().recentFiles());
    }
  }

  // Recently Closed and Open All.

  @Test
  void recentlyClosedIsSavedAndReopensAtTheRememberedPosition() throws Exception {
    Path alpha = lines("alpha.log", 40);
    String path = alpha.toAbsolutePath().normalize().toString();
    try (Run run = new Run()) {
      run.application.open(List.of(new FileRequest(alpha, 0)));
      run.untilOpen(1);
      run.tab("alpha.log").goToLine(21);
      run.application.execute(CommandId.CLOSE);
      assertEquals(List.of(path), run.application.preferences().state().closedFiles());
    }
    try (final Run run = new Run()) {
      assertEquals(List.of(path), run.application.preferences().state().closedFiles());
      run.application.execute(CommandId.OPEN_ALL_CLOSED);
      run.untilOpen(1);
      final DocumentController reopened = run.tab("alpha.log");
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return reopened.selection().caret().line() == 20;
            }
          });
      assertEquals(List.of(), run.application.preferences().state().closedFiles());
      run.application.execute(CommandId.CLOSE);
      assertEquals(List.of(path), run.application.preferences().state().closedFiles());
      run.application.execute(CommandId.CLEAR_CLOSED);
      assertEquals(List.of(), run.application.preferences().state().closedFiles());
    }
  }

  @Test
  void openAllShowsAnOpenFileOpensAClosedOneAndNamesAMissingOne() throws Exception {
    Path open = lines("open.log", 3);
    Path closed = lines("closed.log", 3);
    Path missing = lines("missing.log", 3);
    try (final Run run = new Run()) {
      run.application.open(
          List.of(
              new FileRequest(missing, 0), new FileRequest(closed, 0), new FileRequest(open, 0)));
      run.untilOpen(3);
      run.application.closeDocument(run.tab("missing.log"));
      run.application.closeDocument(run.tab("closed.log"));
      Files.delete(missing);
      assertEquals(3, run.application.preferences().state().recentFiles().size());
      run.application.execute(CommandId.OPEN_ALL_RECENT);
      run.until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return !run.view.notices.isEmpty()
                  && run.application.documents().size() == 2
                  && !run.application.activeDocument().state().indexing();
            }
          });
      assertEquals(
          UiText.NOTICE_OPEN_ALL_SKIPPED.format(1, "missing.log"),
          run.view.notices.get(run.view.notices.size() - 1));
      assertEquals("closed.log", run.application.activeDocument().state().title());
      assertEquals(List.of(), run.view.errors);
      assertEquals(
          List.of(missing.toAbsolutePath().normalize().toString()),
          run.application.preferences().state().closedFiles());
    }
  }

  // Remembered-state writes made by one window.

  @Test
  void dialogSizesAreKeptAndAnEmptySizeIsIgnored() throws Exception {
    try (ControllerFixture fixture = new ControllerFixture(temp, Preferences.DEFAULTS)) {
      assertNull(fixture.application.rememberedState().dialogSize("Marks"));
      fixture.application.rememberedState().rememberDialogSize("Marks", 0, 300);
      assertNull(fixture.application.rememberedState().dialogSize("Marks"));
      fixture.application.rememberedState().rememberDialogSize("Marks", 400, 300);
      assertEquals(
          new UiState.Size(400, 300), fixture.application.rememberedState().dialogSize("Marks"));
      Preferences kept = fixture.application.preferences();
      fixture.application.rememberedState().rememberDialogSize("Marks", 400, 300);
      assertSame(kept, fixture.application.preferences());
    }
  }

  @Test
  void theWindowsPlacementIsKeptWithTheSplitClamped() throws Exception {
    try (ControllerFixture fixture = new ControllerFixture(temp, Preferences.DEFAULTS)) {
      WindowState window = new WindowState(5, 6, 700, 500, false);
      fixture.application.rememberedState().rememberWindow(window, Preferences.MAX_SPLIT + 5);
      assertEquals(window, fixture.application.preferences().state().window());
      assertEquals(Preferences.MAX_SPLIT, fixture.application.preferences().state().split());
      fixture.application.rememberedState().rememberWindow(window, 0);
      assertEquals(Preferences.MIN_SPLIT, fixture.application.preferences().state().split());
    }
  }

  @Test
  void openRemembersTheChosenFolder() throws Exception {
    try (final ControllerFixture fixture = new ControllerFixture(temp, Preferences.DEFAULTS)) {
      Path file = fixture.lines("chosen.log", 3);
      fixture.view.chosen = List.of(file);
      fixture.application.execute(CommandId.OPEN);
      fixture.runUntil(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return !fixture.application.preferences().state().openDirectory().isEmpty();
            }
          });
      assertEquals(
          file.getParent().toString(), fixture.application.preferences().state().openDirectory());
    }
  }

  @Test
  void searchTogglesAndLineNumbersAreKeptForTheNextTab() throws Exception {
    try (ControllerFixture fixture = new ControllerFixture(temp, Preferences.DEFAULTS)) {
      fixture.open(fixture.lines("first.log", 3));
      boolean caseSensitive = fixture.application.initialOptions().caseSensitive();
      fixture.application.execute(CommandId.TOGGLE_CASE);
      assertEquals(
          !caseSensitive, fixture.application.preferences().state().search().caseSensitive());
      assertEquals(!caseSensitive, fixture.application.initialOptions().caseSensitive());
      boolean numbers = fixture.application.preferences().state().lineNumbers();
      fixture.application.execute(CommandId.TOGGLE_LINE_NUMBERS);
      assertEquals(!numbers, fixture.application.preferences().state().lineNumbers());
      DocumentController second = fixture.open(fixture.lines("second.log", 3));
      assertEquals(!caseSensitive, second.search().options().caseSensitive());
      assertEquals(!numbers, second.lineNumbers());
    }
  }

  /** Records the host calls {@link RememberedState} makes. */
  private static final class FakeHost implements RememberedStateHost {
    Preferences settings = Preferences.DEFAULTS;
    int saves;
    int scheduled;

    @Override
    public Preferences settings() {
      return settings;
    }

    @Override
    public void setPreferences(Preferences changed) {
      settings = changed;
      saves++;
    }

    @Override
    public void preferencesChanged(Preferences changed) {
      settings = changed;
    }

    @Override
    public void scheduleSave() {
      scheduled++;
    }
  }

  @Test
  void aDialogSizeSavesAndTheWindowPlacementWaitsForClose() {
    FakeHost host = new FakeHost();
    final boolean[] closing = {false};
    RememberedState state =
        new RememberedState(
            host,
            null,
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return closing[0];
              }
            });
    state.rememberDialogSize("Marks", 400, 300);
    assertEquals(new UiState.Size(400, 300), state.dialogSize("Marks"));
    assertEquals(1, host.saves);
    WindowState window = new WindowState(5, 6, 700, 500, false);
    state.rememberWindow(window, Preferences.MAX_SPLIT + 5);
    assertEquals(window, host.settings.state().window());
    assertEquals(Preferences.MAX_SPLIT, host.settings.state().split());
    assertEquals(1, host.saves);
    state.scheduleSave();
    assertEquals(1, host.scheduled);
    closing[0] = true;
    state.scheduleSave();
    assertEquals(1, host.scheduled);
  }
}
