package io.github.ajdailey.qlogg.app.controller;

import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;

/**
 * The last-tab rule for a window that a tab move leaves without a tab, applied as closing that tab
 * would: with {@code tabs.closeWindowWithLastTab} on the window closes, else it stays open and
 * empty. Call on the UI thread.
 */
final class EmptiedWindow {
  private EmptiedWindow() {}

  /**
   * Opens the new window for a tab move. With no drop point, a move that closes the source opens it
   * at the source's bounds and maximized state; otherwise it opens at the drop point, or where the
   * window system places it.
   *
   * @return the window's controller, or null when none was created
   */
  static ApplicationController openFor(
      WindowSet set, ApplicationController source, WindowSet.Placement placement) {
    if (placement.x() == null
        && placement.y() == null
        && source.documents().size() == 1
        && set.settings().options().closeWindowWithLastTab()) {
      return set.openWindow(source.windowState());
    }
    return set.openWindow(
        new WindowGeometry.Request(placement.x(), placement.y(), null, null), false);
  }

  /**
   * Posts the last-tab rule for a source the move left without a tab, so it runs after the move
   * returns and the target shows the tab. The rule is skipped when the source has left the set, and
   * does nothing when a tab moved back in first.
   */
  static void moved(final WindowSet set, UiDispatcher ui, final ApplicationController source) {
    if (!source.documents().isEmpty()) {
      return;
    }
    ui.asyncExec(
        new Runnable() {
          @Override
          public void run() {
            if (set.windows().contains(source)) {
              source.lastTabMovedOut();
            }
          }
        });
  }
}
