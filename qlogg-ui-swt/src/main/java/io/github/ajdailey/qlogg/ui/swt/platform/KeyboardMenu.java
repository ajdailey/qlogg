package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeItem;

/**
 * Where a context menu opened from the keyboard (Shift+F10, the Menu key) shows: below the focused
 * row, tab or caret. SWT reports the pointer for a {@code Table}, {@code Tree} or {@code Canvas} on
 * GTK 3 and for a {@code Tree} or {@code Canvas} on win32, so a {@code MenuDetect} listener with
 * detail {@link SWT#MENU_KEYBOARD} sets {@code event.x} and {@code event.y} through {@link #place};
 * SWT then shows a control's {@code setMenu} menu at that point. Each point is in display
 * coordinates and clamped into the control. A row's bottom is found with {@code getItem(Point)},
 * which counts a header the way the pointer does: GTK 4 leaves the header out of {@code getBounds}.
 * Call on the UI thread.
 */
public final class KeyboardMenu {
  private KeyboardMenu() {}

  /**
   * Places a keyboard menu event so the menu's top left shows at a point: the event takes {@link
   * MenuBehavior#popupLocation}, which on cocoa lies below the point.
   *
   * @param event the {@code MenuDetect} event
   * @param at where the menu's top left shows, in display coordinates
   */
  public static void place(Event event, Point at) {
    Point requested = MenuBehavior.PLATFORM.popupLocation(at);
    event.x = requested.x;
    event.y = requested.y;
  }

  /**
   * Opens a control's context menu as a keyboard request: sends a {@code MenuDetect} with detail
   * {@link SWT#MENU_KEYBOARD} at the control's top left, then shows the control's menu at the
   * event's point unless a listener cleared {@code doit}.
   *
   * @param control the control
   */
  public static void open(Control control) {
    Point at = control.toDisplay(0, 0);
    Event detect = new Event();
    detect.x = at.x;
    detect.y = at.y;
    detect.detail = SWT.MENU_KEYBOARD;
    control.notifyListeners(SWT.MenuDetect, detect);
    if (control.isDisposed() || !detect.doit) {
      return;
    }
    Menu menu = control.getMenu();
    if (menu != null && !menu.isDisposed()) {
      menu.setLocation(detect.x, detect.y);
      menu.setVisible(true);
    }
  }

  /**
   * Returns the point below a table's selected row, or the table's top left without one.
   *
   * @param table the table
   * @return the point
   */
  public static Point below(Table table) {
    int row = table.getSelectionIndex();
    if (row < 0) {
      return clamped(table, 0, 0);
    }
    TableItem item = table.getItem(row);
    Rectangle bounds = item.getBounds(0);
    int bottom = -1;
    for (int y = bounds.y; y <= bounds.y + bounds.height + table.getHeaderHeight(); y++) {
      if (table.getItem(new Point(bounds.x + 1, y)) == item) {
        bottom = y + 1;
      }
    }
    return clamped(table, bounds.x, bottom < 0 ? bounds.y + bounds.height : bottom);
  }

  /**
   * Returns the point below a tree row, or the tree's top left for null.
   *
   * @param tree the tree
   * @param item the row, or null
   * @return the point
   */
  public static Point below(Tree tree, TreeItem item) {
    if (item == null || item.isDisposed()) {
      return clamped(tree, 0, 0);
    }
    Rectangle bounds = item.getBounds(0);
    int bottom = -1;
    for (int y = bounds.y; y <= bounds.y + bounds.height + tree.getHeaderHeight(); y++) {
      if (tree.getItem(new Point(bounds.x + 1, y)) == item) {
        bottom = y + 1;
      }
    }
    return clamped(tree, bounds.x, bottom < 0 ? bounds.y + bounds.height : bottom);
  }

  /**
   * Returns the point below a tab.
   *
   * @param folder the folder
   * @param item the tab
   * @return the point
   */
  public static Point below(CTabFolder folder, CTabItem item) {
    Rectangle bounds = item.getBounds();
    return clamped(folder, bounds.x, bounds.y + bounds.height);
  }

  /**
   * Returns a point of a control, clamped into its size, in display coordinates.
   *
   * @param control the control
   * @param x pixels from its left
   * @param y pixels from its top
   * @return the point
   */
  public static Point clamped(Control control, int x, int y) {
    Point size = control.getSize();
    return control.toDisplay(
        Math.max(0, Math.min(x, size.x - 1)), Math.max(0, Math.min(y, size.y - 1)));
  }
}
