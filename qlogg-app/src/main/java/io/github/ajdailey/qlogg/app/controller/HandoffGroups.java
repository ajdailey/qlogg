package io.github.ajdailey.qlogg.app.controller;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Groups the handoffs a running instance receives: they collect until {@link #QUIET_MILLIS} pass
 * with no new one and open as one request, their files in arrival order, so the request selects
 * only the last arrival's last file. Confined to the UI thread.
 *
 * <p>A handoff whose {@code -f} or target window differs from the group's closes the group. Each
 * file keeps its {@code +line:N} and {@code --rotated}. A closed request waits in the {@link Hold},
 * one at a time in arrival order, then goes to the opener. {@link #stop} drops every handoff not
 * yet opened with a WARN.
 */
public final class HandoffGroups {
  /** Quiet time after the last handoff that closes a group. */
  static final int QUIET_MILLIS = 200;

  /** Holds a closed request until it may open, such as while a modal dialog shows. */
  public interface Hold {
    /**
     * Runs a task once nothing holds it; on the UI thread.
     *
     * @param task the task
     */
    void whenClear(Runnable task);
  }

  /** A hold that runs each task at once. */
  static final Hold NONE =
      new Hold() {
        @Override
        public void whenClear(Runnable task) {
          task.run();
        }
      };

  /** Opens one closed request. */
  interface Opener {
    /**
     * Opens a request.
     *
     * @param files the files of every handoff in the group, in arrival order
     * @param follow {@code -f} of the group
     */
    void open(List<FileRequest> files, boolean follow);
  }

  private static final Logger LOG = LoggerFactory.getLogger(HandoffGroups.class);

  /** A closed group: each handoff's files, kept apart for the WARN of a dropped one. */
  private record Closed(List<List<FileRequest>> handoffs, boolean follow) {
    List<FileRequest> files() {
      List<FileRequest> files = new ArrayList<FileRequest>();
      for (List<FileRequest> handoff : handoffs) {
        files.addAll(handoff);
      }
      return files;
    }
  }

  private final UiDispatcher ui;
  private final Opener opener;
  private final List<List<FileRequest>> group = new ArrayList<List<FileRequest>>();
  private final Deque<Closed> ready = new ArrayDeque<Closed>();
  private Hold hold = NONE;
  private boolean follow;
  private Object target;
  private Closed held;
  private boolean stopped;

  private final Runnable quiet =
      new Runnable() {
        @Override
        public void run() {
          close();
        }
      };

  /**
   * Creates the grouping.
   *
   * @param ui arms the quiet timer
   * @param opener opens each closed request
   */
  HandoffGroups(UiDispatcher ui, Opener opener) {
    this.ui = ui;
    this.opener = opener;
  }

  /**
   * Sets the hold closed requests wait in.
   *
   * @param hold the hold
   */
  void setHold(Hold hold) {
    this.hold = hold;
  }

  /**
   * Adds a handoff.
   *
   * @param files its files
   * @param follow its {@code -f}
   * @param window the window it would open in now, compared by identity, or null
   */
  void add(List<FileRequest> files, boolean follow, Object window) {
    if (LOG.isDebugEnabled()) {
      LOG.debug("Handoff received: {} files", files.size());
    }
    if (stopped) {
      WindowSet.logDropped(files);
      return;
    }
    if (!group.isEmpty() && (follow != this.follow || window != target)) {
      close();
    }
    group.add(files);
    this.follow = follow;
    target = window;
    ui.cancelTimer(quiet);
    ui.timerExec(QUIET_MILLIS, quiet);
  }

  /** Drops the handoffs not yet opened, each with a WARN; the quit has begun. */
  void stop() {
    stopped = true;
    ui.cancelTimer(quiet);
    for (List<FileRequest> files : group) {
      WindowSet.logDropped(files);
    }
    group.clear();
    if (held != null) {
      dropped(held);
      held = null;
    }
    for (Closed closed : ready) {
      dropped(closed);
    }
    ready.clear();
  }

  private static void dropped(Closed closed) {
    for (List<FileRequest> files : closed.handoffs()) {
      WindowSet.logDropped(files);
    }
  }

  private void close() {
    ui.cancelTimer(quiet);
    if (group.isEmpty()) {
      return;
    }
    Closed closed = new Closed(new ArrayList<List<FileRequest>>(group), follow);
    group.clear();
    target = null;
    ready.add(closed);
    next();
  }

  private void next() {
    if (held != null || ready.isEmpty()) {
      return;
    }
    final Closed closed = ready.poll();
    held = closed;
    hold.whenClear(
        new Runnable() {
          @Override
          public void run() {
            if (held != closed) {
              return;
            }
            held = null;
            List<FileRequest> files = closed.files();
            if (LOG.isDebugEnabled()) {
              LOG.debug(
                  "Handed request opens: {} files from {} handoffs",
                  files.size(),
                  closed.handoffs().size());
            }
            opener.open(files, closed.follow());
            next();
          }
        });
  }
}
