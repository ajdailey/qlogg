package io.github.ajdailey.qlogg.app.i18n;

import io.github.ajdailey.qlogg.core.text.BidiControls;

/** Text from data shown where SWT reads {@code &} as a mnemonic marker. */
public final class Mnemonics {
  private Mnemonics() {}

  /**
   * Returns text with every {@code &} doubled, so a menu item, label, button, tab or tab tool tip
   * shows it as written, and each bidirectional control written out ({@link BidiControls#visible}),
   * so a name cannot reorder what follows it. Use it for every path, file name, user-chosen name
   * and message set as such a widget's text; a single {@code &} is otherwise dropped and the next
   * character becomes the mnemonic.
   *
   * @param text the text to show, for example {@code R&D.log}
   * @return for example {@code R&&D.log}
   */
  public static String literal(String text) {
    return BidiControls.visible(text).replace("&", "&&");
  }

  /**
   * Returns a widget's text as it reads on screen: each mnemonic marker removed and {@code &&} as
   * one {@code &}. Inverse of {@link #literal} for text without bidirectional controls.
   *
   * @param text the widget's text, for example {@code R&&D.log} or {@code &Open}
   * @return for example {@code R&D.log} or {@code Open}; null for null
   */
  public static String plain(String text) {
    if (text == null) {
      return null;
    }
    StringBuilder out = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c != '&') {
        out.append(c);
      } else if (i + 1 < text.length() && text.charAt(i + 1) == '&') {
        out.append('&');
        i++;
      }
    }
    return out.toString();
  }
}
