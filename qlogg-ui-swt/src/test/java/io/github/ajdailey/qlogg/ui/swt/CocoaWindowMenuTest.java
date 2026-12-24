package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.DocumentController;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.theme.ThemeMode;
import io.github.ajdailey.qlogg.app.view.SearchViewState;
import io.github.ajdailey.qlogg.core.model.Selection;
import io.github.ajdailey.qlogg.core.model.TextPosition;
import io.github.ajdailey.qlogg.ui.swt.platform.CocoaObjc;
import io.github.ajdailey.qlogg.ui.swt.platform.KeyboardMenu;
import io.github.ajdailey.qlogg.ui.swt.platform.MenuBehavior;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Menu;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Keyboard menus in a real window on the macOS runners only: {@code AXShowMenu} on the log view,
 * the filtered view, the file tab row and the results tab row shows the menu's top left at the
 * caret row's or the selected tab's bottom left. A menu taller than the room below that point shows
 * moved up to fit the screen instead, its top above the point: the log view's menu (659 pt on the
 * 768 pt runner screen). The menu's place is read from its window in {@code NSApp.windows} while it
 * tracks. On the log and filtered views, with the pointer moved off the window, the action is
 * listed and three calls in a row each open the menu. Every file and results tab lists QLogg's
 * {@code AXShowMenu} as its only action, described as {@code ACCESSIBLE_SHOW_MENU}, and the
 * selected tab's action opens its menu below it; with the focus in a view, an unselected file or
 * results tab's selects that tab, moves the focus to the tab row and opens its menu below it. Each
 * case records the requested point, AppKit's rise above it and every window frame to {@code
 * target/diagnostics/cocoa-accessible/}. Pins {@link MenuBehavior#popupLocation} against AppKit's
 * rise above the requested point, and against a log view menu that opened on some calls only with
 * the pointer off the window (macOS 27, G2), and against an unselected tab's action opening the
 * selected tab's menu or moving the focus, and the VoiceOver cursor, to a view.
 */
@Tag("swt")
class CocoaWindowMenuTest {
  private static final String SHOW_MENU = "AXShowMenu";
  private static final int TOP_SLACK = 2;
  private static final int LEFT_SLACK = 8;
  private static final int CALLS = 3;

  @TempDir Path temp;

  private Display display;
  private SlotWindows windows;
  private MainWindow window;
  private ApplicationController controller;
  private DocumentController document;
  private final StringBuilder report = new StringBuilder();

  @BeforeEach
  void open() throws Exception {
    assumeTrue("cocoa".equals(SWT.getPlatform()), "AXShowMenu and NSApp.windows are cocoa");
    display = new Display();
    windows = new SlotWindows(display, temp.resolve("config"), ThemeMode.LIGHT, null);
    controller = windows.open(40, 40, 1000, 640);
    final MainWindowSlot slot = windows.slots.get(0);
    Path file =
        Files.writeString(
            temp.resolve("menus.log"), "mock line a\nmock line b\nmock line c\nmock line d\n");
    controller.open(List.of(new FileRequest(file, 0)));
    await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return controller.activeDocument() != null
                && !controller.activeDocument().state().indexing()
                && slot.window().results() != null;
          }
        },
        "document open");
    window = slot.window();
    document = controller.activeDocument();
    document.search().run("mock", document.search().options());
    await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return document.search().state().phase() == SearchViewState.Phase.DONE
                && window.results().sets().getItemCount() > 0;
          }
        },
        "search ends");
    EventLoop.drain(display, EventLoop.BOUND);
    report.append("macOS ").append(System.getProperty("os.version")).append('\n');
  }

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
  void theLogViewsKeyboardMenuShowsAtTheCaretRowsBottom() {
    document.select(Selection.caretAt(new TextPosition(2, 1)));
    LogCanvas view = window.canvas();
    view.control().setFocus();
    awaitFocus(view.control());
    check("log-view", view.control(), view.belowCaret());
  }

  @Test
  void theFilteredViewsKeyboardMenuShowsAtTheCaretRowsBottom() {
    document.filtered().select(Selection.caretAt(new TextPosition(1, 1)));
    LogCanvas view = window.results().canvas();
    view.control().setFocus();
    awaitFocus(view.control());
    check("filtered-view", view.control(), view.belowCaret());
  }

  @Test
  void theLogViewsShowMenuActionOpensWithThePointerOffTheWindow() {
    document.select(Selection.caretAt(new TextPosition(2, 1)));
    Control view = window.canvas().control();
    view.setFocus();
    awaitFocus(view);
    opensOnEachCallWithThePointerOff("log-view", view);
  }

  @Test
  void theFilteredViewsShowMenuActionOpensWithThePointerOffTheWindow() {
    document.filtered().select(Selection.caretAt(new TextPosition(1, 1)));
    Control view = window.results().canvas().control();
    view.setFocus();
    awaitFocus(view);
    opensOnEachCallWithThePointerOff("filtered-view", view);
  }

  @Test
  void theFileTabsKeyboardMenuShowsAtTheTabsBottom() {
    CTabFolder tabs = window.tabStrip().tabs();
    tabs.forceFocus();
    awaitFocus(tabs);
    check("file-tab", tabs, KeyboardMenu.below(tabs, tabs.getSelection()));
  }

  @Test
  void theResultTabsKeyboardMenuShowsAtTheTabsBottom() {
    CTabFolder sets = window.results().sets();
    sets.forceFocus();
    awaitFocus(sets);
    check("result-tab", sets, KeyboardMenu.below(sets, sets.getSelection()));
  }

  @Test
  void eachFileTabsShowMenuActionIsDescribedAndOpensTheSelectedTabsMenu() {
    CTabFolder tabs = window.tabStrip().tabs();
    tabs.forceFocus();
    awaitFocus(tabs);
    tabActionsOpenTheMenu("file-tab-action", tabs);
  }

  @Test
  void eachResultTabsShowMenuActionIsDescribedAndOpensTheSelectedTabsMenu() {
    CTabFolder sets = window.results().sets();
    sets.forceFocus();
    awaitFocus(sets);
    tabActionsOpenTheMenu("result-tab-action", sets);
  }

  @Test
  void anUnselectedTabsShowMenuActionSelectsItAndOpensItsMenuBelowIt() throws Exception {
    Path second = Files.writeString(temp.resolve("second.log"), "mock line e\n");
    controller.open(List.of(new FileRequest(second, 0)));
    final CTabFolder tabs = window.tabStrip().tabs();
    await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return tabs.getItemCount() == 2;
          }
        },
        "second document open");
    tabs.setSelection(0);
    unselectedTabsActionKeepsTheFocus("file-tab-unselected-action", tabs, window.canvas());
  }

  @Test
  void anUnselectedResultTabsShowMenuActionSelectsItAndOpensItsMenuBelowIt() {
    controller.execute(CommandId.TOGGLE_KEEP_RESULTS);
    document.search().run("line", document.search().options());
    final CTabFolder sets = window.results().sets();
    await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return document.search().state().phase() == SearchViewState.Phase.DONE
                && sets.getItemCount() > 1;
          }
        },
        "a kept result set");
    sets.setSelection(0);
    unselectedTabsActionKeepsTheFocus(
        "result-tab-unselected-action", sets, window.results().canvas());
  }

  /**
   * With the focus in {@code view}, performs {@code AXShowMenu} on the second tab's element and
   * checks that it selects that tab, leaves the focus on the folder and opens the menu below it.
   */
  private void unselectedTabsActionKeepsTheFocus(String label, CTabFolder folder, LogCanvas view) {
    // VoiceOver acts on a tab while the keyboard focus stays in the view.
    view.control().setFocus();
    awaitFocus(view.control());
    List<Long> elements = CocoaObjc.children(CocoaObjc.view(folder));
    assertTrue(elements.size() > 1, report.toString());
    report.append("actions ").append(CocoaObjc.actionNames(elements.get(1).longValue()));
    report.append('\n');
    Rectangle frame = showMenu(elements.get(1).longValue());
    report.append("selected after the action ").append(folder.getSelectionIndex());
    report.append(", focus ").append(display.getFocusControl()).append('\n');
    assertEquals(1, folder.getSelectionIndex(), report.toString());
    assertTrue(folder.isFocusControl(), report.toString());
    assertTrue(
        near(label, KeyboardMenu.below(folder, folder.getItem(1)), frame), report.toString());
  }

  /**
   * Reads each tab element's actions and the description of {@code AXShowMenu}, performs it on the
   * selected tab's element, and checks the menu's place below that tab.
   */
  private void tabActionsOpenTheMenu(String label, CTabFolder folder) {
    List<Long> tabs = CocoaObjc.children(CocoaObjc.view(folder));
    List<List<String>> actions = new ArrayList<List<String>>();
    List<String> descriptions = new ArrayList<String>();
    for (Long tab : tabs) {
      actions.add(CocoaObjc.actionNames(tab.longValue()));
      descriptions.add(CocoaObjc.actionDescription(tab.longValue(), SHOW_MENU));
    }
    report.append("tab actions ").append(actions).append(", described ").append(descriptions);
    report.append('\n');
    CocoaObjc.save("window-" + label + "-names", report);
    assertEquals(folder.getItemCount(), tabs.size(), report.toString());
    for (int i = 0; i < tabs.size(); i++) {
      assertEquals(List.of(SHOW_MENU), actions.get(i), report.toString());
      assertEquals(UiText.ACCESSIBLE_SHOW_MENU.text(), descriptions.get(i), report.toString());
    }
    check(
        label,
        tabs.get(folder.getSelectionIndex()).longValue(),
        KeyboardMenu.below(folder, folder.getSelection()));
  }

  /**
   * Performs {@code AXShowMenu} on a control and checks the menu's top left against a point, or,
   * when the menu does not fit below the point, its top above the point and its frame on the
   * screen.
   */
  private void check(String label, Control control, Point expected) {
    check(label, CocoaObjc.view(control), expected);
  }

  /** Performs {@code AXShowMenu} on an element and checks the menu's place as above. */
  private void check(String label, long view, Point expected) {
    report.append("actions ").append(CocoaObjc.actionNames(view)).append('\n');
    assertTrue(near(label, expected, showMenu(view)), report.toString());
  }

  /** Checks a menu window's place against a point, as above, and records both. */
  private boolean near(String label, Point expected, Rectangle frame) {
    Point requested = MenuBehavior.PLATFORM.popupLocation(expected);
    Rectangle screen = display.getPrimaryMonitor().getBounds();
    boolean fits = frame != null && expected.y + frame.height <= screen.y + screen.height;
    boolean near =
        frame != null
            && Math.abs(frame.x - expected.x) <= LEFT_SLACK
            && (fits
                ? Math.abs(frame.y - expected.y) <= TOP_SLACK
                : frame.y < expected.y
                    && frame.y >= screen.y
                    && frame.y + frame.height <= screen.y + screen.height);
    report
        .append(label)
        .append(": expected ")
        .append(expected)
        .append(", requested ")
        .append(requested)
        .append(", menu window ")
        .append(frame);
    if (frame != null) {
      report
          .append(", rise above the requested point ")
          .append(requested.y - frame.y)
          .append(", top - expected ")
          .append(frame.y - expected.y)
          .append(fits ? "" : ", moved up to fit the screen " + screen);
    }
    report.append(near ? "" : " FAR").append('\n');
    CocoaObjc.save("window-" + label + "-menu-place", report);
    return near;
  }

  /**
   * Shrinks the window to 600 x 400, which the 1000 x 640 setup fills the runner screen with, moves
   * the pointer off it, then performs {@code AXShowMenu} on a control {@link #CALLS} times and
   * checks that the action is listed and each call shows a menu.
   */
  private void opensOnEachCallWithThePointerOff(String label, Control control) {
    Rectangle area = display.getPrimaryMonitor().getClientArea();
    window.shell().setBounds(area.x + 40, area.y + 40, 600, 400);
    EventLoop.drain(display, EventLoop.BOUND);
    Point off = offWindow();
    display.setCursorLocation(off);
    await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return !window.shell().getBounds().contains(display.getCursorLocation());
          }
        },
        "pointer off the window");
    long view = CocoaObjc.view(control);
    List<String> actions = CocoaObjc.actionNames(view);
    report.append("actions ").append(actions).append(", pointer at ").append(off).append('\n');
    int opened = 0;
    for (int i = 0; i < CALLS; i++) {
      Point pointer = display.getCursorLocation();
      report.append("call ").append(i + 1).append(", pointer ").append(pointer).append('\n');
      assertFalse(window.shell().getBounds().contains(pointer), report.toString());
      Rectangle frame = showMenu(view);
      report.append("  menu window ").append(frame).append('\n');
      opened += frame != null ? 1 : 0;
    }
    CocoaObjc.save("window-" + label + "-show-menu-pointer-off", report);
    assertTrue(actions.contains(SHOW_MENU), report.toString());
    assertEquals(CALLS, opened, report.toString());
  }

  /** Returns a point on the primary monitor outside the main window, beside, below or above it. */
  private Point offWindow() {
    Rectangle screen = display.getPrimaryMonitor().getClientArea();
    Rectangle shell = window.shell().getBounds();
    Point[] candidates = {
      new Point(shell.x + shell.width + 40, shell.y + 40),
      new Point(shell.x + 40, shell.y + shell.height + 40),
      new Point(shell.x - 40, shell.y + 40),
      new Point(shell.x + 40, shell.y - 40)
    };
    for (Point candidate : candidates) {
      if (screen.contains(candidate)) {
        return candidate;
      }
    }
    return new Point(screen.x + screen.width - 2, screen.y + screen.height - 2);
  }

  /**
   * Performs {@code AXShowMenu} on a view and returns the frame of the menu's window, read while
   * the menu tracks once a window that was not visible before the action shows, or null when no
   * menu showed. Returns once the menu is hidden.
   */
  private Rectangle showMenu(long view) {
    final List<Long> before = visibleWindows();
    final Rectangle[] frame = {null};
    final int[] state = {0};
    final Menu[] shown = {null};
    final long deadline = System.nanoTime() + EventLoop.BOUND.toNanos();
    Listener show =
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (!(event.widget instanceof Menu menu) || state[0] != 0) {
              return;
            }
            state[0] = 1;
            shown[0] = menu;
            // Polls inside the menu's tracking loop, where timers still run.
            display.timerExec(
                20,
                new Runnable() {
                  @Override
                  public void run() {
                    if (!appeared(before) && System.nanoTime() < deadline) {
                      display.timerExec(20, this);
                      return;
                    }
                    frame[0] = menuWindow();
                    state[0] = 2;
                    if (!menu.isDisposed()) {
                      menu.setVisible(false);
                    }
                  }
                });
          }
        };
    display.addFilter(SWT.Show, show);
    try {
      CocoaObjc.perform(view, SHOW_MENU);
      EventLoop.runUntil(
          display,
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return state[0] == 2;
            }
          },
          EventLoop.BOUND);
    } finally {
      display.removeFilter(SWT.Show, show);
    }
    if (shown[0] != null) {
      await(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return shown[0].isDisposed() || !shown[0].isVisible();
            }
          },
          "menu hidden");
    }
    return frame[0];
  }

  /** Reports whether a window not in {@code before} is visible. */
  private static boolean appeared(List<Long> before) {
    for (Long each : visibleWindows()) {
      if (!before.contains(each)) {
        return true;
      }
    }
    return false;
  }

  /** Returns the ids of the visible windows. */
  private static List<Long> visibleWindows() {
    List<Long> visible = new ArrayList<Long>();
    for (Long each : CocoaObjc.windows()) {
      if (CocoaObjc.visible(each.longValue())) {
        visible.add(each);
      }
    }
    return visible;
  }

  /** Returns the frame of the visible window that is not the main window, a menu's by class. */
  private Rectangle menuWindow() {
    long own = CocoaObjc.window(CocoaObjc.view(window.shell()));
    Rectangle found = null;
    boolean menuClass = false;
    for (Long each : CocoaObjc.windows()) {
      long id = each.longValue();
      boolean visible = CocoaObjc.visible(id);
      String name = CocoaObjc.className(id);
      Rectangle frame = CocoaObjc.frame(id);
      report.append("  window ").append(name).append(' ').append(frame);
      report.append(visible ? " visible" : "").append(id == own ? " shell" : "").append('\n');
      if (visible && id != own && (!menuClass || name.contains("Menu"))) {
        menuClass = name.contains("Menu");
        found = frame;
      }
    }
    return found;
  }

  private void await(BooleanSupplier condition, String what) {
    assertTrue(windows.await(condition), what);
  }

  /** Waits for a control to hold the focus. */
  private void awaitFocus(final Control control) {
    await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return display.getFocusControl() == control;
          }
        },
        "focus in " + control);
  }
}
