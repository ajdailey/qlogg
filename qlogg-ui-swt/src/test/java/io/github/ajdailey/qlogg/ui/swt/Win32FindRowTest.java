package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.theme.ThemeMode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * On win32, from screen pixels: the quick find row and the search row's combos of a main window
 * behind Preferences under Dark. After a light start and a switch to Dark the window waits for its
 * rebuild; after a dark start it needs none. Either way the Previous button's face, the Match Case
 * box and each of the top three rows of the find field and of the pattern, range end and visibility
 * combos, borders included, read dark. Pins against the light-built window's light faces, white
 * boxes, light field borders (QCaret G1 FIELDTHEME, OBERON) and light combos. After the switch back
 * to Light the face, box and combos read light again. Skipped where the screen does not show the
 * row's label in its own background.
 */
@Tag("swt")
class Win32FindRowTest {
  /**
   * Luminance under which a face, box or field row reads dark: {@code #333333} is 0.03, the dark
   * setting's field border {@code #646464} 0.13, white 1.
   */
  private static final double DARK = 0.2;

  /** Luminance over which a face or box reads light: {@code #fdfdfd} is 0.98. */
  private static final double LIGHT = 0.8;

  @TempDir Path temp;

  private Display display;
  private SlotWindows windows;
  private MainWindowSlot slot;
  private MainWindow window;
  private ApplicationController controller;
  private Shell preferences;

  @AfterEach
  void close() {
    if (display == null) {
      return;
    }
    if (preferences != null && !preferences.isDisposed()) {
      preferences.dispose();
    }
    if (windows != null) {
      windows.close();
      assertTrue(windows.failures.isEmpty(), windows.failures.toString());
    }
    display.setDarkThemePreferred(false);
    display.dispose();
  }

  @Test
  void aLightBuiltWindowsFindRowReadsDarkBehindPreferences() throws IOException {
    assumeTrue("win32".equals(SWT.getPlatform()), "win32 native theme");
    open(ThemeMode.LIGHT);
    switchTo(ThemeMode.DARK);
    assertSame(window, slot.window(), "the rebuild waits for Preferences");
    assertFindRowDark();
    switchTo(ThemeMode.LIGHT);
    assertSame(window, slot.window(), "no rebuild after the switch back");
    double face = Pixels.luminance(mode(previous(), whole(previous())));
    assertTrue(face > LIGHT, "Previous face under light, luminance " + face);
    double box = Pixels.luminance(mode(matchCase(), box(matchCase())));
    assertTrue(box > LIGHT, "Match Case box under light, luminance " + box);
  }

  @Test
  void aLightBuiltWindowsSearchCombosReadDarkBehindPreferences() throws IOException {
    assumeTrue("win32".equals(SWT.getPlatform()), "win32 native theme");
    open(ThemeMode.LIGHT);
    switchTo(ThemeMode.DARK);
    assertSame(window, slot.window(), "the rebuild waits for Preferences");
    assertCombosDark();
    switchTo(ThemeMode.LIGHT);
    assertSame(window, slot.window(), "no rebuild after the switch back");
    for (Combo combo : combos()) {
      double field = Pixels.luminance(mode(combo, whole(combo)));
      assertTrue(field > LIGHT, name(combo) + " under light, luminance " + field);
    }
  }

  @Test
  void aDarkBuiltWindowsSearchCombosReadDarkBehindPreferences() throws IOException {
    assumeTrue("win32".equals(SWT.getPlatform()), "win32 native theme");
    open(ThemeMode.DARK);
    assertCombosDark();
  }

  @Test
  void aDarkBuiltWindowsFindRowReadsDarkBehindPreferences() throws IOException {
    assumeTrue("win32".equals(SWT.getPlatform()), "win32 native theme");
    open(ThemeMode.DARK);
    assertFindRowDark();
  }

  /**
   * Opens one main window composed as the launcher does, shows quick find with {@code 0} and opens
   * Preferences below the window.
   */
  private void open(ThemeMode mode) throws IOException {
    display = new Display();
    windows = new SlotWindows(display, temp.resolve("conf"), mode, null);
    controller = windows.open(0, 0, 1000, 400);
    slot = windows.slots.get(0);
    window = slot.window();
    controller.quickFind().open(true);
    controller.quickFind().setText("0");
    SearchBar bar = window.searchBar();
    bar.rangeToggle().setSelection(true);
    bar.rangeToggle().notifyListeners(SWT.Selection, new Event());
    windows.settle();
    window.showPreferences();
    for (Shell owned : window.shell().getShells()) {
      if (CommandId.PREFERENCES.title().equals(owned.getText())) {
        preferences = owned;
      }
    }
    assertNotNull(preferences, "Preferences open");
    Rectangle bounds = window.shell().getBounds();
    preferences.setLocation(bounds.x, bounds.y + bounds.height + 10);
    parkPointer(window.shell());
    windows.settle();
  }

