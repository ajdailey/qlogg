package io.github.ajdailey.qlogg.ui.swt.platform;

import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.command.MenuTable;
import java.util.List;
import java.util.Map;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * cocoa menus: no item icons, the system application menu, and the owner's menus on each tool
 * window. A pop-up menu's requested point moves down by {@link #POPUP_RISE}.
 */
final class CocoaMenuBehavior implements MenuBehavior {
  private static final Logger LOG = LoggerFactory.getLogger(CocoaMenuBehavior.class);

  /**
   * How far above the requested point AppKit's {@code popUpContextMenu} shows a pop-up menu's
   * window top, in points: the panel's 5 pt top inset plus 1, measured from the menu's window frame
   * on the macOS 15 runners and on macOS 27.3, the same on every macOS version measured.
   */
  static final int POPUP_RISE = 6;

  /**
   * The application-menu keys SWT sets natively, so {@link MenuItem#getAccelerator} reads 0 until
   * {@link #applicationMenuItems} sets the same key through SWT.
   */
  private static final Map<Integer, Integer> APP_MENU_KEYS =
      Map.of(
          SWT.ID_PREFERENCES, SWT.MOD1 | ',',
          SWT.ID_HIDE, SWT.MOD1 | 'h',
          SWT.ID_HIDE_OTHERS, SWT.MOD1 | SWT.ALT | 'h',
          SWT.ID_QUIT, SWT.MOD1 | 'q');

  /** Item data marking an application-menu item whose native key is set through SWT. */
  private static final String KEY_SET = "qlogg.appMenuKeySet";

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

  /**
   * {@inheritDoc} On the first call Preferences, Hide, Hide Others and Quit get their native keys
   * (Cmd+,, Cmd+H, Cmd+Alt+H, Cmd+Q) as accelerators, so a caller can clear and restore them as it
   * does a menu bar's. A later call leaves the accelerators alone: setting them again would undo a
   * caller's clear while it holds them.
   */
  @Override
  public List<MenuItem> applicationMenuItems(Display display) {
    Menu menu = display.getSystemMenu();
    if (menu == null) {
      return List.of();
    }
    MenuItem[] items = menu.getItems();
    for (MenuItem item : items) {
      Integer key = APP_MENU_KEYS.get(item.getID());
      if (key != null && item.getData(KEY_SET) == null) {
        item.setData(KEY_SET, Boolean.TRUE);
        if (item.getAccelerator() == 0) {
          item.setAccelerator(key);
        }
      }
    }
    return List.of(items);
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
    display.addListener(SWT.OpenDocument, openDocuments(actions));
  }

  /**
   * Returns the {@code SWT.OpenDocument} listener, which logs each event at DEBUG and passes a
   * non-empty file name to {@link AppMenuActions#open}.
   *
   * @param actions receives the file
   * @return the listener
   */
  static Listener openDocuments(final AppMenuActions actions) {
    return new Listener() {
      @Override
      public void handleEvent(Event event) {
        boolean named = event.text != null && !event.text.isEmpty();
        if (LOG.isDebugEnabled()) {
          LOG.debug("OpenDocument event: {} files", named ? 1 : 0);
        }
        if (named) {
          actions.open(event.text);
        }
      }
    };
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
