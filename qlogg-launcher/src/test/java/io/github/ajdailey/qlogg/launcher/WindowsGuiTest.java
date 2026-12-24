package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.cli.SessionMode;
import io.github.ajdailey.qlogg.app.cli.StartupRequest;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.WindowSet;
import io.github.ajdailey.qlogg.app.ipc.InstanceClient;
import io.github.ajdailey.qlogg.app.ipc.InstanceServer;
import io.github.ajdailey.qlogg.app.log.LogFiles;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.ui.swt.MainWindow;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A primary instance through {@link Gui}: New Window opens a second window, a handoff opens its
 * file in the window activated last, and quit closes both windows and removes the endpoint.
 */
@Tag("swt")
class WindowsGuiTest {
  private static final long BOUND_NANOS = TimeUnit.SECONDS.toNanos(30);

  @TempDir Path temp;

  @Test
  void aHandoffOpensInTheNewestWindowAndQuitClosesBoth() throws Exception {
    final Path settings = Files.createDirectory(temp.resolve("settings"));
    final Path first = Files.writeString(temp.resolve("first.log"), "one\n");
    final Path handed = Files.writeString(temp.resolve("handed.log"), "two\n");
    InstanceServer server = InstanceServer.claim(settings);
    assertNotNull(server);
    StartupRequest request =
        new StartupRequest(
            List.of(new FileRequest(first, 0)),
            false,
            SessionMode.DEFAULT,
            800,
            500,
            null,
            null,
            null,
            false);
    final List<String> observed = new CopyOnWriteArrayList<String>();
    final Workers[] owned = new Workers[1];
    Gui.Observer observer =
        new Gui.Observer() {
          @Override
          public void opened(
              MainWindow window, final ApplicationController controller, final Workers workers) {
            owned[0] = workers;
            final WindowSet set = controller.windowSet();
            final Display display = window.shell().getDisplay();
            // The shell the latest activation event reached.
            final Shell[] lastActivated = new Shell[1];
            display.addFilter(
                SWT.Activate,
                new Listener() {
                  @Override
                  public void handleEvent(Event event) {
                    if (event.widget instanceof Shell shell) {
                      lastActivated[0] = shell;
                    }
                  }
                });
            controller.execute(CommandId.NEW_WINDOW);
            observed.add("windows " + set.windows().size());
            awaitSecondActive(display, set, otherMainShell(display, window.shell()), lastActivated);
          }

          /**
           * The user activates the second window, as a window manager does on a click; the handoff
           * starts once its activation event has arrived and it is the target.
           */
          private void awaitSecondActive(
              final Display display,
              final WindowSet set,
              final Shell secondShell,
              final Shell[] lastActivated) {
            final ApplicationController second = set.windows().get(1);
            whenTrue(
                display,
                new BooleanSupplier() {
                  @Override
                  public boolean getAsBoolean() {
                    if (lastActivated[0] == secondShell && set.target() == second) {
                      return true;
                    }
                    if (lastActivated[0] != secondShell) {
                      secondShell.forceActive();
                    }
                    return false;
                  }
                },
                new Runnable() {
                  @Override
                  public void run() {
                    handOff(display, set, second);
                  }
                },
                new Runnable() {
                  @Override
                  public void run() {
                    observed.add("second window not active: last activation " + lastActivated[0]);
                    second.shutdown();
                  }
                });
          }

          /** Hands the file over from a worker and quits once each window shows one file. */
          private void handOff(
              Display display, final WindowSet set, final ApplicationController second) {
            final ApplicationController first = set.windows().get(0);
            owned[0].start(
                Workers.Kind.IPC,
                new Runnable() {
                  @Override
                  public void run() {
                    try {
                      InstanceClient.handOff(settings, List.of(new FileRequest(handed, 0)), false);
                      observed.add("handed");
                    } catch (IOException e) {
                      observed.add("handoff failed: " + e.getMessage());
                    }
                  }
                });
            Runnable quit =
                new Runnable() {
                  @Override
                  public void run() {
                    observed.add("second " + second.documents().size());
                    observed.add("first " + first.documents().size());
                    first.shutdown();
                  }
                };
            whenTrue(
                display,
                new BooleanSupplier() {
                  @Override
                  public boolean getAsBoolean() {
                    return second.documents().size() == 1 && first.documents().size() == 1;
                  }
                },
                quit,
                quit);
          }
        };
    PrintStream err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
    assertEquals(
        0,
        new Gui(
                request,
                new ConfigStore(new SettingsLocation(SettingsMode.EXPLICIT, settings)),
                Preferences.DEFAULTS,
                err,
                observer,
                server,
                LogFiles.NONE,
                new RecordingPrograms())
            .run());
    assertEquals(List.of("windows 2", "handed", "second 1", "first 1"), observed);
    assertFalse(Files.exists(settings.resolve("instance.endpoint")));
    assertTrue(owned[0].isClosed());
  }

