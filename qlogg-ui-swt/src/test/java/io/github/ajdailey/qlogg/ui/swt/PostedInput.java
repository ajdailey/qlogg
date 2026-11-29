package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;

/**
 * Posts Shift+F10, F6 and Shift+F6 as a user's input on GTK: through {@link Display#post} on GTK 3,
 * and through XTest from {@code python3} with {@code libXtst} on GTK 4, where {@code Display.post}
 * fails. Skips the test where neither reaches the display. Callers run on GTK only.
 */
final class PostedInput {
  private static final Duration SETTLE = Duration.ofMillis(20);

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

  /** Presses a key, with Shift when asked; {@code keysym} is the key's X keysym in hex. */
  private static void press(Display display, boolean shift, int keyCode, String keysym) {
    if (Gtk4.active()) {
      if (shift) {
        xtest(display, "ffe1", keysym);
      } else {
        xtest(display, keysym);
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
    settle(display);
  }

  private static void xtest(Display display, String... keysyms) {
    List<String> command = new ArrayList<String>(List.of("python3", "-I", "-c", XTEST));
    command.addAll(List.of(keysyms));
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
    assumeTrue(exit == 0, "no python3 with libXtst for posted input under GTK 4");
    settle(display);
  }

  private static void settle(Display display) {
    final long until = System.nanoTime() + SETTLE.toNanos();
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return System.nanoTime() > until;
          }
        },
        Duration.ofSeconds(5));
  }
}
