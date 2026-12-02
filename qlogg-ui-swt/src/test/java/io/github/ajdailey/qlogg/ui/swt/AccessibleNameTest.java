package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.ajdailey.qlogg.ui.swt.platform.AccessibleLabels;
import io.github.ajdailey.qlogg.ui.swt.platform.PlatformTraits;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.accessibility.AccessibleListener;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The name and description a screen reader reads for a control and for each part of a control drawn
 * in parts. Which listeners the platform adds ({@link AccessibleLabels}) shows only to a screen
 * reader: VoiceOver on macOS.
 */
@Tag("swt")
class AccessibleNameTest {
  private Display display;
  private Shell shell;

  @BeforeEach
  void open() {
    display = new Display();
    shell = new Shell(display);
  }

  @AfterEach
  void close() {
    display.dispose();
  }

  private static String name(Control control, AccessibleListener listener, int child) {
    AccessibleEvent event = new AccessibleEvent(control.getAccessible());
    event.childID = child;
    listener.getName(event);
    return event.result;
  }

  @Test
  void theNameAndItsDescriptionFollowEachChange() {
    Canvas plain = new Canvas(shell, SWT.NONE);
    Canvas described = new Canvas(shell, SWT.NONE);
    AccessibleName plainName =
        AccessibleName.attach(
            plain, "mock view", PlatformTraits.of("win32", false).accessibleLabels());
    final AccessibleListener[] description = new AccessibleListener[1];
    AccessibleName describedName =
        AccessibleName.attach(
            described,
            "mock view",
            new AccessibleLabels() {
              @Override
              public void describe(Control control, AccessibleListener listener) {
                description[0] = listener;
              }

              @Override
              public void openMenuOnAction(Control control) {}

              @Override
              public void openTabMenuOnAction(CTabFolder folder) {}
            });
    AccessibleEvent event = new AccessibleEvent(plain.getAccessible());
    event.childID = ACC.CHILDID_SELF;
    plainName.getDescription(event);
    assertNull(event.result);
    describedName.set("mock other");
    event = new AccessibleEvent(described.getAccessible());
    event.childID = ACC.CHILDID_SELF;
    description[0].getDescription(event);
    assertEquals("mock other", event.result);
    assertEquals("mock other", name(described, describedName, ACC.CHILDID_SELF));
  }

  @Test
  void eachPartIsAChildWithItsName() {
    Canvas header = new Canvas(shell, SWT.NONE);
    AccessibleName name =
        AccessibleName.attach(
            header,
            "mock columns",
            new AccessibleName.Parts() {
              @Override
              public int count() {
                return 2;
              }

              @Override
              public String name(int part) {
                return "mock " + part;
              }
            });
    assertEquals("mock columns", name(header, name, ACC.CHILDID_SELF));
    assertEquals("mock 0", name(header, name, 0));
    assertEquals("mock 1", name(header, name, 1));
    assertNull(name(header, name, 2));
  }
}
