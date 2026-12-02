package io.github.ajdailey.qlogg.ui.swt.platform;

import io.github.ajdailey.qlogg.app.i18n.UiText;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleActionAdapter;
import org.eclipse.swt.accessibility.AccessibleActionEvent;
import org.eclipse.swt.accessibility.AccessibleActionListener;
import org.eclipse.swt.accessibility.AccessibleControlAdapter;
import org.eclipse.swt.accessibility.AccessibleControlEvent;
import org.eclipse.swt.accessibility.AccessibleListener;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.widgets.Control;

/**
 * cocoa: the name is also the description, the control reports a group role, and an {@code
 * AXShowMenu} action opens a control's menu, a tab's opens that tab's.
 */
final class CocoaAccessibleLabels implements AccessibleLabels {
  /** Reports {@link ACC#ROLE_GROUP} for the control itself. */
  static final AccessibleControlAdapter GROUP_ROLE =
      new AccessibleControlAdapter() {
        @Override
        public void getRole(AccessibleControlEvent event) {
          if (event.childID == ACC.CHILDID_SELF) {
            event.detail = ACC.ROLE_GROUP;
          }
        }
      };

  /** The cocoa name of the show-menu action, {@code NSAccessibilityShowMenuAction}. */
  static final String SHOW_MENU = "AXShowMenu";

  /**
   * Added once to a folder's child count. SWT's {@code AXTabs} answer passes the count on to {@code
   * getChildren}, and its {@code AXChildren} answer replaces it with 0 or {@link ACC#VISIBLE}, so
   * the mark keeps {@link CocoaTabElements} out of {@code AXTabs}.
   */
  static final int TABS_MARK = 1 << 20;

  @Override
  public void describe(Control control, AccessibleListener description) {
    control.getAccessible().addAccessibleListener(description);
    control.getAccessible().addAccessibleControlListener(GROUP_ROLE);
  }

  @Override
  public void openMenuOnAction(Control control) {
    control.getAccessible().addAccessibleActionListener(showMenu(control));
  }

  @Override
  public void openTabMenuOnAction(CTabFolder folder) {
    openMenuOnAction(folder);
    folder.getAccessible().addAccessibleControlListener(new CocoaTabElements(folder));
  }

  /**
   * Returns a listener answering {@link #SHOW_MENU} as the control's only action, which opens its
   * menu through {@link KeyboardMenu#open}.
   */
  static AccessibleActionListener showMenu(final Control control) {
    return new AccessibleActionAdapter() {
      @Override
      public void getActionCount(AccessibleActionEvent event) {
        event.count = 1;
      }

      @Override
      public void getName(AccessibleActionEvent event) {
        if (event.index == 0) {
          event.result = SHOW_MENU;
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
        if (event.index == 0 && !control.isDisposed()) {
          KeyboardMenu.open(control);
          event.result = ACC.OK;
        }
      }
    };
  }
}
