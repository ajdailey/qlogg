package io.github.ajdailey.qlogg.ui.swt.platform;

import java.util.List;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Shell;

/**
 * GTK 4: the GTK 3 placement, and a maximize repeated after {@code open}, since GTK 4 drops one
 * requested before the shell maps.
 */
final class Gtk4WindowPlacement implements WindowPlacement {
  private final GtkWindowPlacement placement = new GtkWindowPlacement();

  @Override
  public void place(Shell shell, Placer placer) {
    placement.place(shell, placer);
  }

  @Override
  public void afterOpen(Shell shell, boolean maximized, Point size) {
    if (maximized && !shell.getMaximized()) {
      shell.setMaximized(true);
    }
  }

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
