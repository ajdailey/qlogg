package io.github.ajdailey.qlogg.ui.swt.platform;

import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.Method;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.slf4j.Logger;

/**
 * win32: the SWT internals that set a window's theme, frame and bounds. {@link #resolve} finds
 * SWT's {@code Control.handle} and the {@code internal.win32.OS} calls in the running SWT. {@link
 * Win32FieldTheme} sets and clears a control's theme and frame through them, {@link Win32TitleBars}
 * redraws a shell's frame, and {@link Win32WindowPlacement} sets a shell's bounds in pixels.
 * Confined to the UI thread.
 */
final class Win32ListBox {
  private static final int GWL_STYLE = -16;
  private static final int GWL_EXSTYLE = -20;
  private static final long WS_BORDER = 0x00800000L;
  private static final long WS_EX_CLIENTEDGE = 0x0200L;

  /** {@code SWP_NOSIZE | SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED}. */
  private static final int SWP_FRAME = 0x0001 | 0x0002 | 0x0004 | 0x0010 | 0x0020;

  /** {@code SWP_NOZORDER | SWP_NOACTIVATE}. */
  private static final int SWP_BOUNDS = 0x0004 | 0x0010;

  /** The theme name SWT passes to {@code SetWindowTheme} under the dark native setting. */
  private static final char[] EXPLORER = "Explorer\0".toCharArray();

  /** The theme SWT gives a {@code List} under the dark native setting. */
  private static final char[] DARK_EXPLORER = "DarkMode_Explorer\0".toCharArray();

  /** The theme SWT gives a combo under the dark native setting. */
  private static final char[] CFD = "CFD\0".toCharArray();

  private static final int GWLP_HWNDPARENT = -8;
  private static final int LVM_GETHEADER = 0x101f;

  private Win32ListBox() {}

  /**
   * Resolves {@link Members} at the first call and logs one WARN when that or a later call fails.
   */
  static final class Lazy {
    private final Logger log;

    /** The resolved members, the failure that stopped them, or null before the first call. */
    private Object members;

    /** Creates a resolver that logs its WARN to {@code log}, the owning class's logger. */
    Lazy(Logger log) {
      this.log = log;
    }

    /** Returns the members, or null once a resolution or call has failed. */
    Members get() {
      if (members == null) {
        try {
          members = resolve();
        } catch (ReflectiveOperationException | SecurityException | InaccessibleObjectException e) {
          failed(e);
        }
      }
      return members instanceof Members found ? found : null;
    }

    /** Stops every later call and logs the cause. */
    void failed(Throwable cause) {
      members = cause;
      log.warn("The native drawing stays: a reflective call into SWT internals failed", cause);
    }
  }

  /**
   * Resolves every member in the running SWT.
   *
   * @return the members
   * @throws ReflectiveOperationException when one is missing
   */
  static Members resolve() throws ReflectiveOperationException {
    Class<?> os =
        Class.forName("org.eclipse.swt.internal.win32.OS", false, Shell.class.getClassLoader());
    Members found = new Members();
    found.handle = Control.class.getField("handle");
    found.getProc = os.getMethod("GetWindowLongPtr", long.class, int.class);
    found.setProc = os.getMethod("SetWindowLongPtr", long.class, int.class, long.class);
    found.send = os.getMethod("SendMessage", long.class, int.class, long.class, long.class);
    found.allowDark = os.getMethod("AllowDarkModeForWindow", long.class, boolean.class);
    found.setTheme = os.getMethod("SetWindowTheme", long.class, char[].class, char[].class);
    found.setPos =
        os.getMethod(
            "SetWindowPos",
            long.class,
            long.class,
            int.class,
            int.class,
            int.class,
            int.class,
            int.class);
    return found;
  }

  /** The SWT internals the theme, frame and bounds calls go through. */
  static final class Members {
    Field handle;
    Method getProc;
    Method setProc;
    Method send;
    Method allowDark;
    Method setTheme;
    Method setPos;

    /**
     * Removes the {@code DarkMode_Explorer} theme SWT gives a window under the dark native setting:
     * {@code AllowDarkModeForWindow} false and {@code SetWindowTheme} with no theme.
     */
    void clearTheme(long hwnd) throws ReflectiveOperationException {
      os(allowDark, hwnd, false);
      os(setTheme, hwnd, null, null);
    }

