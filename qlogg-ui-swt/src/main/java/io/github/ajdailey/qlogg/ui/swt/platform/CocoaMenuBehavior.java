package io.github.ajdailey.qlogg.ui.swt.platform;

import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.command.MenuTable;
import java.util.List;
import java.util.Set;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Shell;

/**
 * cocoa menus: no item icons, the system application menu, and the owner's menus on each tool
 * window. A pop-up menu's requested point moves down by {@link #POPUP_RISE}.
 */
final class CocoaMenuBehavior implements MenuBehavior {
  /**
   * How far above the requested point AppKit's {@code popUpContextMenu} shows a menu's top, in
   * points: 6 on the macOS 15 runners for a plain shell's canvas, measured from the menu's window
   * frame.
   */
  static final int POPUP_RISE = 6;

  @Override
  public void decorate(Menu menu, ItemImages images) {}

  @Override
  public <T> T ink(Display display, Ink<T> ink) {
    return ink.live();
  }

  @Override
  public Image disabledOnDark(Image plain, FadedImage faded) {
    return plain;
  }

  @Override
  public void toolWindowMenus(Shell tool, ToolMenus menus) {
    menus.build(tool);
  }

  @Override
  public Set<CommandId> systemCommands(Display display) {
    return display.getSystemMenu() != null ? MenuTable.APP_MENU_COMMANDS : Set.of();
  }

  @Override
  public List<MenuItem> applicationMenuItems(Display display) {
    Menu menu = display.getSystemMenu();
    return menu == null ? List.of() : List.of(menu.getItems());
  }

  @Override
  public void hookAppMenu(Display display, final AppMenuActions actions) {
    Menu menu = display.getSystemMenu();
    if (menu == null) {
      return;
    }
    for (MenuItem item : menu.getItems()) {
      final int id = item.getID();
      if (id == SWT.ID_ABOUT || id == SWT.ID_PREFERENCES || id == SWT.ID_QUIT) {
        item.addListener(
            SWT.Selection,
            new Listener() {
              @Override
              public void handleEvent(Event event) {
                actions.select(id);
              }
            });
      }
    }
    display.addListener(
        SWT.Close,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            event.doit = false;
            actions.quit();
          }
        });
    display.addListener(
        SWT.OpenDocument,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (event.text != null && !event.text.isEmpty()) {
              actions.open(event.text);
            }
          }
        });
  }

  @Override
  public Point popupLocation(Point top) {
    return new Point(top.x, top.y + POPUP_RISE);
  }
}
