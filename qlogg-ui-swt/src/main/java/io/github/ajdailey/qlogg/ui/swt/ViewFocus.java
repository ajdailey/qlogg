package io.github.ajdailey.qlogg.ui.swt;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;

/**
 * Focuses a main window's log view without activating the window. The view takes the focus at once
 * in the active window and in a window {@linkplain #raised raised} since its last activation
 * change; in another window the request waits for the window's next {@code SWT.Activate} or raise,
 * a newer request replaces it, and {@link #cancel} drops it. A focused tab row keeps the focus,
 * checked again when a waiting request runs. Focusing a control activates its window on SWT GTK, so
 * a file that finishes opening in a background window would otherwise pull that window in front of
 * the one in use. Used on the UI thread.
 */
final class ViewFocus {
  private final Shell shell;
  private final Control tabRow;
  private Control waiting;
  private boolean raised;

  /**
   * Creates the focus for one window; an activation runs a waiting request, and an activation or
   * deactivation ends a raise.
   *
   * @param shell the main window's shell
   * @param tabRow the file tab row
   */
  ViewFocus(Shell shell, Control tabRow) {
    this.shell = shell;
    this.tabRow = tabRow;
    shell.addListener(
        SWT.Activate,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            raised = false;
            runWaiting();
          }
        });
    shell.addListener(
        SWT.Deactivate,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            raised = false;
          }
        });
  }

  /**
   * Focuses a view of this window unless the tab row has the focus; outside the active window and
   * without a raise, at its next activation or raise.
   *
   * @param view the log view's control
   */
  void focus(Control view) {
    if (shell.isDisposed()) {
      return;
    }
    if (raised || shell.getDisplay().getActiveShell() == shell) {
      waiting = null;
      apply(view);
    } else {
      waiting = view;
    }
  }

  /**
   * Records that the window was raised for the user, such as for handed files: a waiting request
   * runs now, and later ones run at once until the window's activation changes.
   */
  void raised() {
    raised = true;
    runWaiting();
  }

  /** Drops the waiting request, for a focus the caller sets itself. */
  void cancel() {
    waiting = null;
  }

  private void runWaiting() {
    Control view = waiting;
    waiting = null;
    if (view != null) {
      apply(view);
    }
  }

  private void apply(Control view) {
    if (!view.isDisposed() && (tabRow.isDisposed() || !tabRow.isFocusControl())) {
      view.setFocus();
    }
  }
}
