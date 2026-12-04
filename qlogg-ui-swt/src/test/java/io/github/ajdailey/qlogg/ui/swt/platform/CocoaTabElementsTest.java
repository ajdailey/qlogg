package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.i18n.Mnemonics;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.ui.swt.EventLoop;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleActionEvent;
import org.eclipse.swt.accessibility.AccessibleControlEvent;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The per-tab elements {@link CocoaTabElements} answers on every platform: {@code AXChildren} and
 * the hit test take them in place of the tabs' child ids, {@code AXTabs} keeps the child ids, and a
 * tab's show-menu action focuses the folder and selects that tab before the keyboard {@code
 * MenuDetect}. Pins against the action on any tab opening the selected tab's menu and against the
 * action moving the focus, and the VoiceOver cursor, to the tab's view.
 */
@Tag("swt")
class CocoaTabElementsTest {
  private static final Duration BOUND = Duration.ofSeconds(10);

  private Display display;
  private Shell shell;
  private CTabFolder folder;

  @BeforeEach
  void open() {
    display = new Display();
    shell = new Shell(display);
    shell.setLayout(null);
    shell.setBounds(100, 100, 480, 320);
    folder = new CTabFolder(shell, SWT.TOP | SWT.FLAT);
    folder.setBounds(10, 10, 440, 260);
    for (int i = 0; i < 2; i++) {
      CTabItem item = new CTabItem(folder, SWT.NONE);
      item.setText("tab && " + i);
      item.setControl(new Composite(folder, SWT.NONE));
    }
    folder.setSelection(0);
    shell.open();
  }

  @AfterEach
  void close() {
    display.dispose();
  }

  @Test
  void axChildrenAndTheHitTestAnswerEachTabsElementAndAxTabsKeepsTheIds() {
    CocoaTabElements elements = new CocoaTabElements(folder);
    AccessibleControlEvent event = new AccessibleControlEvent(folder.getAccessible());
    event.childID = ACC.CHILDID_SELF;
    event.detail = 2;
    elements.getChildCount(event);
    assertTrue(event.detail >= CocoaAccessibleLabels.TABS_MARK);
    Object other = new Object();
    Object[] ids = {Integer.valueOf(0), Integer.valueOf(1), other};
    event.children = ids.clone();
    elements.getChildren(event);
    assertArrayEquals(ids, event.children, "AXTabs keeps the child ids");
    event.detail = ACC.VISIBLE;
    elements.getChildren(event);
    Object[] expected = {
      elements.element(folder.getItem(0)), elements.element(folder.getItem(1)), other
    };
    assertArrayEquals(expected, event.children);
    AccessibleControlEvent hit = new AccessibleControlEvent(folder.getAccessible());
    hit.childID = 1;
    elements.getChildAtPoint(hit);
    assertSame(elements.element(folder.getItem(1)), hit.accessible);
  }

  @Test
  void aTabsElementAnswersItsNameRoleBoundsAndSelection() {
    CTabItem second = folder.getItem(1);
    AccessibleEvent name = new AccessibleEvent(folder.getAccessible());
    name.childID = ACC.CHILDID_SELF;
    new CocoaTabElements.TabText(second).getName(name);
    assertEquals("tab & 1", name.result);
    CocoaTabElements.TabState state = new CocoaTabElements.TabState(folder, second);
    AccessibleControlEvent event = new AccessibleControlEvent(folder.getAccessible());
    event.childID = ACC.CHILDID_SELF;
    state.getRole(event);
    assertEquals(ACC.ROLE_TABITEM, event.detail);
    state.getSelection(event);
    assertEquals(ACC.CHILDID_NONE, event.childID, "the unselected tab");
    folder.setSelection(1);
    state.getSelection(event);
    assertEquals(ACC.CHILDID_SELF, event.childID, "the selected tab");
    // CTabFolder lays the selected tab out again, and marks it showing, on its next layout.
    folder.layout(true, true);
    while (display.readAndDispatch()) {
      // drain
    }
    event.width = -1;
    state.getLocation(event);
    Rectangle bounds = second.getBounds();
    Point at = folder.toDisplay(bounds.x, bounds.y);
    assertEquals(new Rectangle(at.x, at.y, bounds.width, bounds.height), bounds(event));
  }

