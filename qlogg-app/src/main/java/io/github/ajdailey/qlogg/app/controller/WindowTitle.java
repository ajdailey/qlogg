package io.github.ajdailey.qlogg.app.controller;

import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.view.DocumentViewListener;
import io.github.ajdailey.qlogg.app.view.DocumentViewState;
import io.github.ajdailey.qlogg.app.view.MainView;

/**
 * Writes the window title for the shown tab, and again when that tab's own title changes, as a
 * rotated set's does when it takes in a new file. From a session restore that holds files named at
 * the launch until their open ends, writes are skipped, so the title names no tab before the
 * launch's final one; {@link #catchUp} after {@link #release} writes the skipped title. Used on the
 * UI thread.
 */
final class WindowTitle {
  private final MainView view;
  private boolean held;
  private boolean stale;
  private DocumentController named;
  private String name;

  /** Listens to {@link #named} only. */
  private final DocumentViewListener renames =
      new DocumentViewListener() {
        @Override
        public void stateChanged(DocumentViewState state) {
          if (!state.title().equals(name)) {
            show(named);
          }
        }

        @Override
        public void contentChanged() {
          // The title does not depend on the lines.
        }
      };

  WindowTitle(MainView view) {
    this.view = view;
  }

  /** Skips writes until {@link #release}. */
  void hold() {
    held = true;
  }

  /** Ends the hold; the title stays as it is until the next {@link #show} or {@link #catchUp}. */
  void release() {
    held = false;
  }

  /**
   * Names the shown tab, or shows the plain title.
   *
   * @param shown the shown tab, or null
   */
  void show(DocumentController shown) {
    listenTo(shown);
    if (held) {
      stale = true;
      return;
    }
    stale = false;
    view.setTitle(
        shown == null ? UiText.WINDOW_TITLE.text() : UiText.WINDOW_TITLE_FILE.format(name));
  }

  private void listenTo(DocumentController shown) {
    if (named != shown) {
      if (named != null) {
        named.removeListener(renames);
      }
      if (shown != null) {
        shown.addListener(renames);
      }
      named = shown;
    }
    name = shown == null ? null : shown.state().title();
  }

  /**
   * Writes a title the hold skipped; does nothing when none was skipped or the hold is on.
   *
   * @param shown the shown tab, or null
   */
  void catchUp(DocumentController shown) {
    if (stale && !held) {
      show(shown);
    }
  }
}
