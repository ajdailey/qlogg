package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.command.KeyStroke;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.theme.ThemeMode;
import io.github.ajdailey.qlogg.ui.swt.platform.MenuBehavior;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The Preferences key field takes a menu item's key: while it has focus no menu bar item and no
 * macOS application menu item holds an accelerator, and a posted Ctrl+S shows in the field instead
 * of running Focus Search. On macOS the menu bar takes Cmd+S before the field sees it, so the
 * command ran and the key could not be entered.
 */
@Tag("swt")
class KeyCaptureSurfaceTest {
  private static final Duration BOUND = Duration.ofSeconds(10);

  private static final int SHORTCUTS_TAB = 3;

  @TempDir Path temp;

  private Display display;
  private SlotWindows windows;
  private ApplicationController controller;
  private PreferencesDialog dialog;

  @BeforeEach
  void open() throws IOException {
    display = new Display();
    windows = new SlotWindows(display, temp.resolve("config"), ThemeMode.LIGHT, null);
    controller = windows.open(40, 40, 900, 600);
    // A tool tip under the resting pointer can take a posted key.
    ScreenProbe.parkPointer(windows.slots.get(0).window().shell());
    windows.settle();
  }

  @AfterEach
  void close() {
    try {
      if (dialog != null && !dialog.shell().isDisposed()) {
        dialog.shell().dispose();
      }
      windows.close();
      assertTrue(windows.failures.isEmpty(), windows.failures.toString());
    } finally {
      display.dispose();
    }
  }

  @Test
  void theFocusedKeyFieldHoldsEveryMenuKey() {
    MenuItem search = focusSearchItem();
    int accelerator = search.getAccelerator();
    assertNotEquals(0, accelerator, "Focus Search has its key");
    final Text field = focusKeyField();
    assertEquals(List.of(), menuKeys(), "menu items with a key while the field has focus");
    await(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            dialog.commands().setFocus();
            return !field.isFocusControl();
          }
        },
        "focus left the field");
    assertEquals(accelerator, search.getAccelerator(), "Focus Search's key after focus left");
    focusKeyField();
    dialog.shell().dispose();
    assertEquals(
        accelerator, search.getAccelerator(), "Focus Search's key after the dialog closed");
  }

  @Test
  void theFocusedKeyFieldHoldsTheApplicationMenuKeys() {
    List<MenuItem> appItems = MenuBehavior.PLATFORM.applicationMenuItems(display);
    if (!"cocoa".equals(SWT.getPlatform())) {
      assertEquals(List.of(), appItems);
      return;
    }
    MenuItem quit = null;
    for (MenuItem item : appItems) {
      if (item.getID() == SWT.ID_QUIT) {
        quit = item;
      }
    }
    assertNotNull(quit, "Quit in the application menu");
    assertEquals(SWT.MOD1 | 'q', quit.getAccelerator());
    focusKeyField();
    // Regression: a second call set the native keys again over the hold (KeySequenceGuiTest).
    assertEquals(appItems, MenuBehavior.PLATFORM.applicationMenuItems(display));
    List<String> keyed = new ArrayList<String>();
    List<MenuItem> walked = new ArrayList<MenuItem>();
    for (MenuItem item : appItems) {
      walked.add(item);
      items(item.getMenu(), walked);
    }
    for (MenuItem item : walked) {
      if (item.getAccelerator() != 0) {
        keyed.add(item.getText());
      }
    }
    assertEquals(List.of(), keyed, "application menu items with a key while the field has focus");
    dialog.shell().dispose();
    assertEquals(SWT.MOD1 | 'q', quit.getAccelerator(), "Quit's key after the dialog closed");
  }

  @Test
  void aPostedMenuKeyShowsInTheKeyFieldAndDoesNotRunItsCommand() {
    String platform = SWT.getPlatform();
    assumeTrue(
        "gtk".equals(platform) || "win32".equals(platform),
        "keys posted through the platform: GTK and win32");
    MenuItem search = focusSearchItem();
    final AtomicBoolean ran = new AtomicBoolean();
    search.addListener(
        SWT.Selection,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            ran.set(true);
          }
        });
    final Text field = focusKeyField();
    final String shown = KeyStroke.of(KeyStroke.PRIMARY, 's').text(SwtKeys.mac());
    PostedInput.ctrl(display, 's');
    boolean reached =
        EventLoop.runUntil(
            display,
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return shown.equals(field.getText());
              }
            },
            BOUND);
    assumeTrue(reached || !field.getText().isEmpty(), "posted keys do not reach this desktop");
    assertTrue(reached, "Ctrl+S in the key field: " + field.getText());
    drain();
    assertFalse(ran.get(), "Focus Search ran");
  }

  private MenuItem focusSearchItem() {
    int wanted = SwtKeys.accelerator(controller.keymap().accelerator(CommandId.FOCUS_SEARCH));
    Shell shell = windows.slots.get(0).window().shell();
    for (MenuItem item : items(shell.getMenuBar(), new ArrayList<MenuItem>())) {
      if (item.getAccelerator() == wanted) {
        return item;
      }
    }
    for (MenuItem item : items(display.getMenuBar(), new ArrayList<MenuItem>())) {
      if (item.getAccelerator() == wanted) {
        return item;
      }
    }
    throw new AssertionError("no menu item holds Focus Search's key");
  }

  /** Returns the menu bar items that hold a key, as their texts. */
  private List<String> menuKeys() {
    List<MenuItem> all = items(display.getMenuBar(), new ArrayList<MenuItem>());
    for (Shell shell : display.getShells()) {
      items(shell.getMenuBar(), all);
    }
    List<String> keyed = new ArrayList<String>();
    for (MenuItem item : all) {
      if (item.getAccelerator() != 0) {
        keyed.add(item.getText());
      }
    }
    return keyed;
  }

  private static List<MenuItem> items(Menu menu, List<MenuItem> found) {
    if (menu == null) {
      return found;
    }
    for (MenuItem item : menu.getItems()) {
      found.add(item);
      items(item.getMenu(), found);
    }
    return found;
  }

  /**
   * Opens Preferences once, shows the Shortcuts tab and focuses its key field; skips where the
   * desktop refuses activation.
   */
  private Text focusKeyField() {
    if (dialog == null) {
      dialog = new PreferencesDialog(windows.slots.get(0).window().shell(), controller);
      dialog.open();
    }
    dialog.folder().select(SHORTCUTS_TAB);
    final Text field = dialog.capture();
    dialog.shell().forceActive();
    field.setFocus();
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            if (!field.isFocusControl()) {
              field.setFocus();
            }
            return field.isFocusControl();
          }
        },
        BOUND);
    assumeTrue(field.isFocusControl(), "the key field cannot take focus on this desktop");
    drain();
    return field;
  }

  private void drain() {
    while (display.readAndDispatch()) {
      // Runs queued work.
    }
  }

  private void await(BooleanSupplier condition, String what) {
    assertTrue(EventLoop.runUntil(display, condition, BOUND), what);
  }
}
