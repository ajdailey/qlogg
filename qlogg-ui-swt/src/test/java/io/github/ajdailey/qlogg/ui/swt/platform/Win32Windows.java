package io.github.ajdailey.qlogg.ui.swt.platform;

import java.lang.reflect.Method;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;

/**
 * Reads a win32 window's rectangle in pixels and its place in the stacking order, by reflection.
 */
public final class Win32Windows {
  /** Win32 {@code GW_HWNDNEXT}: the window below. */
  private static final int BELOW = 2;

  private Win32Windows() {}

  /**
   * Returns a shell's window rectangle in pixels ({@code GetWindowRect}).
   *
   * @param shell the shell
   * @return left, top, width and height
   */
  public static int[] pixels(Shell shell) {
    try {
      Class<?> rectClass = Class.forName("org.eclipse.swt.internal.win32.RECT");
      Object rect = rectClass.getConstructor().newInstance();
      os().getMethod("GetWindowRect", long.class, rectClass).invoke(null, handle(shell), rect);
      int left = rectClass.getField("left").getInt(rect);
      int top = rectClass.getField("top").getInt(rect);
      int right = rectClass.getField("right").getInt(rect);
      int bottom = rectClass.getField("bottom").getInt(rect);
      return new int[] {left, top, right - left, bottom - top};
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }

  /**
   * Reports whether one shell's window is above another's ({@code GetWindow} with {@code
   * GW_HWNDNEXT} from the first).
   *
   * @param upper the shell expected above
   * @param lower the shell expected below
   * @return true when {@code lower} follows {@code upper} in the stacking order
   */
  public static boolean above(Shell upper, Shell lower) {
    try {
      Method next = os().getMethod("GetWindow", long.class, int.class);
      long target = handle(lower);
      long window = ((Number) next.invoke(null, handle(upper), BELOW)).longValue();
      while (window != 0) {
        if (window == target) {
          return true;
        }
        window = ((Number) next.invoke(null, window, BELOW)).longValue();
      }
      return false;
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }

  private static Class<?> os() throws ClassNotFoundException {
    return Class.forName("org.eclipse.swt.internal.win32.OS");
  }

  private static long handle(Shell shell) throws ReflectiveOperationException {
    return Control.class.getField("handle").getLong(shell);
  }
}
