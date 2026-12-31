package io.github.ajdailey.qlogg.core.concurrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
    volatile boolean started;

    @Override
    public String open(OpenTurns.Turn<String> turn) {
      started = true;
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
    OpenSlots slots = new OpenSlots();
    OpenTurns<String> turns = new OpenTurns<String>(workers, slots);
    Held held = new Held();
    assertTrue(turns.next(held, OpenTurns.MAX_ALL).late());
    assertEquals(1, slots.unanswered());
    assertFalse(turns.next(new Quick(), OpenTurns.MAX_ALL).late());
    answer.countDown();
    assertTrue(ended.await(60, TimeUnit.SECONDS));
    assertFalse(held.inTime);
    assertTrue(workers.close(Duration.ofSeconds(60)));
    assertEquals(0, slots.unanswered());
  }

  /** Past the limit nothing is started, so nothing holds up the files after it. */
  @Test
  void atTheLimitAFileIsNotStarted() throws Exception {
    OpenSlots slots = silent(OpenTurns.MAX_SESSION - 1);
    OpenTurns<String> turns = new OpenTurns<String>(workers, slots);
    assertFalse(turns.next(new Quick(), OpenTurns.MAX_SESSION).skipped());
    slots.enter(OpenTurns.MAX_ALL);
    slots.silent();
    Held held = new Held();
    assertTrue(turns.next(held, OpenTurns.MAX_SESSION).skipped());
    assertFalse(turns.next(new Quick(), OpenTurns.MAX_ALL).skipped(), "the user's own file");
    assertTrue(workers.close(Duration.ofSeconds(60)));
    assertFalse(held.started);
  }

  /** Regression: 256 opens that hung at once, each in its first wait, stopped the program. */
  @Test
  void opensPastTheLimitWaitForAPlace() throws Exception {
    final OpenSlots slots = silent(OpenTurns.MAX_ALL - 1);
    assertTrue(slots.enter(OpenTurns.MAX_ALL));
    final CountDownLatch asked = new CountDownLatch(1);
    final CountDownLatch placed = new CountDownLatch(1);
    Thread next =
        new Thread(
            new Runnable() {
              @Override
              public void run() {
                asked.countDown();
                try {
                  if (slots.enter(OpenTurns.MAX_ALL)) {
                    placed.countDown();
                  }
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
              }
            });
    next.start();
    assertTrue(asked.await(60, TimeUnit.SECONDS));
    assertEquals(1, placed.getCount());
    slots.leave(false);
    assertTrue(placed.await(60, TimeUnit.SECONDS));
    next.join();
    slots.silent();
    assertFalse(slots.enter(OpenTurns.MAX_ALL), "every place is held by a silent file");
  }

  /** Regression: a share with one folder per file never met the session's limit. */
  @Test
  void aShareIsSilentAcrossItsFolders() {
    OpenTurns<String> turns = new OpenTurns<String>(workers, new OpenSlots());
    SilentFolders folders = new SilentFolders();
    Path net = Path.of("mock", "net");
    folders.add(net.resolve("a").resolve("app.log"), turns.next(new Held(), OpenTurns.MAX_ALL));
    assertTrue(folders.silent(net.resolve("b").resolve("app.log")));
    assertFalse(folders.silent(Path.of("other", "app.log")));
    Path local = Path.of("mock", "local");
    folders.add(local.resolve("a.log"), turns.next(new Quick(), OpenTurns.MAX_ALL));
    assertFalse(folders.silent(local.resolve("b.log")));
    assertTrue(folders.silent(net.resolve("a").resolve("b.log")));
  }

  private static OpenSlots silent(int files) throws InterruptedException {
    OpenSlots slots = new OpenSlots();
    for (int i = 0; i < files; i++) {
      slots.enter(OpenTurns.MAX_ALL);
      slots.silent();
    }
    return slots;
  }

  @Test
  void aClosedOwnerEndsTheOpen() {
    workers.close();
    assertNull(
        new OpenTurns<String>(workers, new OpenSlots()).next(new Quick(), OpenTurns.MAX_ALL));
  }
}
