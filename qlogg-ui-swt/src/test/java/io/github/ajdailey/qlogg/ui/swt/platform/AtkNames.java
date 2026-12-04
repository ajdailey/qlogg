package io.github.ajdailey.qlogg.ui.swt.platform;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.ToolItem;
import org.eclipse.swt.widgets.Widget;

/**
 * Reads a GTK 3 ATK name or description as AT-SPI does: {@code g_object_get} of {@code
 * accessible-name} or {@code accessible-description} calls {@code atk_object_get_name} or {@code
 * atk_object_get_description}, which runs the accessible's own implementation. GTK 3 only.
 */
public final class AtkNames {
  private static final byte[] PROPERTY = "accessible-name\0".getBytes(StandardCharsets.US_ASCII);
  private static final byte[] DESCRIPTION =
      "accessible-description\0".getBytes(StandardCharsets.US_ASCII);

  private AtkNames() {}

  /**
   * Returns the name of a tool item's push button.
   *
   * @param item the item
   * @return the name, or null when it has none
   * @throws ReflectiveOperationException when an SWT internal does not resolve
   */
  public static String of(ToolItem item) throws ReflectiveOperationException {
    long handle = Widget.class.getField("handle").getLong(item);
    long button = (Long) method("gtk3.GTK3", "gtk_bin_get_child", long.class).invoke(null, handle);
    long atk =
        (Long) method("gtk3.GTK3", "gtk_widget_get_accessible", long.class).invoke(null, button);
    return string(atk, PROPERTY);
  }

  /**
   * Returns the name and description of a control, or of one of its accessible children.
   *
   * @param control the control
   * @param child the child's index, or -1 for the control itself
   * @return the name and the description, each null when there is none
   * @throws ReflectiveOperationException when an SWT internal does not resolve
   */
  public static String[] of(Control control, int child) throws ReflectiveOperationException {
    long handle = Widget.class.getField("handle").getLong(control);
    long atk =
        (Long) method("gtk3.GTK3", "gtk_widget_get_accessible", long.class).invoke(null, handle);
    if (child < 0) {
      return new String[] {string(atk, PROPERTY), string(atk, DESCRIPTION)};
    }
    Method refChild =
        Class.forName(
                "org.eclipse.swt.accessibility.AccessibleObject",
                false,
                Widget.class.getClassLoader())
            .getDeclaredMethod("atkObject_ref_child", long.class, long.class);
    refChild.setAccessible(true);
    long childAtk = (Long) refChild.invoke(null, atk, (long) child);
    if (childAtk == 0) {
      throw new IllegalArgumentException("no accessible child " + child);
    }
    try {
      return new String[] {string(childAtk, PROPERTY), string(childAtk, DESCRIPTION)};
    } finally {
      method("gtk.OS", "g_object_unref", long.class).invoke(null, childAtk);
    }
  }

  private static String string(long atk, byte[] property) throws ReflectiveOperationException {
    long[] out = new long[1];
    method("gtk.OS", "g_object_get", long.class, byte[].class, long[].class, long.class)
        .invoke(null, atk, property, out, 0L);
    if (out[0] == 0) {
      return null;
    }
    try {
      int length = (Integer) method("C", "strlen", long.class).invoke(null, out[0]);
      byte[] bytes = new byte[length];
      method("C", "memmove", byte[].class, long.class, long.class)
          .invoke(null, bytes, out[0], (long) length);
      return new String(bytes, StandardCharsets.UTF_8);
    } finally {
      method("gtk.OS", "g_free", long.class).invoke(null, out[0]);
    }
  }

  private static Method method(String type, String name, Class<?>... parameters)
      throws ReflectiveOperationException {
    return Class.forName("org.eclipse.swt.internal." + type, false, Widget.class.getClassLoader())
        .getMethod(name, parameters);
  }
}
