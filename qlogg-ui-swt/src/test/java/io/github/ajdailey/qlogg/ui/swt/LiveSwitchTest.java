package io.github.ajdailey.qlogg.ui.swt;

import static io.github.ajdailey.qlogg.ui.swt.SameRectangle.assertSameRectangle;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.theme.ThemeMode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Slider;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.ToolItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/**
 * A live View > Theme switch with Preferences and Keyboard Shortcuts open, through {@link
 * SlotWindows}, whose main window rebuild waits for Preferences. On win32 Preferences is replaced
 * in place, keeping an unapplied box, the tab and the bounds, and Keyboard Shortcuts stays with its
 * filter; elsewhere both stay. On win32, from screen pixels while both stay open: after Light ->
 * Dark the Preferences page, the Keyboard Shortcuts table, the log view's horizontal and vertical
 * scroll tracks, the path field and the pattern combo, both holding text, and the title bars of the
 * main window and Keyboard Shortcuts read dark, and after the switch back light, from a light and a
 * dark start; the checked match case and regex toggles keep their glyph at {@link #GLYPH} contrast
 * on their fill. Pins against G1 on Windows 11 at 150%: the page stayed light ({@code #f9f9f9})
 * until the dialog was reopened, the tracks read {@code #f0f0f0} until the rebuild, the title bars
 * kept their creation side until the rebuild, after Dark -> Light the fields stayed {@code #2b2b2b}
 * until Preferences closed, and after Light -> Dark from a light start the checked toggles drew the
 * dark glyph on the dark fill. Screen tests skip where the screen does not show the window.
 */
@Tag("swt")
class LiveSwitchTest {
  /** Luminance under which an area reads dark: the dark track {@code #171717} is 0.01. */
  private static final double DARK = 0.2;

  /** Luminance over which an area reads light: the light track {@code #f0f0f0} is 0.87. */
  private static final double LIGHT = 0.8;

  /**
   * Least contrast of a checked toggle's glyph on its fill: the dark glyph on the dark fill is 1.2.
   */
  private static final double GLYPH = 3;

  /** Pixels left out at each edge: a dark control's edge rows are light outlines. */
  private static final int INSET = 3;

  @TempDir Path temp;

  private Display display;
  private SlotWindows windows;
  private MainWindowSlot slot;
  private MainWindow window;
  private ApplicationController controller;

  @AfterEach
  void close() {
    if (display == null) {
      return;
    }
    if (window.preferencesDialog() != null && !window.preferencesDialog().shell().isDisposed()) {
      window.preferencesDialog().shell().dispose();
    }
    if (windows != null) {
      windows.close();
      assertTrue(windows.failures.isEmpty(), windows.failures.toString());
    }
    display.setDarkThemePreferred(false);
    display.dispose();
  }

  @Test
  void aSwitchReplacesPreferencesOnWin32AndKeepsItsFields() throws IOException {
    open(false);
    PreferencesDialog old = window.preferencesDialog();
    old.folder().select(old.folder().count() - 1);
    old.foldStart().setText("^mock-entry");
    Rectangle bounds = old.shell().getBounds();
    ShortcutsWindow shortcuts = window.shortcuts();
    shortcuts.filter().setText("mock");
    controller.setTheme(ThemeMode.DARK);
    waitForReplacement(old);
    PreferencesDialog now = window.preferencesDialog();
    assertSame(window, slot.window(), "the rebuild waits for Preferences");
    assertSame(shortcuts, window.shortcuts(), "Keyboard Shortcuts recolored in place");
    assertFalse(shortcuts.shell().isDisposed(), "Keyboard Shortcuts open");
    assertEquals("mock", shortcuts.filter().getText(), "Keyboard Shortcuts filter kept");
    if (!"win32".equals(SWT.getPlatform())) {
      assertSame(old, now, "Preferences follows the theme live");
      return;
    }
    assertNotSame(old, now, "Preferences replaced");
    assertTrue(old.shell().isDisposed(), "the old dialog closed");
    assertFalse(now.shell().isDisposed(), "the new dialog open");
    assertEquals("^mock-entry", now.foldStart().getText(), "unapplied box kept");
    assertEquals(now.folder().count() - 1, now.folder().selection(), "tab kept");
    assertSameRectangle(bounds, now.shell().getBounds(), "bounds kept");
  }

