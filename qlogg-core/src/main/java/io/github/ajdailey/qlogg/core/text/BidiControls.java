package io.github.ajdailey.qlogg.core.text;

import java.util.HexFormat;

/**
 * Shows the Unicode bidirectional controls in a file name or address as text. A right-to-left
 * override or isolate reorders the characters after it, so {@code invoice<U+202E>fdp.exe} displays
 * as {@code invoiceexe.pdf}; written out, the user reads the characters in stored order.
 */
public final class BidiControls {
  private BidiControls() {}

  /**
   * Returns text with each bidirectional control written as {@code <U+XXXX>}: U+061C, U+200E and
   * U+200F, U+202A to U+202E, U+2066 to U+2069.
   *
   * @param text the text to show
   * @return the text, the same instance when it holds no control
   */
  public static String visible(String text) {
    int first = -1;
    for (int i = 0; i < text.length() && first < 0; i++) {
      if (control(text.charAt(i))) {
        first = i;
      }
    }
    if (first < 0) {
      return text;
    }
    StringBuilder out = new StringBuilder(text.length() + 16);
    out.append(text, 0, first);
    for (int i = first; i < text.length(); i++) {
      char c = text.charAt(i);
      if (control(c)) {
        out.append("<U+").append(HexFormat.of().withUpperCase().toHexDigits(c));
        out.append('>');
      } else {
        out.append(c);
      }
    }
    return out.toString();
  }

  private static boolean control(char c) {
    return c == '\u061C'
        || c == '\u200E'
        || c == '\u200F'
        || (c >= '\u202A' && c <= '\u202E')
        || (c >= '\u2066' && c <= '\u2069');
  }
}
