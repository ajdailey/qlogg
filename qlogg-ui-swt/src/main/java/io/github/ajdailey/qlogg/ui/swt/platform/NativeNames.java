package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.ToolItem;

/**
 * Sets the name a screen reader reads for a tool item, which SWT on GTK 3 names from no Java
 * accessibility listener: SWT calls those listeners only for the controls it draws itself. Call on
 * the UI thread.
 *
 * <table>
 *   <caption>Implementation per platform</caption>
 *   <tr><th>Platform</th><th>Class</th></tr>
 *   <tr><td>GTK 3</td><td>{@link Gtk3NativeNames}</td></tr>
 *   <tr><td>GTK 4, win32, cocoa</td><td>{@link NoNativeNames}</td></tr>
 * </table>
 */
public interface NativeNames {
  /** This platform's names, chosen on first use by {@link PlatformTraits#nativeNames}. */
  NativeNames PLATFORM = PlatformTraits.PLATFORM.nativeNames();

  /**
   * Names a tool item. A failure logs one WARN and leaves the item unnamed.
   *
   * @param item the item
   * @param name the name
   */
  void name(ToolItem item, String name);
}
