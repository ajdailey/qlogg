package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.theme.ThemeMode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ViewFocus} over two launcher-composed windows: a file shown in the window that is not
 * active leaves the activation with the other window and focuses its view at its next activation; a
 * file handed to that window focuses its view through the raise, with no activation event.
 */
@Tag("swt")
class ViewFocusGuiTest {
  @TempDir Path temp;

  private Display display;
  private SlotWindows windows;
  private ApplicationController first;
  private MainWindow firstWindow;
  private Shell secondShell;
  // Shells in the order their activation events arrive.
  private final List<Shell> activated = new ArrayList<Shell>();

  @AfterEach
  void close() {
    try {
      if (windows != null) {
        windows.close();
        assertTrue(windows.failures.isEmpty(), windows.failures.toString());
      }
    } finally {
      if (display != null && !display.isDisposed()) {
        display.dispose();
      }
    }
  }

  @Test
  void aFileShownInTheInactiveWindowLeavesTheActivationAndFocusesAtActivation() throws IOException {
    openTwoWindowsWithTheSecondActive();
    activated.clear();
    first.open(List.of(new FileRequest(Files.writeString(temp.resolve("a.log"), "one\n"), 0)));
    assertTrue(windows.await(shows(first)), "the first window shows its file");
    assertSame(secondShell, display.getActiveShell(), "showing the file activated its window");
    assertFalse(firstWindow.canvas().control().isFocusControl());
    // A shell opened after the file showed: its activation arrives after any the file caused.
    Shell marker = new Shell(display);
    marker.setBounds(0, 450, 100, 50);
    marker.open();
    assertTrue(windows.await(lastActivated(marker)), "marker activation " + activated);
    assertEquals(List.of(marker), activated, "activations after the file showed");
    marker.dispose();

    firstWindow.shell().forceActive();
    assertTrue(
        windows.await(viewFocused()),
        "the first window's view takes the focus at activation " + activated);
  }

  @Test
  void aFileHandedToTheInactiveWindowFocusesItsViewThroughTheRaise() throws IOException {
    openTwoWindowsWithTheSecondActive();
    final Shell firstShell = firstWindow.shell();
    // The first window's listeners get no activation, as under a window manager that activates
    // late or never; the recording filter, added earlier, still sees it.
    display.addFilter(
        SWT.Activate,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (event.widget == firstShell) {
              event.type = SWT.None;
            }
          }
        });
    activated.clear();
    // The first window is the handoff target, as after the user last activated it.
    first.windowActivated();
    first
        .windowSet()
        .openHandoff(
            List.of(new FileRequest(Files.writeString(temp.resolve("b.log"), "two\n"), 0)), false);
    assertTrue(windows.await(shows(first)), "the first window shows the handed file");
    assertTrue(
        windows.await(viewFocused()), "the handed window's view takes the focus " + activated);
    assertTrue(activated.contains(firstShell), "the raise reached the window system " + activated);
  }

  /** Opens two windows and waits until the second has the activation, or skips. */
  private void openTwoWindowsWithTheSecondActive() throws IOException {
    display = new Display();
    windows = new SlotWindows(display, temp.resolve("config"), ThemeMode.LIGHT, null);
    first = windows.open(0, 0, 500, 400);
    windows.open(520, 0, 500, 400);
    firstWindow = windows.slots.get(0).window();
    secondShell = windows.slots.get(1).window().shell();
    display.addFilter(
        SWT.Activate,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (event.widget instanceof Shell shell) {
              activated.add(shell);
            }
          }
        });
    secondShell.forceActive();
    assumeTrue(
        windows.await(lastActivated(secondShell)), "the window cannot take focus on this desktop");
  }

  private BooleanSupplier shows(final ApplicationController window) {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return window.activeDocument() != null;
      }
    };
  }

  private BooleanSupplier viewFocused() {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return firstWindow.canvas() != null && firstWindow.canvas().control().isFocusControl();
      }
    };
  }

  private BooleanSupplier lastActivated(final Shell shell) {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return !activated.isEmpty() && activated.get(activated.size() - 1) == shell;
      }
    };
  }
}
