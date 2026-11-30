package io.github.ajdailey.qlogg.ui.swt.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.custom.CTabFolder;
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
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.ProgressBar;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Spinner;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.Tree;

/**
 * The main window's rows on win32, where the dark native theme leaves a {@code ToolBar}, {@code
 * Composite}, {@code Label}, {@code Link} and every field light. While {@code ui.theme} resolves to
 * dark, each control under a surface takes {@link #BACKGROUND} and {@link #TEXT}, the neutral grays
 * of {@link Win32DialogColors}, whatever the {@code view.colors} scheme; a {@link Link} takes its
 * link color raised to 4.5 contrast, and each composite passes its background to push button
 * corners ({@code SWT.INHERIT_DEFAULT}). A {@link Text} or an editable {@link Combo} takes {@link
 * #FIELD}, and a read-only {@code Combo} {@link #FACE}, whose drop-down list draws in those colors
 * while the dark native theme draws its closed field. While it resolves to light every such color
 * is null and composites take {@code SWT.INHERIT_NONE}. Both directions apply live.
 *
 * <p>A check box is created under the native setting, so its box draws dark under the dark one; on
 * the light side under that setting its label takes the system widget text, since the dark native
 * box draws it near-white without colors.
 *
 * <p>A field with the dark theme holding text keeps the dark colors on the light side while the
 * native setting ({@link DialogColors#nativeDark}) is dark, because the dark native field draws
 * near-black under any light colors; once the setting is light too, {@link Win32FieldTheme#clear}
 * removes the theme and the field takes the system colors. An empty field takes the system list
 * colors, set explicitly, since a field with no colors draws the dark native field; {@link
 * Win32EmptyField} paints an empty {@link Text} in its background while unfocused, on either side,
 * since the dark native field draws {@code #212121} there under any colors. A field is colored
 * again when it becomes empty or takes text ({@code SWT.Modify}).
 *
 * <p>A window built under the light native setting and colored dark under the dark one waits for
 * its rebuild, behind Preferences or a modal dialog among other holds. SWT drew its push buttons
 * light, its check boxes white, its field borders light and its combos light at creation, so {@link
 * Win32FieldTheme#dark} gives each {@link Text}, {@link Combo}, push button, check box and radio
 * button the dark theme, and a bordered {@code Text} the dark setting's frame. When a window built
 * dark, or themed dark that way, is light under the light setting, {@link Win32FieldTheme#clear}
 * removes them, since a themed field draws {@code #212121} under light colors.
 *
 * <p>A disabled push button with the dark theme draws its label gray ({@link Win32DisabledButton}).
 *
 * <p>Push and arrow buttons, lists, tables, trees, spinners, progress bars, a {@link StyledText}, a
 * {@link Browser}, a {@link CTabFolder} and a control with {@link #PALETTE_COLORED} keep their
 * colors, and the walk does not descend into them. A control created later under a surface takes
 * the colors at its {@link SWT#Skin} event.
 *
 * <p>Each {@link #apply} colors the surfaces first and then re-inks every icon set, since the ink
 * is read from a colored tool bar. Under dark a set's disabled items show faded copies. A checked
 * tool item draws the checked background of the current native setting, which SWT reads at each
 * paint, also in a window waiting for its rebuild: under the dark one the row's color moved 20%
 * toward the other end, under the light one the native fill. A checked item takes the light ink
 * only under the dark native setting.
 */
final class Win32ChromeColors implements ChromeColors {
  /** Background of every surface under dark: {@link Win32DialogColors#WINDOW}. */
  static final Color BACKGROUND = Win32DialogColors.WINDOW;

  /** Text and field text under dark: {@link Win32DialogColors#TEXT}. */
  static final Color TEXT = Win32DialogColors.TEXT;

  /** Text field and editable combo background under dark: {@link Win32DialogColors#FIELD}. */
  static final Color FIELD = Win32DialogColors.FIELD;

  /** Read-only combo background under dark: {@link Win32DialogColors#FACE}. */
  static final Color FACE = Win32DialogColors.FACE;

