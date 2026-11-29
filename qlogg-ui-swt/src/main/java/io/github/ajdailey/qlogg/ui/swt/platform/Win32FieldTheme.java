package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Text;
import org.slf4j.LoggerFactory;

/**
 * win32: the theme of a {@link Text}, {@link Combo} or {@code Button} in a window built under the
 * light native setting while it waits for its rebuild. SWT 3.135 reads the setting when it creates
 * a control: under the dark one it gives a button and a colored field {@code DarkMode_Explorer}, a
 * bordered field {@code WS_BORDER} and a combo {@code DarkMode_CFD}, under the light one no theme
 * and {@code WS_EX_CLIENTEDGE}; a combo's frame is the same under both. A colored field also takes
 * {@code DarkMode_Explorer} from SWT when colored later under the dark setting, and SWT never
 * removes it; unfocused and holding text, the themed field draws {@code #212121} under light colors
 * or none (measured on Windows 11). {@link Win32ChromeColors} calls {@link #dark} on each such
 * control when the window turns dark under the dark setting, and {@link #clear} when it returns to
 * light. The members come from {@link Win32ListBox#resolve}; one that does not resolve logs one
 * WARN and leaves the theme. Confined to the UI thread.
 */
final class Win32FieldTheme {
  private static final Win32ListBox.Lazy MEMBERS =
      new Win32ListBox.Lazy(LoggerFactory.getLogger(Win32FieldTheme.class));

  private Win32FieldTheme() {}

  /**
   * Gives the control the dark theme ({@code CFD} for a combo), and a bordered {@link Text} the
   * {@code WS_BORDER} frame, and redraws it.
   *
   * @param control the field, combo or button
   * @return true when the theme was set, false when a member did not resolve
   */
  static boolean dark(Control control) {
    return set(control, true);
  }

  /**
   * Clears the control's window theme, gives a bordered {@link Text} the {@code WS_EX_CLIENTEDGE}
   * frame, and redraws it.
   *
   * @param control the field, combo or button
   * @return true when the theme was cleared, false when a member did not resolve
   */
  static boolean clear(Control control) {
    return set(control, false);
  }

  private static boolean set(Control control, boolean dark) {
    Win32ListBox.Members os = MEMBERS.get();
    if (os == null) {
      return false;
    }
    try {
      long hwnd = os.handle.getLong(control);
      if (dark && control instanceof Combo) {
        os.darkComboTheme(hwnd);
      } else if (dark) {
        os.darkTheme(hwnd);
      } else {
        os.clearTheme(hwnd);
      }
      if (control instanceof Text && (control.getStyle() & SWT.BORDER) != 0) {
        os.frame(hwnd, dark);
      }
    } catch (ReflectiveOperationException | IllegalArgumentException e) {
      MEMBERS.failed(e);
      return false;
    }
    control.redraw();
    return true;
  }
}
