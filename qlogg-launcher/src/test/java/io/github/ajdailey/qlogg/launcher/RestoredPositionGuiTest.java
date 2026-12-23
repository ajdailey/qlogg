package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.SessionMode;
import io.github.ajdailey.qlogg.app.cli.StartupRequest;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.Session;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.DocumentController;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.model.Viewport;
import io.github.ajdailey.qlogg.ui.swt.MainWindow;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.eclipse.swt.widgets.Display;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A restored session's tab that is not shown at restore keeps its remembered top line, caret line
 * and column once it is first shown and sized.
 */
@Tag("swt")
class RestoredPositionGuiTest {
  private static final long BOUND_NANOS = TimeUnit.SECONDS.toNanos(20);
  private static final int LINES = 5000;
  private static final long TOP = 2000;
  private static final long CARET = 2010;
  private static final long COLUMN = 3;

  @TempDir Path temp;

  @Test
  void aHiddenRestoredTabKeepsItsTopLineWhenFirstShown() throws Exception {
    Path folder = temp.toRealPath();
    Path first = Files.writeString(folder.resolve("first.log"), "one\n");
    Path hidden = folder.resolve("hidden.log");
    StringBuilder text = new StringBuilder();
    for (int i = 1; i <= LINES; i++) {
      text.append(String.format("%05d 2026-11-01 12:00:00.000 INFO  mock event flagword%n", i));
    }
    Files.writeString(hidden, text, StandardCharsets.US_ASCII);
    Path last = Files.writeString(folder.resolve("last.log"), "three\n");
    ConfigStore settings = settings();
    Files.createDirectories(temp.resolve("settings"));
    settings.positions().put(hidden, TOP, CARET, COLUMN);
    assertTrue(settings.positions().save());
    assertTrue(
        settings
            .sessions()
            .save(
                new Session(
                    List.of(
                        new Session.Tab(first.toString(), "", false, new long[0]),
                        new Session.Tab(hidden.toString(), "", false, new long[0]),
                        new Session.Tab(last.toString(), "", false, new long[0])),
                    0)));

    final List<String> observed = new ArrayList<String>();
    Gui.Observer observer =
        new Gui.Observer() {
          @Override
          public void opened(
              final MainWindow window, final ApplicationController controller, Workers workers) {
            final Display display = window.shell().getDisplay();
            final long deadline = System.nanoTime() + BOUND_NANOS;
            display.timerExec(
                20,
                new Runnable() {
                  private DocumentController shown;

                  @Override
                  public void run() {
                    if (System.nanoTime() > deadline) {
                      observed.add("timed out " + (shown == null ? "restoring" : "showing"));
                      controller.shutdown();
                      return;
                    }
                    if (shown == null) {
                      shown = restored(controller, first, hidden);
                      if (shown != null) {
                        observed.add("rows before shown " + shown.viewport().rows());
                        controller.activate(shown);
                      }
                    } else if (shown.viewport().rows() > 1) {
                      Viewport viewport = shown.viewport();
                      observed.add("top " + viewport.topLine());
                      observed.add("caret " + shown.selection().caret().line());
                      observed.add("column " + shown.selection().caret().column());
                      controller.shutdown();
                      return;
                    }
                    display.timerExec(20, this);
                  }
                });
          }
        };
    PrintStream err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
    StartupRequest request =
        new StartupRequest(List.of(), false, SessionMode.LOAD, 800, 500, null, null, null, false);
    assertEquals(
        0,
        new Gui(request, settings, Preferences.DEFAULTS, err, observer, new RecordingPrograms())
            .run());
    assertEquals(
        List.of("rows before shown 1", "top " + TOP, "caret " + CARET, "column " + COLUMN),
        observed);
  }

  /**
   * Returns the hidden tab once the restore has opened the three tabs, shown the session's active
   * one ({@code first}) and indexed the hidden one, else null.
   */
  private static DocumentController restored(
      ApplicationController controller, Path first, Path hidden) {
    List<DocumentController> documents = controller.documents();
    if (documents.size() != 3) {
      return null;
    }
    DocumentController active = controller.activeDocument();
    if (active == null || !active.document().path().equals(first)) {
      return null;
    }
    for (DocumentController document : documents) {
      if (document.document().path().equals(hidden)
          && !document.document().status().indexing()
          && document.viewport().lineCount() == LINES) {
        return document;
      }
    }
    return null;
  }

  private ConfigStore settings() {
    return new ConfigStore(new SettingsLocation(SettingsMode.EXPLICIT, temp.resolve("settings")));
  }
}
