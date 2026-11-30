package io.github.ajdailey.qlogg.ui.swt.platform;

import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Link;
import org.eclipse.swt.widgets.List;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Slider;
import org.eclipse.swt.widgets.Spinner;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.Tree;

/**
 * Dialog surfaces on win32: dark for a dialog created while native controls are dark ({@link
 * DialogColors#nativeDark}), native otherwise. The dark native theme draws the title bar, push
 * buttons and read-only combos dark and leaves every other surface light, so a dialog body takes
 * the title bar's color, fields a lighter one and read-only combos the push button face. Measured
 * with SWT 3.135.0 on {@code windows-2025}: the title bar draws {@code #202020} and a push button
 * face {@code #333333}; {@code setBackground} and {@code setForeground} reach composites, labels,
 * links, check boxes, groups, tab pages, tool bars, text fields, combos, spinners, lists and
 * tables. A {@code TabFolder}'s tab row, a spinner's arrows, disabled text and a {@link Browser}
 * stay native. A {@link Slider} takes no colors, and its parent takes {@link SWT#INHERIT_DEFAULT}:
 * SWT fills a slider's track with any background it has or inherits, {@code #202020} from the
 * dialog body, where the native dark track draws {@code #171717}. Native grid lines and header
 * dividers draw {@code #f0f0f0}, so {@link #gridLines} hides the lines and {@link Win32GridLines}
 * draws {@link #GRID} rules, and {@link #apply} sets the dividers to {@link #GRID} through {@link
 * Win32HeaderLines}. A read-only {@link Combo} needs colors set: the dark native theme draws its
 * closed field and leaves its drop-down list white without them. A {@link Link} takes the system
 * link color raised to {@link Contrast#LINK} on {@link #WINDOW}. A disabled push button's label
 * draws gray ({@link Win32DisabledButton}).
 *
 * <p>A single-line {@link Text}'s hint draws {@code #6d6d6d} when read-only (SWT draws it in {@code
 * COLOR_GRAYTEXT}) and {@code #575757} when editable, 2.74:1 and 1.96:1 on {@link #FIELD} (measured
 * on {@code windows-2025}); {@link Win32EmptyField} draws it in {@link #HINT} over that. {@link
 * Win32UnfocusedSelection} draws a table's or tree's selected rows while it lacks focus.
 *
 * <p>A {@link ToolBar} takes {@link #WINDOW} as its own background, not only through inheritance:
 * under the dark native theme SWT fills a hot or checked tool item with a shade of the bar's own
 * background, {@code #d8d8d8} from the default {@code #f0f0f0}, which hides a light icon.
 *
 * <p>{@link #apply} colors the shell before its children exist, walks it when it shows, and colors
 * each later control at its {@code SWT.Skin} event. Only a default color is replaced: a color the
 * application set stays.
 *
 * <p>At a live switch {@link #switched} brings each open dialog to the new side: a dialog
 * registered through {@link #replaceOnSwitch} is replaced, any other recolored in place, where
 * {@link #unstyle} clears only the colors {@link #style} set. Grid lines, the unfocused selection
 * and the empty-field hint read whether the dialog is colored at each paint.
 */
final class Win32DialogColors implements DialogColors {
  /** Dialog background: the dark title bar. */
  static final Color WINDOW = new Color(0x20, 0x20, 0x20);

  /** Field and list background, between the body and {@link #FACE}. */
  static final Color FIELD = new Color(0x2b, 0x2b, 0x2b);

  /** Read-only combo background: the dark push button face. */
  static final Color FACE = new Color(0x33, 0x33, 0x33);

  /** Text, as on the dark push buttons. */
  static final Color TEXT = new Color(0xff, 0xff, 0xff);

  /** Disabled table row text: 5.0 contrast on {@link #FIELD}. */
  static final Color DISABLED = new Color(0x9a, 0x9a, 0x9a);

  /**
   * Table grid lines and header dividers: 1.37:1 on {@link #FIELD}; native lines on a light table
   * are 1.14:1.
   */
  static final Color GRID = new Color(0x40, 0x40, 0x40);

