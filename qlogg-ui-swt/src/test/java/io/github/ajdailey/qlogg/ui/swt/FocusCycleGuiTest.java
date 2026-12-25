package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.DocumentController;
import io.github.ajdailey.qlogg.app.theme.ThemeMode;
import io.github.ajdailey.qlogg.app.view.SearchViewState;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Focus Next Region and Focus Previous Region over a launcher-composed window: every region in
 * order each way, two moves in one event-loop turn, the main view and the file tab row alone while
 * the main view fills the split, an arrow key on the focused file tab row, F6 and Shift+F6 posted
 * as keys, each twice with no wait between, Shift+F10 on the file tab row opening its selected
 * tab's menu, and a click on another tab of a focused tab row focusing that row's log view. {@link
 * WindowFocusCycle} skips a tab row with no tab and a hidden, disabled or zero-size control, and
 * counts from a {@link PendingFocus} area until a FocusIn outside it; a FocusIn inside nested
 * pending areas drops the innermost one and every older one.
 */
@Tag("swt")
class FocusCycleGuiTest {
  @TempDir Path temp;

  private Display display;
  private SlotWindows windows;
  private ApplicationController controller;
  private MainWindow window;

  @AfterEach
  void close() {
    try {
      if (windows != null) {
        windows.close();
        assertTrue(windows.failures.isEmpty(), windows.failures.toString());
      }
    } finally {
      if (display != null && !display.isDisposed()) {
        display.dispose();
      }
    }
  }

  @Test
  void focusRegionCommandsVisitEveryShownRegionInOrderEachWay() throws IOException {
    openTwoFiles();
    List<String> forward = new ArrayList<String>();
    for (int i = 0; i < 5; i++) {
      forward.add(move(CommandId.FOCUS_NEXT_REGION));
    }
    assertEquals(List.of("filtered", "file tabs", "result tabs", "search", "main"), forward);
    List<String> backward = new ArrayList<String>();
    for (int i = 0; i < 5; i++) {
      backward.add(move(CommandId.FOCUS_PREVIOUS_REGION));
    }
    assertEquals(List.of("search", "result tabs", "file tabs", "filtered", "main"), backward);
  }

  @Test
  void twoMovesBeforeAnyEventIsDispatchedReachTheSecondRegionEachWay() throws IOException {
    openTwoFiles();
    controller.execute(CommandId.FOCUS_NEXT_REGION);
    controller.execute(CommandId.FOCUS_NEXT_REGION);
    assertEquals("file tabs", awaitFocus("file tabs"));
    controller.execute(CommandId.FOCUS_PREVIOUS_REGION);
    controller.execute(CommandId.FOCUS_PREVIOUS_REGION);
    assertEquals("main", awaitFocus("main"));
  }

  @Test
  void f6PostedTwiceWithNoWaitBetweenReachesTheSecondRegionEachWay() throws IOException {
    PostedInput.assumeGtk();
    openTwoFiles();
    List<String> events = recordInput();
    PostedInput.f6(display, false);
    PostedInput.f6(display, false);
    assertEquals("file tabs", awaitFocus("file tabs"), "F6 twice from the main view " + events);
    PostedInput.f6(display, false);
    PostedInput.f6(display, false);
    assertEquals("search", awaitFocus("search"), "F6 twice from the file tab row " + events);
    PostedInput.f6(display, true);
    PostedInput.f6(display, true);
    assertEquals("file tabs", awaitFocus("file tabs"), "Shift+F6 twice from search " + events);
  }

  @Test
  void aMaximizedMainViewLeavesTheMainViewAndTheFileTabRow() throws IOException {
    openTwoFiles();
    Control main = window.canvas().control();
    while (main.getParent() != window.split()) {
      main = main.getParent();
    }
    window.split().setMaximizedControl(main);
    windows.settle();
    assertEquals("file tabs", move(CommandId.FOCUS_NEXT_REGION));
    assertEquals("main", move(CommandId.FOCUS_NEXT_REGION));
    assertEquals("file tabs", move(CommandId.FOCUS_PREVIOUS_REGION));
    window.split().setMaximizedControl(null);
    windows.settle();
    assertEquals("result tabs", move(CommandId.FOCUS_NEXT_REGION));
  }

