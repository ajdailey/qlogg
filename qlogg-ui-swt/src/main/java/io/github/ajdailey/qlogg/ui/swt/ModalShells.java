package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import java.util.function.Supplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/**
 * The visible modal shells and native dialogs of a Display, and the wait for them to close. GTK
 * gives input only to the newest modal shell, and the compositor can stack a window over a modal it
 * is not owned by: a modal out of reach then blocks every window. A window or prompt that opens
 * without a user action in its window waits in {@link #whenClear}; a message or prompt about the
 * result of a user action waits in {@link #whenReachable} and opens owned by {@link #owner}.
 * Confined to the UI thread.
 */
public final class ModalShells {
  /** Milliseconds between checks while a wait is blocked. */
  static final int RECHECK_MILLIS = WindowViews.RECHECK_MILLIS;

  private static final int MODAL = SWT.APPLICATION_MODAL | SWT.PRIMARY_MODAL | SWT.SYSTEM_MODAL;

  private ModalShells() {}

  /**
   * Returns the innermost visible modal shell over a window.
   *
   * @param window a main window's shell
   * @return the innermost modal dialog it owns, or the window when none shows
   */
  static Shell owner(Shell window) {
    Shell owner = window;
    boolean found = true;
    while (found) {
      found = false;
      for (Shell child : owner.getShells()) {
        if (modal(child)) {
          owner = child;
          found = true;
          break;
        }
      }
    }
    return owner;
  }

  /**
   * Reports whether a modal shell or a native dialog ({@link NativeDialogs}) shows on a Display.
   *
   * @param display the Display
   * @return true while one shows
   */
  static boolean shown(Display display) {
    return blocked(display, null, true);
  }

  /**
   * Runs a task once no modal shell or native dialog shows on the Display: at once when none shows,
   * else from a check every {@link #RECHECK_MILLIS}. A disposed Display drops it.
   *
   * @param ui the dispatcher the checks run on
   * @param display the Display
   * @param task the task
   */
  public static void whenClear(UiDispatcher ui, Display display, Runnable task) {
    await(ui, display, null, true, task);
  }

  /**
   * Runs a task once no modal shell or native dialog shows on the Display and the window is not
   * minimized. A window disposed meanwhile runs the task at once: the view call it makes answers
   * for a closed window.
   *
   * @param ui the dispatcher the checks run on
   * @param window the current main window's shell, read at each check
   * @param task the task
   */
  static void whenClear(UiDispatcher ui, Supplier<Shell> window, Runnable task) {
    await(ui, window, true, task);
  }

  /**
   * Opens a prompt as {@link #whenClear(UiDispatcher, Supplier, Runnable)} runs a task.
   *
   * @param ui the dispatcher the checks run on
   * @param window the current main window's shell, read at each check
   * @param prompt opens the prompt and returns the action that closes it
   * @return closes the prompt, or keeps a waiting one from opening
   */
  static Runnable whenClearClosable(
      UiDispatcher ui, Supplier<Shell> window, final Supplier<Runnable> prompt) {
    final Runnable[] close = new Runnable[1];
    final boolean[] closed = new boolean[1];
    whenClear(
        ui,
        window,
        new Runnable() {
          @Override
          public void run() {
            if (!closed[0]) {
              close[0] = prompt.get();
            }
          }
        });
    return new Runnable() {
      @Override
      public void run() {
        closed[0] = true;
        if (close[0] != null) {
          close[0].run();
        }
      }
    };
  }

  /**
   * Runs a task as {@link #whenClear(UiDispatcher, Supplier, Runnable)} does, except that a modal
   * shell the window owns does not hold it: a modal the task opens goes over that one ({@link
   * #owner}).
   *
   * @param ui the dispatcher the checks run on
   * @param window the current main window's shell, read at each check
   * @param task the task
   */
  static void whenReachable(UiDispatcher ui, Supplier<Shell> window, Runnable task) {
    await(ui, window, false, task);
  }

  private static void await(
      UiDispatcher ui, Supplier<Shell> window, boolean ownModals, Runnable task) {
    Shell shell = window.get();
    if (shell.isDisposed()) {
      task.run();
    } else {
      await(ui, shell.getDisplay(), window, ownModals, task);
    }
  }

  private static void await(
      final UiDispatcher ui,
      final Display display,
      final Supplier<Shell> window,
      final boolean ownModals,
      final Runnable task) {
    new Runnable() {
      @Override
      public void run() {
        if (display.isDisposed()) {
          return;
        }
        Shell shell = window == null ? null : window.get();
        if (shell != null && shell.isDisposed()) {
          task.run();
        } else if (blocked(display, shell, ownModals)) {
          ui.timerExec(RECHECK_MILLIS, this);
        } else {
          task.run();
        }
      }
    }.run();
  }

  private static boolean blocked(Display display, Shell window, boolean ownModals) {
    if (window != null && window.getMinimized()) {
      return true;
    }
    for (Shell shell : display.getShells()) {
      if (shell.isDisposed()) {
        continue;
      }
      if (shell.getParent() == null && NativeDialogs.openOver(shell)) {
        return true;
      }
      if (modal(shell) && (ownModals || window == null || !inside(shell, window))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Counts the modal shells and native dialogs that show on a Display.
   *
   * @param display the Display
   * @return the count; several native dialogs over one window count once
   */
  static int count(Display display) {
    int count = 0;
    for (Shell shell : display.getShells()) {
      if (shell.isDisposed()) {
        continue;
      }
      if (shell.getParent() == null && NativeDialogs.openOver(shell)) {
        count++;
      }
      if (modal(shell)) {
        count++;
      }
    }
    return count;
  }

  /**
   * Reports whether a shell is a visible modal shell.
   *
   * @param shell the shell
   * @return true for a visible application, primary or system modal shell
   */
  static boolean modal(Shell shell) {
    return !shell.isDisposed() && shell.isVisible() && (shell.getStyle() & MODAL) != 0;
  }

  /**
   * Reports whether a shell is an owner or the shell itself, through any number of owners.
   *
   * @param shell the shell
   * @param owner the possible owner
   * @return true when {@code owner} is {@code shell} or owns it
   */
  static boolean inside(Shell shell, Shell owner) {
    Composite at = shell;
    while (at != null) {
      if (at == owner) {
        return true;
      }
      at = at.getParent();
    }
    return false;
  }
}
