package io.github.ajdailey.qlogg.app.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.view.ManualUiDispatcher;
import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class EventLoopWatchdogTest {
  private static final Duration BOUND = Duration.ofSeconds(20);

  /**
   * The test thread acts as a stalled UI thread until the watchdog reports it, then drains; after
   * {@code windowOpened} it stalls again.
   */
  @Test
  void reportsAStallWithTheUiStackThenTheRecovery() throws Exception {
    final CountDownLatch stalled = new CountDownLatch(1);
    final BlockingQueue<Boolean> startups = new LinkedBlockingQueue<Boolean>();
    final AtomicReference<StackTraceElement[]> stack = new AtomicReference<StackTraceElement[]>();
    final AtomicLong recovered = new AtomicLong(-1);
    ManualUiDispatcher ui = new ManualUiDispatcher();
    try (Workers workers =
        new Workers(
            1,
            new Thread.UncaughtExceptionHandler() {
              @Override
              public void uncaughtException(Thread thread, Throwable error) {
                throw new AssertionError("worker failed", error);
              }
            })) {
      EventLoopWatchdog watchdog =
          new EventLoopWatchdog(
              workers,
              ui,
              Thread.currentThread(),
              20,
              50,
              new EventLoopWatchdog.StallListener() {
                @Override
                public void stalled(long millis, StackTraceElement[] uiStack, boolean startup) {
                  startups.add(startup);
                  stack.compareAndSet(null, uiStack);
                  stalled.countDown();
                }

                @Override
                public void recovered(long millis) {
                  recovered.compareAndSet(-1, millis);
                }
              });
      assertTrue(watchdog.start());
      assertTrue(stalled.await(BOUND.toMillis(), TimeUnit.MILLISECONDS));
      boolean inTest = false;
      for (StackTraceElement frame : stack.get()) {
        inTest |= frame.getClassName().equals(EventLoopWatchdogTest.class.getName());
      }
      assertTrue(inTest, "the stack is the UI thread's");
      assertEquals(Boolean.TRUE, startups.poll(), "a stall before windowOpened is a startup stall");
      // The watchdog posts no probe while the stalled one waits, so every later probe follows this.
      watchdog.windowOpened();
      assertTrue(
          ui.runUntil(
              new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                  return recovered.get() >= 50;
                }
              },
              BOUND));
      assertEquals(
          Boolean.FALSE,
          startups.poll(BOUND.toMillis(), TimeUnit.MILLISECONDS),
          "a stall after windowOpened is not a startup stall");
      watchdog.stop();
    }
  }

  /**
   * The window opens right after the first probe is posted, so that probe's stall passes its bound
   * after {@code windowOpened}; the stall began before the opening and is a startup stall.
   */
  @Test
  void aStallPostedBeforeTheOpeningIsAStartupStall() throws Exception {
    final BlockingQueue<Boolean> startups = new LinkedBlockingQueue<Boolean>();
    final AtomicLong recovered = new AtomicLong(-1);
    final AtomicReference<EventLoopWatchdog> opens = new AtomicReference<EventLoopWatchdog>();
    final ManualUiDispatcher manual = new ManualUiDispatcher();
    UiDispatcher ui =
        new UiDispatcher() {
          @Override
          public void asyncExec(Runnable task) {
            manual.asyncExec(task);
            EventLoopWatchdog watchdog = opens.getAndSet(null);
            if (watchdog != null) {
              watchdog.windowOpened();
            }
          }

          @Override
          public void timerExec(int delayMillis, Runnable task) {
            manual.timerExec(delayMillis, task);
          }

          @Override
          public void cancelTimer(Runnable task) {
            manual.cancelTimer(task);
          }

          @Override
          public boolean isUiThread() {
            return manual.isUiThread();
          }
        };
    try (Workers workers =
        new Workers(
            1,
            new Thread.UncaughtExceptionHandler() {
              @Override
              public void uncaughtException(Thread thread, Throwable error) {
                throw new AssertionError("worker failed", error);
              }
            })) {
      EventLoopWatchdog watchdog =
          new EventLoopWatchdog(
              workers,
              ui,
              Thread.currentThread(),
              20,
              50,
              new EventLoopWatchdog.StallListener() {
                @Override
                public void stalled(long millis, StackTraceElement[] uiStack, boolean startup) {
                  startups.add(startup);
                }

                @Override
                public void recovered(long millis) {
                  recovered.compareAndSet(-1, millis);
                }
              });
      opens.set(watchdog);
      assertTrue(watchdog.start());
      assertEquals(
          Boolean.TRUE,
          startups.poll(BOUND.toMillis(), TimeUnit.MILLISECONDS),
          "the stall that crosses the opening is a startup stall");
      assertTrue(
          manual.runUntil(
              new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                  return recovered.get() >= 50;
                }
              },
              BOUND));
      assertEquals(
          Boolean.FALSE,
          startups.poll(BOUND.toMillis(), TimeUnit.MILLISECONDS),
          "a probe posted after the opening is not a startup stall");
      watchdog.stop();
    }
  }

  /** Regression: opening a folder dialog on Windows showed the Warnings link. */
  @Test
  void aStallIsTheDialogsOwnOnlyWithNoQLoggFrameFurtherIn() {
    StackTraceElement nativeCall = frame("org.eclipse.swt.internal.ole.win32.IFileDialog");
    StackTraceElement loop = frame("org.eclipse.swt.widgets.Display");
    StackTraceElement dialogs = frame(EventLoopWatchdog.NATIVE_DIALOGS);
    StackTraceElement task = frame("io.github.ajdailey.qlogg.ui.swt.MainWindow");
    assertTrue(
        EventLoopWatchdog.inNativeDialog(
            new StackTraceElement[] {nativeCall, dialogs, task, loop}));
    assertFalse(
        EventLoopWatchdog.inNativeDialog(
            new StackTraceElement[] {nativeCall, task, loop, dialogs, task}));
    assertFalse(EventLoopWatchdog.inNativeDialog(new StackTraceElement[] {loop, task}));
    assertFalse(EventLoopWatchdog.inNativeDialog(new StackTraceElement[] {loop}));
  }

  private static StackTraceElement frame(String type) {
    return new StackTraceElement(type, "mock", null, -1);
  }

  @Test
  void logsAStartupOrDialogStallAtInfoAndAnyOtherAtWarn() {
    Logger logger = Logger.getLogger(EventLoopWatchdog.class.getName());
    final List<LogRecord> records = new ArrayList<LogRecord>();
    Handler handler =
        new Handler() {
          @Override
          public void publish(LogRecord record) {
            synchronized (records) {
              records.add(record);
            }
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        };
    Level level = logger.getLevel();
    logger.setLevel(Level.INFO);
    logger.addHandler(handler);
    try {
      StackTraceElement[] stack = Thread.currentThread().getStackTrace();
      EventLoopWatchdog.LOGGING.stalled(104, stack, true);
      EventLoopWatchdog.LOGGING.stalled(130, stack, false);
      EventLoopWatchdog.LOGGING.stalled(
          107, new StackTraceElement[] {frame(EventLoopWatchdog.NATIVE_DIALOGS)}, false);
    } finally {
      logger.removeHandler(handler);
      logger.setLevel(level);
    }
    synchronized (records) {
      assertEquals(3, records.size());
      assertEquals(Level.INFO, records.get(0).getLevel());
      assertEquals(
          "UI thread stalled for 104 ms before the main window opened",
          records.get(0).getMessage());
      assertTrue(records.get(0).getThrown() != null, "the startup stall carries the stack");
      assertEquals(Level.WARNING, records.get(1).getLevel());
      assertEquals("UI thread stalled for 130 ms", records.get(1).getMessage());
      assertEquals(Level.INFO, records.get(2).getLevel());
      assertEquals("UI thread stalled for 107 ms in a native dialog", records.get(2).getMessage());
    }
  }
}
