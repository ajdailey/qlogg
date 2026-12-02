package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.ui.swt.Gtk4;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * {@link Gtk3NativeNames}: the four SWT internals it reflects on still exist in this SWT, and a
 * name it sets is the name AT-SPI reads. A failing resolution test after an SWT upgrade names the
 * class to update.
 */
@Tag("swt")
class Gtk3NativeNamesTest {
  private static boolean gtk3() {
    return "gtk".equals(SWT.getPlatform()) && !Gtk4.active();
  }

  @Test
  @EnabledOnOs(OS.LINUX)
  void membersResolve() {
    assertTrue(new Gtk3NativeNames().supported());
  }

  @Test
  void onlyGtk3NamesThroughAtk() {
    if (gtk3()) {
      assertInstanceOf(Gtk3NativeNames.class, NativeNames.PLATFORM);
    } else {
      assertInstanceOf(NoNativeNames.class, NativeNames.PLATFORM);
    }
  }

  @Test
  void anIconItemReadsItsName() throws Exception {
    assumeTrue(gtk3(), "ATK names: GTK 3 only");
    Display display = new Display();
    Image image = new Image(display, 16, 16);
    try {
      Shell shell = new Shell(display);
      shell.setLayout(new FillLayout(SWT.VERTICAL));
      ToolBar bar = new ToolBar(shell, SWT.FLAT);
      ToolItem item = new ToolItem(bar, SWT.PUSH);
      item.setImage(image);
      item.setToolTipText("Mock (Ctrl+M)");
      shell.open();
      assertNotEquals("Mock Tool é", AtkNames.of(item));
      Gtk3NativeNames names = new Gtk3NativeNames();
      names.name(item, "Mock Tool é");
      assertTrue(names.supported());
      assertEquals("Mock Tool é", AtkNames.of(item));
    } finally {
      image.dispose();
      display.dispose();
    }
  }
}
