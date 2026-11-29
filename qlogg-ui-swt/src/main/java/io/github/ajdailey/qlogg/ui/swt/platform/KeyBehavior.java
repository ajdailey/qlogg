package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.Control;

/**
 * Key handling differences, one implementation per platform from {@link
 * PlatformTraits#keyBehavior}: which keys open a context menu.
 *
 * <table>
 *   <caption>Implementation per platform</caption>
 *   <tr><th>Platform</th><th>Class</th><th>Menu keys</th></tr>
 *   <tr><td>win32</td><td>{@link Win32KeyBehavior}</td><td>SWT: Shift+F10, Menu</td></tr>
 *   <tr><td>cocoa</td><td>{@link CocoaKeyBehavior}</td><td>none</td></tr>
 *   <tr><td>GTK 3</td><td>{@link Gtk3KeyBehavior}</td><td>SWT: Shift+F10, Menu</td></tr>
 *   <tr><td>GTK 4</td><td>{@link Gtk4KeyBehavior}</td><td>{@link #hookMenuKey}: Shift+F10</td></tr>
 * </table>
 */
public interface KeyBehavior {
  /** The running platform's key behavior. */
  KeyBehavior PLATFORM = PlatformTraits.PLATFORM.keyBehavior();

  /**
   * Makes Shift+F10 open a control's context menu where SWT sends no keyboard {@code MenuDetect}.
   * On GTK 4 a {@code KeyDown} listener consumes the key unless an earlier listener did, sends
   * {@code MenuDetect} with detail {@code SWT.MENU_KEYBOARD} at the control's top left, and, unless
   * a listener cleared {@code doit}, shows the control's menu at the event's point; GTK 4 delivers
   * no key for the Menu key. Elsewhere does nothing: SWT sends the event for Shift+F10 and the Menu
   * key.
   *
   * @param control a control with a {@code MenuDetect} listener or a menu
   */
  void hookMenuKey(Control control);
}
