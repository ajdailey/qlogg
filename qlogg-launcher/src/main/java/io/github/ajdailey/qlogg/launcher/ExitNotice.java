package io.github.ajdailey.qlogg.launcher;

/** Shows the message of a run that quit for UI-thread failures once its windows have closed. */
interface ExitNotice {
  /**
   * Shows the message on the UI thread and returns when it is dismissed.
   *
   * @param text the message ({@link UiFailures#exitText})
   */
  void show(String text);
}
