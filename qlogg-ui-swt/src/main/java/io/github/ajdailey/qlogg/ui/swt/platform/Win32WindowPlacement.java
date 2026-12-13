package io.github.ajdailey.qlogg.ui.swt.platform;

import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import java.util.Arrays;
import java.util.List;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.slf4j.LoggerFactory;

/**
 * win32: a second placement when the sized shell's trim differs from the computed one, then the
 * shell moved inside its monitor's work area. A placement without a location keeps the position
 * Windows chose at creation (for example 114,114), which can put a tall window's bottom under the
 * taskbar. {@link #restore} and {@link #redrawFrame} call {@code SetWindowPos} through {@link
 * Win32ListBox}'s members; a member that does not resolve logs one WARN and leaves SWT's rounding
 * or the frame.
 */
final class Win32WindowPlacement implements WindowPlacement {
  private static final Win32ListBox.Lazy MEMBERS =
      new Win32ListBox.Lazy(LoggerFactory.getLogger(Win32WindowPlacement.class));

  /** Largest distance from a whole pixel at which a scaled bound counts as whole. */
  private static final float WHOLE = 0.01f;

  @Override
  public void place(Shell shell, Placer placer) {
    placeTrim(shell, placer);
    fit(shell, shell.getMonitor().getClientArea());
  }

  /**
   * Fits a shell's bounds into a work area, size first, then location.
   *
   * @param shell the shell
   * @param workArea the work area
   */
  static void fit(Shell shell, Rectangle workArea) {
    Rectangle bounds = shell.getBounds();
    WindowGeometry.Rect fitted =
        WindowGeometry.fit(
            new WindowGeometry.Rect(bounds.x, bounds.y, bounds.width, bounds.height),
            new WindowGeometry.Rect(workArea.x, workArea.y, workArea.width, workArea.height));
    if (fitted.x() != bounds.x
        || fitted.y() != bounds.y
        || fitted.width() != bounds.width
        || fitted.height() != bounds.height) {
      shell.setBounds(fitted.x(), fitted.y(), fitted.width(), fitted.height());
    }
  }

  private static void placeTrim(Shell shell, Placer placer) {
    int[] computed = TrimPlacement.place(shell, placer, true);
    Point size = shell.getSize();
    Rectangle client = shell.getClientArea();
    int trimWidth = size.x - client.width;
    int trimHeight = size.y - client.height;
    if (trimWidth != computed[0] || trimHeight != computed[1]) {
      placer.place(trimWidth, trimHeight, true);
    }
  }

  @Override
  public void afterOpen(Shell shell, boolean maximized, Point size) {}

  /**
   * {@inheritDoc} With monitor-specific scaling, SWT's default, {@code getBounds} holds whole
   * points, so 640 and 641 px both read 427 points at 150 % and set 641 px. The window's size
   * ({@code getSize}) and its client area's offset from a fixed screen point ({@code Display.map})
   * come back as fractional points, exact to the pixel, and are compared between the two shells.
   * When they differ, {@code SetWindowPos} gives the shell the source's size at a known position,
   * then moves it by the offset still left. A minimized source, or a size or offset that is no
   * whole pixel, leaves SWT's rounding.
   */
  @Override
  public void restore(Shell shell, Shell source) {
    shell.setBounds(source.getBounds());
    if (source.getMinimized()) {
      return;
    }
    float scale = source.getMonitor().getZoom() / 100f;
    int[] wanted = frame(source, scale);
    int[] now = frame(shell, scale);
    if (wanted.length == 0 || now.length == 0 || Arrays.equals(wanted, now)) {
      return;
    }
    Win32ListBox.Members os = MEMBERS.get();
    if (os == null) {
      return;
    }
    Rectangle bounds = shell.getBounds();
    Rectangle area = shell.getMonitor().getClientArea();
    int x = area.x + Math.round((bounds.x - area.x) * scale);
    int y = area.y + Math.round((bounds.y - area.y) * scale);
    try {
      os.setBounds(shell, x, y, wanted[2], wanted[3]);
      int[] placed = frame(shell, scale);
      if (placed.length != 0 && (placed[0] != wanted[0] || placed[1] != wanted[1])) {
        os.setBounds(
            shell, x + placed[0] - wanted[0], y + placed[1] - wanted[1], wanted[2], wanted[3]);
      }
    } catch (ReflectiveOperationException | IllegalArgumentException e) {
      MEMBERS.failed(e);
    }
  }

  @Override
  public void openInPlace(final Shell shell, Shell source) {
    if (source.getDisplay().getActiveShell() == source) {
      shell.open();
      return;
    }
    shell.setVisible(true);
    shell.moveAbove(source);
    // Activation without a saved focus focuses the shell itself, where Shell.open focuses a
    // control.
    shell.addListener(
        SWT.FocusIn,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            shell.removeListener(SWT.FocusIn, this);
            shell.setFocus();
          }
        });
  }

  /** {@inheritDoc} Raises each shell to the top, bottom first ({@code SWP_NOACTIVATE}). */
  @Override
  public void restack(List<Shell> topFirst) {
    for (int i = topFirst.size() - 1; i >= 0; i--) {
      Shell shell = topFirst.get(i);
      if (!shell.isDisposed()) {
        shell.moveAbove(null);
      }
    }
  }

  @Override
  public void redrawFrame(Shell shell) {
    Win32TitleBars.redraw(shell);
  }

  /**
   * Returns a shell's frame in pixels: the screen origin's offset from its client area, and its
   * size.
   *
   * @param shell the shell
   * @param scale pixels per point
   * @return see {@link #pixels}
   */
  private static int[] frame(Shell shell, float scale) {
    return pixels(shell.getDisplay().map(null, shell, 0, 0), shell.getSize(), scale);
  }

  /**
   * Returns the pixels a location and a size in points stand for at a scale.
   *
   * @param location the location
   * @param size the size
   * @param scale pixels per point
   * @return x, y, width and height in pixels, or none when one is no whole pixel
   */
  static int[] pixels(Point location, Point size, float scale) {
    float[] scaled = {x(location) * scale, y(location) * scale, x(size) * scale, y(size) * scale};
    int[] whole = new int[scaled.length];
    for (int i = 0; i < scaled.length; i++) {
      whole[i] = Math.round(scaled[i]);
      if (Math.abs(scaled[i] - whole[i]) > WHOLE) {
        return new int[0];
      }
    }
    return whole;
  }

  private static float x(Point point) {
    return point instanceof Point.OfFloat exact ? exact.getX() : point.x;
  }

  private static float y(Point point) {
    return point instanceof Point.OfFloat exact ? exact.getY() : point.y;
  }
}
