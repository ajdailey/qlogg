package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Shell;

/**
 * How a main window is sized and positioned from its trim, and a window given stored bounds again,
 * one implementation per platform from {@link PlatformTraits#windowPlacement}.
 */
public interface WindowPlacement {
  /** The running platform's placement. */
  WindowPlacement PLATFORM = PlatformTraits.PLATFORM.windowPlacement();

  /**
   * Places a shell from the trim {@code computeTrim} reports. win32 places it again with the trim
   * measured from the sized shell, since {@code computeTrim} overstates the height once a menu bar
   * is set, then moves it inside its monitor's work area. GTK under Wayland cannot move a shell, so
   * the placement there sets no location.
   *
   * @param shell the shell
   * @param placer computes and applies a placement
   */
  void place(Shell shell, Placer placer);

  /**
   * Runs after {@code Shell.open}. GTK 4 drops a maximize requested before the shell maps, so its
   * class maximizes a shell that should be maximized and opened restored; the others do nothing.
   *
   * @param shell the opened shell
   * @param maximized {@code getMaximized()} read before {@code open}
   */
  void afterOpen(Shell shell, boolean maximized);

  /**
   * Gives a shell bounds that {@code getBounds} returned, for this shell or one it replaces. win32
   * SWT rounds a width and height in points to whole points, so at 150 % a width read as 200.67
   * points comes back 1 px wider; there the shell then takes the pixels the bounds stand for.
   * Elsewhere {@code setBounds}.
   *
   * @param shell the shell
   * @param bounds the bounds, as {@code getBounds} returned them
   */
  void restore(Shell shell, Rectangle bounds);

  /**
   * Redraws a shell's frame and title bar: on win32 through {@code SWP_FRAMECHANGED}, which
   * repaints an inactive caption a theme rebuild left in the other shade; elsewhere nothing.
   *
   * @param shell the shell
   */
  void redrawFrame(Shell shell);

  /** Computes and applies a placement. */
  interface Placer {
    /**
     * Computes a placement for a trim and applies it to the shell.
     *
     * @param trimWidth the trim's width in points
     * @param trimHeight the trim's height in points
     * @param positioned false where the window system ignores a location
     */
    void place(int trimWidth, int trimHeight, boolean positioned);
  }
}