  /** Pins against VoiceOver reading a tab's help as the path with every {@code &} doubled. */
  @Test
  void aTabsElementReadsAnAmpersandInItsNameAndHelpAsWritten() {
    CTabItem second = folder.getItem(1);
    second.setText(Mnemonics.literal("x&y.csv"));
    second.setToolTipText(Mnemonics.literal("/mock/a&b/x&y.csv"));
    CocoaTabElements.TabText text = new CocoaTabElements.TabText(second);
    AccessibleEvent event = new AccessibleEvent(folder.getAccessible());
    event.childID = ACC.CHILDID_SELF;
    text.getName(event);
    assertEquals("x&y.csv", event.result);
    text.getHelp(event);
    assertEquals("/mock/a&b/x&y.csv", event.result);
  }

  @Test
  void anUnselectedTabsShowMenuActionSelectsItBeforeTheKeyboardMenuDetect() {
    final CTabItem second = folder.getItem(1);
    final List<String> seen = new ArrayList<String>();
    folder.addListener(
        SWT.Selection,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            seen.add("selection " + (event.item == second));
          }
        });
    folder.addListener(
        SWT.MenuDetect,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            seen.add(
                "menu "
                    + (event.detail == SWT.MENU_KEYBOARD)
                    + " "
                    + (folder.getSelection() == second));
            event.doit = false;
          }
        });
    CocoaTabElements.TabMenu menu = new CocoaTabElements.TabMenu(folder, second);
    AccessibleActionEvent event = new AccessibleActionEvent(folder.getAccessible());
    menu.getActionCount(event);
    assertEquals(1, event.count);
    event.index = 0;
    menu.getName(event);
    assertEquals(CocoaAccessibleLabels.SHOW_MENU, event.result);
    menu.getDescription(event);
    assertEquals(UiText.ACCESSIBLE_SHOW_MENU.text(), event.result);
    event.result = null;
    menu.doAction(event);
    assertEquals(ACC.OK, event.result);
    assertSame(second, folder.getSelection());
    assertEquals(List.of("selection true", "menu true true"), seen);
    seen.clear();
    menu.doAction(event);
    assertEquals(List.of("menu true true"), seen, "the selected tab sends no selection");
  }

  @Test
  void anUnselectedTabsShowMenuActionLeavesTheFocusOnTheFolder() {
    final Text field = new Text((Composite) folder.getItem(0).getControl(), SWT.SINGLE);
    field.setBounds(0, 0, 100, 24);
    final CTabItem second = folder.getItem(1);
    // TabStrip's Selection listener focuses the log view unless the folder has the focus.
    folder.addListener(
        SWT.Selection,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (!folder.isFocusControl()) {
              second.getControl().forceFocus();
            }
          }
        });
    folder.addListener(
        SWT.MenuDetect,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            event.doit = false;
          }
        });
    shell.forceActive();
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return field.forceFocus() && field.isFocusControl();
          }
        },
        BOUND);
    assumeTrue(field.isFocusControl(), "the field cannot take focus on this desktop");
    AccessibleActionEvent event = new AccessibleActionEvent(folder.getAccessible());
    event.index = 0;
    new CocoaTabElements.TabMenu(folder, second).doAction(event);
    assertSame(second, folder.getSelection());
    assertTrue(folder.isFocusControl(), "focus on " + display.getFocusControl());
  }

  private static Rectangle bounds(AccessibleControlEvent event) {
    return new Rectangle(event.x, event.y, event.width, event.height);
  }
}
