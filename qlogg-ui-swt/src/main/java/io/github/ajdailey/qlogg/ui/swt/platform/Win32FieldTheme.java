package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.List;
import org.eclipse.swt.widgets.Slider;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.Tree;
import org.slf4j.LoggerFactory;

/**
 * win32: the theme of a {@link Text}, {@link Combo} or {@code Button} in a window built under the
 * other native setting while it waits for its rebuild. SWT 3.136 reads the setting when it creates
 * a control: under the dark one it gives a button and a colored field {@code DarkMode_Explorer}, a
 * bordered field {@code WS_BORDER} and a combo {@code DarkMode_CFD}, under the light one no theme
 * and {@code WS_EX_CLIENTEDGE}; a combo's frame is the same under both. A colored field also takes
 * {@code DarkMode_Explorer} from SWT when colored later under the dark setting, and SWT never
 * removes it; unfocused and holding text, the themed field draws {@code #212121} under light colors
 * or none (measured on Windows 11). {@link Win32ChromeColors} calls {@link #dark} on each such
 * control when the window turns dark under the dark setting, and {@link #clear} when it turns light
 * under the light one. At each live switch, either way, {@link #follow} gives the main windows' log
 * views, sliders, trees and tables and every control of a recolored dialog the theme of the new
 * side. The members come from {@link Win32ListBox#resolve}; one that does not resolve logs one WARN
 * and leaves the theme. Confined to the UI thread.
 */
final class Win32FieldTheme {
  private static final Win32ListBox.Lazy MEMBERS =
      new Win32ListBox.Lazy(LoggerFactory.getLogger(Win32FieldTheme.class));

  /** Control data key: the side {@link #follow} last gave the control, else its creation side. */
  private static final String SIDE = Win32FieldTheme.class.getName() + ".side";

  /** Control data key: the native setting the control was created under. */
  private static final String CREATED = Win32FieldTheme.class.getName() + ".created";

  private Win32FieldTheme() {}

  /**
   * Records the native setting a control was created under, once. Call when the control is created.
   *
   * @param control the control
   * @param dark the native setting now
   */
  static void created(Control control, boolean dark) {
    if (control.getData(CREATED) == null) {
      control.setData(CREATED, dark);
      control.setData(SIDE, dark);
    }
  }

  /**
   * Reports the side a control draws its native parts in: the one {@link #follow} last gave it,
   * else the one {@link #created} recorded.
   *
   * @param control the control
   * @param fallback the side when neither is known
   * @return true for dark
   */
  static boolean side(Control control, boolean fallback) {
    return control.getData(SIDE) instanceof Boolean side ? side : fallback;
  }

  /**
   * Reports whether a control was created under the dark native setting, as {@link #created}
   * recorded.
   *
   * @param control the control
   * @param fallback the answer when nothing is recorded
   * @return true for dark
   */
  static boolean createdDark(Control control, boolean fallback) {
    return control.getData(CREATED) instanceof Boolean created ? created : fallback;
  }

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

  /**
   * Gives a control the theme SWT 3.136 gives it when created on a side, at a live switch, since
   * SWT themes a control only at creation, and redraws its frame, where its scroll bars draw:
   *
   * <ul>
   *   <li>a {@link Tree} or {@link Table} keeps {@code Explorer} with {@code
   *       AllowDarkModeForWindow} for the side, and also themes its scrolling parent window (a tree
   *       with columns) or its header (a table);
   *   <li>a {@link List} takes {@code DarkMode_Explorer} with {@code AllowDarkModeForWindow} false
   *       under dark; with it true, Windows can draw the selected row and its text white;
   *   <li>a {@link Combo} takes {@code CFD} under dark;
   *   <li>a {@link Text}, {@link Button}, {@link Slider} and a scrolled or bordered {@link Canvas}
   *       take {@code Explorer} under dark;
   *   <li>all but a tree or table take no theme under light.
   * </ul>
   *
   * <p>A bordered field, list, table, tree or canvas takes the side's frame ({@code WS_BORDER}
   * under dark, {@code WS_EX_CLIENTEDGE} under light). Other controls are left alone.
   *
   * @param control the control
   * @param dark true for the dark side
   * @return true when the theme was set, false for a control left alone or a member that did not
   *     resolve
   */
  static boolean follow(Control control, boolean dark) {
    if (!themed(control)) {
      return false;
    }
    Win32ListBox.Members os = MEMBERS.get();
    if (os == null) {
      return false;
    }
    try {
      long hwnd = os.handle.getLong(control);
      if (lists(control)) {
        os.listTheme(hwnd, dark);
        long other =
            control instanceof Table
                ? os.header(hwnd)
                : scrollingParent(os, control, os.parentWindow(hwnd));
        if (other != 0) {
          theme(os, other, dark);
          os.redrawFrame(other);
        }
      } else if (control instanceof Combo && dark) {
        os.comboTheme(hwnd);
      } else if (control instanceof List && dark) {
        os.listBoxTheme(hwnd);
      } else {
        theme(os, hwnd, dark);
      }
      if ((control.getStyle() & SWT.BORDER) != 0 && !(control instanceof Button)) {
        os.frame(hwnd, dark);
      }
      os.redrawFrame(hwnd);
    } catch (ReflectiveOperationException | IllegalArgumentException e) {
      MEMBERS.failed(e);
      return false;
    }
    control.setData(SIDE, dark);
    control.redraw();
    return true;
  }

  /** Reports whether SWT themes the control at creation through its own window. */
  private static boolean themed(Control control) {
    if (control instanceof Canvas) {
      return (control.getStyle() & (SWT.H_SCROLL | SWT.V_SCROLL | SWT.BORDER)) != 0;
    }
    return lists(control)
        || control instanceof Combo
        || control instanceof Text
        || control instanceof List
        || control instanceof Button
        || control instanceof Slider;
  }

  private static boolean lists(Control control) {
    return control instanceof Tree || control instanceof Table;
  }

  private static void theme(Win32ListBox.Members os, long hwnd, boolean dark)
      throws ReflectiveOperationException {
    if (dark) {
      os.darkTheme(hwnd);
    } else {
      os.clearTheme(hwnd);
    }
  }

  /**
   * Returns a tree's own scrolling parent window: the window between the tree and its parent
   * composite, which SWT creates for a tree with columns and which draws its scroll bars; else 0.
   */
  private static long scrollingParent(Win32ListBox.Members os, Control tree, long parent)
      throws ReflectiveOperationException {
    return parent == os.handle.getLong(tree.getParent()) ? 0 : parent;
  }

  private static boolean set(Control control, boolean dark) {
    Win32ListBox.Members os = MEMBERS.get();
    if (os == null) {
      return false;
    }
    try {
      long hwnd = os.handle.getLong(control);
      if (dark && control instanceof Combo) {
        os.comboTheme(hwnd);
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
