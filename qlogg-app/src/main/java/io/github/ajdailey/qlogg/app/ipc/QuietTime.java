package io.github.ajdailey.qlogg.app.ipc;

import java.time.Duration;

/** Tells when a repeated WARN is due: at most one per {@link #QUIET}. Not thread-safe. */
final class QuietTime {
  /** Shortest time between two WARN lines. */
  static final Duration QUIET = Duration.ofMinutes(1);

  private boolean warned;
  private long last;

  /**
   * Reports whether a WARN is due, and starts the quiet time when it is.
   *
   * @param now {@link System#nanoTime}
   * @return false within {@link #QUIET} of the last true answer
   */
  boolean due(long now) {
    if (warned && now - last < QUIET.toNanos()) {
      return false;
    }
    warned = true;
    last = now;
    return true;
  }
}
