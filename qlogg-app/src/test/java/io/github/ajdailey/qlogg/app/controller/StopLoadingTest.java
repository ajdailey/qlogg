package io.github.ajdailey.qlogg.app.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The "Loading stopped at" notice of View > Stop Loading. */
class StopLoadingTest {
  @TempDir Path temp;

  private final CountDownLatch cpu = new CountDownLatch(1);
  private ControllerFixture fixture;
  private Path file;

  @BeforeEach
  void open() {
    fixture = new ControllerFixture(temp, Preferences.DEFAULTS);
  }

  @AfterEach
  void close() throws InterruptedException {
    cpu.countDown();
    fixture.close();
  }

  /**
   * Opens a file, holds the CPU pool, appends to the file and stops loading once that growth's pass
   * has queued its block on the pool. A pass stopped earlier ends without the pool.
   */
  private DocumentController stopWhileIndexing() throws Exception {
    file = fixture.lines("stop.log", 40);
    final DocumentController document = fixture.open(file);
    final CountDownLatch holding = new CountDownLatch(fixture.workers.cpuThreads());
    for (int i = 0; i < fixture.workers.cpuThreads(); i++) {
      fixture.workers.executeCpu(
          new Runnable() {
            @Override
            public void run() {
              holding.countDown();
              try {
                cpu.await();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            }
          });
    }
    assertTrue(holding.await(ControllerFixture.BOUND.toMillis(), TimeUnit.MILLISECONDS));
    Files.writeString(file, "appended\n", StandardCharsets.US_ASCII, StandardOpenOption.APPEND);
    fixture.runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return fixture.workers.queuedCpuTasks() > 0 && document.state().indexing();
          }
        });
    fixture.application.setFocusedView(document);
    fixture.application.execute(CommandId.STOP);
    return document;
  }

  /** Releases the CPU pool, waits for the stopped pass to end and returns the notice it shows. */
  private String stoppedNotice(final DocumentController document) throws InterruptedException {
    cpu.countDown();
    fixture.runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return !document.state().indexing();
          }
        });
    final String notice = UiText.NOTICE_LOADING_STOPPED.format(document.viewport().lineCount());
    fixture.runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return fixture.view.notices.contains(notice);
          }
        });
    return notice;
  }

  /**
   * The notice waits for the stopped pass to end and states the line count of its final index,
   * which the line counter shows. A notice shown at the stop read the snapshot published before it,
   * up to one publish interval behind the lines the pass indexed before it saw the cancel.
   */
  @Test
  void theNoticeShowsTheLineCountTheCounterShows() throws Exception {
    final DocumentController document = stopWhileIndexing();
    assertTrue(document.document().status().loadingStopped());
    fixture.ui.runPending();
    assertFalse(String.join("\n", fixture.view.notices).contains("Loading stopped"));

    stoppedNotice(document);
    assertEquals(document.document().index().lineCount(), document.viewport().lineCount());
  }

  /** A reload's completed load ends the stopped tab's notice; the stop alone does not. */
  @Test
  void aCompletedReloadEndsTheNotice() throws Exception {
    final DocumentController document = stopWhileIndexing();
    String notice = stoppedNotice(document);
    fixture.ui.runPending();
    assertEquals(List.of(), fixture.view.ended);

    fixture.application.execute(CommandId.RELOAD);
    fixture.runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            DocumentController shown = fixture.application.activeDocument();
            return shown != null
                && shown != document
                && !shown.state().indexing()
                && !fixture.view.ended.isEmpty();
          }
        });
    assertEquals(List.of(notice), fixture.view.ended);
    assertEquals(41, fixture.application.activeDocument().viewport().lineCount());
  }
}
