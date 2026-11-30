package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.slf4j.LoggerFactory;

/**
 * win32: the title bar side of the open shells at a live switch. SWT 3.135 sets {@code
 * DWMWA_USE_IMMERSIVE_DARK_MODE} on a shell created under the dark native setting and never on an
 * open one, so {@link #follow} calls {@link Shell#setDarkThemePreferred}, which sets that attribute
 * on win32, on every open shell, then redraws each frame ({@code SWP_FRAMECHANGED}) through {@link
 * Win32ListBox}'s members. A member that does not resolve logs one WARN and leaves the frame to the
 * next redraw. Confined to the UI thread.
 */
final class Win32TitleBars {
  private static final Win32ListBox.Lazy MEMBERS =
      new Win32ListBox.Lazy(LoggerFactory.getLogger(Win32TitleBars.class));

  private Win32TitleBars() {}

  /**
   * Gives every open shell the title bar of a side.
   *
   * @param display the Display
   * @param dark true for the dark title bar
   */
  static void follow(Display display, boolean dark) {
    for (Shell shell : display.getShells()) {
      if (!shell.isDisposed()) {
        set(shell, dark);
      }
    }
  }

  /**
   * Gives one shell the title bar of a side and redraws its frame.
   *
   * @param shell the shell
   * @param dark true for the dark title bar
   */
  static void set(Shell shell, boolean dark) {
    shell.setDarkThemePreferred(dark);
    redraw(shell);
  }

  /**
   * Redraws a shell's frame and title bar ({@code SWP_FRAMECHANGED}).
   *
   * @param shell the shell
   */
  static void redraw(Shell shell) {
    Win32ListBox.Members os = MEMBERS.get();
    if (os == null) {
      return;
    }
    try {
      os.redrawFrame(shell);
    } catch (ReflectiveOperationException | IllegalArgumentException e) {
      MEMBERS.failed(e);
    }
  }
}
