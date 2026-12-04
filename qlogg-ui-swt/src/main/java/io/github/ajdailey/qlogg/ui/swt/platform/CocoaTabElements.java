package io.github.ajdailey.qlogg.ui.swt.platform;

import io.github.ajdailey.qlogg.app.i18n.Mnemonics;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import java.util.HashMap;
import java.util.Map;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.Accessible;
import org.eclipse.swt.accessibility.AccessibleActionAdapter;
import org.eclipse.swt.accessibility.AccessibleActionEvent;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleControlAdapter;
import org.eclipse.swt.accessibility.AccessibleControlEvent;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;

/**
 * One lightweight {@link Accessible} per tab of a {@link CTabFolder} on cocoa, each answering
 * {@code AXShowMenu} for its own tab ({@link AccessibleLabels#openTabMenuOnAction}). The folder's
 * {@code AXChildren} and hit test answer these elements in place of SWT's child-id tab elements;
 * {@code AXTabs} and the focused element stay SWT's, whose action is the folder's and opens the
 * selected tab's menu. Each element answers the role, name, tool tip, bounds, state and selection
 * {@code CTabFolder} answers for its child id. Call on the UI thread.
 */
final class CocoaTabElements extends AccessibleControlAdapter {
  private final CTabFolder folder;
  private final Map<CTabItem, Accessible> elements = new HashMap<CTabItem, Accessible>();

  /**
   * Creates the listener answering a folder's tab elements; add it to the folder's accessible.
   *
   * @param folder the folder
   */
  CocoaTabElements(CTabFolder folder) {
    this.folder = folder;
  }

  /** Adds {@link CocoaAccessibleLabels#TABS_MARK}, which keeps the elements out of AXTabs. */
  @Override
  public void getChildCount(AccessibleControlEvent event) {
    if (event.childID == ACC.CHILDID_SELF
        && event.detail >= 0
        && event.detail < CocoaAccessibleLabels.TABS_MARK) {
      event.detail += CocoaAccessibleLabels.TABS_MARK;
    }
  }

  /** Replaces each tab's child id in {@code AXChildren} with the tab's element. */
  @Override
  public void getChildren(AccessibleControlEvent event) {
    if (event.childID != ACC.CHILDID_SELF
        || event.detail >= CocoaAccessibleLabels.TABS_MARK
        || event.children == null
        || folder.isDisposed()) {
      return;
    }
    Object[] children = event.children.clone();
    for (int i = 0; i < children.length; i++) {
      if (children[i] instanceof Integer id && id >= 0 && id < folder.getItemCount()) {
        children[i] = element(folder.getItem(id));
      }
    }
    event.children = children;
  }

  /** Answers a hit on a tab with the tab's element. */
  @Override
  public void getChildAtPoint(AccessibleControlEvent event) {
    if (event.childID >= 0 && event.childID < folder.getItemCount()) {
      event.accessible = element(folder.getItem(event.childID));
    }
  }

