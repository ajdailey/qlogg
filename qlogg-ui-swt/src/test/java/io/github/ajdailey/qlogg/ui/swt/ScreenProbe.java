package io.github.ajdailey.qlogg.ui.swt;

import java.time.Duration;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.Assumptions;

/**
 * Checks, before a test reads screen pixels, that the screen shows the test window: a probe child
 * of a known color, placed above the shell's other children, must read back through {@code
 * GC.copyArea} from the Display. It reads another color where a window covers the shell (the {@code
 * windows-11-arm} runner shows Windows' first-run screen over the desktop) and on GTK 4, where the
 * copy reads white. The probe does not raise the shell.
 */
final class ScreenProbe {
  static final RGB PROBE = new RGB(0x12, 0x9a, 0x56);
  private static final int SIZE = 32;
  private static final int TOLERANCE = 8;
  private static final Duration BOUND = Duration.ofSeconds(2);

  private ScreenProbe() {}

  /** Returns whether a screen read shows the shell, polling while the probe paints. */
  static boolean shows(Shell shell) {
    return shows(shell, 100, 100);
  }

  /**
   * Returns whether a screen read shows the shell at a point, polling while the probe paints.
   *
   * @param shell the shell
   * @param x the probe's left edge, in the shell's client coordinates
   * @param y the probe's top edge
   * @return true when the probe color reads back
   */
  static boolean shows(Shell shell, int x, int y) {
    final Display display = shell.getDisplay();
    Composite probe = new Composite(shell, SWT.NONE);
    if (shell.getLayout() instanceof GridLayout) {
      GridData excluded = new GridData();
      excluded.exclude = true;
      probe.setLayoutData(excluded);
    }
    try {
      probe.setBackground(new Color(PROBE));
      probe.setBounds(x, y, SIZE, SIZE);
      probe.moveAbove(null);
      final Point center = probe.toDisplay(SIZE / 2, SIZE / 2);
      return EventLoop.runUntil(
          display,
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              display.update();
              return near(pixel(shell, center.x, center.y), PROBE, TOLERANCE);
            }
          },
          BOUND);
    } finally {
      probe.dispose();
      display.update();
    }
  }

  /**
   * Moves the pointer to the top-right corner of the shell's monitor work area, or the top-left
   * when the shell covers that, so no tool tip opens over a screen read. A test that posted input
   * can leave the pointer where a later shell has a tool bar button.
   */
  static void parkPointer(Shell shell) {
    Rectangle window = shell.getBounds();
    Rectangle work = shell.getMonitor().getClientArea();
    Point corner = new Point(work.x + work.width - 1, work.y);
    if (window.contains(corner)) {
      corner = new Point(work.x, work.y);
    }
    shell.getDisplay().setCursorLocation(corner);
  }

  /** Aborts the running test unless a screen read shows the shell. */
  static void assumeShows(Shell shell) {
    if (!shows(shell)) {
      abort("the screen does not show the test window");
    }
  }

  /**
   * Aborts the running test unless a captured image shows the expected color at a point, for a
   * capture that does not come from a screen read.
   */
  static void assumeDrawn(ImageData data, int x, int y, RGB expected, String what) {
    RGB seen = data.palette.getRGB(data.getPixel(x, y));
    if (!near(seen, expected, TOLERANCE)) {
      abort(what + " reads " + seen + ", wanted " + expected);
    }
  }

  /** Reads one screen pixel at the zoom of the shell's monitor. */
  static RGB pixel(Shell shell, int x, int y) {
    Display display = shell.getDisplay();
    Image image = new Image(display, 1, 1);
    GC gc = new GC(display);
    try {
      gc.copyArea(image, x, y);
      ImageData data = Pixels.read(image, shell);
      return data.palette.getRGB(data.getPixel(0, 0));
    } finally {
      gc.dispose();
      image.dispose();
    }
  }

  private static boolean near(RGB a, RGB b, int tolerance) {
    return Math.abs(a.red - b.red) <= tolerance
        && Math.abs(a.green - b.green) <= tolerance
        && Math.abs(a.blue - b.blue) <= tolerance;
  }

  private static void abort(String reason) {
    String gtk4 = "1".equals(System.getenv("SWT_GTK4")) ? " (GTK 4)" : "";
    String message =
        reason + " on " + SWT.getPlatform() + gtk4 + " " + System.getProperty("os.arch");
    System.err.println("ScreenProbe: " + message);
    Assumptions.abort(message);
  }
}