  private void assertFindRowDark() {
    assumeLabelShown();
    double face = Pixels.luminance(mode(previous(), whole(previous())));
    assertTrue(face < DARK, "Previous face under dark, luminance " + face);
    double box = Pixels.luminance(mode(matchCase(), box(matchCase())));
    assertTrue(box < DARK, "Match Case box under dark, luminance " + box);
    List<RGB> rows = rows(window.quickFindBar().field());
    for (int y = 0; y < rows.size(); y++) {
      double row = Pixels.luminance(rows.get(y));
      assertTrue(row < DARK, "find field row " + y + " under dark, " + rows + ", luminance " + row);
    }
  }

  private void assertCombosDark() {
    assumeLabelShown();
    for (Combo combo : combos()) {
      assertTrue(combo.isVisible(), name(combo) + " shown");
      List<RGB> rows = rows(combo);
      for (int y = 0; y < rows.size(); y++) {
        double row = Pixels.luminance(rows.get(y));
        assertTrue(
            row < DARK, name(combo) + " row " + y + " under dark, " + rows + ", luminance " + row);
      }
    }
  }

  private void assumeLabelShown() {
    Label label = label();
    RGB ground = mode(label, whole(label));
    assumeTrue(
        ground.equals(label.getBackground().getRGB()),
        "the screen shows the quick find label; ground " + ground);
  }

  /** Returns the search row's pattern, range end and visibility combos. */
  private List<Combo> combos() {
    SearchBar bar = window.searchBar();
    return List.of(bar.pattern(), bar.rangeEnd(), bar.visibility());
  }

  private String name(Combo combo) {
    SearchBar bar = window.searchBar();
    if (combo == bar.pattern()) {
      return "pattern combo";
    }
    return combo == bar.rangeEnd() ? "range end combo" : "visibility combo";
  }

  /** Returns the modes of a field's top three rows over the middle half of its width. */
  private List<RGB> rows(Control field) {
    Point size = field.getSize();
    List<RGB> modes = new ArrayList<RGB>();
    for (int y = 0; y < 3; y++) {
      modes.add(mode(field, new Rectangle(size.x / 4, y, size.x / 2, 1)));
    }
    return modes;
  }

  private Label label() {
    for (Control child : window.quickFindBar().control().getChildren()) {
      if (child instanceof Label found && UiText.QUICK_FIND_LABEL.text().equals(found.getText())) {
        return found;
      }
    }
    throw new AssertionError("no quick find label");
  }

  private Button previous() {
    return button(UiText.BUTTON_PREVIOUS.text());
  }

  private Button matchCase() {
    return button(UiText.QUICK_FIND_MATCH_CASE.text());
  }

  private Button button(String text) {
    for (Control child : window.quickFindBar().control().getChildren()) {
      if (child instanceof Button found && text.equals(found.getText())) {
        return found;
      }
    }
    throw new AssertionError("no button " + text);
  }

  private static Rectangle whole(Control control) {
    Point size = control.getSize();
    return new Rectangle(0, 0, size.x, size.y);
  }

  /** Returns a 3 by 3 square inside the check box, 6 pixels in from its left edge. */
  private static Rectangle box(Control control) {
    return new Rectangle(5, control.getSize().y / 2 - 1, 3, 3);
  }

  /** Moves the pointer to a corner of the work area the window does not cover. */
  private static void parkPointer(Shell shell) {
    Rectangle bounds = shell.getBounds();
    Rectangle work = shell.getMonitor().getClientArea();
    Point corner = new Point(work.x + work.width - 1, work.y);
    if (bounds.contains(corner)) {
      corner = new Point(work.x, work.y);
    }
    shell.getDisplay().setCursorLocation(corner);
  }

  private void switchTo(ThemeMode mode) {
    controller.setTheme(mode);
    windows.settle();
  }

  /**
   * Reads an area of a control's bounds from the screen until two reads match; returns its mode.
   */
  private RGB mode(final Control control, final Rectangle area) {
    final ImageData[] shot = {null};
    windows.await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            display.update();
            ImageData previous = shot[0];
            shot[0] = capture(control, area);
            return previous != null && Arrays.equals(previous.data, shot[0].data);
          }
        });
    return Pixels.mode(shot[0]);
  }

  private ImageData capture(Control control, Rectangle area) {
    Point origin = control.getParent().toDisplay(control.getLocation());
    Image image = new Image(display, Math.max(1, area.width), Math.max(1, area.height));
    GC gc = new GC(display);
    try {
      gc.copyArea(image, origin.x + area.x, origin.y + area.y);
      return Pixels.read(image, control);
    } finally {
      gc.dispose();
      image.dispose();
    }
  }
}
