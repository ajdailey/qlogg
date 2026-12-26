package io.github.ajdailey.qlogg.bootstrap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * {@link MacRelaunch.ChildStop} pairs a child's start with the shutdown hook's stop: a stop during
 * a start stops the child once it starts, and a start after a stop starts nothing. A stop that ran
 * between the start and the child's publication found no child, and the child outlived its parent.
 */
class ChildStopTest {
  private static final long END_SECONDS = 30;

  @Test
  void aStartAfterAStopStartsNothing() throws Exception {
    MacRelaunch.ChildStop childStop = new MacRelaunch.ChildStop();
    childStop.stop();
    assertNull(
        childStop.start(
            new MacRelaunch.Starter() {
              @Override
              public Process start() {
                fail("a child started after the stop");
                return null;
              }
            }));
  }

  @Test
  @Timeout(120)
  void aStopDuringAStartStopsTheChild() throws Exception {
    final MacRelaunch.ChildStop childStop = new MacRelaunch.ChildStop();
    final Thread stop =
        new Thread(
            new Runnable() {
              @Override
              public void run() {
                childStop.stop();
              }
            },
            "child-stop-test");
    final String java = ProcessHandle.current().info().command().orElseThrow();
    final String classPath = System.getProperty("java.class.path");
    Process child = null;
    try {
      child =
          childStop.start(
              new MacRelaunch.Starter() {
                @Override
                public Process start() throws IOException {
                  Process started =
                      new ProcessBuilder(java, "-cp", classPath, RelaunchChildMain.class.getName())
                          .start();
                  // Holds the start until the stop has waited on it or has returned.
                  stop.start();
                  awaitStopBlockedOrEnded(stop);
                  return started;
                }
              });
      stop.join(TimeUnit.SECONDS.toMillis(END_SECONDS));
      assertFalse(stop.isAlive(), "the stop did not end");
      assertTrue(child != null, "no child started");
      assertFalse(child.isAlive(), "the child outlived the stop");
    } finally {
      if (child != null) {
        child.destroyForcibly();
        child.waitFor(END_SECONDS, TimeUnit.SECONDS);
      }
    }
  }

  private static void awaitStopBlockedOrEnded(Thread stop) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(END_SECONDS);
    while (stop.getState() != Thread.State.BLOCKED && stop.getState() != Thread.State.TERMINATED) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("the stop neither waited nor ended");
      }
      Thread.onSpinWait();
    }
  }
}
