package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.ToolItem;

/** Native names on GTK 4, win32 and cocoa: SWT asks the Java listeners, so nothing is set. */
final class NoNativeNames implements NativeNames {
  @Override
  public void name(ToolItem item, String name) {}
}
