package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.about.AboutInfo;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.DocumentController;
import io.github.ajdailey.qlogg.app.view.BusyCounter;
import io.github.ajdailey.qlogg.app.view.MainView;
import io.github.ajdailey.qlogg.app.view.SaveTarget;
import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.core.time.TimeContext;
import io.github.ajdailey.qlogg.core.time.UserFormat;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import io.github.ajdailey.qlogg.ui.swt.platform.SystemPrograms;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Supplier;
import org.eclipse.swt.widgets.Shell;

/**
 * A main window's {@link MainView} that outlives the window: every call goes to the current {@link
 * MainWindow}, so the {@link ApplicationController}, its sub-controllers and their hosts keep one
 * view across a {@link #rebuild}. The busy count lives here, so an operation that starts before a
 * rebuild and ends after it keeps the count balanced and the new window shows the busy cursor.
 * Messages and windows that can arrive while a modal dialog shows wait in {@link ModalShells} and
 * open in the window current when the wait ends. Created by {@link WindowViews}; confined to the UI
 * thread except {@link #setActive} and {@link #setIdle}.
 */
public final class MainWindowSlot implements MainView {
  private final BusyCounter busy;
  private final UiDispatcher ui;
  private final Supplier<Shell> current =
      new Supplier<Shell>() {
        @Override
        public Shell get() {
          return window.shell();
        }
      };
  private MainView view;
  private MainWindow window;
  private BusyCounter.Indicator cursor;
  private ApplicationController controller;
  private SystemPrograms programs;

  /**
   * Creates the slot over a new window.
   *
   * @param window the window, not yet attached
   * @param programs starts the desktop programs of the windows a {@link #rebuild} creates
   */
  MainWindowSlot(MainWindow window, SystemPrograms programs) {
    this(window, new SwtUiDispatcher(window.shell().getDisplay()));
    this.window = window;
    this.programs = programs;
    this.cursor = new WindowBusyCursor(window.shell());
  }

  /**
   * Creates a slot forwarding to a view, with no window to rebuild.
   *
   * @param view the view
   * @param ui runs the busy count's changes
   */
  MainWindowSlot(MainView view, UiDispatcher ui) {
    this.view = view;
    this.ui = ui;
    this.busy =
        new BusyCounter(
            ui,
            new BusyCounter.Indicator() {
              @Override
              public void busyChanged(boolean active) {
                if (cursor != null) {
                  cursor.busyChanged(active);
                }
              }
            });
  }

  /**
   * Connects the window to its controller, with close requests going to {@link
   * ApplicationController#closeWindow}.
   *
   * @param application the controller created over this slot
   */
  public void attach(ApplicationController application) {
    controller = application;
    window.attach(application);
    window.onCloseRequest(application::closeWindow);
  }

  /**
   * Returns the current window.
   *
   * @return the window a rebuild last created, or the first one
   */
  public MainWindow window() {
    return window;
  }

  /**
   * Returns the operation counter behind the busy cursor.
   *
   * @return the counter
   */
  public BusyCounter busy() {
    return busy;
  }

  /**
   * Reports whether the current window is open.
   *
   * @return false once its shell is disposed
   */
  boolean open() {
    return !window.shell().isDisposed();
  }

  /**
   * Reports whether the window's controller shuts down.
   *
   * @return true once it does
   */
  boolean closing() {
    return controller != null && controller.isShuttingDown();
  }

  /**
   * Replaces the window with one built over the same controller, carrying the {@link RebuildState}
   * and the notices, disposes the old window, then redraws the new window's frames ({@link
   * RebuildState#redrawFrames}). Does nothing to a window whose controller shuts down.
   *
   * @param order the Display's activation order, which stacks the reopened tool windows
   */
  void rebuild(ActivationOrder order) {
    MainWindow old = window;
    if (old.shell().isDisposed() || controller.isShuttingDown()) {
      return;
    }
    RebuildState state = new RebuildState(old, controller, order);
    old.detach();
    MainWindow built =
        new MainWindow(
            old.shell().getDisplay(), controller.keymap(), controller.theme().palette(), programs);
    built.takeNoticesFrom(old);
    window = built;
    view = built;
    cursor = new WindowBusyCursor(built.shell());
    built.attach(controller);
    built.onCloseRequest(controller::closeWindow);
    built.setTitle(old.shell().getText());
    state.place(built);
    List<DocumentController> open = controller.documents();
    for (int i = 0; i < open.size(); i++) {
      built.documentOpened(open.get(i), i);
    }
    built.activeDocumentChanged(controller.activeDocument());
    state.open(built);
    if (busy.active() > 0) {
      cursor.busyChanged(true);
    }
    old.shell().dispose();
    state.redrawFrames(built);
  }

