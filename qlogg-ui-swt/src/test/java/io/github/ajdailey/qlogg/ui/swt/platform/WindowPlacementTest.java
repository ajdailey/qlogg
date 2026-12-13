package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.ui.swt.EventLoop;
import io.github.ajdailey.qlogg.ui.swt.Gtk4;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.internal.DPIUtil;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Each {@link WindowPlacement} class on any platform: win32 places again with the measured trim and
 * fits a shell into a work area, GTK 3 sets no location under Wayland, only {@link
 * GtkWindowPlacement} and {@link Gtk4WindowPlacement} maximize a shell again after {@code open},
 * {@link Win32WindowPlacement#pixels} reads the whole pixels a location and size stand for, and the
 * running platform's {@code restore} gives a shell another shell's bounds, on win32 to the pixel.
 * On win32 {@link Win32WindowPlacement#restack} stacks shells without activating them, and {@code
 * openInPlace} opens a shell at the stacking place of the one it replaces.
 */
@Tag("swt")
class WindowPlacementTest {
  private Display display;
  private Shell shell;

  @BeforeEach
  void open() {
    display = new Display();
    shell = new Shell(display);
  }

  @AfterEach
  void close() {
    display.dispose();
  }

  @Test
  void win32PlacesAgainWithTheMeasuredTrim() {
    shell.setMenuBar(new Menu(shell, SWT.BAR));
    final List<int[]> placed = new ArrayList<int[]>();
    new Win32WindowPlacement()
        .place(
            shell,
            new WindowPlacement.Placer() {
              @Override
              public void place(int trimWidth, int trimHeight, boolean positioned) {
                assertTrue(positioned);
                placed.add(new int[] {trimWidth, trimHeight});
                shell.setSize(400 + trimWidth, 300 + trimHeight);
              }
            });
    Point size = shell.getSize();
    int[] last = placed.get(placed.size() - 1);
    assertTrue(placed.size() <= 2, String.valueOf(placed.size()));
    assertEquals(size.x - shell.getClientArea().width, last[0]);
    assertEquals(size.y - shell.getClientArea().height, last[1]);
  }

  @Test
  void win32FitsAWindowBelowTheWorkAreaInsideIt() {
    shell.setBounds(114, 114, 600, 500);
    Win32WindowPlacement.fit(shell, new Rectangle(0, 0, 800, 400));
    Rectangle bounds = shell.getBounds();
    assertEquals(600, bounds.width);
    assertEquals(400, bounds.height);
    if (!Gtk4.active()) {
      assertEquals(new Rectangle(114, 0, 600, 400), bounds);
    }
    Win32WindowPlacement.fit(shell, new Rectangle(0, 0, 1600, 900));
    assertEquals(bounds, shell.getBounds());
  }

  @Test
  void gtkPositionsWindowsExceptUnderWayland() {
    final boolean[] positioned = new boolean[1];
    new GtkWindowPlacement()
        .place(
            shell,
            new WindowPlacement.Placer() {
              @Override
              public void place(int trimWidth, int trimHeight, boolean value) {
                positioned[0] = value;
              }
            });
    String backend = System.getProperty(PlatformTraits.GDK_BACKEND);
    assertEquals(!"wayland".equals(backend), positioned[0], backend);
  }

  @Test
  void onlyGtkMaximizesAgainAfterOpen() {
    Shell probe = new Shell(display);
    probe.setSize(300, 200);
    probe.open();
    probe.setMaximized(true);
    assumeTrue(maximized(probe, true), "the platform did not maximize a shell");
    probe.dispose();
    shell.setSize(300, 200);
    shell.open();
    assertTrue(maximized(shell, false));
    Point size = shell.getSize();
    WindowPlacement[] none = {new Win32WindowPlacement(), new NativeWindowPlacement()};
    for (WindowPlacement placement : none) {
      placement.afterOpen(shell, true, size);
      assertFalse(shell.getMaximized(), placement.getClass().getSimpleName());
    }
    WindowPlacement[] gtk = {new GtkWindowPlacement(), new Gtk4WindowPlacement()};
    for (WindowPlacement placement : gtk) {
      String name = placement.getClass().getSimpleName();
      placement.afterOpen(shell, false, size);
      assertFalse(shell.getMaximized(), name);
      placement.afterOpen(shell, true, size);
      assertTrue(maximized(shell, true), name + " maximizes a restored shell");
      shell.setMaximized(false);
      assertTrue(maximized(shell, false), name);
    }
  }

  /**
   * G1 at 150 %: a rebuild moved origins and sizes that are no multiple of 3 px by 1 px. With
   * monitor-specific scaling SWT reads a window's bounds as whole points ({@code
   * DPIUtil.pixelToPoint}) and sets them back through {@code DPIUtil.pointToPixel}; the fractional
   * points of a size and a client offset hold the pixels.
   */
  @Test
  void win32PixelsSurviveWhereWholePointsDrift() {
    int[][] g1 = {
      {640, 520, 640, 330},
      {130, 520, 600, 420},
      {40, 460, 700, 380},
      {1300, 90, 500, 300},
      {640, 100, 640, 600},
      {61, 50, 401, 301}
    };
    for (int[] window : g1) {
      for (int pixels : window) {
        int roundTrip = DPIUtil.pointToPixel(DPIUtil.pixelToPoint(pixels, 150), 150);
        assertEquals(pixels % 3 == 1 ? pixels + 1 : pixels, roundTrip, "whole points: " + pixels);
      }
      Point.OfFloat offset = new Point.OfFloat(-window[0] / 1.5f, -window[1] / 1.5f);
      Point.OfFloat size = new Point.OfFloat(window[2] / 1.5f, window[3] / 1.5f);
      assertArrayEquals(
          new int[] {-window[0], -window[1], window[2], window[3]},
          Win32WindowPlacement.pixels(offset, size, 1.5f));
    }
    assertArrayEquals(
        new int[] {40, 30, 300, 200},
        Win32WindowPlacement.pixels(new Point(40, 30), new Point(300, 200), 1f));
    assertEquals(
        0,
        Win32WindowPlacement.pixels(new Point(427, 347), new Point(200, 100), 1.5f).length,
        "640.5 px is no whole pixel");
  }

  @Test
  void restoreGivesAShellAnotherShellsBounds() {
    Shell source = new Shell(display);
    source.setBounds(61, 50, 401, 301);
    Rectangle read = source.getBounds();
    WindowPlacement.PLATFORM.restore(shell, source);
    Rectangle restored = shell.getBounds();
    assertEquals(read.width, restored.width);
    assertEquals(read.height, restored.height);
    if (!Gtk4.active()) {
      assertEquals(read, restored);
    }
    if ("win32".equals(SWT.getPlatform())) {
      assertEquals(source.getSize(), shell.getSize(), "size in points");
      assertEquals(
          display.map(null, source, 0, 0), display.map(null, shell, 0, 0), "client area offset");
    }
    WindowPlacement.PLATFORM.redrawFrame(shell);
    assertEquals(restored, shell.getBounds(), "a frame redraw keeps the bounds");
  }

  /** Only win32 restacks: the list's first shell ends on top, and none is activated. */
  @Test
  void win32RestacksWithoutActivating() {
    assumeTrue("win32".equals(SWT.getPlatform()), "win32 stacking");
    shell.setBounds(40, 40, 600, 400);
    shell.open();
    Shell first = new Shell(shell);
    Shell second = new Shell(shell);
    first.setBounds(60, 60, 200, 150);
    second.setBounds(80, 80, 200, 150);
    first.open();
    second.open();
    shell.setActive();
    assertTrue(active(shell), "the main shell is active");
    new Win32WindowPlacement().restack(List.of(first, second));
    assertSame(shell, display.getActiveShell(), "restack activates nothing");
    assertTrue(Win32Windows.above(first, second), "first above second");
    new Win32WindowPlacement().restack(List.of(second, first));
    assertTrue(Win32Windows.above(second, first), "second above first");
  }

  /**
   * The running platform opens a replacement; win32 opens it directly above the shell it replaces
   * without activating it, and activates it when the replaced shell is active.
   */
  @Test
  void openInPlaceOpensAtTheReplacedShellsPlace() {
    shell.setBounds(40, 40, 600, 400);
    shell.open();
    Shell lower = new Shell(shell);
    Shell upper = new Shell(shell);
    lower.setBounds(60, 60, 200, 150);
    upper.setBounds(80, 80, 200, 150);
    lower.open();
    upper.open();
    Shell next = new Shell(shell);
    WindowPlacement.PLATFORM.openInPlace(next, lower);
    assertTrue(next.isVisible(), "opened");
    if (!"win32".equals(SWT.getPlatform())) {
      return;
    }
    shell.setActive();
    assertTrue(active(shell), "the main shell is active");
    Shell inactive = new Shell(shell);
    new Win32WindowPlacement().openInPlace(inactive, lower);
    assertSame(shell, display.getActiveShell(), "an inactive replacement activates nothing");
    assertTrue(Win32Windows.above(upper, inactive), "the upper shell stays above");
    assertTrue(Win32Windows.above(inactive, lower), "above the replaced shell");
    lower.setActive();
    assertTrue(active(lower), "the replaced shell is active");
    Shell activated = new Shell(shell);
    new Win32WindowPlacement().openInPlace(activated, lower);
    assertTrue(active(activated), "an active shell's replacement is active");
  }

  private boolean active(final Shell target) {
    return EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return display.getActiveShell() == target;
          }
        },
        Duration.ofSeconds(5));
  }

  private boolean maximized(final Shell target, final boolean state) {
    return EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return target.getMaximized() == state;
          }
        },
        Duration.ofSeconds(5));
  }
}
