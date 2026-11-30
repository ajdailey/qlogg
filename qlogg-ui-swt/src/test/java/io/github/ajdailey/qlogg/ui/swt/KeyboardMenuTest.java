package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import io.github.ajdailey.qlogg.ui.swt.platform.KeyBehavior;
import io.github.ajdailey.qlogg.ui.swt.platform.KeyboardMenu;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeColumn;
import org.eclipse.swt.widgets.TreeItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * {@link KeyboardMenu}'s points on a table and a tree with a header, the point {@link
 * KeyboardMenu#place} requests, and Shift+F10 through {@link KeyBehavior#hookMenuKey}: one keyboard
 * {@code MenuDetect} per press on GTK 3 and GTK 4. GTK 4 sends none of its own and leaves a header
 * out of {@code getBounds}.
 */
@Tag("swt")
class KeyboardMenuTest {
  private static final Duration BOUND = Duration.ofSeconds(10);

  private Display display;
  private Shell shell;
  private Table table;
  private Tree tree;
  private final List<Integer> details = new ArrayList<Integer>();

  @BeforeEach
  void open() {
    display = new Display();
    shell = new Shell(display);
    shell.setLayout(null);
    table = new Table(shell, SWT.BORDER | SWT.FULL_SELECTION);
    table.setHeaderVisible(true);
    new TableColumn(table, SWT.NONE).setWidth(150);
    tree = new Tree(shell, SWT.BORDER | SWT.FULL_SELECTION);
    tree.setHeaderVisible(true);
    new TreeColumn(tree, SWT.NONE).setWidth(150);
    for (int i = 0; i < 8; i++) {
      new TableItem(table, SWT.NONE).setText("row " + i);
      new TreeItem(tree, SWT.NONE).setText("row " + i);
    }
    table.setBounds(10, 10, 180, 300);
    tree.setBounds(200, 10, 180, 300);
    table.addListener(
        SWT.MenuDetect,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            details.add(event.detail);
            event.doit = false;
          }
        });
    KeyBehavior.PLATFORM.hookMenuKey(table);
    shell.setSize(400, 340);
    shell.open();
    drain();
  }

  @AfterEach
  void close() {
    display.dispose();
  }

  private void drain() {
    while (display.readAndDispatch()) {
      // Runs queued work.
    }
  }

  @Test
  void placeRequestsAPointLowerByTheMacOsRiseOnCocoaOnly() {
    Event event = new Event();
    KeyboardMenu.place(event, new Point(40, 70));
    int rise = 0;
    if ("cocoa".equals(SWT.getPlatform())) {
      int version = OsTraits.current().macMajorVersion();
      rise = version > 0 && version <= 15 ? 6 : 1;
    }
    assertEquals(new Point(40, 70 + rise), new Point(event.x, event.y));
  }

  @Test
  void aPointBelowARowLiesOnItsBottomEdge() {
    table.setSelection(4);
    Point at = table.toControl(KeyboardMenu.below(table));
    assertSame(table.getItem(4), table.getItem(new Point(at.x + 1, at.y - 1)), "table at " + at);
    TreeItem row = tree.getItem(4);
    at = tree.toControl(KeyboardMenu.below(tree, row));
    assertSame(row, tree.getItem(new Point(at.x + 1, at.y - 1)), "tree at " + at);
    table.deselectAll();
    assertEquals(table.toDisplay(0, 0), KeyboardMenu.below(table));
    assertEquals(tree.toDisplay(0, 0), KeyboardMenu.below(tree, null));
  }

  @Test
  void aSentShiftF10RequestsAKeyboardMenuOnGtk4Only() {
    Event key = new Event();
    key.keyCode = SWT.F10;
    key.stateMask = SWT.SHIFT;
    table.notifyListeners(SWT.KeyDown, key);
    boolean gtk4 = Gtk4.active();
    assertEquals(gtk4 ? List.of(SWT.MENU_KEYBOARD) : List.of(), details);
    Event plain = new Event();
    plain.keyCode = SWT.F10;
    table.notifyListeners(SWT.KeyDown, plain);
    assertEquals(gtk4 ? 1 : 0, details.size(), "F10 alone");
  }

  @Test
  void aPostedShiftF10RequestsOneKeyboardMenu() {
    PostedInput.assumeGtk();
    shell.forceActive();
    table.forceFocus();
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return table.isFocusControl() || !table.forceFocus();
          }
        },
        BOUND);
    assumeTrue(table.isFocusControl(), "the table cannot take focus on this desktop");
    PostedInput.shiftF10(display);
    assertTrue(
        EventLoop.runUntil(
            display,
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return !details.isEmpty();
              }
            },
            BOUND),
        "a keyboard menu request");
    drain();
    assertEquals(List.of(SWT.MENU_KEYBOARD), details);
  }
}
