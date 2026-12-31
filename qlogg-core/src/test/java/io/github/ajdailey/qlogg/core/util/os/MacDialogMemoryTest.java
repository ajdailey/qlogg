package io.github.ajdailey.qlogg.core.util.os;

import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/** The CoreFoundation calls link and run; a test process has no dialog folder. */
class MacDialogMemoryTest {
  @Test
  @EnabledOnOs(OS.MAC)
  void nothingIsRememberedAfterForgetting() throws IOException {
    MacDialogMemory.INSTANCE.forget();
    assertNull(MacDialogMemory.INSTANCE.remembered());
    MacDialogMemory.INSTANCE.forget();
    assertNull(MacDialogMemory.INSTANCE.remembered());
  }
}
