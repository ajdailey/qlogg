package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.accessibility.AccessibleListener;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.widgets.Control;

/**
 * How a screen reader takes a custom control's label and menu, one implementation per platform from
 * {@link PlatformTraits#accessibleLabels}. Call on the UI thread.
 */
public interface AccessibleLabels {
  /** The running platform's labels. */
  AccessibleLabels PLATFORM = PlatformTraits.PLATFORM.accessibleLabels();

  /**
   * Gives a named control the description and role the platform's screen reader needs. VoiceOver
   * reads a {@code Canvas} without a role as {@code SWTComposite} with a blank description and does
   * not read the accessible name, so on cocoa the control also reports its name as its description
   * and {@code ACC.ROLE_GROUP} as its role; elsewhere nothing is added.
   *
   * @param control the control
   * @param description answers {@code getDescription} with the name
   */
  void describe(Control control, AccessibleListener description);

  /**
   * Makes a screen reader's show-menu action open a control's context menu as a keyboard request
   * through {@link KeyboardMenu#open}. On cocoa an accessible action answers {@code AXShowMenu}
   * (VoiceOver's VO+Shift+M), described as {@code ACCESSIBLE_SHOW_MENU}. SWT lists its own {@code
   * AXShowMenu} for the control too, which opens the log view's menu on some calls only while the
   * pointer is off the window. Elsewhere nothing is added.
   *
   * @param control the control
   */
  void openMenuOnAction(Control control);

  /**
   * Makes a screen reader's show-menu action on a tab select that tab, keeping the keyboard focus
   * on the folder, and open its menu below it, and the action on the folder open the selected tab's
   * menu, both through {@link KeyboardMenu#open}. On cocoa SWT's action event carries no child id,
   * so each tab gets an element of its own ({@link CocoaTabElements}) in the folder's {@code
   * AXChildren} and hit test; the folder takes {@link #openMenuOnAction}. Elsewhere nothing is
   * added.
   *
   * @param folder the folder
   */
  void openTabMenuOnAction(CTabFolder folder);
}
