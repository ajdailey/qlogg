package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.ajdailey.qlogg.app.log.EventLoopWatchdog;
import org.junit.jupiter.api.Test;

class NativeDialogsTest {
  /**
   * The watchdog finds a dialog's own stall by this name, and the app module cannot see the class.
   */
  @Test
  void theWatchdogNamesThisClass() {
    assertEquals(NativeDialogs.class.getName(), EventLoopWatchdog.NATIVE_DIALOGS);
  }
}
