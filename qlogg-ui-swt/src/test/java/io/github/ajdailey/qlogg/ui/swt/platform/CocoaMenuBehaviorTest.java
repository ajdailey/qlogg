package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.eclipse.swt.graphics.Point;
import org.junit.jupiter.api.Test;

/** {@link CocoaMenuBehavior}'s rise per macOS version, on any host. */
class CocoaMenuBehaviorTest {
  @Test
  void theRiseIsSixThroughMacOs15AndOneFrom26() {
    assertEquals(6, CocoaMenuBehavior.riseFor(10));
    assertEquals(6, CocoaMenuBehavior.riseFor(14));
    assertEquals(6, CocoaMenuBehavior.riseFor(15));
    assertEquals(1, CocoaMenuBehavior.riseFor(16));
    assertEquals(1, CocoaMenuBehavior.riseFor(26));
    assertEquals(1, CocoaMenuBehavior.riseFor(27));
    assertEquals(1, CocoaMenuBehavior.riseFor(0));
  }

  @Test
  void aPopUpPointMovesDownByTheRise() {
    assertEquals(
        new Point(40, 70 + CocoaMenuBehavior.POPUP_RISE),
        new CocoaMenuBehavior().popupLocation(new Point(40, 70)));
  }
}
