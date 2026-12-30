package io.github.ajdailey.qlogg.app.ipc;

import io.github.ajdailey.qlogg.core.text.LogText;
import java.io.IOException;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.SocketChannel;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Accepts connections, trying again after a pause when an accept fails. The first failure and then
 * at most one per {@link QuietTime#QUIET} logs a WARN, with the count since the one before it.
 */
final class AcceptRetry {
  /** Where the connections come from. */
  interface Acceptor {
    /**
     * Waits for the next connection.
     *
     * @return the connection
     * @throws ClosedChannelException when the listener is closed
     * @throws IOException when this accept failed and a later one can succeed
     */
    SocketChannel next() throws IOException;
  }

  /** The pause; short beside {@link InstanceClient#EXCHANGE_BOUND}, which a launch waits. */
  static final Duration PAUSE = Duration.ofMillis(250);

  private static final Logger LOG = LoggerFactory.getLogger(AcceptRetry.class);

  private final CountDownLatch stopped = new CountDownLatch(1);
  private final QuietTime quiet = new QuietTime();
  private final Duration pause;
  private long failures;

  /**
   * Creates the retry.
   *
   * @param pause the time between two accepts
   */
  AcceptRetry(Duration pause) {
    this.pause = pause;
  }

  /**
   * Takes the next connection, pausing after each failed accept. Call on the accept thread.
   *
   * @param acceptor the source of the connections
   * @return the connection; null when the listener is closed or {@link #stop} was called
   * @throws InterruptedException when interrupted while pausing
   */
  LineChannel next(Acceptor acceptor) throws InterruptedException {
    while (true) {
      try {
        return LineChannel.accepted(
            acceptor.next(), System.nanoTime() + InstanceServer.EXCHANGE_BOUND.toNanos());
      } catch (ClosedChannelException e) {
        return null;
      } catch (IOException e) {
        warn(e);
        if (stopped.await(pause.toNanos(), TimeUnit.NANOSECONDS)) {
          return null;
        }
      }
    }
  }

  private void warn(IOException failure) {
    failures++;
    if (quiet.due(System.nanoTime())) {
      LOG.warn(
          "Cannot accept a handoff, trying again: {}; {} failures since the last warning",
          LogText.oneLine(failure.getMessage()),
          failures);
      failures = 0;
    }
  }

  /** Ends the pause and every later one at once. Callable from any thread. */
  void stop() {
    stopped.countDown();
  }
}