  @Test
  void aLightStartsDialogsAndScrollTracksFollowALiveApply() throws IOException {
    assumeTrue("win32".equals(SWT.getPlatform()), "win32 native theme");
    open(false);
    assumeScreen();
    applyAndAssert(true);
    applyAndAssert(false);
  }

  @Test
  void aDarkStartsDialogsAndScrollTracksFollowALiveApply() throws IOException {
    assumeTrue("win32".equals(SWT.getPlatform()), "win32 native theme");
    open(true);
    assumeScreen();
    applyAndAssert(false);
    applyAndAssert(true);
  }

  /**
   * Opens one main window over a log of 2000 long lines, then Preferences below the window and
   * Keyboard Shortcuts beside Preferences, inside the work area.
   */
  private void open(boolean dark) throws IOException {
    display = new Display();
    windows =
        new SlotWindows(
            display, temp.resolve("conf"), dark ? ThemeMode.DARK : ThemeMode.LIGHT, null);
    controller = windows.open(0, 0, 700, 300);
    slot = windows.slots.get(0);
    window = slot.window();
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < 2000; i++) {
      text.append("2026-11-01 12:00:00 INFO mock entry ").append(i);
      text.append(" flagword".repeat(30)).append('\n');
    }
    Path log = Files.writeString(temp.resolve("mock.log"), text);
    controller.open(List.of(new FileRequest(log, 0)));
    assertTrue(
        windows.await(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return controller.documents().size() == 1
                    && !controller.documents().get(0).state().indexing()
                    && window.canvas() != null;
              }
            }),
        "log open");
    window.searchBar().pattern().setText("mock");
    for (ToolItem toggle : checkedToggles()) {
      toggle.setSelection(true);
      toggle.notifyListeners(SWT.Selection, new Event());
    }
    window.showPreferences();
    assertNotNull(window.preferencesDialog(), "Preferences open");
    Rectangle bounds = window.shell().getBounds();
    Rectangle work = window.shell().getMonitor().getClientArea();
    int top = bounds.y + bounds.height + 10;
    window
        .preferencesDialog()
        .shell()
        .setBounds(bounds.x, top, 640, Math.min(500, work.y + work.height - top - 10));
    window.showKeyboardShortcuts();
    assertNotNull(window.shortcuts(), "Keyboard Shortcuts open");
    int left = bounds.x + 650;
    window
        .shortcuts()
        .shell()
        .setBounds(
            left,
            top,
            Math.min(360, work.x + work.width - left - 10),
            Math.min(400, work.y + work.height - top - 10));
    windows.settle();
  }

  /** Aborts the running test unless a screen read shows the main window. */
  private void assumeScreen() {
    ScreenProbe.parkPointer(window.shell());
    ScreenProbe.assumeShows(window.shell());
  }

  /**
   * Switches the theme as View > Theme does, then reads every area and asserts them together.
   * Everything but the page changes inside the switch, so it is read before the Preferences
   * replacement, which a later UI turn opens; the page is read after a bounded wait for it, whether
   * or not it came.
   */
  private void applyAndAssert(final boolean dark) {
    final PreferencesDialog dialog = window.preferencesDialog();
    controller.setTheme(dark ? ThemeMode.DARK : ThemeMode.LIGHT);
    final double table = Pixels.luminance(shortcutsTable());
    final double horizontal = Pixels.luminance(horizontalTrack());
    final double vertical = Pixels.luminance(verticalTrack());
    final double path = Pixels.luminance(pathField());
    final double pattern = Pixels.luminance(patternCombo());
    final int caption = captionHeight(window.shortcuts().shell());
    final double mainTitle = Pixels.luminance(titleBar(window.shell(), caption));
    final double shortcutsTitle = Pixels.luminance(titleBar(window.shortcuts().shell(), caption));
    final String matchCase = toggleRead(checkedToggles()[0]);
    final String regex = toggleRead(checkedToggles()[1]);
    windows.await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return window.preferencesDialog() != dialog;
          }
        });
    windows.settle();
    final double page = settledPage(dark);
    final String side = dark ? "dark" : "light";
    assertAll(
        new Executable() {
          @Override
          public void execute() {
            assertSide(dark, page, "Preferences page under " + side);
          }
        },
        new Executable() {
          @Override
          public void execute() {
            assertSide(dark, table, "Keyboard Shortcuts table under " + side);
          }
        },
        new Executable() {
          @Override
          public void execute() {
            assertSide(dark, horizontal, "log view horizontal scroll track under " + side);
          }
        },
        new Executable() {
          @Override
          public void execute() {
            assertSide(dark, vertical, "log view vertical scroll track under " + side);
          }
        },
        new Executable() {
          @Override
          public void execute() {
            assertSide(dark, path, "path field under " + side);
          }
        },
        new Executable() {
          @Override
          public void execute() {
            assertSide(dark, pattern, "pattern combo under " + side);
          }
        },
        new Executable() {
          @Override
          public void execute() {
            assertSide(dark, mainTitle, "main window title bar under " + side);
          }
        },
        new Executable() {
          @Override
          public void execute() {
            assertSide(dark, shortcutsTitle, "Keyboard Shortcuts title bar under " + side);
          }
        },
        new Executable() {
          @Override
          public void execute() {
            assertTrue(matchCase.isEmpty(), "checked match case toggle under " + side + matchCase);
          }
        },
        new Executable() {
          @Override
          public void execute() {
            assertTrue(regex.isEmpty(), "checked regex toggle under " + side + regex);
          }
        },
        new Executable() {
          @Override
          public void execute() {
            assertNotSame(dialog, window.preferencesDialog(), "Preferences replaced");
          }
        },
        new Executable() {
          @Override
          public void execute() {
            assertSame(window, slot.window(), "the rebuild waits for Preferences");
          }
        });
  }

  private static void assertSide(boolean dark, double luminance, String what) {
    if (dark) {
      assertTrue(luminance < DARK, what + ", luminance " + luminance);
    } else {
      assertTrue(luminance > LIGHT, what + ", luminance " + luminance);
    }
  }

  private void waitForReplacement(final PreferencesDialog old) {
    if ("win32".equals(SWT.getPlatform())) {
      assertTrue(
          windows.await(
              new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                  return window.preferencesDialog() != old;
                }
              }),
          "Preferences replaced");
    }
    windows.settle();
  }

  /** Returns the mode of the Keyboard Shortcuts table inside its edges. */
  private RGB shortcutsTable() {
    ShortcutsWindow shortcuts = window.shortcuts();
    assertFalse(shortcuts.shell().isDisposed(), "Keyboard Shortcuts open");
    Table table = shortcuts.table();
    Point size = table.getSize();
    return mode(table, new Rectangle(INSET, INSET, size.x - 2 * INSET, size.y - 2 * INSET));
  }

  /** Returns the mode of the middle half of the log view's horizontal scroll bar's middle row. */
  private RGB horizontalTrack() {
    Canvas canvas = window.canvas().control();
    assertNotNull(canvas.getHorizontalBar(), "log view horizontal bar");
    assertTrue(canvas.getHorizontalBar().getVisible(), "log view horizontal bar shown");
    Point size = canvas.getSize();
    int bar = canvas.getHorizontalBar().getSize().y;
    int y = canvas.getClientArea().height + bar / 2;
    return mode(canvas, new Rectangle(size.x / 4, y, size.x / 2, 1));
  }

  /**
   * Returns the mode of the lower half of the log view's vertical slider's middle column, above its
   * down arrow; the thumb sits at the top.
   */
  private RGB verticalTrack() {
    Slider slider = window.canvas().verticalScrollBar();
    assertTrue(slider.isVisible(), "log view vertical slider shown");
    Point size = slider.getSize();
    return mode(slider, new Rectangle(size.x / 2, size.y / 2, 1, size.y / 2 - 2 * size.x));
  }

  /** Returns the mode of the path field, holding the log's path, inside its edges. */
  private RGB pathField() {
    Text path = window.pathField();
    assertTrue(path.getCharCount() > 0, "the path field holds the log's path");
    Point size = path.getSize();
    return mode(path, new Rectangle(INSET, INSET, size.x - 2 * INSET, size.y - 2 * INSET));
  }

  /** Returns the mode of the pattern combo's left half inside its edges, left of its arrow. */
  private RGB patternCombo() {
    Combo pattern = window.searchBar().pattern();
    assertEquals("mock", pattern.getText(), "the pattern combo holds text");
    Point size = pattern.getSize();
    return mode(pattern, new Rectangle(INSET, INSET, size.x / 2 - INSET, size.y - 2 * INSET));
  }

  /** Returns the match case and regex toggles, the first two of the search row. */
  private ToolItem[] checkedToggles() {
    ToolItem[] toggles = window.searchBar().toggles();
    return new ToolItem[] {toggles[0], toggles[1]};
  }

  /**
   * Reads a checked toggle inside its edges: the fill is the mode, the glyph the color of highest
   * contrast on it. Returns an empty string when the toggle is checked and the glyph reaches {@link
   * #GLYPH}, else the readings.
   */
  private String toggleRead(ToolItem toggle) {
    assertTrue(toggle.getSelection(), "toggle checked");
    Rectangle item = toggle.getBounds();
    Point origin = toggle.getParent().toDisplay(item.x, item.y);
    ImageData shot =
        stableShot(
            toggle.getParent(),
            new Rectangle(
                origin.x + INSET,
                origin.y + INSET,
                item.width - 2 * INSET,
                item.height - 2 * INSET));
    RGB fill = Pixels.mode(shot);
    RGB glyph = Pixels.strongest(shot, fill);
    double contrast = Pixels.contrast(glyph, fill);
    return contrast >= GLYPH ? "" : ", glyph " + glyph + " on fill " + fill + ", " + contrast;
  }

  /** Returns the height of a shell's title bar and top frame: a shell without a menu bar. */
  private static int captionHeight(Shell shell) {
    return shell.toDisplay(0, 0).y - shell.getBounds().y;
  }

  /**
   * Returns the mode of a shell's title bar: the row halfway down a title bar {@code caption} high,
   * from 30% to 60% of the shell's width inside the work area, between the title and the buttons.
   */
  private RGB titleBar(Shell shell, int caption) {
    Rectangle bounds = shell.getBounds();
    Rectangle work = shell.getMonitor().getClientArea();
    int left = bounds.x + bounds.width * 3 / 10;
    int right = Math.min(bounds.x + bounds.width * 6 / 10, work.x + work.width);
    return modeAt(shell, new Rectangle(left, bounds.y + caption / 2, right - left, 1));
  }

  /**
   * Reads the Preferences page's luminance until it reads on the theme's side or {@link
   * SlotWindows#await}'s bound passes, and returns the last read. Windows 11 draws the replacement
   * blended with the window under it while its opening animation runs ({@code windows-11-arm}:
   * {@code #5c5c5c} then {@code #202020} under dark, {@code #f4f4f4} then {@code #f9f9f9} under
   * light), and two matching reads inside one frame can still show the old side.
   */
  private double settledPage(final boolean dark) {
    final double[] read = new double[1];
    windows.await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            display.update();
            read[0] = Pixels.luminance(page());
            return dark ? read[0] < DARK : read[0] > LIGHT;
          }
        });
    return read[0];
  }

  /** Returns the mode of the shown Preferences page inside its edges and the work area. */
  private RGB page() {
    PreferencesDialog dialog = window.preferencesDialog();
    assertFalse(dialog.shell().isDisposed(), "Preferences open");
    Composite page = dialog.folder().page(dialog.folder().selection());
    Point size = page.getSize();
    Point origin = page.toDisplay(0, 0);
    Rectangle work = page.getMonitor().getClientArea();
    int height = Math.min(size.y - 2 * INSET, work.y + work.height - origin.y - 2 * INSET);
    return mode(page, new Rectangle(INSET, INSET, size.x - 2 * INSET, height));
  }

  /**
   * Reads an area of a control's bounds from the screen until two reads match; returns its mode.
   */
  private RGB mode(Control control, Rectangle area) {
    Point origin = control.getParent().toDisplay(control.getLocation());
    return modeAt(
        control, new Rectangle(origin.x + area.x, origin.y + area.y, area.width, area.height));
  }

  /**
   * Returns the mode of an area of the screen, in display coordinates, read by {@link #stableShot}.
   */
  private RGB modeAt(Control control, Rectangle area) {
    return Pixels.mode(stableShot(control, area));
  }

  /** Reads an area of the screen, in display coordinates, until two reads match. */
  private ImageData stableShot(final Control control, final Rectangle area) {
    final ImageData[] shot = {null};
    windows.await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            display.update();
            ImageData previous = shot[0];
            shot[0] = capture(area);
            return previous != null && Arrays.equals(previous.data, shot[0].data);
          }
        });
    return shot[0];
  }

  private ImageData capture(Rectangle area) {
    return Pixels.screen(
        display, new Rectangle(area.x, area.y, Math.max(1, area.width), Math.max(1, area.height)));
  }
}
