package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** {@link Win32DisabledButton#label} draws a button's text as the native button shows it. */
class Win32DisabledButtonTest {
  @Test
  void aLabelDropsEachMnemonicMarkerAndKeepsADoubledAmpersand() {
    assertEquals("Stop", Win32DisabledButton.label("&Stop"));
    assertEquals("Restore Run", Win32DisabledButton.label("Restore &Run"));
    assertEquals("Find & Replace", Win32DisabledButton.label("Find && Replace"));
    assertEquals("Close", Win32DisabledButton.label("Close&"));
    assertEquals("", Win32DisabledButton.label(""));
  }
}
