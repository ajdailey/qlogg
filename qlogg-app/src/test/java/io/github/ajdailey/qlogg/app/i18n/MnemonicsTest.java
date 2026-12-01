package io.github.ajdailey.qlogg.app.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Literal text for mnemonic-reading widgets: every {@code &} doubled, nothing else changed. */
class MnemonicsTest {
  @Test
  void doublesEveryAmpersand() {
    assertEquals("R&&D.log", Mnemonics.literal("R&D.log"));
    assertEquals("&&&&a&&", Mnemonics.literal("&&a&"));
    assertEquals("plain", Mnemonics.literal("plain"));
    assertEquals("", Mnemonics.literal(""));
  }

  @Test
  void aLabelWithAnAmpersandRoundTrips() {
    String[] texts = {"R&D.log", "/var/log/a&b/x.log", "&&", "Tom & Jerry&"};
    for (String text : texts) {
      assertEquals(text, WindowTitles.plain(Mnemonics.literal(text)));
    }
  }
}