  /** Control data key: set on a field once it follows {@code SWT.Modify}. */
  private static final String FOLLOWED = Win32ChromeColors.class.getName() + ".followed";

  /** Control data key: the side {@link #followTheme} gave a field, combo or button, else none. */
  private static final String THEMED = Win32ChromeColors.class.getName() + ".themed";

  private final Display display;
  private final Listener skin =
      new Listener() {
        @Override
        public void handleEvent(Event event) {
          if (painted
              && event.widget instanceof Control control
              && !control.isDisposed()
              && under(control)) {
            walk(control);
          }
        }
      };

  /**
   * {@link Win32EmptyField} fills an empty field with its background: under dark with a hint in
   * {@link Win32DialogColors#HINT}; on the light side under the dark native setting with a hint in
   * the system gray raised to {@link Contrast#LINK}.
   */
  private final Win32EmptyField.Ink ink =
      new Win32EmptyField.Ink() {
        @Override
        public Color hint(Text text) {
          if (dark) {
            return Win32DialogColors.HINT;
          }
          if (!nativeDark()) {
            return null;
          }
          RGB gray = display.getSystemColor(SWT.COLOR_WIDGET_DISABLED_FOREGROUND).getRGB();
          return new Color(Contrast.readable(gray, text.getBackground().getRGB()));
        }
      };

  private final List<Control> surfaces = new ArrayList<Control>();
  private final List<Icons> icons = new ArrayList<Icons>();
  private boolean dark;
  private boolean painted;
  private Boolean built;

  /**
   * Creates the colors for a window.
   *
   * @param display the Display
   */
  Win32ChromeColors(Display display) {
    this.display = display;
    display.addListener(SWT.Skin, skin);
  }

  /**
   * Returns the native setting at the first {@link #apply} and keeps it: the setting the window's
   * controls were created under, also while the window waits for a rebuild after a switch.
   */
  private boolean nativeDark() {
    if (built == null) {
      built = DialogColors.nativeDark(display);
    }
    return built;
  }

  @Override
  public void dispose() {
    if (!display.isDisposed()) {
      display.removeListener(SWT.Skin, skin);
    }
  }

