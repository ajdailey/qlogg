package io.github.ajdailey.qlogg.core.concurrent;

import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Counts the files being opened over all windows, for {@link OpenTurns}. Blocked opens hold
 * platform threads the JDK has at most 256 of, so at most {@link OpenTurns#MAX_ALL} run at once.
 * Thread-safe.
 */
public final class OpenSlots {
  private final ReentrantLock lock = new ReentrantLock();
  private final Condition changed = lock.newCondition();
  private int running;
  private int silent;

  /** Creates the count of one program. */
  public OpenSlots() {}

  /**
   * Takes a place for one file. With every place taken it waits until an open ends or is given up,
   * which each one is after {@link OpenTurns#PATIENCE}.
   *
   * @param most the unanswered files past which the file gets no place
   * @return false when it got none
   * @throws InterruptedException when the program ends
   */
  boolean enter(int most) throws InterruptedException {
    lock.lockInterruptibly();
    try {
      while (silent < most && running >= OpenTurns.MAX_ALL) {
        changed.await();
      }
      if (silent >= most) {
        return false;
      }
      running++;
      return true;
    } finally {
      lock.unlock();
    }
  }

  /** Counts a running open as unanswered. */
  void silent() {
    change(0, 1);
  }

  /** Gives a place back. */
  void leave(boolean wasSilent) {
    change(-1, wasSilent ? -1 : 0);
  }

  private void change(int opens, int unanswered) {
    lock.lock();
    try {
      running += opens;
      silent += unanswered;
      changed.signalAll();
    } finally {
      lock.unlock();
    }
  }

  /**
   * Returns the count of files that have not answered.
   *
   * @return at least 0
   */
  public int unanswered() {
    lock.lock();
    try {
      return silent;
    } finally {
      lock.unlock();
    }
  }
}
