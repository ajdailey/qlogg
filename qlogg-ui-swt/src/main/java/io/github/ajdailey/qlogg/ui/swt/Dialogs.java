package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.ui.swt.platform.ComboListSelection;
import io.github.ajdailey.qlogg.ui.swt.platform.DialogColors;
import io.github.ajdailey.qlogg.ui.swt.platform.DialogTabs;
import io.github.ajdailey.qlogg.ui.swt.platform.ListSelection;
import io.github.ajdailey.qlogg.ui.swt.platform.MenuBehavior;
import io.github.ajdailey.qlogg.ui.swt.platform.PlatformTraits;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.layout.RowLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;

/**
 * Shared pieces of QLogg's dialogs. Every dialog opens without a nested event loop: {@code open}
 * returns at once and buttons act through listeners, so the UI thread never waits on the user.
 */
final class Dialogs {
  private Dialogs() {}

  /**
   * Creates a dialog shell owned by the main window.
   *
   * @param parent the main window
   * @param title the title
   * @param modal true to block input to the main window while it shows
   * @return the shell, laid out as one grid column
   */
  static Shell shell(Shell parent, String title, boolean modal) {
    return shell(parent, title, modal ? SWT.DIALOG_TRIM | SWT.APPLICATION_MODAL : SWT.SHELL_TRIM);
  }

  /**
   * Creates a modal dialog shell the user can resize, for a dialog whose size {@code qlogg.conf}
   * keeps.
   *
   * @param parent the main window
   * @param title the title
   * @return the shell, laid out as one grid column
   */
  static Shell sizedShell(Shell parent, String title) {
    return shell(parent, title, SWT.DIALOG_TRIM | SWT.RESIZE | SWT.APPLICATION_MODAL);
  }

  /**
   * Creates a dialog shell with a given style, the owning shell's window icons and the platform's
   * {@link DialogColors}. The icons stay owned by the shell that created them. A modeless shell is
   * a tool window and takes its main window's menus where the platform shows them ({@link
   * MenuBehavior#toolWindowMenus}).
   *
   * @param parent the owning shell
   * @param title the title
   * @param style the {@link Shell} style
   * @return the shell, laid out as one grid column
   */
  static Shell shell(Shell parent, String title, int style) {
    Shell shell = new Shell(parent, style);
    shell.setText(title);
    inheritIcons(shell, parent);
    DialogColors.platform().apply(shell);
    if ((style & (SWT.APPLICATION_MODAL | SWT.PRIMARY_MODAL | SWT.SYSTEM_MODAL)) == 0) {
      MenuBehavior.PLATFORM.toolWindowMenus(shell, ToolMenuBars.of(parent));
    }
    GridLayout layout = new GridLayout(1, false);
    layout.marginWidth = 12;
    layout.marginHeight = 12;
    layout.verticalSpacing = 8;
    shell.setLayout(layout);
    return shell;
  }

  /**
   * Gives a shell its owner's window icons, so the title bar and task switcher show the application
   * icon instead of the window manager's generic one. The icons stay owned by the shell that
   * created them.
   *
   * @param shell the shell to set
   * @param owner the owning shell, or null for none
   */
  static void inheritIcons(Shell shell, Shell owner) {
    if (owner == null) {
      return;
    }
    Image[] icons = owner.getImages();
    if (icons.length > 0) {
      shell.setImages(icons);
    }
  }

  /**
   * Creates a right-aligned row for buttons.
   *
   * @param parent the dialog
   * @param span grid columns the row spans
   * @return the row
   */
  static Composite buttonRow(Composite parent, int span) {
    Composite row = new Composite(parent, SWT.NONE);
    RowLayout layout = new RowLayout(SWT.HORIZONTAL);
    layout.marginLeft = 0;
    layout.marginRight = 0;
    layout.spacing = 8;
    row.setLayout(layout);
    row.setLayoutData(new GridData(SWT.END, SWT.CENTER, true, false, span, 1));
    return row;
  }