  /** Runs a task in {@link ModalShells#whenReachable}, or at once in a slot with no window. */
  private void whenReachable(Runnable task) {
    if (window == null) {
      task.run();
    } else {
      ModalShells.whenReachable(ui, current, task);
    }
  }

  /** Runs a task in {@link ModalShells#whenClear}, or at once in a slot with no window. */
  private void whenClear(Runnable task) {
    if (window == null) {
      task.run();
    } else {
      ModalShells.whenClear(ui, current, task);
    }
  }

  @Override
  public void setActive() {
    busy.setActive();
  }

  @Override
  public void setIdle() {
    busy.setIdle();
  }

  @Override
  public void setTitle(String title) {
    view.setTitle(title);
  }

  @Override
  public void hide() {
    view.hide();
  }

  @Override
  public void dispose() {
    view.dispose();
  }

  @Override
  public void askLineNumber(long lineCount, LineNumberListener listener) {
    view.askLineNumber(lineCount, listener);
  }

  @Override
  public void focusSearch() {
    view.focusSearch();
  }

  @Override
  public void cycleFocus(boolean forward) {
    view.cycleFocus(forward);
  }

  @Override
  public void focusQuickFind() {
    view.focusQuickFind();
  }

  @Override
  public void focusView(boolean filtered) {
    view.focusView(filtered);
  }

  @Override
  public void showOverview(boolean shown) {
    view.showOverview(shown);
  }

  @Override
  public void showHighlightersDialog() {
    view.showHighlightersDialog();
  }

  @Override
  public void askFilterName(String suggested, NameListener listener) {
    view.askFilterName(suggested, listener);
  }

  @Override
  public void resizeMainView(int deltaPercent) {
    view.resizeMainView(deltaPercent);
  }

  @Override
  public int splitPercent() {
    return view.splitPercent();
  }

  @Override
  public void showHistoryDialog() {
    view.showHistoryDialog();
  }

  @Override
  public void showFiltersDialog() {
    view.showFiltersDialog();
  }

  @Override
  public void showKeyboardShortcuts() {
    view.showKeyboardShortcuts();
  }

  @Override
  public void showText(String title, String text) {
    view.showText(title, text);
  }

  @Override
  public void showAbout(final AboutInfo info) {
    whenReachable(
        new Runnable() {
          @Override
          public void run() {
            view.showAbout(info);
          }
        });
  }

  @Override
  public void showOpenedFiles() {
    view.showOpenedFiles();
  }

  @Override
  public void askMarkComment(long line, String current, NameListener listener) {
    view.askMarkComment(line, current, listener);
  }

  @Override
  public void showMarks() {
    view.showMarks();
  }

  @Override
  public void askTabName(String current, NameListener listener) {
    view.askTabName(current, listener);
  }

  @Override
  public boolean launch(Path target) {
    return view.launch(target);
  }

  @Override
  public TextLaunch launchAsText(Path file) {
    return view.launchAsText(file);
  }

  @Override
  public OsTraits system() {
    return view.system();
  }

  @Override
  public String toolkitDescription() {
    return view.toolkitDescription();
  }

  @Override
  public void showScratchpad(final String text, final boolean replace) {
    whenClear(
        new Runnable() {
          @Override
          public void run() {
            view.showScratchpad(text, replace);
          }
        });
  }

  @Override
  public void showMultiSearch() {
    view.showMultiSearch();
  }

  @Override
  public void showFolderSearch() {
    view.showFolderSearch();
  }

  @Override
  public void showSelectorsDialog() {
    view.showSelectorsDialog();
  }

  @Override
  public void showPreferences() {
    view.showPreferences();
  }

  @Override
  public int platformFontSize() {
    return view.platformFontSize();
  }

  @Override
  public WindowGeometry.Request windowBounds() {
    return view.windowBounds();
  }

  @Override
  public boolean windowMaximized() {
    return view.windowMaximized();
  }

