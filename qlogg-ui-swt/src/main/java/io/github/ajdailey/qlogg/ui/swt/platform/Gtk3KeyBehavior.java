package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.Control;

/** Keys on GTK 3: SWT sends the keyboard {@code MenuDetect} from {@code popup-menu}. */
final class Gtk3KeyBehavior implements KeyBehavior {
  @Override
  public void hookMenuKey(Control control) {}
}
