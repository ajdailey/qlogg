package io.github.ajdailey.qlogg.ui.swt.platform;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.Method;
import org.eclipse.swt.widgets.Shell;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Raise on GTK 3 under X11: {@code gdk_window_focus} with a current X server time. A window manager
 * with focus-stealing prevention refuses SWT's {@code forceActive}, which passes the time of the
 * application's own last input, after the user typed in another window.
 *
 * <p>The server time comes from a property change, as {@code gdk_x11_get_server_time} gets it; SWT
 * binds neither that call nor {@code XChangeProperty}. {@code Shell.setText} with a space added to
 * the title, then with the title, writes {@code WM_NAME}: GTK 3.24.50 and later skip a title equal
 * to the current one. With the connection synchronous ({@code XSynchronize}) the resulting {@code
 * PropertyNotify} is queued when the call returns, and {@code XCheckIfEvent} takes it, through a
 * predicate made with SWT's {@code Callback}, and reads its time. The members are SWT's {@code
 * Shell.shellHandle}, {@code GTK3}, {@code GDK}, {@code OS}, {@code C} and {@code Callback}. A
 * member that does not resolve, or a call that fails, logs one WARN and leaves later raises to
 * {@code forceActive}.
 */
final class GtkX11Raise implements WindowRaise {
  private static final Logger LOG = LoggerFactory.getLogger(GtkX11Raise.class);

  /** Xlib {@code PropertyNotify}. */
  private static final int PROPERTY_NOTIFY = 28;

  /** Xlib {@code XA_WM_NAME}. */
  private static final long WM_NAME = 39;

  /**
   * {@code XPropertyEvent} words on LP64: type, serial, send_event, display, window, atom, time.
   */
  private static final int WORDS = 7;

  private static final int WINDOW_WORD = 4;
  private static final int ATOM_WORD = 5;
  private static final int TIME_WORD = 6;

  private final Field shellHandle;
  private final Method widgetWindow;
  private final Method windowDisplay;
  private final Method xDisplay;
  private final Method xid;
  private final Method focus;
  private final Method synchronize;
  private final Method checkIfEvent;
  private final Method eventSize;
  private final Method malloc;
  private final Method free;
  private final Method read;
  private final Constructor<?> callback;
  private final Method address;
  private final Method dispose;
  private boolean supported = true;

  /** Resolves the members; a failure leaves every raise to {@code forceActive}. */
  GtkX11Raise() {
    Field handle = null;
    Method[] methods = new Method[13];
    Constructor<?> created = null;
    try {
      handle = Shell.class.getDeclaredField("shellHandle");
      handle.setAccessible(true);
      ClassLoader loader = Shell.class.getClassLoader();
      Class<?> gtk3 = Class.forName("org.eclipse.swt.internal.gtk3.GTK3", false, loader);
      Class<?> gdk = Class.forName("org.eclipse.swt.internal.gtk.GDK", false, loader);
      Class<?> os = Class.forName("org.eclipse.swt.internal.gtk.OS", false, loader);
      Class<?> c = Class.forName("org.eclipse.swt.internal.C", false, loader);
      Class<?> callbackClass = Class.forName("org.eclipse.swt.internal.Callback", false, loader);
      methods[0] = gtk3.getMethod("gtk_widget_get_window", long.class);
      methods[1] = gdk.getMethod("gdk_window_get_display", long.class);
      methods[2] = gdk.getMethod("gdk_x11_display_get_xdisplay", long.class);
      methods[3] = gdk.getMethod("gdk_x11_window_get_xid", long.class);
      methods[4] = gdk.getMethod("gdk_window_focus", long.class, int.class);
      methods[5] = os.getMethod("XSynchronize", long.class, boolean.class);
      methods[6] = os.getMethod("XCheckIfEvent", long.class, long.class, long.class, long.class);
      methods[7] = os.getMethod("XEvent_sizeof");
      methods[8] = os.getMethod("g_malloc", long.class);
      methods[9] = os.getMethod("g_free", long.class);
      methods[10] = c.getMethod("memmove", long[].class, long.class, long.class);
      methods[11] = callbackClass.getMethod("getAddress");
      methods[12] = callbackClass.getMethod("dispose");
      created = callbackClass.getConstructor(Object.class, String.class, int.class);
    } catch (ReflectiveOperationException | SecurityException | InaccessibleObjectException e) {
      fail(e);
    }
    shellHandle = handle;
    widgetWindow = methods[0];
    windowDisplay = methods[1];
    xDisplay = methods[2];
    xid = methods[3];
    focus = methods[4];
    synchronize = methods[5];
    checkIfEvent = methods[6];
    eventSize = methods[7];
    malloc = methods[8];
    free = methods[9];
    read = methods[10];
    address = methods[11];
    dispose = methods[12];
    callback = created;
  }

