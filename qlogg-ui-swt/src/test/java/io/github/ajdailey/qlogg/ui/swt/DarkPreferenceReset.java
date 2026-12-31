package io.github.ajdailey.qlogg.ui.swt;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Turns GTK's dark theme preference off after each {@code swt}-tagged test class. GTK keeps the
 * preference for the process, past the {@code Display} that set it, so a class that ends dark would
 * start the next one dark. Registered for every test in this module through {@code
 * META-INF/services/org.junit.jupiter.api.extension.Extension}.
 */
public final class DarkPreferenceReset implements AfterAllCallback {
  @Override
  public void afterAll(ExtensionContext context) {
    if (context.getTags().contains("swt")
        && "gtk".equals(SWT.getPlatform())
        && Display.getCurrent() == null) {
      reset();
    }
  }

  static void reset() {
    Display display = new Display();
    try {
      display.setDarkThemePreferred(false);
    } finally {
      display.dispose();
    }
  }
}
