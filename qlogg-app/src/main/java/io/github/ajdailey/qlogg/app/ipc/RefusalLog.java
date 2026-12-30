package io.github.ajdailey.qlogg.app.ipc;

import java.time.Duration;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs peers that did not prove the token: one WARN per {@link #QUIET}, which counts the refusals
 * since the one before it, and DEBUG for the rest. Any local process can connect, so a WARN per
 * refusal lets one fill the log. Thread-safe.
 */
final class RefusalLog {
  /** Shortest time between two WARN lines. */
  static final Duration QUIET = Duration.ofMinutes(1);

  private static final Logger LOG = LoggerFactory.getLogger(RefusalLog.class);

  private final ReentrantLock lock = new ReentrantLock();
  private boolean warned;
  private long lastWarning;
  private long unreported;

  /**
   * Logs one refusal.
   *
   * @param now {@link System#nanoTime}
   */
  void refused(long now) {
    lock.lock();
    try {
      if (warned && now - lastWarning < QUIET.toNanos()) {
        unreported++;
        LOG.debug("Handoff refused: the peer did not prove the token");
        return;
      }
      LOG.warn(
          "Handoff refused: the peer did not prove the token; {} more since the last warning",
          unreported);
      warned = true;
      lastWarning = now;
      unreported = 0;
    } finally {
      lock.unlock();
    }
  }
}
