package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.accessibility.AccessibleListener;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.widgets.Control;

/** win32 and GTK: screen readers read the accessible name, so nothing is added. */
final class NativeAccessibleLabels implements AccessibleLabels {
  @Override
  public void describe(Control control, AccessibleListener description) {}

  @Override
  public void openMenuOnAction(Control control) {}

  @Override
  public void openTabMenuOnAction(CTabFolder folder) {}
}
