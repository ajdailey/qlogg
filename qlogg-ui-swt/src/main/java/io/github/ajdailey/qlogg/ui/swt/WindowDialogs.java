package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.config.UiState;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.ui.swt.platform.DialogColors;
import io.github.ajdailey.qlogg.ui.swt.platform.WindowPlacement;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;

/**
 * The main window's Preferences dialogs and the remembered sizes of its dialogs and tool windows. A
 * live theme switch that a Preferences dialog's colors cannot follow replaces it with a new one
 * holding the same boxes ({@link PreferencesDialog#openOver}). Keeps the newest Preferences for
 * tests. Created and used on the UI thread.
 */
final class WindowDialogs {
  private final Shell shell;
  private final SwtUiDispatcher dispatcher;
  private final ApplicationController controller;
  private PreferencesDialog preferencesDialog;

  /**
   * Creates the dialogs' owner for a main window.
   *
   * @param shell the main window's shell
   * @param dispatcher the window's dispatcher
   * @param controller the application controller
   */
  WindowDialogs(Shell shell, SwtUiDispatcher dispatcher, ApplicationController controller) {
    this.shell = shell;
    this.dispatcher = dispatcher;
    this.controller = controller;
  }

  /** Opens a Preferences dialog over the window. */
  void showPreferences() {
    PreferencesDialog dialog = new PreferencesDialog(shell, controller);
    preferencesDialog = dialog;
    dialog.open();
    rememberSize(dialog.shell(), "preferences");
    followSwitch(dialog);
  }

  /** Returns the newest Preferences dialog, or null before the first. */
  PreferencesDialog preferencesDialog() {
    return preferencesDialog;
  }

  /** Has a live theme switch its colors cannot follow replace a Preferences dialog. */
  private void followSwitch(final PreferencesDialog dialog) {
    DialogColors.platform()
        .replaceOnSwitch(
            dialog.shell(),
            new Runnable() {
              private boolean scheduled;

              @Override
              public void run() {
                if (!scheduled) {
                  scheduled = true;
                  dispatcher.asyncExec(new Replace(dialog));
                }
              }
            });
  }

  /**
   * Opens a new Preferences over an old one with its boxes, tab, bounds and stacking place, active
   * only when the old one is, then disposes the old one and redraws the new one's frame. Waits
   * while a native chooser or a child shell runs over it, whose answer the disposal would drop.
   */
  private final class Replace implements Runnable {
    private final PreferencesDialog old;

    Replace(PreferencesDialog old) {
      this.old = old;
    }

    @Override
    public void run() {
      if (shell.isDisposed() || old.shell().isDisposed() || controller.isShuttingDown()) {
        return;
      }
      if (NativeDialogs.openOver(shell) || old.shell().getShells().length > 0) {
        dispatcher.timerExec(WindowViews.RECHECK_MILLIS, this);
        return;
      }
      PreferencesDialog next = new PreferencesDialog(shell, controller);
      next.openOver(old);
      keepSize(next.shell(), "preferences");
      followSwitch(next);
      if (preferencesDialog == old) {
        preferencesDialog = next;
      }
      old.shell().dispose();
      WindowPlacement.PLATFORM.redrawFrame(next.shell());
    }
  }

  /**
   * Gives a dialog its remembered size, inside the work area, and remembers its size when it
   * closes.
   *
   * @param dialog the dialog's shell, open
   * @param name the key the size is kept under
   */
  void rememberSize(final Shell dialog, final String name) {
    UiState.Size size = controller.rememberedState().dialogSize(name);
    if (size != null) {
      Dialogs.center(dialog, size.width(), size.height());
    }
    keepSize(dialog, name);
  }

  /** Remembers a dialog's size when it closes. */
  private void keepSize(final Shell dialog, final String name) {
    dialog.addListener(
        SWT.Dispose,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (!controller.isShuttingDown()) {
              Point current = dialog.getSize();
              controller.rememberedState().rememberDialogSize(name, current.x, current.y);
            }
          }
        });
  }
}
