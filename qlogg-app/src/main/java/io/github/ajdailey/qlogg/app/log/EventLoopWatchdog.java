package io.github.ajdailey.qlogg.app.log;

import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Detects UI-thread stalls. A {@code qlogg-watchdog-} thread posts a runnable through the {@link
 * UiDispatcher} every {@code intervalMillis}; when it has not run after {@code boundMillis}, the
 * watchdog takes the UI thread's stack and reports the stall, then reports the total delay once the
 * runnable runs. A stall whose runnable was posted before {@link #windowOpened} is reported as a
 * startup stall, though the bound passes after it. It never interrupts the UI thread. The thread
 * ends at {@link #stop} or when the workers close.
 */
public final class EventLoopWatchdog {
  /** Interval between probes. */
  public static final long INTERVAL_MILLIS = 250;

  /** Dispatch delay reported as a stall. */
  public static final long BOUND_MILLIS = 100;

  /** The view class that opens every native dialog; its test in the view module pins the name. */
  public static final String NATIVE_DIALOGS = "io.github.ajdailey.qlogg.ui.swt.NativeDialogs";

  private static final String OWN_CODE = "io.github.ajdailey.qlogg.";

  private static final Logger LOG = LoggerFactory.getLogger(EventLoopWatchdog.class);

  /** Receives stalls on the watchdog thread. */
  public interface StallListener {
    /**
     * A probe waited past the bound.
     *
     * @param millis the wait so far
     * @param uiStack the UI thread's stack when the bound passed
     * @param startup true when the probe was posted before {@link #windowOpened}
     */
    void stalled(long millis, StackTraceElement[] uiStack, boolean startup);

    /**
     * The stalled probe ran.
     *
     * @param millis its whole dispatch delay
     */
    void recovered(long millis);
  }

  /**
   * Logs a stall with the UI thread's stack, at WARN or, for a startup stall and one {@link
   * #inNativeDialog}, at INFO; logs the recovery at INFO.
   */
  public static final StallListener LOGGING =
      new StallListener() {
        @Override
        public void stalled(long millis, StackTraceElement[] uiStack, boolean startup) {
          UiThreadStack stack = new UiThreadStack();
          stack.setStackTrace(uiStack);
          if (startup) {
            LOG.info("UI thread stalled for {} ms before the main window opened", millis, stack);
          } else if (inNativeDialog(uiStack)) {
            LOG.info("UI thread stalled for {} ms in a native dialog", millis, stack);
          } else {
            LOG.warn("UI thread stalled for {} ms", millis, stack);
          }
        }

        @Override
        public void recovered(long millis) {
          LOG.info("UI thread responded after {} ms", millis);
        }
      };

  /**
   * Reports whether the watchdog's logger takes DEBUG, as {@code -d 2} and above set it, and as the
   * debug log file does while attached ({@code -l}, {@code log.file}).
   *
   * @return true when the watchdog should run
   */
  public static boolean enabled() {
    return LOG.isDebugEnabled();
  }

  /**
   * Reports whether the platform's own dialog code holds the UI thread, as while Windows builds a
   * file dialog: the innermost QLogg frame is {@link #NATIVE_DIALOGS}. A QLogg task that runs in
   * the dialog's event loop has its frames further in, so its stall is not one of the dialog.
   *
   * @param uiStack the UI thread's stack, innermost frame first
   * @return true for a stall of the dialog itself
   */
  static boolean inNativeDialog(StackTraceElement[] uiStack) {
    for (StackTraceElement frame : uiStack) {
      if (frame.getClassName().startsWith(OWN_CODE)) {
        return frame.getClassName().equals(NATIVE_DIALOGS);
      }
    }
    return false;
  }

  /** Carries the UI thread's stack into the log; not thrown. */
  private static final class UiThreadStack extends Exception {
    private static final long serialVersionUID = 1L;

    UiThreadStack() {
      super("UI thread stack", null, false, true);
    }
  }

  private final Workers workers;
  private final UiDispatcher ui;
  private final Thread uiThread;
  private final long intervalMillis;
  private final long boundMillis;
  private final StallListener listener;
  private final CountDownLatch stopped = new CountDownLatch(1);
  private volatile boolean windowOpen;

  /**
   * Creates the watchdog.
   *
   * @param workers runs the watchdog thread
   * @param ui posts the probes
   * @param uiThread the thread whose stack a stall reports
   * @param intervalMillis interval between probes
   * @param boundMillis dispatch delay reported as a stall
   * @param listener receives stalls
   */
  public EventLoopWatchdog(
      Workers workers,
      UiDispatcher ui,
      Thread uiThread,
      long intervalMillis,
      long boundMillis,
      StallListener listener) {
    this.workers = workers;
    this.ui = ui;
    this.uiThread = uiThread;
    this.intervalMillis = intervalMillis;
    this.boundMillis = boundMillis;
    this.listener = listener;
  }

  /**
   * Starts the watchdog thread.
   *
   * @return false when the workers are closed
   */
  public boolean start() {
    return workers.tryStart(
        Workers.Kind.WATCHDOG,
        new Runnable() {
          @Override
          public void run() {
            watch();
          }
        });
  }

  /**
   * Ends startup: stalls of probes posted later are reported with {@code startup} false. Callable
   * from any thread.
   */
  public void windowOpened() {
    windowOpen = true;
  }

  /** Ends the watchdog thread within one interval. */
  public void stop() {
    stopped.countDown();
  }

  private boolean running() {
    return stopped.getCount() > 0 && !workers.isClosed();
  }

  private void watch() {
    try {
      while (running()) {
        probe();
        if (stopped.await(intervalMillis, TimeUnit.MILLISECONDS)) {
          return;
        }
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void probe() throws InterruptedException {
    final CountDownLatch ran = new CountDownLatch(1);
    boolean startup = !windowOpen;
    long posted = System.nanoTime();
    ui.asyncExec(
        new Runnable() {
          @Override
          public void run() {
            ran.countDown();
          }
        });
    if (ran.await(boundMillis, TimeUnit.MILLISECONDS)) {
      return;
    }
    listener.stalled(elapsed(posted), uiThread.getStackTrace(), startup);
    while (running()) {
      if (ran.await(intervalMillis, TimeUnit.MILLISECONDS)) {
        listener.recovered(elapsed(posted));
        return;
      }
    }
  }

  private static long elapsed(long since) {
    return (System.nanoTime() - since) / 1_000_000L;
  }
}
