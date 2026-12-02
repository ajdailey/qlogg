package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.ui.swt.platform.NativeNames;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;

/**
 * Names a toolbar's items for screen readers through the toolbar's {@code Accessible}: the item at
 * the event's child id is named by the title {@link #name} gave it. SWT asks this listener for the
 * items on win32, where a child id is an item index. Cocoa names an item by its text or tool tip.
 * SWT on GTK does not consult Java listeners for the native items, so {@link #name} also names the
 * item through {@link NativeNames}.
 */
final class ToolBarNames extends AccessibleAdapter {
  private static final String KEY = "qlogg.toolBarNames";

  /** The item data key holding the item's name. */
  private static final String TITLE = "qlogg.toolBarNames.title";

  private final ToolBar bar;

  private ToolBarNames(ToolBar bar) {
    this.bar = bar;
  }

  /**
   * Names a toolbar's items from the titles {@link #name} gave them.
   *
   * @param bar the toolbar
   * @return the listener
   */
  static ToolBarNames attach(ToolBar bar) {
    ToolBarNames names = new ToolBarNames(bar);
    bar.getAccessible().addAccessibleListener(names);
    bar.setData(KEY, names);
    return names;
  }

  /**
   * Gives an item its name: kept for the toolbar's listener and set on the native item on GTK 3.
   *
   * @param item the item
   * @param title the name, without keys
   */
  static void name(ToolItem item, String title) {
    item.setData(TITLE, title);
    NativeNames.PLATFORM.name(item, title);
  }

  /**
   * Returns the listener attached to a toolbar.
   *
   * @param bar the toolbar
   * @return the listener, or null when none is attached
   */
  static ToolBarNames of(ToolBar bar) {
    return bar.getData(KEY) instanceof ToolBarNames names ? names : null;
  }

  @Override
  public void getName(AccessibleEvent event) {
    // ACC.CHILDID_SELF, -1, names the toolbar itself.
    if (event.childID < 0 || event.childID >= bar.getItemCount()) {
      return;
    }
    if (bar.getItem(event.childID).getData(TITLE) instanceof String title) {
      event.result = title;
    }
  }
}
