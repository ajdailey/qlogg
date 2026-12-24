package io.github.ajdailey.qlogg.app.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.Session;
import io.github.ajdailey.qlogg.app.config.WindowState;
import io.github.ajdailey.qlogg.app.theme.ThemeService;
import io.github.ajdailey.qlogg.app.view.ManualUiDispatcher;
import io.github.ajdailey.qlogg.app.view.SearchOptions;
import io.github.ajdailey.qlogg.app.view.SearchViewState;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.core.concurrent.MemoryBudget;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.search.MatchMode;
import io.github.ajdailey.qlogg.core.testkit.Poll;
import java.nio.charset.StandardCharsets;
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

/**
 * A tab move that takes a window's last tab follows the last-tab rule as a close of that tab: the
 * window stays open and empty, or with {@code tabs.closeWindowWithLastTab} on it closes.
 */
class EmptiedWindowTest {
  private static final Duration BOUND = Duration.ofSeconds(30);
  private static final WindowSet.Placement END =
      new WindowSet.Placement(Integer.MAX_VALUE, null, null);
  private static final SearchOptions LITERAL =
      new SearchOptions(MatchMode.LITERAL, true, false, false, false, false, true, false);

  @TempDir Path temp;

  private final ManualUiDispatcher ui = new ManualUiDispatcher();
  private final List<FakeView> views = new ArrayList<FakeView>();
  private final List<ApplicationController> controllers = new ArrayList<ApplicationController>();
  private final List<WindowGeometry.Request> requested = new ArrayList<WindowGeometry.Request>();
  private final List<Boolean> maximized = new ArrayList<Boolean>();
  private final MemoryBudget budget = MemoryBudget.of(1L << 28);
  private Workers workers;
  private ConfigStore config;
  private WindowSet set;
  private ApplicationController first;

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
            ApplicationControllerTest.services(workers, budget),
            config,
            Preferences.DEFAULTS,
            ThemeService.LIGHT);
    set.setFactory(
        new WindowSet.Factory() {
          @Override
          public ApplicationController create(
              WindowSet owner, WindowGeometry.Request at, boolean max) {
            requested.add(at);
            maximized.add(max);
            return window(owner);
          }
        });
    first = window(set);
    first.setSessionOwner(true);
  }

  private ApplicationController window(WindowSet owner) {
    FakeView view = new FakeView();
    views.add(view);
    ApplicationController window = new ApplicationController(owner, view);
    controllers.add(window);
    return window;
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

  private void option(boolean on) {
    first.setOptions(first.preferences().options().withCloseWindowWithLastTab(on));
  }

  private ApplicationController second() {
    set.newWindow();
    return set.windows().get(set.windows().size() - 1);
  }

  private DocumentController openIn(final ApplicationController window, String name)
      throws Exception {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < 40; i++) {
      text.append(i % 5 == 2 ? "hit " : "line ").append(i).append('\n');
    }
    Path file = Files.writeString(temp.resolve(name), text.toString(), StandardCharsets.US_ASCII);
    final int before = window.documents().size();
    window.open(List.of(new FileRequest(file, 0)), false);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return window.documents().size() == before + 1
                && !window.activeDocument().state().indexing();
          }
        });
    DocumentController document = window.activeDocument();
    document.viewportResized(10, 80);
    document.filtered().viewportResized(5, 80);
    return document;
  }

  private FakeView view(ApplicationController window) {
    return views.get(controllers.indexOf(window));
  }

  /** The window a move emptied: closed with the option on, else open and empty. */
  private void assertEmptied(ApplicationController window, boolean on) throws InterruptedException {
    final FakeView view = view(window);
    if (on) {
      assertFalse(set.windows().contains(window));
      runUntil(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return view.disposed;
            }
          });
    } else {
      assertTrue(set.windows().contains(window));
      assertFalse(view.hidden);
      assertTrue(window.documents().isEmpty());
    }
  }

  /** A tab moved to a new window and dragged back leaves no empty window with the option on. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aTabDraggedOutAndBackFollowsTheRuleInEachWindowItLeft(boolean on) throws Exception {
    option(on);
    DocumentController document = openIn(first, "a.log");
    first.moveToNewWindow(document, 700, 10);
    ui.runPending();
    ApplicationController second = controllers.get(1);
    assertEmptied(first, on);
    assertEquals(new WindowGeometry.Request(700, 10, null, null), requested.get(0));

    ApplicationController back = on ? second() : first;
    if (on) {
      openIn(back, "b.log");
    }
    second.moveToWindow(document, back, 0);
    ui.runPending();
    assertEmptied(second, on);
    assertEquals(on ? List.of(back) : List.of(first, second), set.windows());
    assertSame(document, back.documents().get(0));
    assertSame(back, set.target());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theRuleRunsAfterTheMoveReturnsAndTheTargetShowsTheTab(boolean on) throws Exception {
    option(on);
    DocumentController document = openIn(first, "a.log");
    ApplicationController second = second();
    openIn(second, "b.log");
    assertSame(second, set.moveDocument(first, document, second, END));
    assertTrue(set.windows().contains(first), "closed during the move");
    assertFalse(views.get(0).hidden, "hidden during the move");
    assertSame(document, second.activeDocument());
    ui.runPending();
    assertEmptied(first, on);
    assertSame(document, second.activeDocument());
  }

  /**
   * A file tab with search results and its filter tab, moved to two windows, since a window showing
   * the file takes no filter tab of it: the second move empties the window.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aWindowWithSearchResultsAndAFilterTabFollowsTheRule(boolean on) throws Exception {
    option(on);
    final DocumentController document = openIn(first, "found.log");
    document.search().run("hit", LITERAL);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return document.search().state().phase() == SearchViewState.Phase.DONE;
          }
        });
    first.filterToTab(document);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return first.documents().size() == 2 && first.activeDocument() != document;
          }
        });
    DocumentController filter = first.activeDocument();
    ApplicationController second = second();

    set.moveDocument(first, document, second, END);
    ui.runPending();
    assertEquals(List.of(filter), first.documents());
    assertTrue(set.windows().contains(first), "a tab left keeps the window");

    ApplicationController third = set.moveDocument(first, filter, null, END);
    ui.runPending();
    assertEmptied(first, on);
    assertEquals(List.of(document), second.documents());
    assertEquals(List.of(filter), third.documents());
    assertTrue(document.search().resultCount() > 0);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void moveToNewWindowOnTheOnlyTabMovesIt(boolean on) throws Exception {
    option(on);
    DocumentController document = openIn(first, "only.log");
    views.get(0).window = new WindowState(100, 120, 800, 600, true);
    first.execute(CommandId.MOVE_TO_NEW_WINDOW);
    ui.runPending();
    ApplicationController moved = controllers.get(1);
    assertEmptied(first, on);
    assertEquals(on ? 1 : 2, set.windows().size());
    assertEquals(List.of(document), moved.documents());
    if (on) {
      assertEquals(new WindowGeometry.Request(100, 120, 800, 600), requested.get(0));
      assertTrue(maximized.get(0));
    } else {
      assertEquals(new WindowGeometry.Request(null, null, null, null), requested.get(0));
      assertFalse(maximized.get(0));
    }
  }

  @Test
  void moveToNewWindowWithOtherTabsLeavesThePlacementToTheWindowSystem() throws Exception {
    option(true);
    openIn(first, "stays.log");
    openIn(first, "moves.log");
    views.get(0).window = new WindowState(100, 120, 800, 600, true);
    first.execute(CommandId.MOVE_TO_NEW_WINDOW);
    ui.runPending();
    assertEquals(2, set.windows().size());
    assertEquals(new WindowGeometry.Request(null, null, null, null), requested.get(0));
    assertFalse(maximized.get(0));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aMoveThatLeavesATabAppliesNoRule(boolean on) throws Exception {
    option(on);
    DocumentController stays = openIn(first, "stays.log");
    DocumentController moved = openIn(first, "moves.log");
    ApplicationController second = second();
    set.moveDocument(first, moved, second, END);
    ui.runPending();
    assertEquals(List.of(first, second), set.windows());
    assertEquals(List.of(stays), first.documents());
    assertFalse(views.get(0).hidden);
  }

  /** A move waits out a reload; the refused move posts no rule. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aMoveRefusedDuringAReloadLeavesTheSourceAsItWas(boolean on) throws Exception {
    option(on);
    final DocumentController document = openIn(first, "busy.log");
    ApplicationController second = second();
    first.reload(document);
    assertNull(set.moveDocument(first, document, second, END));
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return first.documents().size() == 1
                && first.documents().get(0) != document
                && !first.activeDocument().state().indexing();
          }
        });
    ui.runPending();
    assertEquals(List.of(first, second), set.windows());
    assertFalse(views.get(0).hidden);
    assertTrue(second.documents().isEmpty());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aTabMovedBackBeforeTheRuleRunsAppliesNone(boolean on) throws Exception {
    option(on);
    DocumentController document = openIn(first, "a.log");
    ApplicationController second = second();
    openIn(second, "b.log");
    set.moveDocument(first, document, second, END);
    set.moveDocument(second, document, first, END);
    ui.runPending();
    assertEquals(List.of(first, second), set.windows());
    assertEquals(List.of(document), first.documents());
    assertFalse(views.get(0).hidden);
  }

  @Test
  void withTheLastTabOptionMoveToNewWindowOnTheOnlyTabSavesOneWindow() throws Exception {
    option(true);
    openIn(first, "a.log");
    first.execute(CommandId.MOVE_TO_NEW_WINDOW);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            List<Session> saved = config.sessions().loadWindows();
            return set.windows().size() == 1
                && saved.size() == 1
                && saved.get(0).tabs().size() == 1
                && saved.get(0).tabs().get(0).path().endsWith("a.log");
          }
        });
    assertSame(controllers.get(1), set.windows().get(0));
  }
}
