package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.Shell;

/** Raise on win32, cocoa, GTK 4 and GTK 3 under Wayland: {@code forceActive}. */
final class NativeRaise implements WindowRaise {
  @Override
  public void raise(Shell shell) {
    shell.forceActive();
  }
}