  @Test
  void anArrowKeyOnTheFocusedFileTabRowShowsTheNeighborAndKeepsTheFocus() throws IOException {
    openTwoFiles();
    move(CommandId.FOCUS_NEXT_REGION);
    assertEquals("file tabs", move(CommandId.FOCUS_NEXT_REGION));
    CTabFolder tabs = window.tabStrip().tabs();
    final DocumentController before = controller.activeDocument();
    Event left = new Event();
    left.keyCode = SWT.ARROW_LEFT;
    tabs.notifyListeners(SWT.KeyDown, left);
    assertTrue(
        windows.await(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return controller.activeDocument() != before
                    && window.canvas().document() == controller.activeDocument();
              }
            }),
        "the first tab shown");
    windows.settle();
    assertSame(tabs.getItem(0), tabs.getSelection());
    assertEquals("file tabs", region(display.getFocusControl()));
  }

  @Test
  void shiftF10AfterF6ToTheFileTabRowOpensTheSelectedTabsMenu() throws IOException {
    PostedInput.assumeGtk();
    openTwoFiles();
    // Shown in each failure message, to name a posted key that did not arrive.
    List<String> events = recordInput();
    CTabFolder tabs = window.tabStrip().tabs();
    PostedInput.f6(display, true);
    assertEquals("search", awaitFocus("search"), "Shift+F6 from the main view " + events);
    f6("main", "F6 from the search field", events);
    f6("filtered", "F6 from the main view", events);
    f6("file tabs", "F6 from the filtered view", events);
    CTabItem selected = tabs.getSelection();
    DocumentController document = (DocumentController) selected.getData();
    // The strip's one menu, created hidden so a listener can see it open.
    Menu menu = window.tabStrip().showTabMenu(document, 0, 0);
    menu.setVisible(false);
    final List<Integer> details = new ArrayList<Integer>();
    tabs.addListener(
        SWT.MenuDetect,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            details.add(event.detail);
          }
        });
    final boolean[] shown = new boolean[1];
    menu.addListener(
        SWT.Show,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            shown[0] = true;
          }
        });
    events.add("focus " + display.getFocusControl() + ", active " + display.getActiveShell());
    PostedInput.shiftF10(display);
    boolean opened =
        windows.await(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return shown[0];
              }
            });
    menu.setVisible(false);
    windows.settle();
    assertTrue(opened, "the tab menu opened; MenuDetect " + details + "; " + events);
    assertEquals(List.of(SWT.MENU_KEYBOARD), details);
    assertSame(selected, tabs.getSelection());
  }

  @Test
  void aClickOnAnotherTabOfTheFocusedFileTabRowFocusesTheMainView() throws IOException {
    PostedInput.assumeGtk();
    openTwoFiles();
    List<String> events = recordInput();
    f6("filtered", "F6 from the main view", events);
    f6("file tabs", "F6 from the filtered view", events);
    CTabFolder tabs = window.tabStrip().tabs();
    final DocumentController first = (DocumentController) tabs.getItem(0).getData();
    clickTab(tabs.getItem(0));
    assertTrue(
        windows.await(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return controller.activeDocument() == first && window.canvas().document() == first;
              }
            }),
        "the clicked tab shown");
    assertEquals("main", awaitFocus("main"));
  }

  @Test
  void aClickOnAnotherTabOfTheFocusedResultsTabRowFocusesTheFilteredView() throws IOException {
    PostedInput.assumeGtk();
    openTwoFiles();
    DocumentController document = controller.activeDocument();
    search(document, "line c");
    controller.execute(CommandId.TOGGLE_KEEP_RESULTS);
    search(document, "line d");
    final CTabFolder sets = window.results().sets();
    assertEquals(2, sets.getItemCount());
    List<String> events = recordInput();
    f6("filtered", "F6 from the main view", events);
    f6("file tabs", "F6 from the filtered view", events);
    f6("result tabs", "F6 from the file tab row", events);
    final CTabItem other = sets.getItem(sets.getSelectionIndex() == 0 ? 1 : 0);
    clickTab(other);
    assertTrue(
        windows.await(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return sets.getSelection() == other;
              }
            }),
        "the clicked results tab selected");
    assertEquals("filtered", awaitFocus("filtered"));
  }

  @Test
  void aTabRowWithNoTabAndAHiddenDisabledOrEmptyControlAreSkipped() {
    display = new Display();
    Shell shell = new Shell(display);
    shell.setLayout(new FillLayout(SWT.VERTICAL));
    Canvas first = new Canvas(shell, SWT.BORDER);
    CTabFolder empty = new CTabFolder(shell, SWT.TOP);
    CTabFolder filled = new CTabFolder(shell, SWT.TOP);
    new CTabItem(filled, SWT.NONE).setText("mock tab");
    Text hidden = new Text(shell, SWT.BORDER);
    Text disabled = new Text(shell, SWT.BORDER);
    Text last = new Text(shell, SWT.BORDER);
    shell.setSize(300, 400);
    shell.open();
    hidden.setVisible(false);
    disabled.setEnabled(false);
    focusFirst(shell, first);
    WindowFocusCycle cycle = new WindowFocusCycle(shell, new PendingFocus(shell));
    cycle.addRegion(first, first);
    cycle.addTabRow(empty);
    cycle.addTabRow(filled);
    cycle.addRegion(hidden, hidden);
    cycle.addRegion(disabled, disabled);
    cycle.addRegion(last, last);
    assertTrue(cycle.move(true));
    assertSame(filled, display.getFocusControl());
    assertTrue(cycle.move(true));
    assertSame(last, display.getFocusControl());
    assertTrue(cycle.move(true));
    assertSame(first, display.getFocusControl());
    assertTrue(cycle.move(false));
    assertSame(last, display.getFocusControl());
    WindowFocusCycle alone = new WindowFocusCycle(shell, new PendingFocus(shell));
    alone.addRegion(last, last);
    alone.addTabRow(empty);
    assertFalse(alone.move(true), "the only shown region holds focus");
    assertSame(last, display.getFocusControl());
  }

  @Test
  void aMoveCountsFromAPendingRegionUntilAFocusInElsewhere() {
    display = new Display();
    Shell shell = new Shell(display);
    shell.setLayout(new FillLayout(SWT.VERTICAL));
    Text first = new Text(shell, SWT.BORDER);
    Text second = new Text(shell, SWT.BORDER);
    Text third = new Text(shell, SWT.BORDER);
    shell.setSize(300, 300);
    shell.open();
    focusFirst(shell, first);
    final PendingFocus pending = new PendingFocus(shell);
    WindowFocusCycle cycle = new WindowFocusCycle(shell, pending);
    cycle.addRegion(first, first);
    cycle.addRegion(second, second);
    cycle.addRegion(third, third);
    // A move into the second region whose FocusIn has not arrived.
    pending.add(second);
    assertTrue(cycle.move(true));
    assertSame(third, display.getFocusControl());
    assertTrue(awaitNoPending(pending), "the third region's FocusIn drops both areas");
    pending.add(second);
    first.notifyListeners(SWT.FocusIn, new Event());
    assertNull(pending.newest(), "a FocusIn outside every pending area drops them");
    assertTrue(cycle.move(false));
    assertSame(second, display.getFocusControl());
  }

  @Test
  void aFocusInInNestedPendingAreasDropsTheInnermostAndTheOlderOnes() {
    display = new Display();
    Shell shell = new Shell(display);
    shell.setLayout(new FillLayout(SWT.VERTICAL));
    Composite outer = new Composite(shell, SWT.NONE);
    outer.setLayout(new FillLayout());
    Text inner = new Text(outer, SWT.BORDER);
    Text other = new Text(shell, SWT.BORDER);
    shell.setSize(300, 300);
    shell.open();
    PendingFocus pending = new PendingFocus(shell);
    pending.add(other);
    pending.add(outer);
    pending.add(inner);
    inner.notifyListeners(SWT.FocusIn, new Event());
    assertNull(pending.newest(), "the inner area and every older one are dropped");
  }

  /** Opens two files and focuses the main view of the second. */
  private void openTwoFiles() throws IOException {
    display = new Display();
    windows = new SlotWindows(display, temp.resolve("config"), ThemeMode.LIGHT, null);
    controller = windows.open(40, 40, 1000, 640);
    final MainWindowSlot slot = windows.slots.get(0);
    // A tool tip under the resting pointer can take a posted key.
    ScreenProbe.parkPointer(slot.window().shell());
    Path one = Files.writeString(temp.resolve("one.log"), "mock line a\nmock line b\n");
    Path two = Files.writeString(temp.resolve("two.log"), "mock line c\nmock line d\n");
    controller.open(List.of(new FileRequest(one, 0), new FileRequest(two, 0)));
    assertTrue(
        windows.await(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return controller.activeDocument() != null
                    && !controller.activeDocument().state().indexing()
                    && slot.window().tabStrip().tabs().getItemCount() == 2
                    && slot.window().results() != null;
              }
            }),
        "two files open");
    windows.settle();
    window = slot.window();
    focusFirst(window.shell(), window.canvas().control());
  }

  /** Activates the shell and focuses a control, or skips where the desktop gives no focus. */
  private void focusFirst(Shell shell, final Control control) {
    shell.forceActive();
    control.forceFocus();
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return control.isFocusControl() || !control.forceFocus();
          }
        },
        Duration.ofSeconds(10));
    assumeTrue(control.isFocusControl(), "the window cannot take focus on this desktop");
  }

  /**
   * Records each key, menu request, focus, activation, pointer entry and hover, and Show the
   * display sends from now on, after the pointer position.
   */
  private List<String> recordInput() {
    final List<String> events = new ArrayList<String>();
    events.add("pointer " + display.getCursorLocation() + " over " + display.getCursorControl());
    Listener record =
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            events.add(
                event.type + " " + event.keyCode + "/" + event.stateMask + " " + event.widget);
          }
        };
    int[] types = {
      SWT.KeyDown,
      SWT.KeyUp,
      SWT.MenuDetect,
      SWT.FocusIn,
      SWT.FocusOut,
      SWT.Activate,
      SWT.Deactivate,
      SWT.MouseEnter,
      SWT.MouseHover,
      SWT.Show
    };
    for (int type : types) {
      display.addFilter(type, record);
    }
    return events;
  }

  /** Clicks a tab a third of the way across, clear of its close button. */
  private void clickTab(CTabItem item) {
    Rectangle bounds = item.getBounds();
    PostedInput.click(
        display,
        item.getParent().toDisplay(bounds.x + bounds.width / 3, bounds.y + bounds.height / 2));
  }

  /** Runs a search and waits for it to finish. */
  private void search(final DocumentController document, String text) {
    document.search().run(text, document.search().options());
    assertTrue(
        windows.await(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return document.search().state().phase() == SearchViewState.Phase.DONE;
              }
            }),
        "search " + text);
    windows.settle();
  }

  /** Runs a command and returns the region that holds focus after it. */
  private String move(CommandId command) {
    controller.execute(command);
    windows.settle();
    return region(display.getFocusControl());
  }

  /**
   * Posts F6 and waits for focus in the region it should reach, so the next key starts from that
   * region. A failure names the step and the recorded input.
   */
  private void f6(String wanted, String step, List<String> events) {
    PostedInput.f6(display, false);
    assertEquals(wanted, awaitFocus(wanted), step + " " + events);
  }

  /** Dispatches events until every pending move's FocusIn has arrived. */
  private boolean awaitNoPending(final PendingFocus pending) {
    return EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return pending.newest() == null;
          }
        },
        SlotWindows.BOUND);
  }

  /** Waits for focus in a region and returns the region that holds it. */
  private String awaitFocus(final String wanted) {
    windows.await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return wanted.equals(region(display.getFocusControl()));
          }
        });
    return region(display.getFocusControl());
  }

  private String region(Control focus) {
    if (focus == null) {
      return "none";
    }
    if (focus == window.canvas().control()) {
      return "main";
    }
    if (focus == window.results().canvas().control()) {
      return "filtered";
    }
    if (focus == window.tabStrip().tabs()) {
      return "file tabs";
    }
    if (focus == window.results().sets()) {
      return "result tabs";
    }
    for (Control control = focus; control != null; control = control.getParent()) {
      if (control == window.searchBar().control()) {
        return "search";
      }
    }
    return focus.toString();
  }
}
