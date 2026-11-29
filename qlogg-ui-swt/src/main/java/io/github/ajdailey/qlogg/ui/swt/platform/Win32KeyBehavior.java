package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.Control;

/** Keys on win32: SWT sends the keyboard {@code MenuDetect}. */
final class Win32KeyBehavior implements KeyBehavior {
  @Override
  public void hookMenuKey(Control control) {}
}
