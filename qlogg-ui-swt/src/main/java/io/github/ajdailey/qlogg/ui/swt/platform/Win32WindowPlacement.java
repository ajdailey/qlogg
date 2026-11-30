package io.github.ajdailey.qlogg.ui.swt.platform;

import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import java.util.Arrays;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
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
  public void afterOpen(Shell shell, boolean maximized) {}

  /**
   * {@inheritDoc} {@code getBounds} returns a {@link Rectangle.OfFloat} holding the exact pixels in
   * points, and {@code setBounds} rounds its width and height in points. When the shell's bounds
   * then stand for other pixels at the monitor's zoom, {@code SetWindowPos} sets the pixels the
   * given bounds stand for; bounds that are no whole pixels at that zoom stay as SWT set them.
   */
  @Override
  public void restore(Shell shell, Rectangle bounds) {
    shell.setBounds(bounds);
    if (!(bounds instanceof Rectangle.OfFloat wanted)
        || !(shell.getBounds() instanceof Rectangle.OfFloat now)) {
      return;
    }
    float scale = shell.getMonitor().getZoom() / 100f;
    int[] target = pixels(wanted, scale);
    int[] current = pixels(now, scale);
    if (target.length == 0 || current.length == 0 || Arrays.equals(target, current)) {
      return;
    }
    Win32ListBox.Members os = MEMBERS.get();
    if (os == null) {
      return;
    }
    try {
      os.setBounds(shell, target[0], target[1], target[2], target[3]);
    } catch (ReflectiveOperationException | IllegalArgumentException e) {
      MEMBERS.failed(e);
    }
  }

  @Override
  public void redrawFrame(Shell shell) {
    Win32TitleBars.redraw(shell);
  }

  /**
   * Returns the pixels bounds in points stand for at a scale.
   *
   * @param bounds the bounds
   * @param scale pixels per point
   * @return x, y, width and height in pixels, or none when one is no whole pixel
   */
  static int[] pixels(Rectangle.OfFloat bounds, float scale) {
    float[] scaled = {
      bounds.getX() * scale,
      bounds.getY() * scale,
      bounds.getWidth() * scale,
      bounds.getHeight() * scale
    };
    int[] whole = new int[scaled.length];
    for (int i = 0; i < scaled.length; i++) {
      whole[i] = Math.round(scaled[i]);
      if (Math.abs(scaled[i] - whole[i]) > WHOLE) {
        return new int[0];
      }
    }
    return whole;
  }
}