  /**
   * Returns the visible top-level shell other than the given one.
   *
   * @param display the Display
   * @param first the first main window's shell
   * @return the shell
   */
  private static Shell otherMainShell(Display display, Shell first) {
    for (Shell shell : display.getShells()) {
      if (shell != first && shell.getParent() == null && shell.isVisible()) {
        return shell;
      }
    }
    throw new IllegalStateException("No second window shell");
  }

  /**
   * Polls a condition on the UI thread every 20 ms, bounded by {@link #BOUND_NANOS}.
   *
   * @param display the Display
   * @param condition the effect waited on
   * @param then runs once the condition holds
   * @param timedOut runs instead when the bound passes first
   */
  private static void whenTrue(
      final Display display,
      final BooleanSupplier condition,
      final Runnable then,
      final Runnable timedOut) {
    final long deadline = System.nanoTime() + BOUND_NANOS;
    display.timerExec(
        20,
        new Runnable() {
          @Override
          public void run() {
            if (condition.getAsBoolean()) {
              then.run();
            } else if (System.nanoTime() > deadline) {
              timedOut.run();
            } else {
              display.timerExec(20, this);
            }
          }
        });
  }

  /** A launch that connects before the primary's composition starts waits, then shows as a tab. */
  @Test
  void aHandoffSentBeforeTheFirstWindowOpensAsATab() throws Exception {
    final Path settings = Files.createDirectory(temp.resolve("settings"));
    final Path first = Files.writeString(temp.resolve("first.log"), "one\n");
    final Path handed = Files.writeString(temp.resolve("handed.log"), "two\n");
    InstanceServer server = InstanceServer.claim(settings);
    assertNotNull(server);
    final List<String> observed = new CopyOnWriteArrayList<String>();
    try (Workers client = new Workers(1, new Launcher.FailureLogger())) {
      client.start(
          Workers.Kind.IPC,
          new Runnable() {
            @Override
            public void run() {
              try {
                InstanceClient.handOff(settings, List.of(new FileRequest(handed, 0)), false);
                observed.add("handed");
              } catch (IOException e) {
                observed.add("handoff failed: " + e.getMessage());
              }
            }
          });
      Gui.Observer observer =
          new Gui.Observer() {
            @Override
            public void opened(
                MainWindow window, final ApplicationController controller, Workers workers) {
              final Display display = window.shell().getDisplay();
              final long deadline = System.nanoTime() + BOUND_NANOS;
              display.timerExec(
                  20,
                  new Runnable() {
                    @Override
                    public void run() {
                      if (controller.documents().size() == 2 || System.nanoTime() > deadline) {
                        observed.add("tabs " + controller.documents().size());
                        controller.shutdown();
                      } else {
                        display.timerExec(20, this);
                      }
                    }
                  });
            }
          };
      PrintStream err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
      StartupRequest request =
          new StartupRequest(
              List.of(new FileRequest(first, 0)),
              false,
              SessionMode.DEFAULT,
              800,
              500,
              null,
              null,
              null,
              false);
      assertEquals(
          0,
          new Gui(
                  request,
                  new ConfigStore(new SettingsLocation(SettingsMode.EXPLICIT, settings)),
                  Preferences.DEFAULTS,
                  err,
                  observer,
                  server,
                  LogFiles.NONE,
                  new RecordingPrograms())
              .run());
    }
    assertTrue(observed.contains("tabs 2"), observed.toString());
    assertTrue(observed.contains("handed"), observed.toString());
  }
}