  @Override
  public void toFront() {
    Runnable raise =
        new Runnable() {
          @Override
          public void run() {
            view.toFront();
          }
        };
    if (window == null) {
      raise.run();
    } else {
      // The window raises from minimized, so only a modal dialog holds the raise.
      ModalShells.whenClear(ui, window.shell().getDisplay(), raise);
    }
  }

  @Override
  public void showWarningMarker(boolean shown) {
    view.showWarningMarker(shown);
  }

  @Override
  public void showLog(String text) {
    view.showLog(text);
  }

  @Override
  public boolean launchUrl(String url) {
    return view.launchUrl(url);
  }

  /**
   * Shows the user guide once no modal dialog shows ({@link ModalShells#whenClear}). A guide that
   * waits returns true and, when the window has no browser, goes to {@link
   * ApplicationController#showGuideElsewhere}.
   */
  @Override
  public boolean showGuide(final Path file) {
    if (window == null) {
      return view.showGuide(file);
    }
    whenClear(
        new Runnable() {
          @Override
          public void run() {
            if (!view.showGuide(file) && controller != null) {
              controller.showGuideElsewhere(file);
            }
          }
        });
    return true;
  }

  @Override
  public void askGoToTime(String initial, ZoneId zone, LocalDate caretDate, TimeListener listener) {
    view.askGoToTime(initial, zone, caretDate, listener);
  }

  @Override
  public void askTimeOffset(
      long offset, long caret, int caretDigits, ZoneId zone, TimeListener listener) {
    view.askTimeOffset(offset, caret, caretDigits, zone, listener);
  }

  @Override
  public void askTimeZone(String current, ZoneId defaultZone, NameListener listener) {
    view.askTimeZone(current, defaultZone, listener);
  }

  @Override
  public void showTimestampFormats(
      final List<UserFormat> formats,
      final String caretLine,
      final TimeContext context,
      final ZoneId zone,
      final FormatsListener listener) {
    whenReachable(
        new Runnable() {
          @Override
          public void run() {
            view.showTimestampFormats(formats, caretLine, context, zone, listener);
          }
        });
  }

  @Override
  public void showCommandPalette() {
    view.showCommandPalette();
  }

  @Override
  public boolean onTopSupported() {
    return view.onTopSupported();
  }

  @Override
  public boolean minimizeSupported() {
    return view.minimizeSupported();
  }

  @Override
  public void minimize() {
    view.minimize();
  }

  @Override
  public void zoom() {
    view.zoom();
  }

  @Override
  public void setOnTop(boolean onTop) {
    view.setOnTop(onTop);
  }

  @Override
  public boolean fullScreen() {
    return view.fullScreen();
  }

  @Override
  public void setFullScreen(boolean on) {
    view.setFullScreen(on);
  }

  @Override
  public List<Path> chooseFilesToOpen(Path initialDirectory) {
    return view.chooseFilesToOpen(initialDirectory);
  }

  @Override
  public Path chooseSaveFile(Path start, String suggestedName) {
    return view.chooseSaveFile(start, suggestedName);
  }

  @Override
  public SaveTarget chooseColumnSaveFile(Path start, String suggestedName) {
    return view.chooseColumnSaveFile(start, suggestedName);
  }

  @Override
  public void setText(String text) {
    view.setText(text);
  }

  @Override
  public String clipboardText() {
    return view.clipboardText();
  }

  @Override
  public void showError(final String title, final String message) {
    whenReachable(
        new Runnable() {
          @Override
          public void run() {
            view.showError(title, message);
          }
        });
  }

  @Override
  public void showInfo(final String title, final String message) {
    whenReachable(
        new Runnable() {
          @Override
          public void run() {
            view.showInfo(title, message);
          }
        });
  }

  @Override
  public void showNotice(String message) {
    view.showNotice(message);
  }

  @Override
  public void queueNotice(String message) {
    view.queueNotice(message);
  }

  @Override
  public void confirm(String title, String message, String action, Runnable accepted) {
    view.confirm(title, message, action, accepted);
  }

  @Override
  public int openDialogs() {
    return view.openDialogs();
  }

  @Override
  public void restingNotice(String message) {
    view.restingNotice(message);
  }

  @Override
  public void endNotice(String message) {
    view.endNotice(message);
  }
}
