package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;

/**
 * Posts Shift+F10, F6 and Shift+F6 as a user's input on GTK: through {@link Display#post} on GTK 3,
 * and through XTest from {@code python3} with {@code libXtst} on GTK 4, where {@code Display.post}
 * fails. Posts a primary-button click through XTest on both, since a posted mouse event does not
 * reach a {@code CTabFolder} under Xvfb on GTK 3. Skips the test where neither reaches the display.
 * Callers run on GTK only, apart from {@link #ctrl}, which also posts on win32. A key chord first
 * dispatches every pending event: GTK 3 rebuilds a window's accelerator table in an idle callback
 * after a menu item's accelerator is added, as when the item enables, and a key that arrives first
 * misses the accelerator and reaches the focused control. Each posted event is followed by a drain;
 * the caller waits for the input's effect.
 */
final class PostedInput {
  private static final String XTEST =
      """
      import ctypes, sys
      x11 = ctypes.CDLL("libX11.so.6")
      xtst = ctypes.CDLL("libXtst.so.6")
      x11.XOpenDisplay.restype = ctypes.c_void_p
      d = ctypes.c_void_p(x11.XOpenDisplay(None))
      codes = [x11.XKeysymToKeycode(d, int(k, 16)) for k in sys.argv[1:]]
      for c in codes:
          xtst.XTestFakeKeyEvent(d, c, True, 0)
      for c in reversed(codes):
          xtst.XTestFakeKeyEvent(d, c, False, 0)
      x11.XFlush(d)
      x11.XCloseDisplay(d)
      """;

  private static final String XTEST_CLICK =
      """
      import ctypes, sys
      x11 = ctypes.CDLL("libX11.so.6")
      xtst = ctypes.CDLL("libXtst.so.6")
      x11.XOpenDisplay.restype = ctypes.c_void_p
      d = ctypes.c_void_p(x11.XOpenDisplay(None))
      xtst.XTestFakeMotionEvent(d, -1, int(sys.argv[1]), int(sys.argv[2]), 0)
      xtst.XTestFakeButtonEvent(d, 1, True, 0)
      xtst.XTestFakeButtonEvent(d, 1, False, 0)
      x11.XFlush(d)
      x11.XCloseDisplay(d)
      """;

  private PostedInput() {}

  /** Skips the running test off GTK. */
  static void assumeGtk() {
    assumeTrue("gtk".equals(SWT.getPlatform()), "posted input is checked on GTK only");
  }

  /**
   * Presses Shift and F10 together, then releases them.
   *
   * @param display the Display
   */
  static void shiftF10(Display display) {
    press(display, true, SWT.F10, "ffc7");
  }

  /**
   * Presses F6, with Shift when asked, then releases the keys.
   *
   * @param display the Display
   * @param shift true for Shift+F6
   */
  static void f6(Display display, boolean shift) {
    press(display, shift, SWT.F6, "ffc3");
  }

  /**
   * Presses Ctrl and a lower-case letter together, then releases them.
   *
   * @param display the Display
   * @param letter the letter, {@code a} to {@code z}
   */
  static void ctrl(Display display, char letter) {
    EventLoop.drain(display, EventLoop.BOUND);
    if (Gtk4.active()) {
      xtest(display, XTEST, "ffe3", Integer.toHexString(letter));
      return;
    }
    post(display, key(SWT.KeyDown, SWT.CTRL));
    Event down = new Event();
    down.type = SWT.KeyDown;
    down.character = letter;
    post(display, down);
    Event up = new Event();
    up.type = SWT.KeyUp;
    up.character = letter;
    post(display, up);
    post(display, key(SWT.KeyUp, SWT.CTRL));
  }

  /**
   * Moves the pointer to a point and clicks the primary button there.
   *
   * @param display the Display
   * @param point display coordinates
   */
  static void click(Display display, Point point) {
    xtest(display, XTEST_CLICK, Integer.toString(point.x), Integer.toString(point.y));
  }

  /** Presses a key, with Shift when asked; {@code keysym} is the key's X keysym in hex. */
  private static void press(Display display, boolean shift, int keyCode, String keysym) {
    EventLoop.drain(display, EventLoop.BOUND);
    if (Gtk4.active()) {
      if (shift) {
        xtest(display, XTEST, "ffe1", keysym);
      } else {
        xtest(display, XTEST, keysym);
      }
      return;
    }
    if (shift) {
      post(display, key(SWT.KeyDown, SWT.SHIFT));
    }
    post(display, key(SWT.KeyDown, keyCode));
    post(display, key(SWT.KeyUp, keyCode));
    if (shift) {
      post(display, key(SWT.KeyUp, SWT.SHIFT));
    }
  }

  private static Event key(int type, int keyCode) {
    Event event = new Event();
    event.type = type;
    event.keyCode = keyCode;
    return event;
  }

  private static void post(Display display, Event event) {
    assertTrue(display.post(event), "Display.post failed");
    EventLoop.drain(display, EventLoop.BOUND);
  }

  private static void xtest(Display display, String script, String... args) {
    List<String> command = new ArrayList<String>(List.of("python3", "-I", "-c", script));
    command.addAll(List.of(args));
    int exit;
    try {
      Process python =
          new ProcessBuilder(command)
              .redirectErrorStream(true)
              .redirectOutput(ProcessBuilder.Redirect.DISCARD)
              .start();
      exit = python.waitFor();
    } catch (IOException e) {
      exit = -1;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AssertionError(e);
    }
    assumeTrue(exit == 0, "no python3 with libXtst for posted input");
    EventLoop.drain(display, EventLoop.BOUND);
  }
}
