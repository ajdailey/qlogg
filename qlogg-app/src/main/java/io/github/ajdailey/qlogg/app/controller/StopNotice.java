package io.github.ajdailey.qlogg.app.controller;

import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.view.NotificationService;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A file tab's "Loading stopped at" notice. It shows at the first flush after the stopped pass
 * ends, with the line count of the final index: the pass publishes the lines appended since its
 * last snapshot when it ends, so a count read at the stop can be up to one publish interval short.
 * A tab that replaces a stopped tab ends that tab's notice once its own load completes. Confined to
 * the UI thread, except {@link #loaded}.
 */
final class StopNotice {
  private final NotificationService notifications;
  private final AtomicBoolean loaded = new AtomicBoolean();
  private boolean due;
  private String shown;
  private String replaced;

  StopNotice(NotificationService notifications) {
    this.notifications = notifications;
  }

  /** Shows the notice at the first flush that finds indexing ended. */
  void stopped() {
    due = true;
  }

  /** Records a completed indexing pass. Called on any thread. */
  void loaded() {
    loaded.set(true);
  }

  /**
   * Ends a notice at the first flush after a completed pass.
   *
   * @param notice the replaced tab's notice, or null
   */
  void replaces(String notice) {
    replaced = notice;
  }

  /**
   * Returns the notice shown.
   *
   * @return the notice, or null when loading was not stopped during a pass
   */
  String shown() {
    return shown;
  }

  /**
   * Shows or ends a notice once indexing allows it.
   *
   * @param indexing true while a pass runs
   * @param lineCount the indexed lines, read after {@code indexing}
   */
  void flushed(boolean indexing, long lineCount) {
    if (due && !indexing) {
      due = false;
      shown = UiText.NOTICE_LOADING_STOPPED.format(lineCount);
      notifications.showNotice(shown);
    }
    if (replaced != null && loaded.get()) {
      notifications.endNotice(replaced);
      replaced = null;
    }
  }
}
