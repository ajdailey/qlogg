package io.github.ajdailey.qlogg.app.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Literal text for mnemonic-reading widgets: every {@code &} doubled and each bidirectional control
 * written out, nothing else changed; {@code plain} reverses the doubling.
 */
class MnemonicsTest {
  @Test
  void doublesEveryAmpersand() {
    assertEquals("R&&D.log", Mnemonics.literal("R&D.log"));
    assertEquals("&&&&a&&", Mnemonics.literal("&&a&"));
    assertEquals("plain", Mnemonics.literal("plain"));
    assertEquals("", Mnemonics.literal(""));
  }

  /** Regression: a right-to-left override in a file name reordered the tab title after it. */
  @Test
  void writesOutBidirectionalControls() {
    assertEquals("a<U+202E>gol.exe && b", Mnemonics.literal("a\u202Egol.exe & b"));
  }

  @Test
  void aLabelWithAnAmpersandRoundTrips() {
    String[] texts = {"R&D.log", "/var/log/a&b/x.log", "&&", "Tom & Jerry&"};
    for (String text : texts) {
      assertEquals(text, Mnemonics.plain(Mnemonics.literal(text)));
      assertEquals(text, WindowTitles.plain(Mnemonics.literal(text)));
    }
  }

  @Test
  void plainRemovesMarkersAndKeepsAnEllipsis() {
    assertEquals("Open...", Mnemonics.plain("&Open..."));
    assertEquals("x&y.csv...", Mnemonics.plain("x&&y.csv..."));
    assertEquals("&&", Mnemonics.plain("&&&&"));
    assertEquals(null, Mnemonics.plain(null));
  }
}