  /**
   * Reports whether the members resolved and no call has failed.
   *
   * @return true while raises use the X server time
   */
  boolean supported() {
    return supported;
  }

  @Override
  public void raise(Shell shell) {
    if (supported && shell.isVisible()) {
      try {
        long window = gdkWindow(shell);
        int time = serverTime(shell, window);
        if (time != 0) {
          focus.invoke(null, window, time);
          return;
        }
        LOG.debug("No PropertyNotify for the title change; raising with forceActive");
      } catch (ReflectiveOperationException
          | IllegalArgumentException
          | IllegalStateException
          | LinkageError e) {
        fail(e);
      }
    }
    shell.forceActive();
  }

  /**
   * Returns the shell's GdkWindow.
   *
   * @param shell a visible shell
   * @return the GdkWindow, 0 when unrealized
   * @throws ReflectiveOperationException when a reflective call fails
   */
  long gdkWindow(Shell shell) throws ReflectiveOperationException {
    return (Long) widgetWindow.invoke(null, shellHandle.getLong(shell));
  }

  /**
   * Returns the X server time of a {@code WM_NAME} change on the shell's window.
   *
   * @param shell a visible shell
   * @param window its GdkWindow
   * @return the time, 0 when no {@code PropertyNotify} was queued
   * @throws ReflectiveOperationException when a reflective call fails
   */
  int serverTime(Shell shell, long window) throws ReflectiveOperationException {
    if (window == 0) {
      throw new IllegalStateException("The shell has no GdkWindow");
    }
    long display = (Long) xDisplay.invoke(null, windowDisplay.invoke(null, window));
    long id = (Long) xid.invoke(null, window);
    if (display == 0 || id == 0) {
      throw new IllegalStateException("The shell has no X window");
    }
    Object predicate = callback.newInstance(this, "propertyNotify", 3);
    long event = (Long) malloc.invoke(null, (long) (Integer) eventSize.invoke(null));
    try {
      long matcher = (Long) address.invoke(predicate);
      if (matcher == 0 || event == 0) {
        throw new IllegalStateException("No callback or event buffer");
      }
      Object previous = synchronize.invoke(null, display, true);
      try {
        String title = shell.getText();
        shell.setText(title + ' ');
        shell.setText(title);
      } finally {
        if ((Long) previous == 0) {
          synchronize.invoke(null, display, false);
        }
      }
      // Takes every queued title event, so none gives a later call its time; the last is newest.
      long[] words = new long[WORDS];
      while ((Boolean) checkIfEvent.invoke(null, display, event, matcher, id)) {
        read.invoke(null, words, event, (long) WORDS * Long.BYTES);
      }
      return (int) words[TIME_WORD];
    } finally {
      free.invoke(null, event);
      dispose.invoke(predicate);
    }
  }

  /**
   * The {@code XCheckIfEvent} predicate, called by SWT's {@code Callback} under the Xlib display
   * lock: matches a {@code WM_NAME} {@code PropertyNotify} on the window {@code arg}.
   *
   * @param display the Xlib display
   * @param event the queued event
   * @param arg the window id
   * @return 1 on a match, else 0
   */
  long propertyNotify(long display, long event, long arg) {
    long[] words = new long[WORDS];
    try {
      read.invoke(null, words, event, (long) WORDS * Long.BYTES);
    } catch (ReflectiveOperationException e) {
      return 0;
    }
    return (int) words[0] == PROPERTY_NOTIFY
            && words[WINDOW_WORD] == arg
            && words[ATOM_WORD] == WM_NAME
        ? 1
        : 0;
  }

  private void fail(Throwable cause) {
    if (supported) {
      supported = false;
      LOG.warn(
          "Raising a window falls back to forceActive: a reflective call into SWT internals failed",
          cause);
    }
  }
}