  /**
   * Returns a tab's element, creating it on first use; it is disposed with the tab.
   *
   * @param item the tab
   * @return the element
   */
  Accessible element(final CTabItem item) {
    Accessible element = elements.get(item);
    if (element != null) {
      return element;
    }
    final Accessible created = new Accessible(folder.getAccessible());
    created.addAccessibleListener(new TabText(item));
    created.addAccessibleControlListener(new TabState(folder, item));
    created.addAccessibleActionListener(new TabMenu(folder, item));
    elements.put(item, created);
    item.addListener(
        SWT.Dispose,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            elements.remove(item);
            created.dispose();
          }
        });
    return created;
  }

  /** The tab's text and tool tip through {@link Mnemonics#plain}. */
  static final class TabText extends AccessibleAdapter {
    private final CTabItem item;

    TabText(CTabItem item) {
      this.item = item;
    }

    @Override
    public void getName(AccessibleEvent event) {
      if (event.childID == ACC.CHILDID_SELF && !item.isDisposed()) {
        event.result = Mnemonics.plain(item.getText());
      }
    }

    @Override
    public void getHelp(AccessibleEvent event) {
      if (event.childID == ACC.CHILDID_SELF && !item.isDisposed()) {
        event.result = Mnemonics.plain(item.getToolTipText());
      }
    }
  }

  /** The tab item role, the tab's display bounds, its state, focus and selection. */
  static final class TabState extends AccessibleControlAdapter {
    private final CTabFolder folder;
    private final CTabItem item;

    TabState(CTabFolder folder, CTabItem item) {
      this.folder = folder;
      this.item = item;
    }

    private boolean selected() {
      return !folder.isDisposed() && folder.getSelection() == item;
    }

    @Override
    public void getRole(AccessibleControlEvent event) {
      if (event.childID == ACC.CHILDID_SELF) {
        event.detail = ACC.ROLE_TABITEM;
      }
    }

    @Override
    public void getChildCount(AccessibleControlEvent event) {
      event.detail = 0;
    }

    @Override
    public void getLocation(AccessibleControlEvent event) {
      if (event.childID != ACC.CHILDID_SELF || item.isDisposed() || !item.isShowing()) {
        return;
      }
      Rectangle bounds = item.getBounds();
      Point at = folder.toDisplay(bounds.x, bounds.y);
      event.x = at.x;
      event.y = at.y;
      event.width = bounds.width;
      event.height = bounds.height;
    }

    @Override
    public void getState(AccessibleControlEvent event) {
      if (event.childID != ACC.CHILDID_SELF || item.isDisposed()) {
        return;
      }
      boolean focused = folder.isFocusControl();
      int state = ACC.STATE_SELECTABLE | (focused ? ACC.STATE_FOCUSABLE : 0);
      if (selected()) {
        state |= ACC.STATE_SELECTED | (focused ? ACC.STATE_FOCUSED : 0);
      }
      event.detail = state;
    }

    @Override
    public void getFocus(AccessibleControlEvent event) {
      event.childID = selected() && folder.isFocusControl() ? ACC.CHILDID_SELF : ACC.CHILDID_NONE;
    }

    @Override
    public void getSelection(AccessibleControlEvent event) {
      event.childID = selected() ? ACC.CHILDID_SELF : ACC.CHILDID_NONE;
    }
  }

  /**
   * {@link CocoaAccessibleLabels#SHOW_MENU} as the only action: on an unselected tab, focuses the
   * folder and selects the tab with the {@code SWT.Selection} event a click sends, then opens the
   * folder's menu through {@link KeyboardMenu#open}, whose {@code MenuDetect} places it below the
   * selected tab. Focusing the folder first keeps the keyboard focus on the tab row; a {@code
   * Selection} listener may focus the tab's content when the folder is not the focus control.
   */
  static final class TabMenu extends AccessibleActionAdapter {
    private final CTabFolder folder;
    private final CTabItem item;

    TabMenu(CTabFolder folder, CTabItem item) {
      this.folder = folder;
      this.item = item;
    }

    @Override
    public void getActionCount(AccessibleActionEvent event) {
      event.count = 1;
    }

    @Override
    public void getName(AccessibleActionEvent event) {
      if (event.index == 0) {
        event.result = CocoaAccessibleLabels.SHOW_MENU;
      }
    }

    @Override
    public void getDescription(AccessibleActionEvent event) {
      if (event.index == 0) {
        event.result = UiText.ACCESSIBLE_SHOW_MENU.text();
      }
    }

    @Override
    public void doAction(AccessibleActionEvent event) {
      if (event.index != 0 || item.isDisposed() || folder.isDisposed()) {
        return;
      }
      if (folder.getSelection() != item) {
        folder.forceFocus();
        folder.setSelection(item);
        Event selection = new Event();
        selection.item = item;
        folder.notifyListeners(SWT.Selection, selection);
      }
      if (!item.isDisposed() && folder.getSelection() == item) {
        KeyboardMenu.open(folder);
      }
      event.result = ACC.OK;
    }
  }
}
