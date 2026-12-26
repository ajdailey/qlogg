package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.app.cli.LaunchTerminal;
import io.github.ajdailey.qlogg.core.text.LogText;
import io.github.ajdailey.qlogg.ui.swt.ErrorExitBox;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.widgets.Display;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shows a start failure in {@link ErrorExitBox} on a Display of its own, then disposes the Display.
 * Skipped when the launch came from a terminal or runs under CI ({@link LaunchTerminal}). A Display
 * that cannot start, as on a system with no display, skips the box with a DEBUG line. Call on the
 * main thread before any other Display exists.
 */
final class DesktopStartNotice implements StartNotice {
  private static final Logger LOG = LoggerFactory.getLogger(DesktopStartNotice.class);

  /** Shows the message on a Display. */
  interface Box {
    /**
     * Shows the message and returns when it is dismissed.
     *
     * @param display the Display
     * @param text the message
     */
    void show(Display display, String text);
  }

  private final boolean quiet;
  private final Box box;

  /** Creates the notice for this process, showing {@link ErrorExitBox}. */
  DesktopStartNotice() {
    this(LaunchTerminal.attached() || LaunchTerminal.underCi(), ErrorExitBox::show);
  }

  /**
   * Creates the notice.
   *
   * @param quiet true to show nothing
   * @param box shows the message
   */
  DesktopStartNotice(boolean quiet, Box box) {
    this.quiet = quiet;
    this.box = box;
  }

  @Override
  public void show(String text) {
    if (quiet) {
      LOG.debug("Start failure not shown in a message box: terminal or CI");
      return;
    }
    Display display = null;
    try {
      Display.setAppName("QLogg");
      display = new Display();
      box.show(display, text);
    } catch (LinkageError | SWTError | Exception e) {
      if (LOG.isDebugEnabled()) {
        LOG.debug(
            "Start failure not shown in a message box: {}",
            LogText.oneLine(e.getClass().getSimpleName() + ": " + e.getMessage()));
      }
    } finally {
      if (display != null) {
        display.dispose();
      }
    }
  }
}
