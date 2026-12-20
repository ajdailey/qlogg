package io.github.ajdailey.qlogg.app.view;

/** User-visible notices. Called on the UI thread. */
public interface NotificationService {
  /**
   * Shows an error without waiting for the user to dismiss it.
   *
   * @param title the window title
   * @param message one line; never a stack trace
   */
  void showError(String title, String message);

  /**
   * Shows a message without waiting for the user to dismiss it.
   *
   * @param title the window title
   * @param message one line
   */
  void showInfo(String title, String message);

  /**
   * Shows the result of the user's own action in the status bar for a few seconds, at once ({@link
   * NoticeQueue#showNow}).
   *
   * @param message one line, such as {@code Reached end of file, no occurrence found}
   */
  void showNotice(String message);

  /**
   * Shows a notice no user action asked for, such as a startup or file-change report, in the status
   * bar for a few seconds after the notices before it ({@link NoticeQueue#add}).
   *
   * @param message one line
   */
  void queueNotice(String message);

  /**
   * Ends a notice: it leaves the status bar when showing, or the queue when waiting ({@link
   * NoticeQueue#end}). Does nothing when it is neither.
   *
   * @param message the notice as shown
   */
  void endNotice(String message);
}
