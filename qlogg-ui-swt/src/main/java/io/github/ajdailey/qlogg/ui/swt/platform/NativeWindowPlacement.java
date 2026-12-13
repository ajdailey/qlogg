package io.github.ajdailey.qlogg.ui.swt.platform;

import java.util.List;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Shell;

/** cocoa: one placement from the computed trim. */
final class NativeWindowPlacement implements WindowPlacement {
  @Override
  public void place(Shell shell, Placer placer) {
    TrimPlacement.place(shell, placer, true);
  }

  @Override
  public void afterOpen(Shell shell, boolean maximized, Point size) {}

  @Override
  public void restore(Shell shell, Shell source) {
    shell.setBounds(source.getBounds());
  }

  @Override
  public void openInPlace(Shell shell, Shell source) {
    shell.open();
  }

  @Override
  public void restack(List<Shell> topFirst) {}

  @Override
  public void redrawFrame(Shell shell) {}
}
