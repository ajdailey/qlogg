package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;

/**
 * Gives a shell that opened maximized its placed size at its first unmaximize. GTK 3 under Wayland
 * restores a shell maximized before it maps at the placed size plus the client-side decoration's
 * shadow (52 px each way under the Yaru theme), so every session that opens maximized saves a
 * larger window.
 */
final class UnmaximizedSize {
  private UnmaximizedSize() {}

  /**
   * Sets the shell's size once, on the first resize that leaves the maximized state, outside
   * minimized and full screen. A resize before the shell is seen maximized changes nothing.
   *
   * @param shell the opened shell
   * @param size the shell's size read before {@code open}
   */
  static void keep(final Shell shell, final Point size) {
    final boolean[] seen = {shell.getMaximized()};
    shell.addListener(
        SWT.Resize,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (shell.getMinimized() || shell.getFullScreen()) {
              return;
            }
            if (shell.getMaximized()) {
              seen[0] = true;
              return;
            }
            if (!seen[0]) {
              return;
            }
            shell.removeListener(SWT.Resize, this);
            if (!shell.getSize().equals(size)) {
              shell.setSize(size);
            }
          }
        });
  }
}
