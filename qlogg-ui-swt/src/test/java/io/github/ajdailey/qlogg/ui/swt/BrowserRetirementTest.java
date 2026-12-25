package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.browser.LocationAdapter;
import org.eclipse.swt.browser.LocationEvent;
import org.eclipse.swt.browser.ProgressAdapter;
import org.eclipse.swt.browser.ProgressEvent;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A guide window closed before its browser's first page loaded, with the platform's real browser:
 * each path that disposes the window (Close, a browser failure, its main window's dispose) leaves
 * the browser alive in {@link BrowserRetirement}'s hidden shell until its first {@code completed}
 * event, then disposes it. A browser whose page never loads is disposed at the bound, and {@link
 * MainWindow#awaitClosedBrowsers}, which quit runs before the Display dispose, returns then. Each
 * closing action runs in the event that created the window, so no {@code completed} event can come
 * first. Skips without a browser widget and under GTK 4.
 */
@Tag("swt")
class BrowserRetirementTest {
  /** Covers the WebView2 start of a browser control on a CI runner. */
  private static final Duration BOUND = Duration.ofSeconds(90);

  /** The retirement bound for a page that never loads. */
  private static final int SHORT_BOUND_MILLIS = 1_000;

  @TempDir Path temp;

  private final List<Path> fallbacks = new CopyOnWriteArrayList<Path>();
  private Display display;
  private Shell shell;

  /** Whether the held browser's first page loaded, and whether that came before its dispose. */
  private final boolean[] loaded = new boolean[1];

  private final boolean[] loadedBeforeDispose = new boolean[1];
  private final boolean[] disposed = new boolean[1];

  @BeforeEach
  void open() {
    // WebKitGTK 6.0 aborts the JVM, so GTK 4 creates no browser.
    assumeTrue(!Gtk4.active(), "GTK 4 shows no guide browser");
    display = new Display();
    shell = new Shell(display);
    shell.setSize(400, 300);
  }

  @AfterEach
  void close() {
    if (display == null) {
      return;
    }
    try {
      MainWindow.awaitClosedBrowsers(display);
    } finally {
      display.dispose();
    }
  }

  private void await(BooleanSupplier condition, String what) {
    assertTrue(EventLoop.runUntil(display, condition, BOUND), what);
  }

  private Consumer<Path> fallback() {
    return new Consumer<Path>() {
      @Override
      public void accept(Path file) {
        fallbacks.add(file);
      }
    };
  }

  private Path guideFile() throws IOException {
    return Files.writeString(temp.resolve("guide.html"), "<p>mock</p>", StandardCharsets.UTF_8);
  }

  /**
   * Opens a guide window and returns it in the event that created it, before the browser's first
   * page loaded. Records the browser's first {@code completed} event and its dispose.
   */
  private GuideWindow pendingGuide(Path file) {
    GuideWindow guide = GuideWindow.create(shell, file, fallback());
    assumeTrue(guide != null, "no browser widget");
    guide.open();
    assertFalse(guide.created(), "the first page is still loading");
    record(guide.browser());
    return guide;
  }

  private void record(Browser browser) {
    browser.addProgressListener(
        new ProgressAdapter() {
          @Override
          public void completed(ProgressEvent event) {
            loaded[0] = true;
          }
        });
    browser.addListener(
        SWT.Dispose,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            loadedBeforeDispose[0] = loaded[0];
            disposed[0] = true;
          }
        });
  }

  /**
   * Asserts the closed browser is held, then that it is disposed after its first page loaded and
   * the hidden shell went with it.
   */
  private void assertHeldUntilLoaded(GuideWindow guide) {
    Browser browser = guide.browser();
    assertFalse(browser.isDisposed(), "the browser outlives its window");
    assertTrue(BrowserRetirement.of(display).held().contains(browser));
    assertNotSame(guide.shell(), browser.getShell());
    assertNotSame(shell, browser.getShell());
    assertFalse(browser.getShell().isVisible());
    await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return disposed[0];
          }
        },
        "the held browser disposed");
    assertTrue(loadedBeforeDispose[0], "disposed only after its first page loaded");
    assertTrue(BrowserRetirement.of(display).held().isEmpty());
    assertHolderReleased();
  }

  private void assertHolderReleased() {
    int open = 0;
    for (Shell top : display.getShells()) {
      if (!top.isDisposed() && top != shell) {
        open++;
      }
    }
    assertEquals(0, open, "the hidden shell disposed with its last browser");
  }

  @Test
  void closingTheGuideWindowHoldsTheBrowserUntilItsFirstPage() throws Exception {
    GuideWindow guide = pendingGuide(guideFile());
    guide.shell().close();
    assertTrue(guide.shell().isDisposed());
    assertHeldUntilLoaded(guide);
  }

  @Test
  void aBrowserFailureHoldsTheBrowserUntilItsFirstPage() throws Exception {
    Path file = guideFile();
    GuideWindow guide = pendingGuide(file);
    guide.fail("Mock browser failure");
    assertTrue(guide.shell().isDisposed());
    assertEquals(List.of(file), fallbacks);
    assertHeldUntilLoaded(guide);
  }

  @Test
  void closingTheMainWindowHoldsTheBrowserUntilItsFirstPage() throws Exception {
    GuideWindow guide = pendingGuide(guideFile());
    shell.dispose();
    assertTrue(guide.shell().isDisposed());
    assertHeldUntilLoaded(guide);
  }

  /**
   * A browser whose page never loads: the window closes at once and the wait quit runs ends at the
   * bound. The factory waits for the browser's own first page and then refuses every location, so
   * the guide's load never completes and WebView2 has its controller when the bound disposes it.
   */
  @Test
  void closeAndQuitFinishAtTheBoundWhenThePageNeverLoads() throws Exception {
    GuideWindow guide =
        GuideWindow.create(
            shell,
            guideFile(),
            fallback(),
            new GuideWindow.BrowserFactory() {
              @Override
              public Browser create(Composite parent) {
                Browser browser = GuideWindow.BROWSER.create(parent);
                awaitCreated(browser);
                browser.addLocationListener(
                    new LocationAdapter() {
                      @Override
                      public void changing(LocationEvent event) {
                        event.doit = false;
                      }
                    });
                return browser;
              }
            },
            GuideWindow.LOAD_BOUND_MILLIS);
    assumeTrue(guide != null, "no browser widget");
    assertFalse(guide.created());
    Browser browser = guide.browser();
    record(browser);
    BrowserRetirement.of(display).setBound(SHORT_BOUND_MILLIS);
    guide.shell().close();
    assertFalse(browser.isDisposed());
    assertTrue(BrowserRetirement.of(display).held().contains(browser));
    MainWindow.awaitClosedBrowsers(display);
    assertTrue(disposed[0], "the bound disposed the browser");
    assertFalse(loaded[0], "no page loaded");
    assertTrue(BrowserRetirement.of(display).held().isEmpty());
    assertHolderReleased();
  }

  /**
   * Loads an empty page and dispatches events until its {@code completed} event, so WebView2 has
   * its controller before the browser is used.
   */
  private void awaitCreated(Browser browser) {
    final boolean[] done = new boolean[1];
    ProgressAdapter first =
        new ProgressAdapter() {
          @Override
          public void completed(ProgressEvent event) {
            done[0] = true;
          }
        };
    browser.addProgressListener(first);
    browser.setText("<html><body></body></html>", false);
    await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return done[0];
          }
        },
        "the browser's first page loaded");
    browser.removeProgressListener(first);
  }
}