  /**
   * Adds a push button.
   *
   * @param row the button row
   * @param text the label
   * @param action runs on the UI thread when pressed
   * @return the button
   */
  static Button button(Composite row, String text, final Runnable action) {
    Button button = new Button(row, SWT.PUSH);
    button.setText(text);
    button.addListener(
        SWT.Selection,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            action.run();
          }
        });
    return button;
  }

  /**
   * Adds a wrapping label.
   *
   * @param parent the parent
   * @param text the text
   * @return the label
   */
  static Label label(Composite parent, String text) {
    Label label = new Label(parent, SWT.WRAP);
    label.setText(text);
    label.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    return label;
  }

  /**
   * Creates a bordered single-selection list with a vertical scroll bar, its selected row drawn by
   * {@link ListSelection#PLATFORM}.
   *
   * @param parent the parent
   * @return the list
   */
  static org.eclipse.swt.widgets.List list(Composite parent) {
    org.eclipse.swt.widgets.List list =
        new org.eclipse.swt.widgets.List(parent, SWT.BORDER | SWT.SINGLE | SWT.V_SCROLL);
    ListSelection.PLATFORM.draw(list);
    return list;
  }

  /**
   * Creates a drop-down combo, its open list's selected row drawn by {@link
   * ComboListSelection#PLATFORM}.
   *
   * @param parent the parent
   * @param editable true for a field that also takes free text, false for read-only
   * @return the combo
   */
  static Combo combo(Composite parent, boolean editable) {
    Combo combo = new Combo(parent, editable ? SWT.DROP_DOWN : SWT.READ_ONLY | SWT.DROP_DOWN);
    ComboListSelection.PLATFORM.draw(combo);
    return combo;
  }

  /**
   * Returns an action that disposes a shell.
   *
   * @param shell the shell
   * @return the action
   */
  static Runnable closer(final Shell shell) {
    return new Runnable() {
      @Override
      public void run() {
        shell.dispose();
      }
    };
  }

  /**
   * Opens a dialog centered over its parent and inside the parent's monitor work area.
   *
   * @param shell the dialog
   * @param width preferred width, or {@code SWT.DEFAULT}
   * @param height preferred height, or {@code SWT.DEFAULT}
   */
  static void open(Shell shell, int width, int height) {
    open(shell, width, height, shell.getParent().getMonitor().getClientArea());
  }

  /**
   * Opens a dialog centered over its parent and inside a work area.
   *
   * @param shell the dialog
   * @param width preferred width, or {@code SWT.DEFAULT}
   * @param height preferred height, or {@code SWT.DEFAULT}
   * @param workArea the work area the dialog stays inside
   */
  static void open(Shell shell, int width, int height, Rectangle workArea) {
    shell.pack();
    Point size = shell.computeSize(width, height);
    center(shell, size.x, size.y, workArea);
    shell.open();
  }

  /**
   * Sizes a dialog and centers it over its parent, inside the work area of the parent's monitor.
   *
   * @param shell the dialog
   * @param width outer width
   * @param height outer height
   */
  static void center(Shell shell, int width, int height) {
    center(shell, width, height, shell.getParent().getMonitor().getClientArea());
  }

  /**
   * Sizes a dialog and centers it over its parent, inside a work area.
   *
   * @param shell the dialog
   * @param width outer width
   * @param height outer height
   * @param workArea the work area the dialog stays inside
   */
  static void center(Shell shell, int width, int height, Rectangle workArea) {
    Rectangle owner = shell.getParent().getBounds();
    WindowGeometry.Rect fitted =
        WindowGeometry.fit(
            new WindowGeometry.Rect(
                owner.x + Math.max(0, (owner.width - width) / 2),
                owner.y + Math.max(0, (owner.height - height) / 2),
                width,
                height),
            new WindowGeometry.Rect(workArea.x, workArea.y, workArea.width, workArea.height));
    shell.setBounds(fitted.x(), fitted.y(), fitted.width(), fitted.height());
  }

  /**
   * Returns the background of a dialog opened over an owner.
   *
   * @param owner the owning shell
   * @return the color
   */
  static Color background(Shell owner) {
    return DialogColors.platform().background(owner);
  }

  /**
   * Returns the text color of a disabled table row in a dialog.
   *
   * @param shell the dialog
   * @return the color
   */
  static Color disabledText(Shell shell) {
    return DialogColors.platform().disabledText(shell.getDisplay());
  }

  /**
   * Shows a dialog table's grid lines ({@link DialogColors#gridLines}).
   *
   * @param table the table
   */
  static void gridLines(Table table) {
    DialogColors.platform().gridLines(table);
  }

  /**
   * Creates the platform's dialog tab folder ({@link PlatformTraits#dialogTabs}), filling a grid
   * cell.
   *
   * @param parent the dialog composite, laid out as a grid
   * @return the tabs
   */
  static DialogTabs tabs(Composite parent) {
    DialogTabs tabs = PlatformTraits.PLATFORM.dialogTabs(parent);
    tabs.control().setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
    return tabs;
  }

  /**
   * Sets the folder's width hint to its widest page plus the folder's trim, so the dialog's
   * preferred width follows the pages' layouts. Under GTK 4 a {@code TabFolder} reports a wrapping
   * label's one-line width as its own (974 px over pages of at most 696 px, measured on
   * Preferences).
   *
   * @param tabs a folder from {@link #tabs}, with its pages filled
   */
  static void fitWidestPage(DialogTabs tabs) {
    int widest = 0;
    for (int i = 0; i < tabs.count(); i++) {
      widest = Math.max(widest, tabs.page(i).computeSize(SWT.DEFAULT, SWT.DEFAULT).x);
    }
    Composite folder = tabs.control();
    ((GridData) folder.getLayoutData()).widthHint = folder.computeTrim(0, 0, widest, 0).width;
  }

  /**
   * Returns the platform's monospace font family.
   *
   * @return Consolas on Windows, Menlo on macOS, Monospace on Linux
   */
  static String monospaceName() {
    return PlatformTraits.PLATFORM.monospaceFamily();
  }

  /**
   * Returns the default monospace size.
   *
   * @return points
   */
  static int monospaceSize() {
    return PlatformTraits.PLATFORM.monospaceSize();
  }
}
