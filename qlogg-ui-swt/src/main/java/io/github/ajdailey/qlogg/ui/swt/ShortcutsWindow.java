package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.command.CommandGroup;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.command.Keymap;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.view.ClipboardService;
import java.util.Locale;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;

/**
 * Help > Keyboard Shortcuts: a modeless table of every bound command, grouped by menu, rendered
 * from the {@link Keymap}, with a filter field and Copy (plain text of the filtered rows). A cell
 * cut off shows its full text as a tool tip.
 */
final class ShortcutsWindow {
  private final Shell shell;
  private Keymap keymap;
  private final Table table;
  private final Text filter;

  ShortcutsWindow(Shell parent, Keymap keymap, final ClipboardService clipboard) {
    this.keymap = keymap;
    shell = Dialogs.shell(parent, CommandId.KEYBOARD_SHORTCUTS.title(), false);
    filter = new Text(shell, SWT.SEARCH | SWT.ICON_CANCEL | SWT.BORDER);
    filter.setMessage(UiText.SHORTCUTS_FILTER.text());
    filter.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    table = new Table(shell, SWT.BORDER | SWT.FULL_SELECTION | SWT.V_SCROLL);
    table.setHeaderVisible(true);
    Dialogs.gridLines(table);
    table.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
    for (UiText title :
        new UiText[] {UiText.SHORTCUTS_GROUP, UiText.SHORTCUTS_COMMAND, UiText.SHORTCUTS_KEYS}) {
      new TableColumn(table, SWT.LEFT).setText(title.text());
    }
    filter.addListener(
        SWT.Modify,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            fill();
          }
        });
    Composite buttons = Dialogs.buttonRow(shell, 1);
    Dialogs.button(
        buttons,
        UiText.BUTTON_COPY.text(),
        new Runnable() {
          @Override
          public void run() {
            clipboard.setText(
                ShortcutsWindow.this.keymap.reference(SwtKeys.mac(), filter.getText()));
          }
        });
    Button close = Dialogs.button(buttons, UiText.BUTTON_CLOSE.text(), Dialogs.closer(shell));
    shell.setDefaultButton(close);
    fill();
    for (TableColumn column : table.getColumns()) {
      column.pack();
    }
    TableFit.headerMinima(table);
    TableFit.cellTips(table);
  }

  private void fill() {
    table.removeAll();
    String needle = filter.getText().toLowerCase(Locale.ROOT);
    boolean mac = SwtKeys.mac();
    for (CommandGroup group : CommandGroup.values()) {
      for (CommandId command : CommandId.values()) {
        String keys = keymap.keysText(command, mac);
        if (command.group() != group || keys.isEmpty()) {
          continue;
        }
        String[] row = {group.title(), command.title(), keys};
        String joined = String.join(" ", row).toLowerCase(Locale.ROOT);
        if (joined.contains(needle)) {
          new TableItem(table, SWT.NONE).setText(row);
        }
      }
    }
  }

  /** Lists another keymap's keys. */
  void setKeymap(Keymap value) {
    keymap = value;
    fill();
  }

  /** Opens the dialog at least 560 px wide and wide enough for every column, within the screen. */
  void open() {
    open(shell.getParent().getMonitor().getClientArea());
  }

  /**
   * Opens the dialog sized to fit an area.
   *
   * @param screen the area the dialog width must fit in
   */
  void open(Rectangle screen) {
    Dialogs.open(shell, TableFit.dialogWidth(shell, table, 560, screen), 520);
  }

  Shell shell() {
    return shell;
  }

  Keymap keymap() {
    return keymap;
  }

  Table table() {
    return table;
  }

  Text filter() {
    return filter;
  }
}