  /** Hint text of an empty single-line field: 5.0 contrast on {@link #FIELD}. */
  static final Color HINT = DISABLED;

  private static final Win32EmptyField.Ink DIALOG_INK =
      new Win32EmptyField.Ink() {
        @Override
        public Color hint(Text text) {
          return INSTANCE.colored(text) ? HINT : null;
        }
      };

  static final Win32DialogColors INSTANCE = new Win32DialogColors();

  /** Table data key: set on a table {@link #gridLines} showed lines on. */
  private static final String GRID_LINES = Win32DialogColors.class.getName() + ".gridLines";

  /** Table data key: set once {@link Win32GridLines} draws the table's rules. */
  private static final String RULES = Win32DialogColors.class.getName() + ".rules";

  /** Control data key: set while {@link #style} has replaced the control's background. */
  private static final String STYLED_BACKGROUND =
      Win32DialogColors.class.getName() + ".styledBackground";

  /** Control data key: set while {@link #style} has replaced the control's text color. */
  private static final String STYLED_FOREGROUND =
      Win32DialogColors.class.getName() + ".styledForeground";

  /** Shell data key: set on a shell whose surfaces this colors. */
  private static final String COLORED = Win32DialogColors.class.getName() + ".colored";

  /** Shell data key: set on every shell {@link #apply} ran on, colored or not. */
  private static final String DIALOG = Win32DialogColors.class.getName() + ".dialog";

  /** Shell data key: the replacement {@link #replaceOnSwitch} registered. */
  private static final String REPLACE = Win32DialogColors.class.getName() + ".replace";

  /** Display data key: set once the {@code SWT.Skin} listener is installed. */
  private static final String SKIN = Win32DialogColors.class.getName() + ".skin";

  private Win32DialogColors() {}

