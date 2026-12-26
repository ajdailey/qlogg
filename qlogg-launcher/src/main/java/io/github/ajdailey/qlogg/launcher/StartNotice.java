package io.github.ajdailey.qlogg.launcher;

/** Shows the reason a launch ends before any window opens. */
interface StartNotice {
  /**
   * Shows the message and returns when it is dismissed, or at once when it is not shown.
   *
   * @param text the message
   */
  void show(String text);
}