  @Override
  public void add(final Control surface) {
    if (surfaces.contains(surface)) {
      return;
    }
    surfaces.add(surface);
    surface.addListener(
        SWT.Dispose,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            surfaces.remove(surface);
          }
        });
    if (painted) {
      walk(surface);
    }
  }

  @Override
  public void add(Icons set) {
    icons.add(set);
    set.lightChecked(DialogColors.nativeDark(display));
    set.fadeDisabled(dark);
  }

  @Override
  public void apply(boolean value) {
    nativeDark();
    if (!value && !painted) {
      return;
    }
    dark = value;
    painted = true;
    for (Control surface : new ArrayList<Control>(surfaces)) {
      if (!surface.isDisposed()) {
        walk(surface);
      }
    }
    for (Icons set : icons) {
      set.lightChecked(DialogColors.nativeDark(display));
      set.fadeDisabled(value);
      set.reink();
    }
  }

  private void walk(Control control) {
    if (control instanceof Button button && (control.getStyle() & SWT.ARROW) == 0) {
      followTheme(control);
      Win32DisabledButton.draw(button, themedDarkNow(button));
    }
    // Read-only combo list.
    if (control instanceof Combo && !field(control)) {
      followTheme(control);
      control.setBackground(dark ? FACE : null);
      control.setForeground(dark ? TEXT : null);
      return;
    }
    if (keeps(control)) {
      return;
    }
    if (field(control)) {
      colorField(control);
      return;
    }
    control.setBackground(dark ? BACKGROUND : null);
    control.setForeground(dark ? TEXT : lightText(control));
    if (control instanceof Link link) {
      link.setLinkForeground(dark ? linkColor(display) : null);
    }
    if (control instanceof Composite composite) {
      composite.setBackgroundMode(dark ? SWT.INHERIT_DEFAULT : SWT.INHERIT_NONE);
      for (Control child : composite.getChildren()) {
        walk(child);
      }
    }
  }

  private void colorField(final Control field) {
    followTheme(field);
    boolean themedDark = themedDark(field);
    boolean darkField = dark || (themedDark && length(field) > 0);
    // An empty text field with no colors draws the dark native field under the dark theme.
    boolean listColors = themedDark && field instanceof Text;
    Color light = listColors ? display.getSystemColor(SWT.COLOR_LIST_BACKGROUND) : null;
    Color lightText = listColors ? display.getSystemColor(SWT.COLOR_LIST_FOREGROUND) : null;
    field.setBackground(darkField ? FIELD : light);
    field.setForeground(darkField ? TEXT : lightText);
    if (field.getData(FOLLOWED) != null) {
      return;
    }
    field.setData(FOLLOWED, Boolean.TRUE);
    if (field instanceof Text text) {
      Win32EmptyField.draw(text, ink);
    }
    field.addListener(
        SWT.Modify,
        new Listener() {
          private boolean empty = length(field) == 0;

          @Override
          public void handleEvent(Event event) {
            boolean now = length(field) == 0;
            if (now != empty) {
              empty = now;
              colorField(field);
            }
          }
        });
  }

  /**
   * Gives a field, combo or button the native setting's theme once the window's side matches the
   * setting: the dark theme while both are dark, none while both are light. A control keeps the
   * theme of the setting it was created under until then.
   */
  private void followTheme(Control control) {
    boolean setting = DialogColors.nativeDark(display);
    if (dark != setting || themedDark(control) == setting) {
      return;
    }
    boolean done = setting ? Win32FieldTheme.dark(control) : Win32FieldTheme.clear(control);
    if (done) {
      control.setData(THEMED, setting);
    }
  }

  /** Returns a supplier that reads whether a button has the dark theme now. */
  private BooleanSupplier themedDarkNow(final Button button) {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return !button.isDisposed() && themedDark(button);
      }
    };
  }

  /** Reports whether a field, combo or button has the dark theme: its {@link #followTheme} side. */
  private boolean themedDark(Control control) {
    return control.getData(THEMED) instanceof Boolean side ? side : nativeDark();
  }

  private static int length(Control field) {
    return field instanceof Text text ? text.getCharCount() : ((Combo) field).getText().length();
  }

  /**
   * Returns a control's text color on the light side: the system widget text for a check box or
   * radio button under the dark native setting, which draws its label near-white without colors;
   * otherwise null.
   */
  private Color lightText(Control control) {
    if (control instanceof Button && nativeDark()) {
      return display.getSystemColor(SWT.COLOR_WIDGET_FOREGROUND);
    }
    return null;
  }

  /** Reports whether a new control sits under a surface with no kept control between. */
  private boolean under(Control control) {
    for (Control at = control; at != null && !(at instanceof Shell); at = at.getParent()) {
      if (keeps(at)) {
        return false;
      }
      if (surfaces.contains(at)) {
        return true;
      }
    }
    return false;
  }

  /** Reports whether a control takes the field colors: a text field or an editable combo. */
  private static boolean field(Control control) {
    return control instanceof Text
        || (control instanceof Combo && (control.getStyle() & SWT.READ_ONLY) == 0);
  }

  /** Reports whether a control keeps its own colors. */
  private static boolean keeps(Control control) {
    if (control.getData(PALETTE_COLORED) != null) {
      return true;
    }
    if (control instanceof Button) {
      return (control.getStyle() & (SWT.CHECK | SWT.RADIO)) == 0;
    }
    return (control instanceof Combo && !field(control))
        || control instanceof org.eclipse.swt.widgets.List
        || control instanceof Table
        || control instanceof Tree
        || control instanceof Spinner
        || control instanceof ProgressBar
        || control instanceof StyledText
        || control instanceof Browser
        || control instanceof CTabFolder;
  }

  /**
   * Returns the system link color raised to {@link Contrast#LINK} on {@link #BACKGROUND}.
   *
   * @param display the Display
   * @return the color
   */
  static Color linkColor(Display display) {
    RGB theme = display.getSystemColor(SWT.COLOR_LINK_FOREGROUND).getRGB();
    return new Color(Contrast.readable(theme, BACKGROUND.getRGB()));
  }
}
