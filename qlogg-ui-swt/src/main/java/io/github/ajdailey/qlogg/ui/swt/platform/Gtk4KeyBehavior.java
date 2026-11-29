package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Menu;

/**
 * Keys on GTK 4: Shift+F10 opens a context menu, which SWT connects only on GTK 3 ({@code
 * popup-menu}).
 */
final class Gtk4KeyBehavior implements KeyBehavior {
  @Override
  public void hookMenuKey(final Control control) {
    control.addListener(
        SWT.KeyDown,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (!event.doit
                || event.keyCode != SWT.F10
                || (event.stateMask & SWT.MODIFIER_MASK) != SWT.SHIFT) {
              return;
            }
            event.doit = false;
            Point at = control.toDisplay(0, 0);
            Event detect = new Event();
            detect.x = at.x;
            detect.y = at.y;
            detect.detail = SWT.MENU_KEYBOARD;
            control.notifyListeners(SWT.MenuDetect, detect);
            if (control.isDisposed() || !detect.doit) {
              return;
            }
            Menu menu = control.getMenu();
            if (menu != null && !menu.isDisposed()) {
              menu.setLocation(detect.x, detect.y);
              menu.setVisible(true);
            }
          }
        });
  }
}
