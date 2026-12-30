package io.github.ajdailey.qlogg.core.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

class BidiControlsTest {
  @Test
  void eachControlIsWrittenOut() {
    assertEquals("invoice<U+202E>fdp.exe", BidiControls.visible("invoice\u202Efdp.exe"));
    StringBuilder all = new StringBuilder("\u061C\u200E\u200F");
    for (char c = '\u202A'; c <= '\u202E'; c++) {
      all.append(c);
    }
    for (char c = '\u2066'; c <= '\u2069'; c++) {
      all.append(c);
    }
    assertEquals(
        "<U+061C><U+200E><U+200F><U+202A><U+202B><U+202C><U+202D><U+202E><U+2066><U+2067><U+2068><U+2069>",
        BidiControls.visible(all.toString()));
  }

  @Test
  void otherTextIsReturnedAsIs() {
    String text = "caf\u00e9 \u05e9\u05dc\u05d5\u05dd \u200D \u2065 \u202F.txt";
    assertSame(text, BidiControls.visible(text));
  }
}
