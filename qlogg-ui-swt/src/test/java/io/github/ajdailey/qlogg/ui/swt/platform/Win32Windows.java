package io.github.ajdailey.qlogg.ui.swt.platform;

import java.lang.reflect.Method;
import java.nio.file.Path;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;

/**
 * Reads a win32 window's rectangle in pixels, its place in the stacking order and its window
 * procedure, and posts it a classic file drop, by reflection.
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

  /**
   * Returns a shell window's procedure ({@code GetWindowLongPtr(GWLP_WNDPROC)}).
   *
   * @param shell the shell
   * @return the procedure's address
   */
  public static long procedure(Shell shell) {
    try {
      return ((Number)
              os().getMethod("GetWindowLongPtr", long.class, int.class)
                  .invoke(null, handle(shell), Win32ElevatedDrop.GWLP_WNDPROC))
          .longValue();
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }

  /**
   * Reports whether {@code Win32ElevatedDrop} subclassed a shell's window.
   *
   * @param shell the shell
   * @return true when the shell takes the classic drop
   */
  public static boolean takesClassicDrop(Shell shell) {
    return Win32ElevatedDrop.registered(shell);
  }

  /**
   * Posts a shell's window {@code WM_DROPFILES} with a {@code DROPFILES} block naming the files, as
   * ole32 does for a window with {@code WS_EX_ACCEPTFILES}; the receiver's {@code DragFinish} frees
   * the block.
   *
   * @param shell the shell
   * @param files the dropped files
   */
  public static void postDrop(Shell shell, Path... files) {
    // DROPFILES in UTF-16 units: pFiles = 20, pt = (0, 0), fNC = 0, fWide = 1; then the names.
    StringBuilder block = new StringBuilder();
    block.append(new char[] {20, 0, 0, 0, 0, 0, 0, 0, 1, 0});
    for (Path file : files) {
      block.append(file.toString()).append((char) 0);
    }
    block.append((char) 0);
    char[] chars = block.toString().toCharArray();
    int bytes = chars.length * Character.BYTES;
    try {
      Class<?> os = os();
      long drop =
          ((Number) os.getMethod("GlobalAlloc", int.class, int.class).invoke(null, 0x40, bytes))
              .longValue();
      os.getMethod("MoveMemory", long.class, char[].class, int.class)
          .invoke(null, drop, chars, bytes);
      Object posted =
          os.getMethod("PostMessage", long.class, int.class, long.class, long.class)
              .invoke(null, handle(shell), Win32ElevatedDrop.WM_DROPFILES, drop, 0L);
      if (!Boolean.TRUE.equals(posted)) {
        throw new AssertionError("PostMessage(WM_DROPFILES) failed");
      }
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