  @Override
  public void apply(final Shell shell) {
    Display display = shell.getDisplay();
    shell.setData(DIALOG, Boolean.TRUE);
    headerLines(display);
    skin(display);
    shell.addListener(
        SWT.Show,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (event.widget == shell && INSTANCE.colored(shell)) {
              walk(shell);
            }
          }
        });
    if (DialogColors.nativeDark(display)) {
      color(shell, true);
    }
  }

  /** Sets or clears a dialog shell's own colors and its {@link #COLORED} mark. */
  private static void color(Shell shell, boolean dark) {
    shell.setData(COLORED, dark ? Boolean.TRUE : null);
    shell.setBackground(dark ? WINDOW : null);
    shell.setForeground(dark ? TEXT : null);
    shell.setBackgroundMode(dark ? SWT.INHERIT_DEFAULT : SWT.INHERIT_NONE);
  }

  /** Installs the {@code SWT.Skin} listener that colors a colored dialog's new controls, once. */
  private static void skin(Display display) {
    if (display.getData(SKIN) == null) {
      display.setData(SKIN, Boolean.TRUE);
      display.addListener(
          SWT.Skin,
          new Listener() {
            @Override
            public void handleEvent(Event event) {
              if (event.widget instanceof Control control
                  && !control.isDisposed()
                  && INSTANCE.colored(control)) {
                style(control);
              }
            }
          });
    }
  }

  /**
   * Sets the header divider color for the current side: {@link #GRID} under dark; under light, the
   * native color once no colored dialog is open, since only a colored dialog's tables have header
   * colors, which make SWT draw the dividers.
   */
  private static void headerLines(Display display) {
    if (DialogColors.nativeDark(display)) {
      Win32HeaderLines.set(display, GRID);
      return;
    }
    for (Shell open : display.getShells()) {
      if (!open.isDisposed() && open.getData(COLORED) != null) {
        return;
      }
    }
    Win32HeaderLines.set(display, null);
  }

  @Override
  public boolean colored(Control control) {
    return control.getShell().getData(COLORED) != null;
  }

  /**
   * Reports whether a control sits in a dialog or tool window shell: one {@link #apply} ran on.
   *
   * @param control the control
   * @return false for a control of a main window
   */
  boolean dialog(Control control) {
    return control.getShell().getData(DIALOG) != null;
  }

  private static void walk(Control control) {
    style(control);
    if (control instanceof Composite composite && !(control instanceof Browser)) {
      for (Control child : composite.getChildren()) {
        if (!(child instanceof Shell)) {
          walk(child);
        }
      }
    }
  }

  @Override
  public Color background(Shell owner) {
    return DialogColors.nativeDark(owner.getDisplay()) ? WINDOW : owner.getBackground();
  }

  @Override
  public void gridLines(Table table) {
    table.setData(GRID_LINES, Boolean.TRUE);
    if (colored(table)) {
      drawRules(table);
    } else {
      table.setLinesVisible(true);
    }
  }

  /**
   * Hides a table's native grid lines and draws {@link #GRID} rules while its dialog is colored.
   */
  private static void drawRules(final Table table) {
    table.setLinesVisible(false);
    if (table.getData(RULES) == null) {
      table.setData(RULES, Boolean.TRUE);
      Win32GridLines.draw(table, GRID, coloredNow(table));
    }
  }

  /** Returns a supplier that reads whether a control's dialog is colored now. */
  private static BooleanSupplier coloredNow(final Control control) {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return !control.isDisposed() && INSTANCE.colored(control);
      }
    };
  }

  @Override
  public void replaceOnSwitch(Shell dialog, Runnable replace) {
    dialog.setData(REPLACE, replace);
  }

  /**
   * Brings each open dialog colored for the other side than the native setting to the new side:
   * runs its replacement where one is registered, else recolors it in place ({@link #restyle}).
   * Call after the setting changes at a live switch.
   *
   * @param display the Display
   */
  void switched(Display display) {
    boolean dark = DialogColors.nativeDark(display);
    for (Shell shell : display.getShells()) {
      if (shell.isDisposed() || !dialog(shell) || (shell.getData(COLORED) != null) == dark) {
        continue;
      }
      if (shell.getData(REPLACE) instanceof Runnable replace) {
        replace.run();
      } else {
        restyle(shell, dark);
      }
    }
    headerLines(display);
  }

  /**
   * Recolors an open dialog for a side as {@link #apply} and {@link #style} color one created
   * there: the shell's colors, each control's colors ({@link #style} or {@link #unstyle}) and
   * native theme ({@link Win32FieldTheme#follow}). What the dialog holds stays.
   */
  private static void restyle(Shell shell, boolean dark) {
    color(shell, dark);
    restyleChildren(shell, dark);
  }

  private static void restyleChildren(Control control, boolean dark) {
    if (control instanceof Composite composite && !(control instanceof Browser)) {
      for (Control child : composite.getChildren()) {
        if (!(child instanceof Shell)) {
          Win32FieldTheme.follow(child, dark);
          if (dark) {
            style(child);
          } else {
            unstyle(child);
          }
          restyleChildren(child, dark);
        }
      }
    }
  }

  @Override
  public Color disabledText(Display display) {
    return DialogColors.nativeDark(display)
        ? DISABLED
        : display.getSystemColor(SWT.COLOR_WIDGET_DISABLED_FOREGROUND);
  }

  /**
   * Gives one control its dialog colors where it holds the default ones.
   *
   * @param control a control of a colored dialog
   */
  static void style(Control control) {
    if (control instanceof Browser || control instanceof Shell) {
      return;
    }
    if (control instanceof Slider) {
      control.getParent().setBackgroundMode(SWT.INHERIT_DEFAULT);
      return;
    }
    if (control instanceof Button button && (button.getStyle() & SWT.PUSH) != 0) {
      Win32DisabledButton.draw(button, coloredNow(button));
      return;
    }
    if (field(control)) {
      if (defaultBackground(control)) {
        control.setBackground(face(control) ? FACE : FIELD);
        control.setData(STYLED_BACKGROUND, Boolean.TRUE);
      }
    } else if (same(control, control.getBackground(), SWT.COLOR_WIDGET_BACKGROUND)
        || (control instanceof ToolBar
            && control.getBackground().getRGB().equals(WINDOW.getRGB()))) {
      control.setBackground(WINDOW);
      control.setData(STYLED_BACKGROUND, Boolean.TRUE);
    }
    if (defaultForeground(control)) {
      control.setForeground(TEXT);
      control.setData(STYLED_FOREGROUND, Boolean.TRUE);
      if (control instanceof Link link) {
        link.setLinkForeground(link(link.getDisplay()));
      }
    }
    if (control instanceof Table table) {
      table.setHeaderBackground(FIELD);
      table.setHeaderForeground(TEXT);
      Win32HeaderText.follow(table, true);
      if (table.getData(GRID_LINES) != null) {
        drawRules(table);
      }
    }
    if (control instanceof Text text) {
      Win32EmptyField.draw(text, DIALOG_INK);
    }
    if (control instanceof Table || control instanceof Tree) {
      Win32FieldTheme.created(control, true);
      Win32UnfocusedSelection.draw((Composite) control, coloredNow(control));
    }
  }

  /**
   * Gives one control of a dialog recolored for light the colors of one created there: the native
   * colors where {@link #style} replaced them, native grid lines, and system colors in the header
   * of a tree created dark, whose header window keeps the dark theme.
   *
   * @param control a control of a dialog not colored
   */
  static void unstyle(Control control) {
    if (control instanceof Slider) {
      return;
    }
    if (control.getData(STYLED_BACKGROUND) != null) {
      control.setData(STYLED_BACKGROUND, null);
      control.setBackground(null);
    }
    if (control.getData(STYLED_FOREGROUND) != null) {
      control.setData(STYLED_FOREGROUND, null);
      control.setForeground(null);
      if (control instanceof Link link) {
        link.setLinkForeground(null);
      }
    }
    if (control instanceof Table table) {
      table.setHeaderBackground(null);
      table.setHeaderForeground(null);
      Win32HeaderText.follow(table, false);
      if (table.getData(GRID_LINES) != null) {
        table.setLinesVisible(true);
      }
    }
    if (control instanceof Tree tree && Win32FieldTheme.createdDark(tree, false)) {
      Display display = tree.getDisplay();
      tree.setHeaderBackground(display.getSystemColor(SWT.COLOR_WIDGET_BACKGROUND));
      tree.setHeaderForeground(display.getSystemColor(SWT.COLOR_WIDGET_FOREGROUND));
    }
  }

  private static boolean field(Control control) {
    return control instanceof Text
        || control instanceof Combo
        || control instanceof List
        || control instanceof Table
        || control instanceof Tree
        || control instanceof Spinner
        || control instanceof StyledText;
  }

  /** Reports whether a control is a read-only combo, which takes {@link #FACE}. */
  private static boolean face(Control control) {
    return control instanceof Combo && (control.getStyle() & SWT.READ_ONLY) != 0;
  }

  /**
   * Returns the system link color raised to {@link Contrast#LINK} on {@link #WINDOW}.
   *
   * @param display the Display
   * @return the color
   */
  static Color link(Display display) {
    RGB theme = display.getSystemColor(SWT.COLOR_LINK_FOREGROUND).getRGB();
    return new Color(Contrast.readable(theme, WINDOW.getRGB()));
  }

  /** True for a field color the application did not set. */
  private static boolean defaultBackground(Control control) {
    Color color = control.getBackground();
    return same(control, color, SWT.COLOR_LIST_BACKGROUND)
        || same(control, color, SWT.COLOR_WIDGET_BACKGROUND)
        || color.getRGB().equals(WINDOW.getRGB());
  }

  /** True for a text color the application did not set. */
  private static boolean defaultForeground(Control control) {
    Color color = control.getForeground();
    return same(control, color, SWT.COLOR_WIDGET_FOREGROUND)
        || same(control, color, SWT.COLOR_LIST_FOREGROUND);
  }

  private static boolean same(Control control, Color color, int system) {
    return color.getRGB().equals(control.getDisplay().getSystemColor(system).getRGB());
  }
}
