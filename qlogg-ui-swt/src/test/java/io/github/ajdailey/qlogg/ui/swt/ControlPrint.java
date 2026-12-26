package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.github.ajdailey.qlogg.ui.swt.platform.CocoaObjc;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.Tree;

/**
 * Paints a control into an image through {@code Control.print}. GTK 4 prints the render node of the
 * widget's last drawn frame, and {@code print} returns false while a redraw is queued; a failed
 * print dispatches events and retries, so the frame clock draws the pending frame. On win32 the
 * first print of a new shell can return true with every pixel black; such a print is retried too.
 *
 * <p>On cocoa a shell prints each visible child into its own image filled with the shell's
 * background, drawn at the child's bounds: SWT cocoa {@code Shell.print} never undoes the offset it
 * applies to the GC for each child, so each later child draws shifted by the earlier offsets, and
 * it paints no shell background. The image is the shell's client area, as the print holds no title
 * bar; elsewhere it is the control's size. Cocoa {@code Control.print} draws only a table's or
 * tree's {@code NSTableView}, rows from the first at the top and no header, so a child table or
 * tree with a visible header prints its scroll view instead ({@link CocoaObjc#printFrame}).
 */
final class ControlPrint {
  private static final Duration BOUND = Duration.ofSeconds(5);

  private static final boolean COCOA = "cocoa".equals(SWT.getPlatform());

  private ControlPrint() {}

  /**
   * Prints a control.
   *
   * @param display the Display, on the calling thread
   * @param control the control to print
   * @return the control's pixels, one per logical pixel ({@link Pixels#read}), or null when no
   *     print succeeded within 5 s
   */
  static ImageData of(final Display display, final Control control) {
    return retried(display, control, false);
  }

  /**
   * Prints a control as {@link #of} does and returns its device pixels at the control's monitor
   * zoom.
   *
   * @param display the Display, on the calling thread
   * @param control the control to print
   * @return the pixels, or null when no print succeeded within 5 s
   */
  static ImageData atZoom(final Display display, final Control control) {
    return retried(display, control, true);
  }

  /**
   * Prints a control as {@link #of} does until a print shows a new state, at most every 250 ms
   * ({@link PrintPacing}), for up to {@link EventLoop#BOUND}. Under a covering window a win32 print
   * can return an earlier frame of the window, without the change the caller just made.
   *
   * @param display the Display, on the calling thread
   * @param control the control to print
   * @param shows true for a print that shows the state
   * @return the last print, for the caller's assertions; null when a print failed for 5 s
   */
  static ImageData until(
      final Display display, final Control control, final Predicate<ImageData> shows) {
    final ImageData[] printed = new ImageData[1];
    final PrintPacing paced = new PrintPacing();
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            if (!paced.due()) {
              return false;
            }
            printed[0] = of(display, control);
            return printed[0] == null || shows.test(printed[0]);
          }
        },
        EventLoop.BOUND);
    return printed[0];
  }

  /**
   * Prints a control as {@link #of} does and writes the pixels as a PNG; fails when no print
   * succeeded.
   *
   * @param display the Display, on the calling thread
   * @param control the control to print
   * @param file the PNG to write
   */
  static void save(Display display, Control control, Path file) {
    ImageData data = of(display, control);
    assertNotNull(data, "printed " + file.getFileName());
    ImageLoader loader = new ImageLoader();
    loader.data = new ImageData[] {data};
    loader.save(file.toString(), SWT.IMAGE_PNG);
  }

  private static ImageData retried(
      final Display display, final Control control, final boolean device) {
    final ImageData[] printed = new ImageData[1];
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            printed[0] = once(display, control, device);
            return printed[0] != null;
          }
        },
        BOUND);
    return printed[0];
  }

  private static ImageData once(Display display, Control control, boolean device) {
    Point size = size(control);
    Image image = new Image(display, size.x, size.y);
    try {
      GC gc = new GC(image);
      try {
        if (!print(display, control, gc)) {
          return null;
        }
      } finally {
        gc.dispose();
      }
      ImageData data =
          device ? image.getImageData(control.getMonitor().getZoom()) : Pixels.read(image, control);
      return black(data) ? null : data;
    } finally {
      image.dispose();
    }
  }

  private static Point size(Control control) {
    if (COCOA && control instanceof Shell shell) {
      Rectangle client = shell.getClientArea();
      return new Point(client.width, client.height);
    }
    return control.getSize();
  }

  private static boolean print(Display display, Control control, GC gc) {
    if (!COCOA || !(control instanceof Shell shell)) {
      return control.print(gc);
    }
    Point size = size(shell);
    gc.setBackground(shell.getBackground());
    gc.fillRectangle(0, 0, size.x, size.y);
    for (Control child : shell.getChildren()) {
      Rectangle bounds = child.getBounds();
      if (!child.getVisible() || bounds.width <= 0 || bounds.height <= 0) {
        continue;
      }
      Image part = new Image(display, bounds.width, bounds.height);
      try {
        GC partGc = new GC(part);
        try {
          partGc.setBackground(shell.getBackground());
          partGc.fillRectangle(0, 0, bounds.width, bounds.height);
          printChild(child, partGc);
        } finally {
          partGc.dispose();
        }
        gc.drawImage(part, bounds.x, bounds.y);
      } finally {
        part.dispose();
      }
    }
    return true;
  }

  private static void printChild(Control child, GC gc) {
    if (child instanceof Table table && table.getHeaderVisible()) {
      CocoaObjc.printFrame(table, gc);
    } else if (child instanceof Tree tree && tree.getHeaderVisible()) {
      CocoaObjc.printFrame(tree, gc);
    } else {
      child.print(gc);
    }
  }

  /** Reports whether every pixel is black. */
  private static boolean black(ImageData data) {
    RGB black = new RGB(0, 0, 0);
    for (int y = 0; y < data.height; y++) {
      for (int x = 0; x < data.width; x++) {
        if (!data.palette.getRGB(data.getPixel(x, y)).equals(black)) {
          return false;
        }
      }
    }
    return true;
  }
}
