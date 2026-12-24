package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.theme.ThemeMode;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ModalShells}: the innermost owner, the waits for a modal shell, a native dialog and a
 * disposed window, and a slot's deferred error and scratchpad. Ownership and visibility are read
 * through SWT; Xvfb has no window manager, so screen stacking is not checked.
 */
@Tag("swt")
class ModalShellsTest {
  private static final Duration BOUND = Duration.ofSeconds(10);

  private Display display;
  private SwtUiDispatcher ui;
  private Shell window;
  private Shell other;
  private final List<String> ran = new ArrayList<String>();
  @TempDir Path temp;

  @BeforeEach
  void open() {
    display = new Display();
    ui = new SwtUiDispatcher(display);
    window = new Shell(display);
    window.setText("window");
    window.open();
    other = new Shell(display);
    other.setText("other");
    other.open();
  }

  @AfterEach
  void close() {
    display.dispose();
  }

  private Shell modal(Shell owner, String title) {
    Shell shell = new Shell(owner, SWT.DIALOG_TRIM | SWT.APPLICATION_MODAL);
    shell.setText(title);
    shell.open();
    return shell;
  }

  private Runnable record(final String name) {
    return new Runnable() {
      @Override
      public void run() {
        ran.add(name);
      }
    };
  }

  private Supplier<Shell> current(final Shell shell) {
    return new Supplier<Shell>() {
      @Override
      public Shell get() {
        return shell;
      }
    };
  }

  private void until(BooleanSupplier condition, String what) {
    assertTrue(EventLoop.runUntil(display, condition, BOUND), what);
  }

  private BooleanSupplier ran(final String name) {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return ran.contains(name);
      }
    };
  }

  @Test
  void theOwnerIsTheInnermostVisibleModal() {
    assertSame(window, ModalShells.owner(window));
    Shell outer = modal(window, "outer");
    Shell inner = modal(outer, "inner");
    assertSame(inner, ModalShells.owner(window));
    inner.setVisible(false);
    assertSame(outer, ModalShells.owner(window));
  }

  @Test
  void whenClearRunsAtOnceWithNoModal() {
    ModalShells.whenClear(ui, current(window), record("task"));
    assertEquals(List.of("task"), ran);
    assertFalse(ModalShells.shown(display));
  }

  @Test
  void whenClearWaitsForAModalOfAnyWindow() {
    Shell own = modal(window, "own");
    ModalShells.whenClear(ui, current(window), record("own"));
    assertTrue(ran.isEmpty());
    own.dispose();
    until(ran("own"), "the task after the window's modal closed");
    Shell elsewhere = modal(other, "elsewhere");
    ModalShells.whenClear(ui, display, record("display"));
    assertTrue(ran.size() == 1 && ModalShells.shown(display));
    elsewhere.dispose();
    until(ran("display"), "the task after the other window's modal closed");
  }

  @Test
  void whenReachableRunsOverTheWindowsOwnModalAndWaitsForAnother() {
    Shell own = modal(window, "own");
    ModalShells.whenReachable(ui, current(window), record("own"));
    assertEquals(List.of("own"), ran);
    own.dispose();
    Shell elsewhere = modal(other, "elsewhere");
    ModalShells.whenReachable(ui, current(window), record("later"));
    assertEquals(List.of("own"), ran);
    elsewhere.dispose();
    until(ran("later"), "the task after the other window's modal closed");
  }

  @Test
  void aNativeDialogHoldsTheWait() {
    Shell top = NativeDialogs.enter(other);
    ModalShells.whenReachable(ui, current(window), record("task"));
    assertTrue(ran.isEmpty());
    NativeDialogs.leave(top);
    until(ran("task"), "the task after the native dialog returned");
  }

  @Test
  void aWindowDisposedWhileWaitingRunsTheTask() {
    modal(other, "elsewhere");
    ModalShells.whenClear(ui, current(window), record("task"));
    window.dispose();
    until(ran("task"), "the task for a disposed window");
  }

  @Test
  void aPromptClosedWhileWaitingNeverOpens() {
    Shell elsewhere = modal(other, "elsewhere");
    Runnable close =
        ModalShells.whenClearClosable(
            ui,
            current(window),
            new Supplier<Runnable>() {
              @Override
              public Runnable get() {
                ran.add("opened");
                return record("closed");
              }
            });
    close.run();
    elsewhere.dispose();
    // The marker timer is due after the recheck the wait scheduled before the close.
    ui.timerExec(ModalShells.RECHECK_MILLIS, record("marker"));
    until(ran("marker"), "the marker after the next recheck");
    assertEquals(List.of("marker"), ran);
  }

  @Test
  void anOpenPromptCloses() {
    Runnable close =
        ModalShells.whenClearClosable(
            ui,
            current(window),
            new Supplier<Runnable>() {
              @Override
              public Runnable get() {
                ran.add("opened");
                return record("closed");
              }
            });
    close.run();
    assertEquals(List.of("opened", "closed"), ran);
  }

  @Test
  void theStackingCheckNamesAShellNotOwnedByAVisibleModal() {
    Shell dialog = modal(window, "dialog");
    Shell owned = new Shell(dialog);
    Shell tool = new Shell(window);
    tool.setText("tool");
    assertNull(ModalStackingCheck.violation(owned));
    assertEquals("'tool' over 'dialog'", ModalStackingCheck.violation(tool));
  }

  private MainWindow mainWindow() {
    MainWindow main = new MainWindow(display, new RecordingPrograms());
    main.place(new WindowGeometry.Request(0, 0, 800, 500), null);
    main.open();
    return main;
  }

  private static Shell modalChild(Shell owner) {
    for (Shell child : owner.getShells()) {
      if (ModalShells.modal(child)) {
        return child;
      }
    }
    return null;
  }

  @Test
  void aSlotsErrorWaitsForAModalInAnotherWindowAndOpensOverItsOwn() {
    final MainWindow main = mainWindow();
    MainWindowSlot slot = new MainWindowSlot(main, new RecordingPrograms());
    Shell elsewhere = modal(other, "elsewhere");
    slot.showError("Mock error", "mock message");
    assertNull(modalChild(main.shell()));
    elsewhere.dispose();
    until(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return modalChild(main.shell()) != null;
          }
        },
        "the error after the other window's modal closed");
    Shell error = modalChild(main.shell());
    slot.showInfo("Mock info", "mock message");
    Shell info = ModalShells.owner(main.shell());
    assertNotSame(error, info);
    assertSame(error, info.getParent());
  }

  @Test
  void aSlotsScratchpadWaitsForTheWindowsOwnModal() throws IOException {
    try (SlotWindows windows =
        new SlotWindows(display, temp.resolve("config"), ThemeMode.LIGHT, null)) {
      windows.open(0, 0, 800, 500);
      MainWindowSlot slot = windows.slots.get(0);
      final MainWindow main = slot.window();
      Shell own = modal(main.shell(), "own");
      slot.showScratchpad("mock text", false);
      assertNull(main.scratchpad());
      own.dispose();
      until(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return main.scratchpad() != null && main.scratchpad().shell().isVisible();
            }
          },
          "the scratchpad after the window's modal closed");
    }
  }
}
