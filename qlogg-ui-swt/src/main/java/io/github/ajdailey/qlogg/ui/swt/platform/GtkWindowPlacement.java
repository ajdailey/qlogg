package io.github.ajdailey.qlogg.ui.swt.platform;

import java.util.List;
import org.eclipse.swt.widgets.Shell;

/** GTK 3: one placement from the computed trim, with no location under Wayland. */
final class GtkWindowPlacement implements WindowPlacement {
  @Override
  public void place(Shell shell, Placer placer) {
    TrimPlacement.place(
        shell, placer, !"wayland".equals(System.getProperty(PlatformTraits.GDK_BACKEND)));
  }

  @Override
  public void afterOpen(Shell shell, boolean maximized) {}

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
