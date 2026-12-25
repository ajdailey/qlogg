package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.ui.swt.EventLoop;
import io.github.ajdailey.qlogg.ui.swt.Pixels;
import io.github.ajdailey.qlogg.ui.swt.SwtUiDispatcher;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Widget;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * On cocoa a read-only {@link Combo} under {@link CocoaChrome}, pinned to the side opposite the one
 * SWT read its colors under, shows its closed title and every item of its open menu at 4.5
 * contrast, read from the screen, except the highlighted menu row, whose colors macOS draws. The
 * menu opens through {@code performClick:} on the {@code NSPopUpButton} and closes through {@code
 * cancelTracking} from a timer, which runs while the menu tracks. Each case saves its captures and
 * band readings to {@code target/diagnostics/cocoa-combo-list/}. It pins against item titles drawn
 * {@code #656565} on the dark menu (2.2:1) while the chrome gave the Combo a white foreground.
 * Skipped where the screen does not show the menu.
 */
@Tag("swt")
class CocoaComboListTest {
  private static final Duration BOUND = EventLoop.BOUND;
  private static final int READ_INTERVAL_MILLIS = 100;
  private static final String COCOA = "org.eclipse.swt.internal.cocoa.";

  /** WCAG AA contrast for normal text. */
  private static final double TEXT_CONTRAST = 4.5;

  private static final String[] ITEMS = {
    "All lines", "Marks and matches", "Marks only", "Matches only", "Light", "Dark"
  };

  /** Largest channel difference between a menu row's ground and the menu's. */
  private static final int GROUND_TOLERANCE = 24;

  /** Height the capture allows each menu row; macOS 15 rows are 22 pixels. */
  private static final int ROW = 24;

  private Display display;
  private final StringBuilder report = new StringBuilder();

  @AfterEach
  void close() {
    if (display != null) {
      display.setDarkThemePreferred(false);
      display.dispose();
    }
  }

  @Test
  void theDarkMenuReadsOverALightStart() {
    check(false, "dark-over-light");
  }

  @Test
  void theLightMenuReadsOverADarkStart() {
    check(true, "light-over-dark");
  }

  private void check(boolean cachedDark, String name) {
    assumeTrue("cocoa".equals(SWT.getPlatform()), "cocoa pop-up button menu");
    display = new Display();
    display.setDarkThemePreferred(!cachedDark);
    CocoaChrome chrome = new CocoaChrome(display, cachedDark, new SwtUiDispatcher(display));
    chrome.apply(!cachedDark);
    Shell shell = new Shell(display, SWT.SHELL_TRIM);
    shell.setLayout(null);
    shell.setBounds(120, 120, 420, 360);
    Combo combo = new Combo(shell, SWT.READ_ONLY);
    combo.setItems(ITEMS);
    combo.select(0);
    combo.setBounds(40, 40, 220, combo.computeSize(SWT.DEFAULT, SWT.DEFAULT).y);
    shell.open();
    shell.forceActive();
    EventLoop.awaitPaint(display, shell, BOUND);
    Point at = combo.toDisplay(0, 0);
    Point size = combo.getSize();
    final Rectangle field = new Rectangle(at.x, at.y, size.x, size.y);
    final Rectangle titleArea = new Rectangle(8, 2, field.width - 30, field.height - 4);
    final ImageData[] closed = {null};
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            closed[0] = capture(field);
            return reads(closed[0], titleArea, 1, false);
          }
        },
        BOUND);
    report.append("closed\n");
    double title = weakestBand(closed[0], titleArea, report, false);
    save(name + "-closed", closed[0]);
    final Rectangle area =
        new Rectangle(field.x - 60, field.y - 40, field.width + 120, ROW * ITEMS.length + 80);
    final Rectangle itemsArea =
        new Rectangle(field.x - area.x + 14, 0, field.width - 40, area.height);
    final ImageData[] open = {null};
    final long view = viewId(combo);
    final long deadline = System.nanoTime() + BOUND.toNanos();
    // Reads the screen until every item reads or the bound passes; timers run while the menu
    // tracks.
    display.timerExec(
        READ_INTERVAL_MILLIS,
        new Runnable() {
          @Override
          public void run() {
            ImageData data = capture(area);
            if (!reads(data, itemsArea, ITEMS.length, true) && System.nanoTime() < deadline) {
              display.timerExec(READ_INTERVAL_MILLIS, this);
              return;
            }
            open[0] = data;
            send(send(view, "menu", 0), "cancelTracking", 0);
          }
        });
    send(view, "performClick:", 0);
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return open[0] != null;
          }
        },
        BOUND.multipliedBy(2));
    assumeTrue(open[0] != null, "the menu did not open");
    report.append("open\n");
    int bands = report.length();
    double items = weakestBand(open[0], itemsArea, report, true);
    save(name + "-open", open[0]);
    assumeTrue(
        report.substring(bands).split("\n").length >= ITEMS.length,
        "the screen does not show the menu\n" + report);
    assertTrue(title >= TEXT_CONTRAST, "closed title\n" + report);
    assertTrue(items >= TEXT_CONTRAST, "menu items\n" + report);
  }

  private ImageData capture(Rectangle area) {
    return Pixels.screen(display, area);
  }

  /**
   * Returns the lowest contrast of any text band in an area: each run of at least five rows that
   * holds ink, read as its strongest pixel against the band's most common color. With {@code
   * highlight} set, a band whose ground differs from the ground most bands share is the menu's
   * highlighted row and is reported but not checked: macOS draws that row's colors, and the menu
   * stays native.
   */
  private double weakestBand(
      ImageData data, Rectangle area, StringBuilder report, boolean highlight) {
    List<Band> bands = new ArrayList<Band>();
    int start = -1;
    for (int y = area.y; y <= area.y + area.height; y++) {
      boolean inked = y < area.y + area.height && inked(data, area, y);
      if (inked && start < 0) {
        start = y;
      } else if (!inked && start >= 0) {
        if (y - start >= 5) {
          RGB ground = mode(data, area.x, start, area.width, y - start);
          RGB ink = strongest(data, area.x, start, area.width, y - start, ground);
          bands.add(new Band(start, y - 1, ground, ink, Contrast.ratio(ink, ground)));
        }
        start = -1;
      }
    }
    RGB menu = highlight ? commonGround(bands) : null;
    double min = Double.MAX_VALUE;
    for (Band band : bands) {
      boolean skipped = menu != null && !ScreenPixels.near(band.ground(), menu, GROUND_TOLERANCE);
      if (!skipped) {
        min = Math.min(min, band.contrast());
      }
      report.append(
          String.format(
              "rows %d-%d ground %s ink %s %.2f%s%n",
              band.first(),
              band.last(),
              hex(band.ground()),
              hex(band.ink()),
              band.contrast(),
              skipped ? " highlighted row, not checked" : ""));
    }
    return min;
  }

  /** Returns the ground most bands share. */
  private static RGB commonGround(List<Band> bands) {
    Map<RGB, Integer> counts = new HashMap<RGB, Integer>();
    RGB best = null;
    int bestCount = 0;
    for (Band band : bands) {
      Integer count = counts.get(band.ground());
      int next = count == null ? 1 : count + 1;
      counts.put(band.ground(), next);
      if (next > bestCount) {
        best = band.ground();
        bestCount = next;
      }
    }
    return best;
  }

  /** A run of inked rows, read as its strongest pixel against its most common color. */
  private record Band(int first, int last, RGB ground, RGB ink, double contrast) {}

  /** Returns true when a row holds at least two pixels at 1.6 contrast to its most common color. */
  private static boolean inked(ImageData data, Rectangle area, int y) {
    RGB row = mode(data, area.x, y, area.width, 1);
    int count = 0;
    for (int x = Math.max(0, area.x); x < area.x + area.width && x < data.width; x++) {
      if (Contrast.ratio(data.palette.getRGB(data.getPixel(x, y)), row) > 1.6) {
        count++;
      }
    }
    return count >= 2;
  }

  private static RGB mode(ImageData data, int x0, int y0, int width, int height) {
    Map<Integer, Integer> counts = new HashMap<Integer, Integer>();
    int best = 0;
    int bestCount = -1;
    for (int y = Math.max(0, y0); y < y0 + height && y < data.height; y++) {
      for (int x = Math.max(0, x0); x < x0 + width && x < data.width; x++) {
        int pixel = data.getPixel(x, y);
        Integer count = counts.get(pixel);
        int next = count == null ? 1 : count + 1;
        counts.put(pixel, next);
        if (next > bestCount) {
          best = pixel;
          bestCount = next;
        }
      }
    }
    return data.palette.getRGB(best);
  }

  private static RGB strongest(ImageData data, int x0, int y0, int width, int height, RGB ground) {
    RGB best = ground;
    double max = 1;
    for (int y = Math.max(0, y0); y < y0 + height && y < data.height; y++) {
      for (int x = Math.max(0, x0); x < x0 + width && x < data.width; x++) {
        RGB rgb = data.palette.getRGB(data.getPixel(x, y));
        double contrast = Contrast.ratio(rgb, ground);
        if (contrast > max) {
          max = contrast;
          best = rgb;
        }
      }
    }
    return best;
  }

  /**
   * Reports whether an area holds at least {@code bands} text bands, each checked band at 4.5
   * contrast; {@code highlight} as for {@link #weakestBand}.
   */
  private boolean reads(ImageData data, Rectangle area, int bands, boolean highlight) {
    StringBuilder scratch = new StringBuilder();
    double weakest = weakestBand(data, area, scratch, highlight);
    int found = 0;
    for (int i = 0; i < scratch.length(); i++) {
      found += scratch.charAt(i) == '\n' ? 1 : 0;
    }
    return found >= bands && weakest >= TEXT_CONTRAST;
  }

  private void save(String name, ImageData data) {
    try {
      Path dir = Files.createDirectories(Path.of("target", "diagnostics", "cocoa-combo-list"));
      ImageLoader loader = new ImageLoader();
      loader.data = new ImageData[] {data};
      loader.save(dir.resolve(name + ".png").toString(), SWT.IMAGE_PNG);
      Files.writeString(dir.resolve(name + ".txt"), report.toString(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String hex(RGB rgb) {
    return String.format("#%02x%02x%02x", rgb.red, rgb.green, rgb.blue);
  }

  private static long viewId(Control control) {
    try {
      Field view = Control.class.getDeclaredField("view");
      view.setAccessible(true);
      Class<?> id = Class.forName(COCOA + "id", false, Widget.class.getClassLoader());
      return id.getField("id").getLong(view.get(control));
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }

  /** Sends a selector with no argument, or with one when it ends in a colon. */
  private static long send(long id, String selector, long arg) {
    try {
      Class<?> os = Class.forName(COCOA + "OS", false, Widget.class.getClassLoader());
      long sel = (long) os.getMethod("sel_registerName", String.class).invoke(null, selector);
      if (selector.endsWith(":")) {
        return (long)
            os.getMethod("objc_msgSend", long.class, long.class, long.class)
                .invoke(null, id, sel, arg);
      }
      return (long) os.getMethod("objc_msgSend", long.class, long.class).invoke(null, id, sel);
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }
}
