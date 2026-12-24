package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.ui.swt.EventLoop;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleActionEvent;
import org.eclipse.swt.accessibility.AccessibleActionListener;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The show-menu action {@link CocoaAccessibleLabels} adds. The listener case runs on every
 * platform; the cocoa case sends {@code accessibilityPerformAction:} to the view, the path
 * VoiceOver takes, and first records what SWT alone answers to {@code
 * target/diagnostics/cocoa-accessible/}.
 */
@Tag("swt")
class CocoaAccessibleLabelsTest {
  private static final Duration BOUND = EventLoop.BOUND;

  private Display display;
  private Shell shell;
  private final StringBuilder report = new StringBuilder();

  @BeforeEach
  void open() {
    display = new Display();
    shell = new Shell(display);
    shell.setLayout(null);
    shell.setBounds(100, 100, 480, 320);
  }

  @AfterEach
  void close() {
    display.dispose();
  }

  @Test
  void theShowMenuActionSendsAKeyboardMenuDetect() {
    Canvas canvas = new Canvas(shell, SWT.NONE);
    final int[] detail = {-1};
    canvas.addListener(
        SWT.MenuDetect,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            detail[0] = event.detail;
            event.doit = false;
          }
        });
    AccessibleActionListener listener = CocoaAccessibleLabels.showMenu(canvas);
    AccessibleActionEvent event = new AccessibleActionEvent(canvas.getAccessible());
    listener.getActionCount(event);
    assertEquals(1, event.count);
    event.index = 0;
    listener.getName(event);
    assertEquals(CocoaAccessibleLabels.SHOW_MENU, event.result);
    event.result = null;
    listener.getDescription(event);
    assertEquals(UiText.ACCESSIBLE_SHOW_MENU.text(), event.result);
    event.result = null;
    listener.doAction(event);
    assertEquals(ACC.OK, event.result);
    assertEquals(SWT.MENU_KEYBOARD, detail[0]);
  }

  @Test
  void axShowMenuOpensASetMenuOnlyControlsMenu() {
    assumeTrue("cocoa".equals(SWT.getPlatform()), "AXShowMenu is a cocoa action");
    Canvas canvas = new Canvas(shell, SWT.NONE);
    canvas.setBounds(10, 10, 300, 200);
    final Menu menu = new Menu(canvas);
    new MenuItem(menu, SWT.PUSH).setText("Copy");
    canvas.setMenu(menu);
    final int[] shown = {0};
    menu.addListener(
        SWT.Show,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            shown[0]++;
            display.timerExec(
                300,
                new Runnable() {
                  @Override
                  public void run() {
                    if (!menu.isDisposed()) {
                      menu.setVisible(false);
                    }
                  }
                });
          }
        });
    shell.open();
    canvas.setFocus();
    assertTrue(
        EventLoop.runUntil(
            display,
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return display.getFocusControl() == canvas;
              }
            },
            BOUND),
        "focus in the canvas");
    long view = CocoaObjc.view(canvas);
    report.append("SWT alone: actions ").append(CocoaObjc.actionNames(view)).append('\n');
    CocoaObjc.perform(view, CocoaAccessibleLabels.SHOW_MENU);
    EventLoop.drain(display, BOUND);
    report.append("SWT alone: shown ").append(shown[0]).append('\n');
    shown[0] = 0;
    new CocoaAccessibleLabels().openMenuOnAction(canvas);
    report.append("with the action: actions ").append(CocoaObjc.actionNames(view)).append('\n');
    CocoaObjc.perform(view, CocoaAccessibleLabels.SHOW_MENU);
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return shown[0] > 0;
          }
        },
        BOUND);
    report.append("with the action: shown ").append(shown[0]);
    CocoaObjc.save("show-menu", report);
    assertEquals(1, shown[0], report.toString());
  }
}
