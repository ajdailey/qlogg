package io.github.ajdailey.qlogg.ui.swt.platform;

import java.util.List;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Shell;

/**
 * How a main window is sized and positioned from its trim, a window given the bounds and the
 * stacking place of one it replaces, and windows stacked, one implementation per platform from
 * {@link PlatformTraits#windowPlacement}.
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
   * Runs after {@code Shell.open}. GTK 4, and GTK 3 under an X11 GNOME Shell, drop a maximize
   * requested before the shell maps, so their classes maximize a shell that should be maximized and
   * opened restored. GTK 3 under Wayland unmaximizes a shell maximized before it maps to more than
   * its placed size, so {@link GtkWindowPlacement} also sets the placed size back at the first
   * unmaximize ({@link UnmaximizedSize}). win32 and cocoa do nothing.
   *
   * @param shell the opened shell
   * @param maximized {@code getMaximized()} read before {@code open}
   * @param size {@code getSize()} read before {@code open}
   */
  void afterOpen(Shell shell, boolean maximized, Point size);

  /**
   * Gives a shell the bounds of another shell it replaces, which keeps its place until the call
   * returns. win32 SWT converts bounds between pixels and whole points, so at 150 % a rectangle
   * read and set again moves or grows by 1 px; there the shell then takes the source's pixels.
   * Elsewhere {@code setBounds}.
   *
   * @param shell the shell
   * @param source the shell it replaces
   */
  void restore(Shell shell, Shell source);

  /**
   * Opens a shell that replaces another one, which stays open until the call returns: at the
   * other's place in the stacking order, and active only when the other is the active shell. On
   * win32 an inactive replacement shows through {@code setVisible} ({@code SW_SHOWNOACTIVATE}),
   * {@code moveAbove} puts it directly above the other, and the first focus on the shell itself
   * moves to its first control, as {@code Shell.open} does at once. Elsewhere {@code Shell.open}:
   * only win32 replaces a dialog at a live theme switch.
   *
   * @param shell the shell, not yet open, with the same parent as {@code source}
   * @param source the open shell it replaces
   */
  void openInPlace(Shell shell, Shell source);

  /**
   * Stacks shells in a given order without activating them: on win32 through {@code moveAbove},
   * elsewhere nothing.
   *
   * @param topFirst the shells, top first
   */
  void restack(List<Shell> topFirst);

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
