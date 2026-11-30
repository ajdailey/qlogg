package io.github.ajdailey.qlogg.ui.swt.platform;

import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;

/**
 * win32: draws a disabled push button's label in {@link #TEXT} from {@link SWT#Paint}, after the
 * native paint, while a supplier reports the button dark. Under the dark theme SWT 3.135.0 draws a
 * disabled push button's label {@code #cccccc} on its {@code #333333} face, 7.87:1, which reads as
 * enabled (measured on {@code windows-2025}); the light theme grays the label itself. The listener
 * fills the face inside {@link #EDGE} with {@link Win32DialogColors#FACE} and draws the label
 * centered, its mnemonic marker removed. A button with an image keeps the native drawing. Confined
 * to the UI thread.
 */
final class Win32DisabledButton {
  /** Disabled label: the disabled {@code Label} gray on the dark body, 3.2:1 on the face. */
  static final Color TEXT = new Color(0x80, 0x80, 0x80);

  /** Points left to the native border and rounded corners on each side. */
  static final int EDGE = 3;

  /** Button data key: set once the Paint listener is installed. */
  private static final String DRAWN = Win32DisabledButton.class.getName() + ".drawn";

  private Win32DisabledButton() {}

  /**
   * Installs the Paint listener once per push button; other buttons get none.
   *
   * @param button the button
   * @param dark reports whether the button draws the dark theme now
   */
  static void draw(final Button button, final BooleanSupplier dark) {
    if ((button.getStyle() & SWT.PUSH) == 0 || button.getData(DRAWN) != null) {
      return;
    }
    button.setData(DRAWN, Boolean.TRUE);
    button.addListener(
        SWT.Paint,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (button.getEnabled() || button.getImage() != null || !dark.getAsBoolean()) {
              return;
            }
            Point area = button.getSize();
            String text = label(button.getText());
            event.gc.setFont(button.getFont());
            Point size = event.gc.textExtent(text);
            event.gc.setBackground(Win32DialogColors.FACE);
            event.gc.fillRectangle(EDGE, EDGE, area.x - 2 * EDGE, area.y - 2 * EDGE);
            event.gc.setForeground(TEXT);
            event.gc.drawText(text, (area.x - size.x) / 2, (area.y - size.y) / 2, true);
          }
        });
  }

  /**
   * Returns a button label as drawn: each {@code &} that marks a mnemonic removed, {@code &&} as
   * {@code &}.
   *
   * @param text the button's text
   * @return the label
   */
  static String label(String text) {
    StringBuilder out = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '&' && i + 1 < text.length()) {
        i++;
        c = text.charAt(i);
      } else if (c == '&') {
        continue;
      }
      out.append(c);
    }
    return out.toString();
  }
}
