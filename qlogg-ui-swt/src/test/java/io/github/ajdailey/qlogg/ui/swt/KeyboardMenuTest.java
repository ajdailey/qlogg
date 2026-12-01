package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import io.github.ajdailey.qlogg.ui.swt.platform.KeyBehavior;
import io.github.ajdailey.qlogg.ui.swt.platform.KeyboardMenu;
import io.github.ajdailey.qlogg.ui.swt.platform.MenuBehavior;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Item;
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

  /** The event loop time a scroll the request starts gets to settle; GTK animates it. */
  private static final Duration SETTLE = Duration.ofMillis(500);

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
  void aRowCutAtTheBottomGetsItsPointAfterAnyScroll() {
    for (int i = 8; i < 40; i++) {
      new TableItem(table, SWT.NONE).setText("row " + i);
      new TreeItem(tree, SWT.NONE).setText("row " + i);
    }
    drain();
    TableItem row = (TableItem) cutAtBottom(table, table.getItemHeight());
    table.select(table.indexOf(row));
    assertAfterScroll(table, row, request(table));
    TreeItem node = (TreeItem) cutAtBottom(tree, tree.getItemHeight());
    tree.select(node);
    assertAfterScroll(tree, node, request(tree, node));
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

  /** Sends a keyboard {@code MenuDetect} placed below the selected row; returns its point. */
  private static Point request(final Table control) {
    return request(
        control,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            KeyboardMenu.place(event, KeyboardMenu.below(control));
          }
        });
  }

  private static Point request(final Tree control, final TreeItem item) {
    return request(
        control,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            KeyboardMenu.place(event, KeyboardMenu.below(control, item));
          }
        });
  }

  private static Point request(Control control, Listener place) {
    control.addListener(SWT.MenuDetect, place);
    Event event = new Event();
    event.detail = SWT.MENU_KEYBOARD;
    control.notifyListeners(SWT.MenuDetect, event);
    control.removeListener(SWT.MenuDetect, place);
    return new Point(event.x, event.y);
  }

  /**
   * Checks a requested point against the row's bottom left once any scroll has settled, clamped to
   * the control's bottom border.
   */
  private void assertAfterScroll(Control control, Item item, Point requested) {
    final long until = System.nanoTime() + SETTLE.toNanos();
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return System.nanoTime() > until;
          }
        },
        BOUND);
    int bottom = Math.min(extent(control, item)[1], visibleBottom(control));
    Point expected = MenuBehavior.PLATFORM.popupLocation(control.toDisplay(bounds(item).x, bottom));
    assertEquals(expected, requested, "row bottom after any scroll, clamped");
  }

  /** Returns a row's first and past-last pixel rows that {@code getItem(Point)} maps to it. */
  private static int[] extent(Control control, Item item) {
    Rectangle bounds = bounds(item);
    int top = Integer.MAX_VALUE;
    int bottom = -1;
    for (int y = bounds.y - 2 * bounds.height; y <= bounds.y + 3 * bounds.height; y++) {
      if (itemAt(control, new Point(bounds.x + 1, y)) == item) {
        top = Math.min(top, y);
        bottom = y + 1;
      }
    }
    return new int[] {top, bottom};
  }

  /** Returns the control's lowest pixel row inside its border, in its own coordinates. */
  private static int visibleBottom(Control control) {
    Rectangle frame = control.getBounds();
    int y = frame.y + frame.height - control.getBorderWidth();
    return control.toControl(control.getParent().toDisplay(frame.x, y)).y;
  }

  /**
   * Sizes a control so the lowest row it shows has about half its height past the bottom border,
   * from the row's top and the item height read at run time, and returns that row.
   */
  private Item cutAtBottom(Control control, int height) {
    int top = extent(control, lowestRow(control))[0];
    Point size = control.getSize();
    control.setSize(size.x, size.y + top + height / 2 - visibleBottom(control));
    drain();
    Item row = lowestRow(control);
    top = extent(control, row)[0];
    int bottom = visibleBottom(control);
    String where = "row top " + top + ", item height " + height + ", visible bottom " + bottom;
    assertTrue(top + height > bottom + 1, "the row is cut at the bottom: " + where);
    return row;
  }

  /** Returns the row at the lowest pixel row inside the control's bottom border. */
  private static Item lowestRow(Control control) {
    int bottom = visibleBottom(control);
    for (int y = bottom - 1; y > bottom - 200; y--) {
      Item at = itemAt(control, new Point(20, y));
      if (at != null) {
        return at;
      }
    }
    throw new AssertionError("no row above the visible bottom " + bottom);
  }

  private static Item itemAt(Control control, Point at) {
    return control instanceof Table rows ? rows.getItem(at) : ((Tree) control).getItem(at);
  }

  private static Rectangle bounds(Item item) {
    return item instanceof TableItem row ? row.getBounds(0) : ((TreeItem) item).getBounds(0);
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
