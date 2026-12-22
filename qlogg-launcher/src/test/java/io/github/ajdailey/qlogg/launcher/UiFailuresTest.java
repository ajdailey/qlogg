package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.config.ErrorExitMarker;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UiFailuresTest {
  @TempDir Path temp;

  private long now;
  private int quits;
  private final List<String> browserFailures = new ArrayList<String>();

  private UiFailures failures() {
    return failures(
        new Runnable() {
          @Override
          public void run() {
            quits++;
          }
        });
  }

  private UiFailures failures(Runnable quit) {
    return new UiFailures(
        new LongSupplier() {
          @Override
          public long getAsLong() {
            return now;
          }
        },
        quit,
        marker(),
        new CrashLog(temp),
        new UiFailures.BrowserFailures() {
          @Override
          public void fail(String reason) {
            browserFailures.add(reason);
          }
        });
  }

  private ErrorExitMarker marker() {
    return new ErrorExitMarker(new SettingsLocation(SettingsMode.EXPLICIT, temp));
  }

  private static RuntimeException failure() {
    return new IllegalStateException("mock failure");
  }

  /** An SWTError thrown from a frame in the browser package, as Edge's initialization throws. */
  private static SWTError browserError() {
    SWTError error = new SWTError(SWT.ERROR_UNSPECIFIED, "mock browser failure");
    error.setStackTrace(
        new StackTraceElement[] {
          new StackTraceElement("org.eclipse.swt.browser.Edge", "lambda$15", "Edge.java", 734),
          new StackTraceElement("org.eclipse.swt.widgets.Display", "readAndDispatch", null, 1)
        });
    return error;
  }

  @Test
  void tenFailuresWithinOneSecondKeepRunning() {
    UiFailures failures = failures();
    for (int i = 0; i < UiFailures.LIMIT; i++) {
      failures.runtime(failure());
    }
    assertFalse(failures.failed());
    assertEquals(0, quits);
    assertEquals(ErrorExitMarker.State.ABSENT, marker().read());
    assertNull(failures.exitText());
  }

  @Test
  void theEleventhFailureWithinOneSecondQuitsOnce() {
    UiFailures failures = failures();
    for (int i = 0; i <= UiFailures.LIMIT; i++) {
      now += UiFailures.WINDOW_NANOS / UiFailures.LIMIT;
      failures.runtime(failure());
    }
    assertTrue(failures.failed());
    assertEquals(1, quits);
    assertEquals(ErrorExitMarker.State.PENDING, marker().read());
    failures.runtime(failure());
    failures.error(new Error("mock error"));
    assertEquals(1, quits);
  }

  @Test
  void failuresSpreadOverMoreThanOneSecondKeepRunning() {
    UiFailures failures = failures();
    for (int i = 0; i < 100; i++) {
      now += UiFailures.WINDOW_NANOS / UiFailures.LIMIT + 1;
      failures.runtime(failure());
    }
    assertFalse(failures.failed());
    assertEquals(0, quits);
  }

  @Test
  void anSwtErrorKeepsRunning() {
    UiFailures failures = failures();
    failures.error(new SWTError("mock swt error"));
    assertFalse(failures.failed());
    assertEquals(0, quits);
    assertEquals(ErrorExitMarker.State.ABSENT, marker().read());
    assertTrue(browserFailures.isEmpty());
  }

  @Test
  void elevenSwtErrorsWithinOneSecondQuit() {
    UiFailures failures = failures();
    for (int i = 0; i < UiFailures.LIMIT; i++) {
      now += UiFailures.WINDOW_NANOS / UiFailures.LIMIT;
      failures.error(new SWTError("mock swt error"));
    }
    assertFalse(failures.failed());
    now += UiFailures.WINDOW_NANOS / UiFailures.LIMIT;
    failures.error(new SWTError("mock swt error"));
    assertTrue(failures.failed());
    assertEquals(1, quits);
  }

  @Test
  void anErrorQuits() {
    UiFailures failures = failures();
    failures.error(new Error("mock error"));
    assertTrue(failures.failed());
    assertEquals(1, quits);
    assertEquals(ErrorExitMarker.State.PENDING, marker().read());
  }

  @Test
  void aVirtualMachineErrorQuits() {
    UiFailures failures = failures();
    failures.error(new OutOfMemoryError("mock out of memory"));
    assertTrue(failures.failed());
    assertEquals(1, quits);
    assertEquals(ErrorExitMarker.State.PENDING, marker().read());
  }

  @Test
  void aBrowserFailureReachesTheGuideWindowsAndKeepsRunning() {
    UiFailures failures = failures();
    failures.error(browserError());
    failures.runtime(new IllegalStateException("mock wrapper", browserError()));
    failures.runtime(failure());
    assertEquals(List.of("mock browser failure", "mock wrapper"), browserFailures);
    assertFalse(failures.failed());
  }

  @Test
  void aBrowserFailureWithoutAMessageReachesTheGuideWindowsAsItsClassName() {
    IllegalStateException bare = new IllegalStateException();
    bare.setStackTrace(browserError().getStackTrace());
    failures().runtime(bare);
    assertEquals(List.of("IllegalStateException"), browserFailures);
  }

  @Test
  void aBrowserFrameIsFoundInTheFailureOrACause() {
    assertTrue(UiFailures.fromBrowser(browserError()));
    assertTrue(UiFailures.fromBrowser(new RuntimeException(new RuntimeException(browserError()))));
    assertFalse(UiFailures.fromBrowser(failure()));
  }

  @Test
  void theQuitWritesTheStackToACrashFileTheMarkerNames() throws Exception {
    UiFailures failures = failures();
    failures.error(new StackOverflowError("mock error"));
    Path crash = failures.crashFile();
    assertNotNull(crash);
    assertEquals(temp.resolve(FileLog.FOLDER).toRealPath(), crash.getParent().toRealPath());
    String text = Files.readString(crash, StandardCharsets.UTF_8);
    assertTrue(text.contains("java.lang.StackOverflowError: mock error"), text);
    assertTrue(text.contains("at io.github.ajdailey.qlogg.launcher.UiFailuresTest"), text);
    assertEquals(String.valueOf(crash.getFileName()), marker().crashFile());
    assertEquals(
        UiText.ERROR_EXIT_BOX.format("java.lang.StackOverflowError: mock error", crash),
        failures.exitText());
  }

  @Test
  void aFailedCrashFileWriteStillQuits() throws Exception {
    Files.createFile(temp.resolve(FileLog.FOLDER));
    UiFailures failures = failures();
    failures.error(new Error("mock error"));
    assertTrue(failures.failed());
    assertEquals(1, quits);
    assertNull(failures.crashFile());
    assertEquals(ErrorExitMarker.State.PENDING, marker().read());
    assertNull(marker().crashFile());
    assertEquals(
        UiText.ERROR_EXIT_BOX_NO_FILE.format("java.lang.Error: mock error"), failures.exitText());
  }

  @Test
  void aQuitThatThrowsIsLoggedAndEndsTheLoop() {
    UiFailures failures =
        failures(
            new Runnable() {
              @Override
              public void run() {
                quits++;
                throw new IllegalStateException("mock quit failure");
              }
            });
    assertFalse(failures.quitFailed());
    failures.error(new Error("mock error"));
    assertTrue(failures.failed());
    assertTrue(failures.quitFailed());
    assertEquals(1, quits);
    assertEquals(ErrorExitMarker.State.PENDING, marker().read());
    failures.error(new Error("mock error"));
    assertEquals(1, quits);
  }
}
