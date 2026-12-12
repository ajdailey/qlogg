package io.github.ajdailey.qlogg.app.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.theme.ThemeService;
import io.github.ajdailey.qlogg.app.view.ManualUiDispatcher;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.core.concurrent.MemoryBudget;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Handoffs through {@link WindowSet#receiveHandoff}: those inside the quiet time open as one
 * request, which selects its last file once. Held timers stand in for the quiet time.
 */
class HandoffGroupingTest {
  private static final Duration BOUND = Duration.ofSeconds(20);

  @TempDir Path temp;

  private final ManualUiDispatcher ui = new ManualUiDispatcher();
  private final List<FakeView> views = new ArrayList<FakeView>();
  private Workers workers;
  private WindowSet set;
  private ApplicationController first;

  @BeforeEach
  void setUp() {
    workers =
        new Workers(
            2,
            new Thread.UncaughtExceptionHandler() {
              @Override
              public void uncaughtException(Thread thread, Throwable error) {
                throw new AssertionError("worker failed", error);
              }
            });
    set =
        new WindowSet(
            workers,
            ui,
            ApplicationControllerTest.services(workers, MemoryBudget.of(1L << 28)),
            ApplicationControllerTest.config(temp),
            Preferences.DEFAULTS,
            ThemeService.LIGHT);
    set.setFactory(
        new WindowSet.Factory() {
          @Override
          public ApplicationController create(
              WindowSet owner, WindowGeometry.Request at, boolean maximized) {
            return new ApplicationController(owner, view());
          }
        });
    first = new ApplicationController(set, view());
    first.windowActivated();
    ui.holdTimers(HandoffGroups.QUIET_MILLIS);
  }

  @AfterEach
  void tearDown() throws InterruptedException {
    set.quit();
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            for (FakeView view : views) {
              if (!view.disposed) {
                return false;
              }
            }
            return workers.liveThreads() == 0;
          }
        });
    for (FakeView view : views) {
      view.assertConfined();
    }
  }

  private FakeView view() {
    FakeView view = new FakeView();
    views.add(view);
    return view;
  }

  private void runUntil(BooleanSupplier condition) throws InterruptedException {
    assertTrue(ui.runUntil(condition, BOUND));
  }

  private Path log(String name) throws IOException {
    return Files.writeString(temp.resolve(name), name + "\n");
  }

  private void hand(Path file) {
    set.receiveHandoff(List.of(new FileRequest(file, 0)), false);
  }

  private void awaitTabs(final ApplicationController window, final int tabs)
      throws InterruptedException {
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return window.documents().size() == tabs;
          }
        });
  }

  private static List<String> titles(ApplicationController window) {
    List<String> titles = new ArrayList<String>();
    for (DocumentController document : window.documents()) {
      titles.add(document.state().title());
    }
    return titles;
  }

  /** Records each tab a window shows, by title, and counts the tabs it opens. */
  private List<String> shown(ApplicationController window, final List<String> opened) {
    final List<String> shown = new ArrayList<String>();
    window.addListener(
        ui.confined(
            ApplicationListener.class,
            new ApplicationListener() {
              @Override
              public void documentOpened(DocumentController document, int index) {
                opened.add(document.state().title());
              }

              @Override
              public void documentClosed(DocumentController document) {
                // Not counted.
              }

              @Override
              public void activeDocumentChanged(DocumentController document) {
                if (document != null) {
                  shown.add(document.state().title());
                }
              }
            }));
    return shown;
  }

  @Test
  void sixHandoffsOpenInArrivalOrderAndSelectOnceOnTheLast() throws Exception {
    first.open(List.of(new FileRequest(log("shown.log"), 0)), false);
    awaitTabs(first, 1);
    List<String> shown = shown(first, new ArrayList<String>());
    List<String> expected = new ArrayList<String>(List.of("shown.log"));
    for (int i = 0; i < 6; i++) {
      hand(log("h" + i + ".log"));
      expected.add("h" + i + ".log");
    }
    ui.runPending();
    assertEquals(1, titles(first).size(), "nothing opens inside the quiet time");
    ui.runHeldTimers();
    awaitTabs(first, 7);
    assertEquals(expected, titles(first));
    assertEquals(List.of("h5.log"), shown);
  }

  @Test
  void aHandoffAfterTheQuietTimeIsANewRequest() throws Exception {
    List<String> shown = shown(first, new ArrayList<String>());
    hand(log("a.log"));
    ui.runHeldTimers();
    awaitTabs(first, 1);
    hand(log("b.log"));
    ui.runHeldTimers();
    awaitTabs(first, 2);
    assertEquals(List.of("a.log", "b.log"), shown);
    assertEquals(2, views.get(0).raised);
  }

  @Test
  void aTargetWindowChangeClosesTheGroupAndEachGroupOpensInTheTargetAtOpenTime() throws Exception {
    ApplicationController second = set.openWindow();
    assertNotNull(second);
    // A tab already shown, so each request selects only its last file.
    second.open(List.of(new FileRequest(log("shown.log"), 0)), false);
    awaitTabs(second, 1);
    List<String> shown = shown(second, new ArrayList<String>());
    first.windowActivated();
    hand(log("a.log"));
    hand(log("b.log"));
    second.windowActivated();
    hand(log("c.log"));
    awaitTabs(second, 3);
    ui.runHeldTimers();
    awaitTabs(second, 4);
    assertEquals(List.of("shown.log", "a.log", "b.log", "c.log"), titles(second));
    assertEquals(List.of("b.log", "c.log"), shown);
    assertEquals(List.of(), titles(first));
  }

  @Test
  void aQuitDuringTheWaitOpensNothingAndLogsEachHandoff() throws Exception {
    List<String> opened = new ArrayList<String>();
    shown(first, opened);
    try (CapturedLog log = new CapturedLog(WindowSet.class)) {
      hand(log("a.log"));
      hand(log("b.log"));
      set.quit();
      ui.runHeldTimers();
      hand(log("c.log"));
      runUntil(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return views.get(0).disposed && workers.liveThreads() == 0;
            }
          });
      assertEquals(List.of(), opened);
      List<String> dropped = new ArrayList<String>();
      for (String record : log.records()) {
        if (record.contains("Handed launch")) {
          dropped.add(record);
        }
      }
      // The two grouped handoffs and the one after the quit began.
      assertEquals(
          List.of(
              "WARNING Handed launch of 1 files not opened: quitting",
              "WARNING Handed launch of 1 files not opened: quitting",
              "WARNING Handed launch of 1 files not opened: quitting"),
          dropped);
    }
  }
}
