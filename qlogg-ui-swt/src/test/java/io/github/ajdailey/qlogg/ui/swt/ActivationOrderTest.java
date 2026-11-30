package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * {@link ActivationOrder} orders shells by their last {@code SWT.Activate}, with the order {@link
 * ActivationOrder#raised} records counting as later activations. Activation events are sent
 * directly, since a window manager under Xvfb may not activate a shell.
 */
@Tag("swt")
class ActivationOrderTest {
  private Display display;
  private Shell owner;

  @BeforeEach
  void open() {
    display = new Display();
    owner = new Shell(display);
  }

  @AfterEach
  void close() {
    display.dispose();
  }

  @Test
  void ordersShellsByLastActivationAndKeepsTheRaisedOrder() {
    ActivationOrder order = new ActivationOrder(display);
    Shell log = new Shell(owner);
    Shell guide = new Shell(owner);
    Shell hex = new Shell(owner);
    Shell keys = new Shell(owner);
    log.notifyListeners(SWT.Activate, null);
    guide.notifyListeners(SWT.Activate, null);
    hex.notifyListeners(SWT.Activate, null);
    keys.notifyListeners(SWT.Activate, null);
    assertEquals(List.of(keys, hex, guide, log), order.topFirst(List.of(log, guide, hex, keys)));
    guide.notifyListeners(SWT.Activate, null);
    assertEquals(List.of(guide, keys, log), order.topFirst(List.of(log, guide, keys)));

    Shell reopenedLog = new Shell(owner);
    Shell reopenedGuide = new Shell(owner);
    Shell never = new Shell(owner);
    reopenedGuide.notifyListeners(SWT.Activate, null);
    reopenedLog.notifyListeners(SWT.Activate, null);
    order.raised(List.of(reopenedGuide, reopenedLog));
    assertEquals(
        List.of(reopenedGuide, reopenedLog, never),
        order.topFirst(List.of(never, reopenedLog, reopenedGuide)));
    reopenedGuide.dispose();
    hex.notifyListeners(SWT.Activate, null);
    assertEquals(List.of(hex, reopenedLog), order.topFirst(List.of(reopenedLog, hex)));
  }
}
