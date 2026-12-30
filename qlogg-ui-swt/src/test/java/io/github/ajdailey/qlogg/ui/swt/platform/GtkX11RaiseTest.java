package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.ui.swt.EventLoop;
import io.github.ajdailey.qlogg.ui.swt.Gtk4;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * {@link GtkX11Raise}: the SWT internals it reflects on still exist in this SWT, a title rewrite
 * yields an X server time, and a raise activates the shell. A failing resolution test after an SWT
 * upgrade names the class to update.
 */
@Tag("swt")
class GtkX11RaiseTest {
  private static final Duration BOUND = Duration.ofSeconds(10);

  private Display display;

  @BeforeEach
  void open() {
    display = new Display();
  }

  @AfterEach
  void close() {
    display.dispose();
  }

  private static boolean gtk3OnX11() {
    return !Gtk4.active() && "x11".equals(System.getProperty(PlatformTraits.GDK_BACKEND));
  }

  @Test
  @EnabledOnOs(OS.LINUX)
  void membersResolve() {
    assertTrue(new GtkX11Raise().supported());
  }

  @Test
  void onlyGtk3OnX11RaisesWithTheServerTime() {
    if ("gtk".equals(SWT.getPlatform()) && gtk3OnX11()) {
      assertInstanceOf(GtkX11Raise.class, WindowRaise.PLATFORM);
    } else {
      assertInstanceOf(NativeRaise.class, WindowRaise.PLATFORM);
    }
  }

  @Test
  @EnabledOnOs(OS.LINUX)
  void aTitleRewriteGivesTheServerTimeAndKeepsTheTitle() throws Exception {
    assumeTrue(gtk3OnX11(), "GTK 3 on X11");
    final Shell shell = new Shell(display, SWT.SHELL_TRIM);
    shell.setText("qlogg-raise-" + System.nanoTime());
    String title = shell.getText();
    shell.setSize(300, 200);
    shell.open();
    final GtkX11Raise raise = new GtkX11Raise();
    final long window = raise.gdkWindow(shell);
    final long first = Integer.toUnsignedLong(raise.serverTime(shell, window));
    final long[] second = {first};
    // Rereads until the server's millisecond clock moves on.
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            try {
              second[0] = Integer.toUnsignedLong(raise.serverTime(shell, window));
            } catch (ReflectiveOperationException e) {
              throw new AssertionError(e);
            }
            return second[0] != first;
          }
        },
        BOUND);
    assertTrue(first != 0 && second[0] > first, first + " then " + second[0]);
    assertEquals(title, shell.getText());
    assertTrue(raise.supported());
  }

  /** A call that leaves one of its title events queued gives the next call the earlier time. */
  @Test
  @EnabledOnOs(OS.LINUX)
  void eachCallGivesItsOwnServerTime() throws Exception {
    assumeTrue(gtk3OnX11(), "GTK 3 on X11");
    Shell shell = new Shell(display, SWT.SHELL_TRIM);
    shell.setText("mock title");
    shell.setSize(300, 200);
    shell.open();
    GtkX11Raise raise = new GtkX11Raise();
    long window = raise.gdkWindow(shell);
    long first = Integer.toUnsignedLong(raise.serverTime(shell, window));
    // The elapsed time is the contract: no event loop turn, so nothing else reads the queue.
    Thread.sleep(200);
    long second = Integer.toUnsignedLong(raise.serverTime(shell, window));
    assertTrue(first != 0 && second - first >= 150, first + " then " + second);
  }

  @Test
  @EnabledOnOs(OS.LINUX)
  void aRaiseActivatesTheShell() {
    assumeTrue(gtk3OnX11(), "GTK 3 on X11");
    final Shell back = new Shell(display, SWT.SHELL_TRIM);
    back.setSize(300, 200);
    back.open();
    Shell front = new Shell(display, SWT.SHELL_TRIM);
    front.setSize(300, 200);
    front.open();
    front.forceActive();
    EventLoop.runUntil(display, activeIs(front), BOUND);
    GtkX11Raise raise = new GtkX11Raise();
    raise.raise(back);
    assertTrue(
        EventLoop.runUntil(display, activeIs(back), BOUND), "active " + display.getActiveShell());
    assertTrue(raise.supported());
  }

  private BooleanSupplier activeIs(final Shell shell) {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return display.getActiveShell() == shell;
      }
    };
  }
}
