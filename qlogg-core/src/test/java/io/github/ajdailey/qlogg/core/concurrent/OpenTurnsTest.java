package io.github.ajdailey.qlogg.core.concurrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
  private final class Held implements OpenTurns.OneFile<String> {
    volatile boolean inTime = true;

    @Override
    public String open(OpenTurns.Turn<String> turn) {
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

  private static final class Quick implements OpenTurns.OneFile<String> {
    @Override
    public String open(OpenTurns.Turn<String> turn) {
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
    OpenTurns<String> turns = new OpenTurns<String>(workers, waiting);
    Held held = new Held();
    assertTrue(turns.next(held, OpenTurns.MAX_ALL).late());
    assertEquals(1, waiting.get());
    assertFalse(turns.next(new Quick(), OpenTurns.MAX_ALL).late());
    answer.countDown();
    assertTrue(ended.await(60, TimeUnit.SECONDS));
    assertFalse(held.inTime);
    assertTrue(workers.close(Duration.ofSeconds(60)));
    assertEquals(0, waiting.get());
  }

  /** Past the limit nothing is started, so nothing holds up the files after it. */
  @Test
  void atTheLimitAFileIsNotStarted() {
    AtomicInteger waiting = new AtomicInteger(OpenTurns.MAX_SESSION - 1);
    OpenTurns<String> turns = new OpenTurns<String>(workers, waiting);
    assertFalse(turns.next(new Quick(), OpenTurns.MAX_SESSION).skipped());
    waiting.incrementAndGet();
    assertTrue(turns.next(new Held(), OpenTurns.MAX_SESSION).skipped());
    assertEquals(0, workers.liveThreads());
    assertFalse(turns.next(new Quick(), OpenTurns.MAX_ALL).skipped(), "the user's own file");
  }

  @Test
  void aClosedOwnerEndsTheOpen() {
    workers.close();
    assertNull(
        new OpenTurns<String>(workers, new AtomicInteger()).next(new Quick(), OpenTurns.MAX_ALL));
  }
}
