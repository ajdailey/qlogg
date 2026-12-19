package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.app.config.ErrorExitMarker;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.core.text.LogText;
import java.nio.file.Path;
import java.time.Instant;
import java.util.function.LongSupplier;
import org.eclipse.swt.SWTError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Display's runtime-exception and error handlers. Each failure of a listener, {@code asyncExec}
 * or timer task on the UI thread is logged at ERROR with its stack. A runtime exception or an
 * {@link SWTError} lets the event loop continue; one with a stack frame in {@value
 * #BROWSER_PACKAGE}, in the failure or a cause, also goes to the {@link BrowserFailures}. More than
 * {@link #LIMIT} of them within {@link #WINDOW_NANOS}, or any other {@link Error}, quits: the
 * failure's stack goes to a {@link CrashLog} file and the {@link ErrorExitMarker} records the file,
 * both on the UI thread, then the quit runs once (the session is saved) and {@link #failed} turns
 * true. A failed crash-file write logs a WARN and the quit still runs. A quit that throws is logged
 * at ERROR and makes {@link #quitFailed} true, so the event loop ends without it. Confined to the
 * UI thread.
 */
final class UiFailures {
  /** Failures tolerated within {@link #WINDOW_NANOS}. */
  static final int LIMIT = 10;

  /** One second. */
  static final long WINDOW_NANOS = 1_000_000_000L;

  /** The package prefix of a browser failure's stack frame. */
  static final String BROWSER_PACKAGE = "org.eclipse.swt.browser.";

  /** Causes followed when looking for a browser frame. */
  private static final int MAX_CAUSES = 16;

  private static final Logger LOG = LoggerFactory.getLogger(UiFailures.class);

  /** Receives a browser failure the event loop survives. Called on the UI thread. */
  interface BrowserFailures {
    /**
     * Closes every open user guide window and shows the guide through its fallback.
     *
     * @param reason the failure, one line
     */
    void fail(String reason);
  }

  private final LongSupplier clock;
  private final Runnable quit;
  private final ErrorExitMarker marker;
  private final CrashLog crashLog;
  private final BrowserFailures browser;
  // The last LIMIT failure times, oldest at next once full.
  private final long[] times = new long[LIMIT];
  private int count;
  private int next;
  private boolean failed;
  private boolean quitFailed;
  private Throwable cause;
  private Path crashFile;

  /**
   * Creates the handlers.
   *
   * @param clock nanosecond time, as {@link System#nanoTime}
   * @param quit the normal quit path; must return without waiting
   * @param marker written before the quit
   * @param crashLog written before the marker
   * @param browser receives browser failures
   */
  UiFailures(
      LongSupplier clock,
      Runnable quit,
      ErrorExitMarker marker,
      CrashLog crashLog,
      BrowserFailures browser) {
    this.clock = clock;
    this.quit = quit;
    this.marker = marker;
    this.crashLog = crashLog;
    this.browser = browser;
  }

  /**
   * Handles a runtime exception from a UI-thread task.
   *
   * @param failure the exception
   */
  void runtime(RuntimeException failure) {
    survive(failure);
  }

  /**
   * Handles an error from a UI-thread task: an {@link SWTError} as {@link #runtime}, any other
   * error by quitting.
   *
   * @param failure the error
   */
  void error(Error failure) {
    if (failure instanceof SWTError) {
      survive(failure);
      return;
    }
    LOG.error(
        failed ? "UI task failed with an error" : "UI task failed with an error; quitting",
        failure);
    quit(failure);
  }

  private void survive(Throwable failure) {
    LOG.error("UI task failed", failure);
    if (fromBrowser(failure) && !failed) {
      try {
        browser.fail(LogText.oneLine(failure.getMessage()));
      } catch (Exception e) {
        LOG.error("Closing the user guide window failed", e);
      }
    }
    long now = clock.getAsLong();
    boolean over = count == LIMIT && now - times[next] <= WINDOW_NANOS;
    times[next] = now;
    next = (next + 1) % LIMIT;
    count = Math.min(count + 1, LIMIT);
    if (over && !failed) {
      LOG.error("More than {} UI task failures within 1 s; quitting", LIMIT);
      quit(failure);
    }
  }

  /**
   * Reports whether a failure or one of its causes has a stack frame in {@value #BROWSER_PACKAGE}.
   *
   * @param failure the failure
   * @return true for a browser failure
   */
  static boolean fromBrowser(Throwable failure) {
    Throwable current = failure;
    for (int i = 0; current != null && i < MAX_CAUSES; i++) {
      for (StackTraceElement frame : current.getStackTrace()) {
        if (frame.getClassName().startsWith(BROWSER_PACKAGE)) {
          return true;
        }
      }
      current = current.getCause() == current ? null : current.getCause();
    }
    return false;
  }

  /**
   * Returns whether the failures ran the quit.
   *
   * @return true once the quit ran from here
   */
  boolean failed() {
    return failed;
  }

  /**
   * Returns whether the quit the failures ran threw.
   *
   * @return true once the quit threw; the event loop then ends
   */
  boolean quitFailed() {
    return quitFailed;
  }

  /**
   * Returns the crash file the quit wrote.
   *
   * @return the file, or null before the quit or when the write failed
   */
  Path crashFile() {
    return crashFile;
  }

  /**
   * Returns the exit notice's text: the failure that quit, one line, and the crash file.
   *
   * @return the text, or null before the quit
   */
  String exitText() {
    if (cause == null) {
      return null;
    }
    String error = LogText.oneLine(cause);
    return crashFile == null
        ? UiText.ERROR_EXIT_BOX_NO_FILE.format(error)
        : UiText.ERROR_EXIT_BOX.format(error, crashFile);
  }

  private void quit(Throwable failure) {
    if (failed) {
      return;
    }
    failed = true;
    cause = failure;
    try {
      crashFile = crashLog.write(failure, Instant.now(), ProcessHandle.current().pid());
      LOG.info("Crash file written: {}", LogText.oneLine(crashFile));
    } catch (Exception | Error e) {
      LOG.warn(
          "Crash file not written: {}",
          LogText.oneLine(e.getClass().getSimpleName() + ": " + e.getMessage()));
    }
    marker.write(crashFile == null ? null : String.valueOf(crashFile.getFileName()));
    try {
      quit.run();
    } catch (RuntimeException | Error e) {
      quitFailed = true;
      LOG.error("Quit after a UI failure failed; ending the event loop", e);
    }
  }
}
