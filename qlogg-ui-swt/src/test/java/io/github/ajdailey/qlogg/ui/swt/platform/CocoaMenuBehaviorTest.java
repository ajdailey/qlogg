package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.ajdailey.qlogg.app.i18n.UiText;
import org.eclipse.swt.accessibility.AccessibleActionEvent;
import org.eclipse.swt.accessibility.AccessibleActionListener;
import org.eclipse.swt.graphics.Point;
import org.junit.jupiter.api.Test;

/**
 * {@link CocoaMenuBehavior}'s rise per macOS version and {@link CocoaAccessibleLabels}'s show-menu
 * action, on any host.
 */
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

  @Test
  void theShowMenuActionIsTheOnlyActionAndIsDescribed() {
    AccessibleActionListener action = CocoaAccessibleLabels.showMenu(null);
    AccessibleActionEvent event = new AccessibleActionEvent(new Object());
    action.getActionCount(event);
    assertEquals(1, event.count);
    event.index = 0;
    action.getName(event);
    assertEquals(CocoaAccessibleLabels.SHOW_MENU, event.result);
    event.result = null;
    action.getDescription(event);
    assertEquals(UiText.ACCESSIBLE_SHOW_MENU.text(), event.result);
  }
}
