package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.DocumentController;
import io.github.ajdailey.qlogg.app.theme.ThemeMode;
import io.github.ajdailey.qlogg.app.view.SearchViewState;
import io.github.ajdailey.qlogg.core.model.Selection;
import io.github.ajdailey.qlogg.core.model.TextPosition;
import io.github.ajdailey.qlogg.ui.swt.platform.CocoaObjc;
import io.github.ajdailey.qlogg.ui.swt.platform.KeyboardMenu;
import io.github.ajdailey.qlogg.ui.swt.platform.MenuBehavior;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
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
 * tracks. Each case records the requested point, AppKit's rise above it and every window frame to
 * {@code target/diagnostics/cocoa-accessible/}. Pins {@link MenuBehavior#popupLocation} against
 * AppKit's rise above the requested point.
 */
@Tag("swt")
class CocoaWindowMenuTest {
  private static final String SHOW_MENU = "AXShowMenu";
  private static final int TOP_SLACK = 2;
  private static final int LEFT_SLACK = 8;

  @TempDir Path temp;

  private Display display;
  private SlotWindows windows;
  private MainWindow window;
  private DocumentController document;
  private final StringBuilder report = new StringBuilder();

  @BeforeEach
  void open() throws Exception {
    assumeTrue("cocoa".equals(SWT.getPlatform()), "AXShowMenu and NSApp.windows are cocoa");
    display = new Display();
    windows = new SlotWindows(display, temp.resolve("config"), ThemeMode.LIGHT, null);
    final ApplicationController controller = windows.open(40, 40, 1000, 640);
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
    settle(500);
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
    settle(300);
    check("log-view", view.control(), view.belowCaret());
  }

  @Test
  void theFilteredViewsKeyboardMenuShowsAtTheCaretRowsBottom() {
    document.filtered().select(Selection.caretAt(new TextPosition(1, 1)));
    LogCanvas view = window.results().canvas();
    view.control().setFocus();
    settle(300);
    check("filtered-view", view.control(), view.belowCaret());
  }

  @Test
  void theFileTabsKeyboardMenuShowsAtTheTabsBottom() {
    CTabFolder tabs = window.tabStrip().tabs();
    tabs.forceFocus();
    settle(300);
    check("file-tab", tabs, KeyboardMenu.below(tabs, tabs.getSelection()));
  }

  @Test
  void theResultTabsKeyboardMenuShowsAtTheTabsBottom() {
    CTabFolder sets = window.results().sets();
    sets.forceFocus();
    settle(300);
    check("result-tab", sets, KeyboardMenu.below(sets, sets.getSelection()));
  }

  /**
   * Performs {@code AXShowMenu} on a control and checks the menu's top left against a point, or,
   * when the menu does not fit below the point, its top above the point and its frame on the
   * screen.
   */
  private void check(String label, Control control, Point expected) {
    long view = CocoaObjc.view(control);
    report.append("actions ").append(CocoaObjc.actionNames(view)).append('\n');
    Point requested = MenuBehavior.PLATFORM.popupLocation(expected);
    Rectangle frame = showMenu(view);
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
    assertTrue(near, report.toString());
  }

  /**
   * Performs {@code AXShowMenu} on a view and returns the frame of the menu's window, read while
   * the menu tracks, or null when no menu showed.
   */
  private Rectangle showMenu(long view) {
    final Rectangle[] frame = {null};
    final int[] state = {0};
    Listener show =
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (!(event.widget instanceof Menu menu) || state[0] != 0) {
              return;
            }
            state[0] = 1;
            display.timerExec(
                300,
                new Runnable() {
                  @Override
                  public void run() {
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
          Duration.ofSeconds(3));
    } finally {
      display.removeFilter(SWT.Show, show);
    }
    settle(200);
    return frame[0];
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

  private void settle(long millis) {
    final long until = System.nanoTime() + Duration.ofMillis(millis).toNanos();
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return System.nanoTime() > until;
          }
        },
        SlotWindows.BOUND);
  }
}
