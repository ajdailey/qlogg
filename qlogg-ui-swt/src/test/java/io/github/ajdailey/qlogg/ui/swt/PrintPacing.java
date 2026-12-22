package io.github.ajdailey.qlogg.ui.swt;

/**
 * Spaces the pixel reads of an {@link EventLoop#runUntil} condition at least 250 ms apart. On win32
 * a {@code Control.print} on every check keeps the message queue from emptying, and {@code
 * readAndDispatch} runs {@code asyncExec} runnables only on an empty queue. The first call is due.
 */
final class PrintPacing {
  private static final long INTERVAL_NANOS = 250_000_000L;

  private long next = System.nanoTime();

  /**
   * Reports whether a read is due, and when it is, starts the next interval.
   *
   * @return true when the condition may print now
   */
  boolean due() {
    long now = System.nanoTime();
    if (now - next < 0) {
      return false;
    }
    next = now + INTERVAL_NANOS;
    return true;
  }
}
