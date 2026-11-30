package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.ui.swt.platform.WindowPlacement;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;

/**
 * The state of a main window that only its widgets hold, read before a rebuild disposes it and
 * applied to the window that replaces it: placement, minimized, full screen, Always on Top, the
 * focused view, the active shell, and the open tool windows, the scratchpad's tabs, the Show Log
 * text, the shortcuts filter and the guide's location. Bounds go back through {@link
 * WindowPlacement#restore}, to the pixel, and the tool windows' stacking through {@link
 * WindowPlacement#restack}, in the {@link ActivationOrder} read before the swap. The controllers
 * hold everything else. Confined to the UI thread.
 */
final class RebuildState {
  /** Where the focus was in the main window. */
  enum Focus {
    MAIN,
    FILTERED,
    SEARCH,
    QUICK_FIND
  }

  /** An open tool window's shell. */
  private record Tool(Shell shell) {
    static Tool of(Shell shell) {
      return shell == null || shell.isDisposed() ? null : new Tool(shell);
    }
  }

  private final Shell shell;
  private final boolean visible;
  private final boolean minimized;
  private final boolean maximized;
  private final boolean fullScreen;
  private final WindowGeometry.Request normal;
  private final boolean onTop;
  private final Focus focus;
  private final Shell active;
  private final Tool marks;
  private final Tool multiSearch;
  private final Tool folderSearch;
  private final Tool scratchpad;
  private final ScratchpadWindow.Tabs scratchTabs;
  private final Tool log;
  private final String logText;
  private final Tool shortcuts;
  private final String shortcutsFilter;
  private final Tool guide;
  private final Path guideFile;
  private final String guideAt;
  private final ActivationOrder order;
  private final List<Shell> stack;
  private final Map<Shell, Shell> reopened = new HashMap<Shell, Shell>();
  private Shell reactivate;

  /**
   * Reads a window's state and lets a running Search in Folder outlive its window.
   *
   * @param window the window a rebuild replaces
   * @param controller its controller
   * @param order the Display's activation order
   */
  RebuildState(MainWindow window, ApplicationController controller, ActivationOrder order) {
    this.order = order;
    shell = window.shell();
    visible = shell.getVisible();
    minimized = shell.getMinimized();
    maximized = window.windowMaximized();
    fullScreen = window.fullScreen();
    normal = window.windowBounds();
    onTop = controller.alwaysOnTop().shown();
    focus = focusOf(window, shell.getDisplay().getFocusControl());
    active = shell.getDisplay().getActiveShell();
    marks = window.marks() == null ? null : Tool.of(window.marks().shell());
    multiSearch = window.multiSearch() == null ? null : Tool.of(window.multiSearch().shell());
    folderSearch = window.folderSearch() == null ? null : Tool.of(window.folderSearch().shell());
    if (folderSearch != null) {
      window.folderSearch().keepSearch();
    }
    scratchpad = window.scratchpad() == null ? null : Tool.of(window.scratchpad().shell());
    scratchTabs = scratchpad == null ? null : window.scratchpad().tabsContent();
    log = window.logWindow() == null ? null : Tool.of(window.logShell());
    logText = log == null ? null : window.logWindow().content();
    shortcuts = window.shortcuts() == null ? null : Tool.of(window.shortcuts().shell());
    shortcutsFilter = shortcuts == null ? null : window.shortcuts().filter().getText();
    guide = window.guideWindow() == null ? null : Tool.of(window.guideWindow().shell());
    guideFile = guide == null ? null : window.guideWindow().file();
    String at = guide == null ? null : window.guideWindow().location();
    guideAt = at != null && at.startsWith("file:") ? at : null;
    List<Shell> tools = new ArrayList<Shell>();
    for (Shell owned : shell.getShells()) {
      if (!owned.isDisposed() && owned.isVisible()) {
        tools.add(owned);
      }
    }
    stack = order.topFirst(tools);
  }

  /**
   * Places a new window where the old one was; call before its tabs are added.
   *
   * @param next the new window, not yet open
   */
  void place(MainWindow next) {
    if (maximized || fullScreen) {
      next.place(normal, null);
      next.shell().setMaximized(maximized);
    } else {
      WindowPlacement.PLATFORM.restore(next.shell(), shell);
    }
  }

