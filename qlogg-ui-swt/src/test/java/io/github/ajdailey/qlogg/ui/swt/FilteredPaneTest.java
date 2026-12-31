package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.command.Binding;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.command.KeyStroke;
import io.github.ajdailey.qlogg.app.command.Keymap;
import io.github.ajdailey.qlogg.app.command.MenuTable;
import io.github.ajdailey.qlogg.app.command.ShortcutOverrides;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.DocumentController;
import io.github.ajdailey.qlogg.app.controller.FilteredController;
import io.github.ajdailey.qlogg.app.controller.ResultTabs;
import io.github.ajdailey.qlogg.app.controller.SearchController;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.search.PredefinedFilter;
import io.github.ajdailey.qlogg.app.theme.Palette;
import io.github.ajdailey.qlogg.app.view.SearchViewState;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.core.concurrent.MemoryBudget;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.index.IndexSettings;
import io.github.ajdailey.qlogg.core.index.Indexer;
import io.github.ajdailey.qlogg.core.io.BlockCache;
import io.github.ajdailey.qlogg.core.model.DocumentServices;
import io.github.ajdailey.qlogg.core.model.Rgb;
import io.github.ajdailey.qlogg.core.model.Selection;
import io.github.ajdailey.qlogg.core.model.TextPosition;
import io.github.ajdailey.qlogg.core.model.Visibility;
import io.github.ajdailey.qlogg.core.search.MatchMode;
import io.github.ajdailey.qlogg.core.search.SearchEngine;
import io.github.ajdailey.qlogg.core.search.SearchSettings;
import io.github.ajdailey.qlogg.core.search.StandardMatchers;
import io.github.ajdailey.qlogg.ui.swt.platform.MenuBehavior;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Sash;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The filtered pane, quick find bar, context menu and dialogs of the composed window. */
@Tag("swt")
class FilteredPaneTest {
  private static final Duration BOUND = Duration.ofSeconds(20);
  private static final int LINES = 200;

  @TempDir Path temp;

  private final List<Throwable> failures = new CopyOnWriteArrayList<Throwable>();
  private Display display;
  private Workers workers;
  private MainWindow window;
  private ApplicationController controller;

