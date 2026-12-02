package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.Shell;

/**
 * Raises and activates a main window: files handed over by a second launch, a tab moved to another
 * window, and a jump to a derived tab's parent in another window. Confined to the UI thread.
 *
 * <table>
 *   <caption>Implementation per platform</caption>
 *   <tr><th>Platform</th><th>Class</th></tr>
 *   <tr><td>GTK 3 on X11</td><td>{@link GtkX11Raise}</td></tr>
 *   <tr><td>GTK 3 on Wayland, GTK 4, win32, cocoa</td><td>{@link NativeRaise}</td></tr>
 * </table>
 */
public interface WindowRaise {
  /**
   * This platform's raise, chosen on first use by {@link PlatformTraits#windowRaise}. GTK reads the
   * backend the Display records, so the first use follows the Display's creation.
   */
  WindowRaise PLATFORM = PlatformTraits.PLATFORM.windowRaise();

  /**
   * Brings a visible shell to the front and gives it focus. A failure logs one WARN and falls back
   * to {@code forceActive}; nothing throws to the caller.
   *
   * @param shell a main window's shell, not minimized
   */
  void raise(Shell shell);
}