  /**
   * Opens the new window when the old one showed, with its full screen, Always on Top and tool
   * windows, minimized when the old one was, stacks the reopened tool windows as the old ones were,
   * and activates the shell that was active: the focused part of the main window, a tool window, or
   * another window; a minimized window activates only another main window.
   *
   * @param next the new window, its tabs added
   */
  void open(MainWindow next) {
    if (!visible) {
      return;
    }
    if (onTop) {
      next.setOnTop(true);
    }
    next.open();
    if (fullScreen) {
      next.setFullScreen(true);
    }
    reopen(next);
    restack();
    if (minimized) {
      next.shell().setMinimized(true);
      if (active != null && active != shell && !active.isDisposed() && active.getParent() == null) {
        active.setActive();
      }
    } else if (active == shell) {
      switch (focus) {
        case FILTERED -> next.focusView(true);
        case SEARCH -> next.focusSearch();
        case QUICK_FIND -> next.focusQuickFind();
        case MAIN -> next.focusView(false);
      }
      next.shell().setActive();
    } else if (reactivate != null) {
      reactivate.setActive();
    } else if (active != null && !active.isDisposed()) {
      active.setActive();
    }
  }

  /**
   * Redraws the frames of the new window and the windows it owns; call once the old window is
   * disposed.
   *
   * @param next the new window
   */
  void redrawFrames(MainWindow next) {
    Shell shell = next.shell();
    if (shell.isDisposed()) {
      return;
    }
    WindowPlacement.PLATFORM.redrawFrame(shell);
    for (Shell owned : shell.getShells()) {
      WindowPlacement.PLATFORM.redrawFrame(owned);
    }
  }

  /** Stacks the reopened tool windows in the order of the windows they replace. */
  private void restack() {
    List<Shell> topFirst = new ArrayList<Shell>();
    for (Shell old : stack) {
      Shell next = reopened.get(old);
      if (next != null && !next.isDisposed()) {
        topFirst.add(next);
      }
    }
    WindowPlacement.PLATFORM.restack(topFirst);
    order.raised(topFirst);
  }

  /** Reopens the tool windows at their bounds and keeps the one that was active. */
  private void reopen(MainWindow next) {
    if (marks != null) {
      next.showMarks();
      restore(marks, next.marks().shell());
    }
    if (multiSearch != null) {
      next.showMultiSearch();
      restore(multiSearch, next.multiSearch().shell());
    }
    if (folderSearch != null) {
      next.showFolderSearch();
      restore(folderSearch, next.folderSearch().shell());
    }
    if (scratchpad != null) {
      next.showScratchpad(null, false);
      next.scratchpad().restore(scratchTabs);
      restore(scratchpad, next.scratchpad().shell());
    }
    if (log != null) {
      next.showLog(logText);
      restore(log, next.logShell());
    }
    if (shortcuts != null) {
      next.showKeyboardShortcuts();
      next.shortcuts().filter().setText(shortcutsFilter);
      restore(shortcuts, next.shortcuts().shell());
    }
    if (guide != null && next.showGuideAt(guideFile, guideAt)) {
      restore(guide, next.guideWindow().shell());
    }
  }

  private void restore(Tool tool, Shell next) {
    if (!next.isDisposed() && !tool.shell().isDisposed()) {
      WindowPlacement.PLATFORM.restore(next, tool.shell());
      reopened.put(tool.shell(), next);
      if (tool.shell() == active) {
        reactivate = next;
      }
    }
  }

  /**
   * Reports where the focus is in a main window.
   *
   * @param window the window
   * @param control the focus control, or null
   * @return the focused part; {@link Focus#MAIN} when the focus is elsewhere
   */
  static Focus focusOf(MainWindow window, Control control) {
    if (control == null) {
      return Focus.MAIN;
    }
    if (window.results() != null && control == window.results().canvas().control()) {
      return Focus.FILTERED;
    }
    if (window.quickFindBar() != null && inside(control, window.quickFindBar().control())) {
      return Focus.QUICK_FIND;
    }
    if (inside(control, window.searchBar().control())) {
      return Focus.SEARCH;
    }
    return Focus.MAIN;
  }

  private static boolean inside(Control control, Control parent) {
    for (Control c = control; c != null; c = c.getParent()) {
      if (c == parent) {
        return true;
      }
    }
    return false;
  }
}
