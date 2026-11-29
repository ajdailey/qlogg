package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.Control;

/** Keys on cocoa: no key opens a context menu. */
final class CocoaKeyBehavior implements KeyBehavior {
  @Override
  public void hookMenuKey(Control control) {}
}
