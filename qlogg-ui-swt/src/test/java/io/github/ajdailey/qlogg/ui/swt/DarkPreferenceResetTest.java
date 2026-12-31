package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Display;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("swt")
class DarkPreferenceResetTest {
  /** A new Display's text color; optionally leaves the dark preference set. */
  private static RGB text(boolean dark) {
    Display display = new Display();
    try {
      if (dark) {
        display.setDarkThemePreferred(true);
      }
      return display.getSystemColor(SWT.COLOR_WIDGET_FOREGROUND).getRGB();
    } finally {
      display.dispose();
    }
  }

  @Test
  void aDarkPreferenceDoesNotReachTheNextDisplay() {
    assumeTrue("gtk".equals(SWT.getPlatform()), "GTK keeps the preference for the process");
    DarkPreferenceReset.reset();
    RGB light = text(false);
    text(true);
    DarkPreferenceReset.reset();
    assertEquals(light, text(false));
  }
}
