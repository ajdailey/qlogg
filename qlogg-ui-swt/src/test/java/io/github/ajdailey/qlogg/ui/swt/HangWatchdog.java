package io.github.ajdailey.qlogg.ui.swt;

import java.io.PrintStream;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Ends a test that hangs. A test that goes {@code qlogg.test.hangSeconds} (default 120) without
 * entering {@link EventLoop}, counted from its {@code @BeforeEach} through its {@code @AfterEach},
 * gets every thread's stack printed to stderr, and the test JVM halts with status 3 five seconds
 * later. A blocked native call never returns to {@code EventLoop}, so it reaches the bound; a long
 * test that keeps waiting through {@code EventLoop} on a slow host does not. The check runs on a
 * daemon timer thread, so it fires while the test thread, the main thread on macOS, is blocked in a
 * native call. Registered for every test in this module through {@code
 * META-INF/services/org.junit.jupiter.api.extension.Extension}.
 */
public final class HangWatchdog implements BeforeEachCallback, AfterEachCallback {
  private static final ExtensionContext.Namespace NAMESPACE =
      ExtensionContext.Namespace.create(HangWatchdog.class);
  private static final long GRACE_MILLIS = 5_000L;
  private static final long CHECK_MILLIS = 1_000L;
  private static final Timer TIMER = new Timer("ui-test-watchdog", true);

  private static volatile long lastProgress = System.nanoTime();

  /** Restarts the bound. {@link EventLoop} calls it on entry. */
  static void progress() {
    lastProgress = System.nanoTime();
  }

  @Override
  public void beforeEach(ExtensionContext context) {
    final String test = context.getUniqueId();
    final long seconds = Long.getLong("qlogg.test.hangSeconds", 120L);
    final long bound = TimeUnit.SECONDS.toNanos(seconds);
    progress();
    TimerTask task =
        new TimerTask() {
          @Override
          public void run() {
            if (System.nanoTime() - lastProgress < bound) {
              return;
            }
            cancel();
            dump(System.err, test, seconds);
            TIMER.schedule(
                new TimerTask() {
                  @Override
                  public void run() {
                    Runtime.getRuntime().halt(3);
                  }
                },
                GRACE_MILLIS);
          }
        };
    context.getStore(NAMESPACE).put(TimerTask.class, task);
    TIMER.schedule(task, CHECK_MILLIS, CHECK_MILLIS);
  }

  @Override
  public void afterEach(ExtensionContext context) {
    TimerTask task = context.getStore(NAMESPACE).remove(TimerTask.class, TimerTask.class);
    if (task != null) {
      task.cancel();
    }
  }

  /** Prints every live thread's stack, the test thread's among them. */
  static void dump(PrintStream out, String test, long seconds) {
    StringBuilder text = new StringBuilder();
    text.append("HANG: ").append(test).append(" went ").append(seconds);
    text.append(" s without entering EventLoop; thread dump follows, then the test JVM halts\n");
    for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
      Thread thread = entry.getKey();
      text.append('\n').append('"').append(thread.getName()).append('"');
      text.append(thread.isDaemon() ? " daemon" : "").append(' ').append(thread.getState());
      text.append('\n');
      for (StackTraceElement frame : entry.getValue()) {
        text.append("    at ").append(frame).append('\n');
      }
    }
    out.print(text);
    out.flush();
  }
}
