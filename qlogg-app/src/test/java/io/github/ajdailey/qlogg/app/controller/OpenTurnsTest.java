package io.github.ajdailey.qlogg.app.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.model.LogDocument;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The order and the limits of {@link OpenTurns}, with files a latch holds. */
class OpenTurnsTest {
  private final Workers workers =
      new Workers(
          1,
          new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable error) {
              throw new AssertionError("worker failed", error);
            }
          });
  private final CountDownLatch answer = new CountDownLatch(1);
  private final CountDownLatch ended = new CountDownLatch(1);

  /** Does not answer until {@link #answer} opens; whether it was in time then. */
  private final class Held implements OpenTurns.OneFile {
    volatile boolean inTime = true;

    @Override
    public LogDocument open(OpenTurns.Turn turn) {
      try {
        answer.await(60, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      inTime = turn.arrive();
      ended.countDown();
      return null;
    }
  }

  private static final class Quick implements OpenTurns.OneFile {
    @Override
    public LogDocument open(OpenTurns.Turn turn) {
      turn.arrive();
      return null;
    }
  }

  @AfterEach
  void close() {
    answer.countDown();
    workers.close();
  }

  @Test
  void aFileThatDoesNotAnswerIsLateAndTheNextOneOpens() throws Exception {
    AtomicInteger waiting = new AtomicInteger();
    OpenTurns turns = new OpenTurns(workers, waiting);
    Held held = new Held();
    assertTrue(turns.next(held).late());
    assertEquals(1, waiting.get());
    assertFalse(turns.next(new Quick()).late());
    answer.countDown();
    assertTrue(ended.await(60, TimeUnit.SECONDS));
    assertFalse(held.inTime);
    assertTrue(workers.close(Duration.ofSeconds(60)));
    assertEquals(0, waiting.get());
  }

  /** At the limit the open holds until this file or another one ends, here this one. */
  @Test
  void atTheLimitTheNextFileIsWaitedFor() throws Exception {
    AtomicInteger waiting = new AtomicInteger(OpenTurns.MAX_WAITING);
    final OpenTurns turns = new OpenTurns(workers, waiting);
    assertFalse(turns.next(new Quick()).late(), "a file that answers opens at the limit too");
    final Held held = new Held();
    final AtomicInteger outcome = new AtomicInteger(-1);
    final CountDownLatch returned = new CountDownLatch(1);
    Thread open =
        Thread.ofPlatform()
            .start(
                new Runnable() {
                  @Override
                  public void run() {
                    outcome.set(turns.next(held).late() ? 1 : 0);
                    returned.countDown();
                  }
                });
    assertFalse(returned.await(OpenTurns.PATIENCE.toMillis() + 1000, TimeUnit.MILLISECONDS));
    // Another waiting file ended.
    waiting.decrementAndGet();
    assertTrue(returned.await(60, TimeUnit.SECONDS));
    open.join();
    assertEquals(1, outcome.get());
    assertEquals(OpenTurns.MAX_WAITING, waiting.get());
  }

  @Test
  void aClosedOwnerEndsTheOpen() {
    workers.close();
    assertNull(new OpenTurns(workers, new AtomicInteger()).next(new Quick()));
  }
}
