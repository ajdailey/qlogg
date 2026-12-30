package io.github.ajdailey.qlogg.app.ipc;

import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs connections ended before they proved the token: one WARN per {@link QuietTime#QUIET}, which
 * counts them since the one before it, and DEBUG for the rest. Any local process can connect, so a
 * WARN per connection lets one fill the log. Thread-safe.
 */
final class RefusalLog {
  private static final Logger LOG = LoggerFactory.getLogger(RefusalLog.class);

  private final ReentrantLock lock = new ReentrantLock();
  private final QuietTime quiet = new QuietTime();
  private long refused;
  private long displaced;

  /**
   * Logs a peer whose proof of the token was wrong.
   *
   * @param now {@link System#nanoTime}
   */
  void refused(long now) {
    lock.lock();
    try {
      refused++;
      LOG.debug("Handoff refused: the peer did not prove the token");
      warn(now);
    } finally {
      lock.unlock();
    }
  }

  /**
   * Logs a connection closed to give its place to a newer one.
   *
   * @param now {@link System#nanoTime}
   */
  void displaced(long now) {
    lock.lock();
    try {
      displaced++;
      LOG.debug("Handoff connection closed to give its place to a newer one");
      warn(now);
    } finally {
      lock.unlock();
    }
  }

  /** Writes the WARN when it is due; holds the lock. */
  private void warn(long now) {
    if (quiet.due(now)) {
      LOG.warn(
          "Handoff connections ended without proof of the token since the last warning:"
              + " {} refused, {} closed for a newer one",
          refused,
          displaced);
      refused = 0;
      displaced = 0;
    }
  }
}
