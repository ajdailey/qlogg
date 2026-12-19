package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.i18n.UiText;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.MessageBox;
import org.eclipse.swt.widgets.Shell;

/**
 * The native message box shown once the windows of a run that quit for an internal error have
 * closed. Call on the UI thread; it returns when the user dismisses the box.
 */
public final class ErrorExitBox {
  private ErrorExitBox() {}

  /**
   * Shows the box over a hidden shell with the application icons, then disposes the shell.
   *
   * @param display the Display, not disposed
   * @param text the message
   */
  public static void show(Display display, String text) {
    Shell owner = MainWindow.iconShell(display);
    try {
      MessageBox box = new MessageBox(owner, SWT.ICON_ERROR | SWT.OK | SWT.APPLICATION_MODAL);
      box.setText(UiText.WINDOW_TITLE.text());
      box.setMessage(text);
      NativeDialogs.open(box);
    } finally {
      owner.dispose();
    }
  }
}
