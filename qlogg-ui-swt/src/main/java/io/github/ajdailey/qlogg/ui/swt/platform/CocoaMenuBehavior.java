package io.github.ajdailey.qlogg.ui.swt.platform;

import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.command.MenuTable;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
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
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeItem;

/**
 * cocoa menus: no item icons, the system application menu, and the owner's menus on each tool
 * window. A pop-up menu's requested point moves down by {@link #POPUP_RISE}, chosen once by macOS
 * version.
 */
final class CocoaMenuBehavior implements MenuBehavior {
  /**
   * How far above the requested point AppKit's {@code popUpContextMenu} shows a menu's first item
   * through macOS 15, in points: 6 on the macOS 15 runners, measured from the menu's window frame.
   */
  static final int RISE_THROUGH_15 = 6;

  /**
   * The rise from macOS 26, in points: 1 to 1.5 on macOS 27, measured to the first item below
   * AppKit's Ask Siri row. macOS 26 is not measured.
   */
  static final int RISE_FROM_26 = 1;

  /** This system's rise, from {@link #riseFor} of the OS seam's macOS major version. */
  static final int POPUP_RISE = riseFor(OsTraits.current().macMajorVersion());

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

  /**
   * Returns the rise for a macOS major version: {@link #RISE_THROUGH_15} through 15, else {@link
   * #RISE_FROM_26}. 16 to 25 are the versions an older SDK reads on macOS 26 and later, and 0, a
   * version that did not parse, takes the newest value.
   *
   * @param macMajorVersion the major version, or 0
   * @return the rise in points
   */
  static int riseFor(int macMajorVersion) {
    return macMajorVersion > 0 && macMajorVersion <= 15 ? RISE_THROUGH_15 : RISE_FROM_26;
  }

  @Override
  public Point popupLocation(Point top) {
    return new Point(top.x, top.y + POPUP_RISE);
  }

  @Override
  public void showMenuRow(Table table) {
    table.showSelection();
  }

  @Override
  public void showMenuRow(Tree tree, TreeItem item) {
    tree.showItem(item);
  }
}
