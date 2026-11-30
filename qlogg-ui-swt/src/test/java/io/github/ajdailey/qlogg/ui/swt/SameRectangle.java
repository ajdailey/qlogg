package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.eclipse.swt.graphics.Rectangle;

/**
 * Asserts equal bounds and, for float bounds, equal sizes in points: G1 at 150 % saw a window 1 px
 * wider after a rebuild or a Preferences replacement, which whole points do not show.
 */
final class SameRectangle {
  private SameRectangle() {}

  static void assertSameRectangle(Rectangle expected, Rectangle actual, String message) {
    assertEquals(expected, actual, message);
    if (expected instanceof Rectangle.OfFloat wanted && actual instanceof Rectangle.OfFloat got) {
      assertEquals(wanted.getWidth(), got.getWidth(), 0.01f, message + ": width in points");
      assertEquals(wanted.getHeight(), got.getHeight(), 0.01f, message + ": height in points");
    }
  }
}
