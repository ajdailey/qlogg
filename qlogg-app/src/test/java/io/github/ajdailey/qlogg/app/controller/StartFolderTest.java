package io.github.ajdailey.qlogg.app.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.view.ManualUiDispatcher;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.testkit.Poll;
import io.github.ajdailey.qlogg.core.util.os.DialogMemory;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Where a file dialog starts, with a folder a latch holds. */
class StartFolderTest {
  private static final Duration BOUND = Duration.ofSeconds(60);

  @TempDir Path temp;

  private final ManualUiDispatcher ui = new ManualUiDispatcher();
  private final Workers workers =
      new Workers(
          1,
          new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable error) {
              throw new AssertionError("worker failed", error);
            }
          });
  private final Path home = Path.of("mock-home");
  private Path remembered;
  private volatile boolean forgetHangs;
  private final AtomicInteger forgotten = new AtomicInteger();
  private final DialogMemory memory =
      new DialogMemory() {
        @Override
        public Path remembered() {
          return remembered;
        }

        @Override
        public void forget() {
          forgotten.incrementAndGet();
          if (forgetHangs) {
            hold();
          }
        }
      };
  private final CountDownLatch answer = new CountDownLatch(1);
  private final StartFolder start =
      new StartFolder(
          workers,
          ui,
          home,
          memory,
          new Predicate<Path>() {
            @Override
            public boolean test(Path folder) {
              if (folder.endsWith("hung")) {
                hold();
              }
              return !folder.endsWith("missing");
            }
          });
  private final List<Path> opened = new ArrayList<Path>();
  private final List<Path> silent = new ArrayList<Path>();

  /** The start folder's answer waits in the queue, before the timer. */
  private void untilTheFolderAnswered() throws InterruptedException {
    assertTrue(
        Poll.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return ui.queued() > 0;
              }
            },
            BOUND));
  }

  private void hold() {
    try {
      answer.await(60, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void ask(Path folder) {
    start.ask(
        folder,
        new Consumer<Path>() {
          @Override
          public void accept(Path path) {
            opened.add(path);
          }
        },
        new Consumer<Path>() {
          @Override
          public void accept(Path path) {
            silent.add(path);
          }
        });
  }

  private void untilOpened(final int count) throws InterruptedException {
    assertTrue(
        ui.runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return opened.size() == count;
              }
            },
            BOUND));
  }

  @AfterEach
  void close() {
    answer.countDown();
    workers.close();
  }

  @Test
  void aFolderThatAnswersIsUsedOnce() throws Exception {
    ui.holdTimers(StartFolder.ANSWER_MILLIS);
    ask(temp);
    ask(temp.resolve("second"));
    untilOpened(1);
    ui.runHeldTimers();
    ui.runPending();
    assertEquals(List.of(temp), opened);
    assertEquals(List.of(), silent);
    ask(temp.resolve("missing"));
    untilOpened(2);
    assertEquals(List.of(temp, home), opened);
  }

  @Test
  void aFolderThatDoesNotAnswerGivesTheHomeFolder() throws Exception {
    ui.holdTimers(StartFolder.ANSWER_MILLIS);
    Path hung = temp.resolve("hung");
    ask(hung);
    ui.runHeldTimers();
    untilOpened(1);
    assertEquals(List.of(home), opened);
    assertEquals(List.of(hung), silent);
    answer.countDown();
    // The late answer opens no second dialog: the next one is the next request's.
    ask(temp);
    untilOpened(2);
    assertEquals(List.of(home, temp), opened);
  }

  /** macOS goes to the folder it remembers whatever folder a dialog is given. */
  @Test
  void aRememberedFolderThatDoesNotAnswerIsForgottenBeforeTheDialog() throws Exception {
    ui.holdTimers(StartFolder.ANSWER_MILLIS);
    remembered = temp.resolve("hung");
    ask(temp);
    untilTheFolderAnswered();
    ui.runHeldTimers();
    untilOpened(1);
    assertEquals(List.of(temp), opened);
    assertEquals(List.of(), silent);
    assertEquals(1, forgotten.get());
  }

  /** The system's own call can block: the dialog comes after a second wait. */
  @Test
  void aForgetThatHangsDoesNotKeepTheDialogAway() throws Exception {
    ui.holdTimers(StartFolder.ANSWER_MILLIS);
    remembered = temp.resolve("hung");
    forgetHangs = true;
    ask(temp);
    untilTheFolderAnswered();
    ui.runHeldTimers();
    ui.runPending();
    assertEquals(List.of(), opened);
    ui.runHeldTimers();
    untilOpened(1);
    assertEquals(List.of(temp), opened);
  }

  @Test
  void noFolderGivesTheHomeFolder() throws Exception {
    ui.holdTimers(StartFolder.ANSWER_MILLIS);
    remembered = temp;
    ask(null);
    untilOpened(1);
    assertEquals(List.of(home), opened);
    assertEquals(0, forgotten.get(), "a folder that answers stays remembered");
  }
}
