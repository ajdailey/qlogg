package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.accessibility.AccessibleListener;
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
   * pointer is off the window. SWT's action event carries no child id, so on a {@code CTabFolder}
   * every tab lists the action in place of its {@code AXPress}, and each opens the menu its
   * keyboard {@code MenuDetect} opens: the selected tab's. Elsewhere nothing is added.
   *
   * @param control the control
   */
  void openMenuOnAction(Control control);
}