  @BeforeEach
  void open() throws Exception {
    display = new Display();
    workers =
        new Workers(
            2,
            new Thread.UncaughtExceptionHandler() {
              @Override
              public void uncaughtException(Thread thread, Throwable error) {
                failures.add(error);
              }
            });
    MemoryBudget budget = MemoryBudget.of(1L << 28);
    DocumentServices services =
        new DocumentServices(
            workers,
            new Indexer(workers, IndexSettings.defaults(2, budget)),
            new SearchEngine(
                workers, StandardMatchers.INSTANCE, SearchSettings.defaults(2, budget)),
            new BlockCache(65536, 1 << 20),
            budget,
            StandardCharsets.ISO_8859_1);
    window = new MainWindow(display, new RecordingPrograms());
    controller =
        new ApplicationController(
            workers,
            new SwtUiDispatcher(display),
            window,
            services,
            new ConfigStore(new SettingsLocation(SettingsMode.EXPLICIT, temp)),
            // The setup needs 4 filtered rows; the default split keeps the minimum of 3 in a
            // window clamped to a 640x480 screen, and an even split gives 4.
            Preferences.DEFAULTS.withSplitPercent(50));
    window.attach(controller);
    window.place(new WindowGeometry.Request(0, 0, 900, 600), null);
    window.open();
    controller.openFile(write(), 0);
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                DocumentController document = controller.activeDocument();
                return window.results() != null
                    && document != null
                    && !document.state().indexing()
                    && document.viewport().rows() > 3
                    && document.filtered().viewport().rows() > 3;
              }
            }),
        new Supplier<String>() {
          @Override
          public String get() {
            DocumentController document = controller.activeDocument();
            return document == null
                ? "no document"
                : "rows "
                    + document.viewport().rows()
                    + ", filtered "
                    + document.filtered().viewport().rows()
                    + ", shell "
                    + window.shell().getSize();
          }
        });
  }

  @AfterEach
  void close() {
    controller.shutdown();
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return window.shell().isDisposed();
          }
        });
    for (Shell shell : display.getShells()) {
      shell.dispose();
    }
    display.dispose();
    assertEquals(0, workers.liveThreads());
    assertTrue(failures.isEmpty(), failures.toString());
  }

  private Path write() throws IOException {
    Path file = temp.resolve("pane.log");
    try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
      for (int i = 1; i <= LINES; i++) {
        out.write(i % 10 == 0 ? "event id_" + i + " done" : "line " + i);
        out.write('\n');
      }
    }
    return file;
  }

  private boolean runUntil(BooleanSupplier condition) {
    return EventLoop.runUntil(display, condition, BOUND);
  }

  private DocumentController document() {
    return controller.activeDocument();
  }

  private Canvas mainCanvas() {
    return window.canvas().control();
  }

  private Canvas filteredCanvas() {
    return window.results().canvas().control();
  }

  private static void key(Canvas canvas, int stateMask, int keyCode, char character) {
    Event event = new Event();
    event.stateMask = stateMask;
    event.keyCode = keyCode;
    event.character = character;
    canvas.notifyListeners(SWT.KeyDown, event);
  }

  private void searchFor(final String text) {
    final SearchBar bar = window.searchBar();
    bar.pattern().setText(text);
    bar.searchButton().notifyListeners(SWT.Selection, new Event());
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return document().search().state().text().equals(text)
                    && bar.statusText().endsWith("matches")
                    && window.busy().active() == 0;
              }
            }),
        bar.statusText());
  }

  // Accessible names.
  private static String nameOf(Control control, AccessibleName listener) {
    AccessibleEvent event = new AccessibleEvent(control.getAccessible());
    event.childID = ACC.CHILDID_SELF;
    listener.getName(event);
    return event.result;
  }

  @Test
  void viewsCarryAccessibleNamesAndTheFilteredViewItsCount() {
    assertEquals(
        UiText.ACCESSIBLE_LOG_VIEW.text(), nameOf(mainCanvas(), window.canvas().accessibleName()));
    assertEquals(
        UiText.ACCESSIBLE_OVERVIEW.text(),
        nameOf(window.overviewBar().control(), window.overviewBar().accessibleName()));
    assertEquals(
        UiText.ACCESSIBLE_FILTERED_VIEW.text(),
        nameOf(filteredCanvas(), window.results().canvas().accessibleName()));
    searchFor("event");
    assertFilteredName(UiText.ACCESSIBLE_FILTERED_VIEW_COUNT.format(20L));
    controller.execute(CommandId.CLEAR_RESULTS);
    assertFilteredName(UiText.ACCESSIBLE_FILTERED_VIEW.text());
    assertEquals(0, document().search().resultCount());
  }

  private void assertFilteredName(final String expected) {
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return expected.equals(
                    nameOf(filteredCanvas(), window.results().canvas().accessibleName()));
              }
            }),
        nameOf(filteredCanvas(), window.results().canvas().accessibleName()));
  }

  @Test
  void clickingAResultShowsItsLineInTheMainView() {
    searchFor("event");
    final FilteredController filtered = document().filtered();
    assertEquals(20, filtered.viewport().lineCount());
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return filtered.lines().contains(2);
              }
            }));
    int row = window.results().canvas().lineHeight();
    Event down = new Event();
    down.button = 1;
    down.x = 200;
    down.y = 2 * row + 1;
    filteredCanvas().notifyListeners(SWT.MouseDown, down);
    filteredCanvas().notifyListeners(SWT.MouseUp, down);
    assertEquals(2, filtered.selection().caret().line());
    assertEquals(29, document().selection().caret().line());
    assertEquals("event id_30 done", filtered.lines().text(2));
    assertEquals(29, filtered.lines().sourceLine(2));
    assertTrue(window.positionText().startsWith("Ln 30/200"), window.positionText());
  }

  @Test
  void visibilityKeysAndComboAgree() {
    searchFor("event");
    key(mainCanvas(), 0, 'm', 'm');
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return !document().markingRunning()
                    && document().filtered().viewport().lineCount() == 21;
              }
            }));
    assertTrue(document().marks().contains(0));
    key(mainCanvas(), 0, '2', '2');
    assertEquals(Visibility.MARKS, document().filtered().visibility());
    assertEquals(1, window.searchBar().visibility().getSelectionIndex());
    key(filteredCanvas(), SWT.MOD2, 'v', 'V');
    assertEquals(Visibility.MARKS_AND_MATCHES, document().filtered().visibility());
    window.searchBar().visibility().select(2);
    window.searchBar().visibility().notifyListeners(SWT.Selection, new Event());
    assertEquals(Visibility.MATCHES, document().filtered().visibility());
    assertEquals(20, document().filtered().viewport().lineCount());
  }

  @Test
  void plusAndMinusMoveTheSash() {
    int before = window.splitPercent();
    key(mainCanvas(), 0, '+', '+');
    assertEquals(before + ApplicationController.SPLIT_STEP, window.splitPercent());
    key(mainCanvas(), 0, '-', '-');
    key(mainCanvas(), 0, '-', '-');
    assertEquals(before - ApplicationController.SPLIT_STEP, window.splitPercent());
    controller.execute(CommandId.SAVE_SPLIT);
    assertEquals(
        before - ApplicationController.SPLIT_STEP, controller.preferences().splitPercent());
    assertEquals(
        UiText.NOTICE_SPLIT_SAVED.format(before - ApplicationController.SPLIT_STEP),
        window.noticeText());
  }

  /** Opening a file must not build either view's context menu: 35-60 ms each under GTK 4. */
  @Test
  void theContextMenuIsBuiltOnTheFirstMenuDetect() {
    assertNull(mainCanvas().getMenu());
    assertNull(filteredCanvas().getMenu());
    menuDetect(mainCanvas());
    Menu built = mainCanvas().getMenu();
    assertNotNull(built);
    assertNull(filteredCanvas().getMenu());
    menuDetect(mainCanvas());
    assertSame(built, mainCanvas().getMenu());
  }

  @Test
  void aKeyboardMenuOpensBelowTheCaretRowWithoutMovingTheCaret() {
    LogCanvas view = window.canvas();
    Selection caret = Selection.caretAt(new TextPosition(2, 1));
    document().select(caret);
    Point pointer = mainCanvas().toDisplay(view.gutterWidth() + 5, 1);
    Event event = new Event();
    event.x = pointer.x;
    event.y = pointer.y;
    event.detail = SWT.MENU_KEYBOARD;
    mainCanvas().notifyListeners(SWT.MenuDetect, event);
    assertNotNull(mainCanvas().getMenu());
    assertEquals(caret, document().selection());
    Point shift = MenuBehavior.PLATFORM.popupLocation(new Point(0, 0));
    Point at = mainCanvas().toControl(event.x - shift.x, event.y - shift.y);
    assertEquals(view.gutterWidth(), at.x);
    assertEquals(2, view.hit(at.x, at.y - 1).line(), "menu at " + at);
    assertEquals(3, view.hit(at.x, at.y).line(), "menu at " + at);
  }

  private static void menuDetect(Canvas canvas) {
    Event event = new Event();
    Point at = canvas.toDisplay(10, 1);
    event.x = at.x;
    event.y = at.y;
    canvas.notifyListeners(SWT.MenuDetect, event);
  }

  @Test
  void bothViewsHaveTheContextMenu() {
    List<CommandId> expected = new ArrayList<CommandId>();
    for (CommandId command : MenuTable.LOG_VIEW_MENU) {
      if (command != null) {
        expected.add(command);
      }
    }
    for (Canvas canvas : new Canvas[] {mainCanvas(), filteredCanvas()}) {
      menuDetect(canvas);
      List<CommandId> found = new ArrayList<CommandId>();
      for (MenuItem item : canvas.getMenu().getItems()) {
        if (item.getData() instanceof CommandId command) {
          found.add(command);
        }
        if (item.getText().equals(UiText.MENU_SEARCH_LIMITS.text())
            || item.getText().equals(UiText.MENU_COLUMNS.text())) {
          for (MenuItem limit : item.getMenu().getItems()) {
            if (limit.getData() instanceof CommandId nested) {
              found.add(nested);
            }
          }
        }
      }
      assertEquals(expected, found);
    }
    window.canvas().menuAt(10, 3 * window.canvas().lineHeight() + 1);
    assertEquals(3, document().selection().caret().line());
    MenuItem copyLine = null;
    for (MenuItem item : mainCanvas().getMenu().getItems()) {
      if (item.getData() == CommandId.COPY_LINE) {
        copyLine = item;
      }
    }
    assertNotNull(copyLine);
    assertEquals(CommandId.COPY_LINE.label(), copyLine.getText());
  }

  @Test
  void doubleClickSelectsAWordAndQuickFindWalksIt() {
    final DocumentController document = document();
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return document.lines().contains(9);
              }
            }));
    window.canvas().document().selectWordAt(new TextPosition(9, 8));
    assertEquals(
        new Selection(new TextPosition(9, 6), new TextPosition(9, 11)), document.selection());
    // The char count is read on a worker.
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return window.positionText().endsWith("Sel 5 characters");
              }
            }),
        window.positionText());
    key(mainCanvas(), 0, '*', '*');
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return document.selection().caret().line() == 99 && window.busy().active() == 0;
              }
            }));
    QuickFindBar bar = window.quickFindBar();
    assertTrue(bar.control().isVisible());
    assertEquals("id_10", bar.field().getText());
    controller.quickFind().close();
    assertFalse(bar.control().isVisible());
    controller.execute(CommandId.FIND);
    assertTrue(bar.control().isVisible());
    bar.field().setText("line 200");
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return !controller.quickFind().state().running()
                    && !controller.quickFind().state().notice().isEmpty();
              }
            }));
    assertEquals(UiText.NOTICE_END_OF_FILE.text(), bar.noticeText());
    assertEquals(new KeyStroke(0, KeyStroke.SPACE), SwtKeys.stroke(0, ' ', ' '));
  }

  @Test
  void quickFindMatchCaseIsTheInverseOfIgnoreCaseAndEscapeClosesFromAnyControl() {
    controller.execute(CommandId.FIND);
    QuickFindBar bar = window.quickFindBar();
    assertTrue(bar.control().isVisible());
    Button matchCase = barButton(bar, UiText.QUICK_FIND_MATCH_CASE.text());
    assertTrue(controller.quickFind().state().ignoreCase());
    assertFalse(matchCase.getSelection());
    matchCase.setSelection(true);
    matchCase.notifyListeners(SWT.Selection, new Event());
    assertFalse(controller.quickFind().state().ignoreCase());
    controller.quickFind().setIgnoreCase(true);
    assertFalse(matchCase.getSelection());
    Event escape = new Event();
    escape.keyCode = SWT.ESC;
    barButton(bar, UiText.QUICK_FIND_REGEX.text()).notifyListeners(SWT.KeyDown, escape);
    assertFalse(controller.quickFind().isOpen());
    assertFalse(bar.control().isVisible());
  }

  private static Button barButton(QuickFindBar bar, String text) {
    for (Control child : bar.control().getChildren()) {
      if (child instanceof Button button && button.getText().equals(text)) {
        return button;
      }
    }
    throw new AssertionError(text);
  }

  @Test
  void keptResultsShowAsClosableTabs() {
    searchFor("event");
    controller.execute(CommandId.TOGGLE_KEEP_RESULTS);
    searchFor("line 1");
    assertEquals(2, window.results().sets().getItemCount());
    assertEquals("event (20)", window.results().sets().getItem(1).getText());
    assertSame(document().search().kept().get(0), window.results().sets().getItem(1).getData());
    window.results().sets().setSelection(1);
    window.results().sets().notifyListeners(SWT.Selection, new Event());
    assertEquals(0, document().search().shown());
    assertEquals(20, document().filtered().viewport().lineCount());
    document().search().removeKept(0);
    assertEquals(1, window.results().sets().getItemCount());
  }

  /** Asserts each kept tab holds its set by identity and shows its text. */
  private void assertKeptTabs() {
    CTabFolder sets = window.results().sets();
    List<SearchController.KeptResults> kept = document().search().kept();
    assertEquals(kept.size() + 1, sets.getItemCount());
    for (int i = 0; i < kept.size(); i++) {
      assertSame(kept.get(i), sets.getItem(i + 1).getData());
      assertEquals(ResultTabs.kept(kept.get(i)), sets.getItem(i + 1).getText());
    }
    assertEquals(document().search().shown() + 1, sets.getSelectionIndex());
  }

  @Test
  void keptTabsFollowTheirSetsAfterARemoval() {
    controller.execute(CommandId.TOGGLE_KEEP_RESULTS);
    searchFor("event");
    searchFor("line 1");
    searchFor("line 2");
    searchFor("line 3");
    SearchController search = document().search();
    assertEquals(3, search.kept().size());
    SearchController.KeptResults first = search.kept().get(0);
    SearchController.KeptResults last = search.kept().get(2);
    CTabFolder sets = window.results().sets();
    sets.setSelection(1);
    sets.notifyListeners(SWT.Selection, new Event());
    window.results().closeTab(sets.getItem(2));
    assertKeptTabs();
    assertEquals(List.of(first, last), search.kept());
    assertSame(first, search.kept().get(search.shown()));
    sets.setSelection(2);
    sets.notifyListeners(SWT.Selection, new Event());
    assertSame(last, search.kept().get(search.shown()));
    sets.setSelection(1);
    sets.notifyListeners(SWT.Selection, new Event());
    window.results().closeTab(sets.getItem(2));
    assertKeptTabs();
    assertEquals(List.of(first), search.kept());
  }

  // Disposing the selected last tab fires SWT.Selection before the remaining tabs take their sets.
  @Test
  void closingAKeptTabKeepsTheShownLastTab() {
    controller.execute(CommandId.TOGGLE_KEEP_RESULTS);
    searchFor("event");
    searchFor("line 1");
    searchFor("line 2");
    searchFor("line 3");
    SearchController search = document().search();
    SearchController.KeptResults last = search.kept().get(2);
    CTabFolder sets = window.results().sets();
    sets.setSelection(3);
    sets.notifyListeners(SWT.Selection, new Event());
    assertEquals(2, search.shown());
    window.results().closeTab(sets.getItem(1));
    assertEquals(1, search.shown());
    assertSame(last, search.kept().get(search.shown()));
    assertKeptTabs();
  }

  @Test
  void closingTheShownLastTabShowsTheCurrentSearch() {
    controller.execute(CommandId.TOGGLE_KEEP_RESULTS);
    searchFor("event");
    searchFor("line 1");
    searchFor("line 2");
    searchFor("line 3");
    SearchController search = document().search();
    CTabFolder sets = window.results().sets();
    sets.setSelection(3);
    sets.notifyListeners(SWT.Selection, new Event());
    window.results().closeTab(sets.getItem(3));
    assertEquals(-1, search.shown());
    assertKeptTabs();
  }

  @Test
  void closingTheCurrentResultTabClearsTheResultsAndKeepsTheTab() {
    final CTabFolder sets = window.results().sets();
    assertFalse(sets.getItem(0).getShowClose());
    searchFor("event");
    controller.execute(CommandId.TOGGLE_KEEP_RESULTS);
    searchFor("line 1");
    assertTrue(sets.getItem(0).getShowClose());
    window.results().closeTab(sets.getItem(0));
    assertEquals(SearchViewState.Phase.IDLE, document().search().state().phase());
    assertEquals(2, sets.getItemCount());
    assertFalse(sets.getItem(0).getShowClose());
    assertEquals(1, document().search().kept().size());
  }

  // Tab strip buttons.

  @Test
  void keptResultsPastTheStripWidthAreListed() {
    controller.execute(CommandId.TOGGLE_KEEP_RESULTS);
    for (int i = 0; i < 12; i++) {
      searchFor("line " + i);
    }
    final CTabFolder sets = window.results().sets();
    final TabStripButtons buttons = window.results().tabButtons();
    assertEquals(1, buttons.buttons().size(), "the list button only");
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                int hidden = 0;
                for (CTabItem item : sets.getItems()) {
                  hidden += item.isShowing() ? 0 : 1;
                }
                return hidden > 0 && buttons.hiddenCount() == hidden;
              }
            }),
        "hidden count " + buttons.hiddenCount());
    buttons.tabList().show(buttons.listButton());
    Menu menu = buttons.tabList().menu();
    menu.setVisible(false);
    int entries = 0;
    MenuItem first = null;
    for (MenuItem item : menu.getItems()) {
      if ((item.getStyle() & SWT.SEPARATOR) == 0) {
        first = first == null ? item : first;
        entries++;
      }
    }
    assertEquals(sets.getItemCount(), entries);
    first.setSelection(true);
    first.notifyListeners(SWT.Selection, new Event());
    assertEquals(0, sets.getSelectionIndex());
    assertEquals(-1, document().search().shown(), "the current search shows");
  }

  @Test
  void anAmpersandInASearchShowsLiterallyOnItsResultTab() {
    searchFor("a&b");
    controller.execute(CommandId.TOGGLE_KEEP_RESULTS);
    searchFor("event");
    assertEquals("a&&b (0)", window.results().sets().getItem(1).getText());
    assertEquals("a&&b", window.results().sets().getItem(1).getToolTipText());
    searchFor("c&d");
    assertEquals("c&&d (0)", window.results().sets().getItem(0).getText());
    assertEquals("c&&d", window.results().sets().getItem(0).getToolTipText());
  }

  @Test
  void filtersMenuHistoryAndDialogs() {
    controller.setFilters(
        List.of(
            new PredefinedFilter("Events", "event", MatchMode.REGEX),
            new PredefinedFilter("Ten", "id_10 ", MatchMode.LITERAL)));
    searchFor("line 5");
    final SearchBar bar = window.searchBar();
    bar.filterToggled(controller.preferences().filters(), 0);
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return bar.statusText().equals("20 matches") && window.busy().active() == 0;
              }
            }),
        bar.statusText());
    assertEquals("event", bar.pattern().getText());
    bar.filterToggled(controller.preferences().filters(), 1);
    assertEquals("event|id_10 ", bar.pattern().getText());
    assertEquals(
        List.of("event|id_10 ", "event", "line 5"), controller.preferences().searchHistory());
    assertEquals(3, bar.pattern().getItemCount());
    bar.clearButton().notifyListeners(SWT.Selection, new Event());
    assertEquals("", bar.pattern().getText());

    controller.execute(CommandId.EDIT_HISTORY);
    Shell history = shellTitled(CommandId.EDIT_HISTORY.title());
    assertNotNull(history);
    history.dispose();
    controller.execute(CommandId.PREDEFINED_FILTERS);
    Shell filters = shellTitled(CommandId.PREDEFINED_FILTERS.title());
    assertNotNull(filters);
    assertEquals(3, bar.pattern().getMenu().getItemCount());
  }

  @Test
  void theSearchRowSitsInTheBottomPaneOverTheResultTabs() {
    SearchBar bar = window.searchBar();
    Composite bottom = bar.control().getParent();
    assertSame(window.split(), bottom.getParent());
    assertSame(bar.control(), bottom.getChildren()[0]);
    Control[] row = bar.control().getChildren();
    assertSame(bar.visibility(), row[0]);
    assertTrue(row[1] instanceof ToolBar, "toggles after the visibility combo");
    assertSame(bar.filtersButton().getParent(), row[2]);
    assertSame(bar.columnChooser().control(), row[3]);
    assertFalse(row[3].getVisible(), "the Column drop-down shows in column view only");
    assertSame(bar.pattern(), row[4]);
    for (ToolItem toggle : bar.toggles()) {
      assertEquals(SWT.CHECK, toggle.getStyle() & SWT.CHECK);
      assertNotNull(toggle.getImage());
      assertFalse(toggle.getToolTipText().isEmpty());
    }
    assertTrue(bar.toggles()[0].getToolTipText().endsWith("(4)"), "match case names its key");
    assertTrue(bar.pattern().getSize().x >= SearchBar.MIN_PATTERN_WIDTH, "pattern field width");
    Rectangle sets = window.results().sets().getBounds();
    Point setsAt = window.results().sets().toDisplay(0, 0);
    Point rowAt = bar.control().toDisplay(0, 0);
    assertEquals(rowAt.x, setsAt.x, "result tabs aligned with the search row");
    assertEquals(bar.control().getSize().x, sets.width, "result tabs span the row");
    assertTrue(setsAt.y >= rowAt.y + bar.control().getSize().y, "result tabs under the row");
    Point canvasAt = filteredCanvas().toDisplay(0, 0);
    assertTrue(canvasAt.y >= setsAt.y + sets.height, "filtered view under the tabs");
  }

  // Context lines and range filter.

  /** Paints a canvas into an image and returns the pixel at a point. */
  private RGB pixel(Canvas canvas, int x, int y) {
    ImageData data = ControlPrint.of(display, canvas);
    Gtk4.assertPrinted(data != null);
    return data.palette.getRGB(data.getPixel(x, y));
  }

  private static RGB rgb(Rgb color) {
    return new RGB(color.red(), color.green(), color.blue());
  }

  @Test
  void contextRowsAreShadedAndGroupsRuled() {
    SearchBar bar = window.searchBar();
    bar.contextFields()[0].setText("1");
    bar.contextFields()[1].setText("1");
    assertEquals(1, document().search().options().contextBefore());
    searchFor("event");
    final FilteredController filtered = document().filtered();
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return filtered.viewport().lineCount() == 59 && filtered.lines().contains(3);
              }
            }),
        "rows: " + filtered.viewport().lineCount());
    assertEquals(20, document().search().resultCount(), "the count is of matches");
    assertEquals(10, filtered.lines().sourceLine(2));
    Canvas canvas = filteredCanvas();
    Palette palette = window.results().canvas().palette();
    int height = window.results().canvas().lineHeight();
    int x = canvas.getSize().x / 2;
    assertEquals(rgb(palette.contextRow()), pixel(canvas, x, 2 * height + height / 2), "context");
    assertEquals(rgb(palette.background()), pixel(canvas, x, height + height / 2), "match");
    assertEquals(rgb(palette.lineNumbers()), pixel(canvas, x, 3 * height), "group rule");
  }

  @Test
  void theRangeEndFieldShowsWhileRangeIsOn() {
    SearchBar bar = window.searchBar();
    assertFalse(bar.rangeEnd().isVisible());
    assertNotNull(bar.rangeToggle().getImage());
    bar.rangeToggle().setSelection(true);
    bar.rangeToggle().notifyListeners(SWT.Selection, new Event());
    assertTrue(bar.rangeEnd().isVisible());
    assertTrue(document().search().options().range());
    bar.rangeEnd().setText("id_50 ");
    bar.pattern().setText("id_20 ");
    bar.searchButton().notifyListeners(SWT.Selection, new Event());
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return document().search().state().phase() == SearchViewState.Phase.DONE
                    && window.busy().active() == 0;
              }
            }),
        bar.statusText());
    assertEquals(31, document().search().resultCount(), "lines 20 through 50");
    controller.execute(CommandId.TOGGLE_RANGE);
    assertFalse(bar.rangeEnd().isVisible());
    assertFalse(bar.rangeToggle().getSelection());
  }

  /** Enter and Esc leave everything as it is; only the action button accepts. */
  @Test
  void aQuestionAcceptsWithItsActionButtonOnly() {
    final List<String> accepted = new ArrayList<String>();
    Runnable accept =
        new Runnable() {
          @Override
          public void run() {
            accepted.add("yes");
          }
        };
    ConfirmDialog dialog =
        new ConfirmDialog(window.shell(), "mock title", "a && b?\nmock.log", "&Forget", accept);
    dialog.open();
    dialog.shell().getDefaultButton().notifyListeners(SWT.Selection, new Event());
    assertTrue(dialog.shell().isDisposed());
    assertEquals(List.of(), accepted);
    dialog = new ConfirmDialog(window.shell(), "mock title", "mock?", "&Forget", accept);
    dialog.open();
    dialog.accept().notifyListeners(SWT.Selection, new Event());
    assertTrue(dialog.shell().isDisposed());
    assertEquals(List.of("yes"), accepted);
  }

  /** Regression: without a tab the window took every Esc for Stop, and the bar stayed open. */
  @Test
  void escClosesTheFindBarInAWindowWithoutTabs() {
    controller.closeAll();
    controller.execute(CommandId.FIND);
    QuickFindBar bar = window.quickFindBar();
    assertTrue(bar.control().getVisible());
    Event escape = new Event();
    escape.keyCode = SWT.ESC;
    escape.character = SWT.ESC;
    bar.field().notifyListeners(SWT.KeyDown, escape);
    assertFalse(bar.control().getVisible());
  }

  @Test
  void theRangeTooltipNamesAnAssignedKey() {
    SearchBar bar = window.searchBar();
    assertEquals(UiText.SEARCH_RANGE.text(), bar.rangeToggle().getToolTipText());
    KeyStroke key = KeyStroke.of(KeyStroke.PRIMARY | KeyStroke.SHIFT, 'Y');
    List<Binding> keys =
        List.of(
            new Binding(
                CommandId.TOGGLE_RANGE,
                key,
                null,
                ShortcutOverrides.scopeFor(CommandId.TOGGLE_RANGE, key, null, Keymap.defaults())));
    bar.setKeymap(
        Keymap.defaults().withOverrides(ShortcutOverrides.NONE.with(CommandId.TOGGLE_RANGE, keys)));
    assertTrue(
        bar.rangeToggle().getToolTipText().contains(key.text(SwtKeys.mac())),
        bar.rangeToggle().getToolTipText());
  }

  @Test
  void theSplitterHasAGrip() {
    Sash sash = window.sash();
    assertNotNull(sash);
    assertEquals(UiText.SPLIT_GRIP.text(), sash.getToolTipText());
  }

  @Test
  void predefinedFiltersDialogEditsRowsInPlace() {
    FiltersDialog dialog = new FiltersDialog(window.shell(), controller);
    dialog.open();
    Table table = dialog.table();
    assertEquals(3, table.getColumnCount());
    assertEquals("Name", table.getColumn(0).getText());
    assertEquals("Pattern", table.getColumn(1).getText());
    assertEquals("Regex", table.getColumn(2).getText());
    dialog.add();
    assertEquals(1, table.getItemCount());
    Text name = dialog.edit(0, FiltersDialog.NAME);
    name.setText("Errors");
    name.notifyListeners(SWT.FocusOut, new Event());
    Text pattern = dialog.edit(0, FiltersDialog.PATTERN);
    pattern.setText("ERROR|FATAL");
    Event enter = new Event();
    enter.detail = SWT.TRAVERSE_RETURN;
    pattern.notifyListeners(SWT.Traverse, enter);
    assertTrue(pattern.isDisposed());
    dialog.toggleRegex(0);
    assertEquals(
        new PredefinedFilter("Errors", "ERROR|FATAL", MatchMode.LITERAL), dialog.working().get(0));
    assertEquals("Errors", table.getItem(0).getText(0));
    dialog.apply();
    assertFalse(dialog.shell().isDisposed());
    assertEquals(dialog.working(), controller.preferences().filters());
    dialog.remove();
    assertEquals(0, table.getItemCount());
    dialog.shell().dispose();
  }

  @Test
  void predefinedFiltersNameTextStartsWhereAnImagelessTableStartsIt() {
    FiltersDialog dialog = new FiltersDialog(window.shell(), controller);
    dialog.open();
    Table table = dialog.table();
    dialog.add();
    dialog.add();
    dialog.toggleRegex(0);
    dialog.apply();
    // Owned by the modal dialog, so the reference shell stays reachable over it.
    Shell plain = new Shell(dialog.shell());
    try {
      plain.setLayout(new FillLayout());
      Table reference = new Table(plain, table.getStyle());
      reference.setFont(table.getFont());
      for (int i = 0; i < table.getColumnCount(); i++) {
        new TableColumn(reference, SWT.LEFT).setWidth(table.getColumn(i).getWidth());
      }
      new TableItem(reference, SWT.NONE).setText(FiltersDialog.NAME, "Errors");
      plain.setSize(table.getSize().x + 40, 200);
      plain.open();
      final TableItem expected = reference.getItem(0);
      final TableItem regex = table.getItem(1);
      // GTK reads a cell's bounds as empty until the tree view is allocated.
      runUntil(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return expected.getTextBounds(FiltersDialog.NAME).width > 0
                  && regex.getTextBounds(FiltersDialog.NAME).width > 0;
            }
          });
      int inset = expected.getTextBounds(0).x - expected.getBounds(0).x;
      for (TableItem item : table.getItems()) {
        int at = item.getTextBounds(0).x - item.getBounds(0).x;
        assertTrue(
            Math.abs(at - inset) <= ScaleSlack.of(table),
            "Name text inset " + at + ", in a table without images " + inset);
      }
      Image literalBox = dialog.regexCells().image(table.getItem(0));
      Image regexBox = dialog.regexCells().image(regex);
      assertNotNull(literalBox);
      assertNotNull(regexBox);
      assertFalse(literalBox == regexBox, "checked and unchecked differ");
    } finally {
      plain.dispose();
      dialog.shell().dispose();
    }
  }

  @Test
  void predefinedFiltersRegexTogglesByClickAndSpace() {
    FiltersDialog dialog = new FiltersDialog(window.shell(), controller);
    dialog.open();
    Table table = dialog.table();
    dialog.add();
    dialog.apply();
    assertEquals(MatchMode.REGEX, dialog.working().get(0).mode());
    final TableItem row = table.getItem(0);
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return row.getBounds(FiltersDialog.REGEX).width > 0;
          }
        });
    Rectangle cell = row.getBounds(FiltersDialog.REGEX);
    Event click = new Event();
    click.x = cell.x + cell.width / 2;
    click.y = cell.y + cell.height / 2;
    click.button = 1;
    table.notifyListeners(SWT.MouseDown, click);
    assertEquals(MatchMode.LITERAL, dialog.working().get(0).mode(), "click");
    table.setSelection(0);
    Event space = new Event();
    space.character = ' ';
    space.keyCode = ' ';
    table.notifyListeners(SWT.KeyDown, space);
    assertEquals(MatchMode.REGEX, dialog.working().get(0).mode(), "Space");
    assertFalse(space.doit, "Space consumed");
    dialog.shell().dispose();
  }

  @Test
  void editSearchHistorySavesTheEntriesAndTheSize() {
    controller.setSearchHistory(List.of("alpha", "beta"), 10);
    HistoryDialog dialog = new HistoryDialog(window.shell(), controller);
    dialog.open();
    // The widget's line separator differs per platform, and on cocoa from Text.DELIMITER.
    assertEquals(List.of("alpha", "beta"), List.of(dialog.entries().getText().split("\\R")));
    assertEquals(10, dialog.size().getSelection());
    dialog.entries().setText("gamma\n\n  \nalpha\r\nbeta");
    dialog.size().setSelection(2);
    pressDefault(dialog.shell());
    assertTrue(dialog.shell().isDisposed());
    assertEquals(List.of("gamma", "alpha"), controller.preferences().searchHistory());
    assertEquals(2, controller.preferences().historySize());

    HistoryDialog canceled = new HistoryDialog(window.shell(), controller);
    canceled.open();
    canceled.entries().setText("delta");
    canceled.size().setSelection(5);
    buttonIn(canceled.shell(), UiText.BUTTON_CANCEL.text())
        .notifyListeners(SWT.Selection, new Event());
    assertTrue(canceled.shell().isDisposed());
    assertEquals(List.of("gamma", "alpha"), controller.preferences().searchHistory());
    assertEquals(2, controller.preferences().historySize());
  }

  private static Button buttonIn(Composite parent, String text) {
    for (Control child : parent.getChildren()) {
      if (child instanceof Button button && button.getText().equals(text)) {
        return button;
      }
      if (child instanceof Composite composite) {
        Button found = buttonIn(composite, text);
        if (found != null) {
          return found;
        }
      }
    }
    return null;
  }

  private static void pressDefault(Shell shell) {
    shell.getDefaultButton().notifyListeners(SWT.Selection, new Event());
  }

  private Shell shellTitled(final String title) {
    final Shell[] found = new Shell[1];
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            for (Shell shell : display.getShells()) {
              if (!shell.isDisposed() && title.equals(shell.getText())) {
                found[0] = shell;
                return true;
              }
            }
            return false;
          }
        });
    return found[0];
  }
}
