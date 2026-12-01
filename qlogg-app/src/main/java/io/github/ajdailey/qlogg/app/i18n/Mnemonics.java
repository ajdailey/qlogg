package io.github.ajdailey.qlogg.app.i18n;

/** Text from data shown where SWT reads {@code &} as a mnemonic marker. */
public final class Mnemonics {
  private Mnemonics() {}

  /**
   * Returns text with every {@code &} doubled, so a menu item, label, button, tab or tab tool tip
   * shows it as written. Use it for every path, file name, user-chosen name and message set as such
   * a widget's text; a single {@code &} is otherwise dropped and the next character becomes the
   * mnemonic.
   *
   * @param text the text to show, for example {@code R&D.log}
   * @return for example {@code R&&D.log}
   */
  public static String literal(String text) {
    return text.replace("&", "&&");
  }
}
