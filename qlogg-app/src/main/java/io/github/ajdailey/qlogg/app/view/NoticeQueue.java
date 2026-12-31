package io.github.ajdailey.qlogg.app.view;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * A window's status bar notices: one shows at a time for {@link #SHOW_MILLIS}, then the next in
 * arrival order. {@link #showNow} shows a notice at once: a queued notice it replaces goes back to
 * the front of the waiting ones and shows for its full time later, and a {@code showNow} notice it
 * replaces is dropped. A notice equal to the one showing or one waiting is not added again; when it
 * repeats the one showing and none waits, that one's time restarts. At most {@link #MAX_WAITING}
 * wait: a queued notice past the bound drops the oldest waiting one, and a notice put back past it
 * drops the newest. Timed through the {@link UiDispatcher}; confined to the UI thread.
 */
public final class NoticeQueue {
  /** How long each notice shows. */
  public static final int SHOW_MILLIS = 8000;

  /** The most notices waiting behind the one showing. */
  public static final int MAX_WAITING = 8;

  /** Shows the current notice. */
  public interface Line {
    /**
     * Shows a notice, replacing the one shown.
     *
     * @param text the notice, or empty to clear the line
     */
    void show(String text);
  }

  private final UiDispatcher ui;
  private final int millis;
  private final Deque<String> waiting = new ArrayDeque<String>();
  private final Runnable ended =
      new Runnable() {
        @Override
        public void run() {
          next();
        }
      };
  private Line line;
  private String showing;
  private String resting = "";
  private boolean shownNow;

  /**
   * Creates an empty queue showing each notice for {@link #SHOW_MILLIS}.
   *
   * @param ui the UI-thread dispatcher
   * @param line shows the notices
   */
  public NoticeQueue(UiDispatcher ui, Line line) {
    this(ui, line, SHOW_MILLIS);
  }

  /**
   * Creates an empty queue.
   *
   * @param ui the UI-thread dispatcher
   * @param line shows the notices
   * @param millis how long each notice shows
   */
  public NoticeQueue(UiDispatcher ui, Line line, int millis) {
    this.ui = ui;
    this.line = line;
    this.millis = millis;
  }

  /**
   * Shows a notice now when none shows, or after the ones before it. An empty or null notice is
   * ignored.
   *
   * @param text one line
   */
  public void add(String text) {
    if (text == null || text.isEmpty() || waiting.contains(text)) {
      return;
    }
    if (showing == null) {
      show(text, false);
    } else if (showing.equals(text)) {
      if (waiting.isEmpty()) {
        ui.cancelTimer(ended);
        ui.timerExec(millis, ended);
      }
    } else {
      if (waiting.size() == MAX_WAITING) {
        waiting.removeFirst();
      }
      waiting.addLast(text);
    }
  }

  /**
   * Shows a notice at once, in place of the one showing. An empty or null notice is ignored.
   *
   * @param text one line
   */
  public void showNow(String text) {
    if (text == null || text.isEmpty()) {
      return;
    }
    ui.cancelTimer(ended);
    if (text.equals(showing)) {
      shownNow = true;
      ui.timerExec(millis, ended);
      return;
    }
    waiting.remove(text);
    if (showing != null && !shownNow) {
      if (waiting.size() == MAX_WAITING) {
        waiting.removeLast();
      }
      waiting.addFirst(showing);
    }
    show(text, true);
  }

  /**
   * Ends a notice: a waiting one is removed, and the one showing gives way to the next.
   *
   * @param text the notice
   */
  public void end(String text) {
    if (text != null && text.equals(showing)) {
      ui.cancelTimer(ended);
      next();
    } else {
      waiting.remove(text);
    }
  }

  /**
   * Sets the text the line shows while no notice does, for a state that lasts.
   *
   * @param text one line, or empty for none
   */
  public void rest(String text) {
    resting = text;
    if (showing == null) {
      line.show(resting);
    }
  }

  /** Removes every notice; the line shows the resting text. */
  public void clear() {
    if (showing != null) {
      ui.cancelTimer(ended);
      showing = null;
      line.show(resting);
    }
    waiting.clear();
  }

  /**
   * Shows the notices on another line from now on, the one showing at once with the time it has
   * left.
   *
   * @param next the line
   */
  public void moveTo(Line next) {
    line = next;
    line.show(showing == null ? resting : showing);
  }

  /**
   * Returns the notice showing.
   *
   * @return the notice, or null when none shows
   */
  public String showing() {
    return showing;
  }

  /**
   * Returns the notices waiting.
   *
   * @return in the order they show
   */
  public List<String> waiting() {
    return new ArrayList<String>(waiting);
  }

  private void next() {
    String text = waiting.pollFirst();
    if (text == null) {
      showing = null;
      line.show(resting);
    } else {
      show(text, false);
    }
  }

  private void show(String text, boolean now) {
    showing = text;
    shownNow = now;
    line.show(text);
    ui.timerExec(millis, ended);
  }
}