    /**
     * Gives a window the theme SWT gives it when created under the dark native setting: {@code
     * AllowDarkModeForWindow} true and {@code SetWindowTheme} {@code Explorer}.
     */
    void darkTheme(long hwnd) throws ReflectiveOperationException {
      os(allowDark, hwnd, true);
      os(setTheme, hwnd, EXPLORER, null);
    }

    /**
     * Gives a ListBox the theme SWT 3.136 gives a {@code List} created under the dark native
     * setting: {@code DarkMode_Explorer} with {@code AllowDarkModeForWindow} false. With it true,
     * Windows can draw the selected row and its text white.
     */
    void listBoxTheme(long hwnd) throws ReflectiveOperationException {
      os(allowDark, hwnd, false);
      os(setTheme, hwnd, DARK_EXPLORER, null);
    }

    /**
     * Sets a bordered window's frame: {@code WS_BORDER}, as SWT creates a bordered {@code Text}
     * under the dark native setting, or {@code WS_EX_CLIENTEDGE}, as under the light one; then
     * redraws the frame ({@code SWP_FRAMECHANGED}).
     *
     * @param thin true for {@code WS_BORDER}
     */
    void frame(long hwnd, boolean thin) throws ReflectiveOperationException {
      long style = os(getProc, hwnd, GWL_STYLE);
      long extended = os(getProc, hwnd, GWL_EXSTYLE);
      long nextStyle = thin ? style | WS_BORDER : style & ~WS_BORDER;
      long nextExtended = thin ? extended & ~WS_EX_CLIENTEDGE : extended | WS_EX_CLIENTEDGE;
      if (nextStyle == style && nextExtended == extended) {
        return;
      }
      os(setProc, hwnd, GWL_STYLE, nextStyle);
      os(setProc, hwnd, GWL_EXSTYLE, nextExtended);
      os(setPos, hwnd, 0L, 0, 0, 0, 0, SWP_FRAME);
    }

    /** Redraws a window's frame and its scroll bars ({@code SWP_FRAMECHANGED}). */
    void redrawFrame(long hwnd) throws ReflectiveOperationException {
      os(setPos, hwnd, 0L, 0, 0, 0, 0, SWP_FRAME);
    }

    /**
     * Moves and sizes a control's window in pixels ({@code SWP_NOZORDER | SWP_NOACTIVATE}).
     *
     * @param control the control
     */
    void setBounds(Control control, int x, int y, int width, int height)
        throws ReflectiveOperationException {
      os(setPos, handle.getLong(control), 0L, x, y, width, height, SWP_BOUNDS);
    }

    /** Redraws a control's frame ({@code SWP_FRAMECHANGED}). */
    void redrawFrame(Control control) throws ReflectiveOperationException {
      redrawFrame(handle.getLong(control));
    }

    /**
     * Gives a tree or list view the theme SWT gives it at creation: {@code Explorer} on either
     * side, with {@code AllowDarkModeForWindow} true under the dark setting only.
     */
    void listTheme(long hwnd, boolean dark) throws ReflectiveOperationException {
      os(allowDark, hwnd, dark);
      os(setTheme, hwnd, EXPLORER, null);
    }

    /** Gives a combo the theme SWT gives it under the dark setting: {@code CFD}. */
    void comboTheme(long hwnd) throws ReflectiveOperationException {
      os(allowDark, hwnd, true);
      os(setTheme, hwnd, CFD, null);
    }

    /** Returns a child window's parent window ({@code GWLP_HWNDPARENT}). */
    long parentWindow(long hwnd) throws ReflectiveOperationException {
      return os(getProc, hwnd, GWLP_HWNDPARENT);
    }

    /** Returns a list view's header window ({@code LVM_GETHEADER}), or 0. */
    long header(long hwnd) throws ReflectiveOperationException {
      return os(send, hwnd, LVM_GETHEADER, 0L, 0L);
    }

    long os(Method method, Object... args) throws ReflectiveOperationException {
      return number(method.invoke(null, args));
    }

    private static long number(Object value) {
      return value instanceof Boolean flag ? (flag ? 1 : 0) : ((Number) value).longValue();
    }
  }
}
