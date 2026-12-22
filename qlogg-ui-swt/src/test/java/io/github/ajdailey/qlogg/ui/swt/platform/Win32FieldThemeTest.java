package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.List;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * {@link Win32FieldTheme}: theming and clearing a field, a combo and a button, and a list's live
 * switch both ways, resolve and call every member they use; fails after an SWT upgrade that removes
 * one. {@code Win32ContextFieldTest} and {@code Win32FindRowTest} read the result from the screen.
 */
@Tag("swt")
@EnabledOnOs(OS.WINDOWS)
class Win32FieldThemeTest {
  @Test
  void aFieldThemedDarkIsCleared() {
    Display display = new Display();
    try {
      display.setDarkThemePreferred(true);
      Shell shell = new Shell(display);
      Text text = new Text(shell, SWT.SINGLE | SWT.BORDER);
      text.setText("0");
      text.setBackground(Win32DialogColors.FIELD);
      display.setDarkThemePreferred(false);
      text.setBackground(null);
      assertTrue(Win32FieldTheme.clear(text));
      shell.dispose();
    } finally {
      display.setDarkThemePreferred(false);
      display.dispose();
    }
  }

  @Test
  void lightBuiltControlsAreThemedDarkAndCleared() {
    Display display = new Display();
    try {
      Shell shell = new Shell(display);
      Text text = new Text(shell, SWT.SINGLE | SWT.BORDER);
      Button push = new Button(shell, SWT.PUSH);
      Button check = new Button(shell, SWT.CHECK);
      Combo editable = new Combo(shell, SWT.DROP_DOWN);
      Combo readOnly = new Combo(shell, SWT.READ_ONLY | SWT.DROP_DOWN);
      display.setDarkThemePreferred(true);
      assertTrue(Win32FieldTheme.dark(text));
      assertTrue(Win32FieldTheme.dark(push));
      assertTrue(Win32FieldTheme.dark(check));
      assertTrue(Win32FieldTheme.dark(editable));
      assertTrue(Win32FieldTheme.dark(readOnly));
      display.setDarkThemePreferred(false);
      assertTrue(Win32FieldTheme.clear(text));
      assertTrue(Win32FieldTheme.clear(push));
      assertTrue(Win32FieldTheme.clear(check));
      assertTrue(Win32FieldTheme.clear(editable));
      assertTrue(Win32FieldTheme.clear(readOnly));
      shell.dispose();
    } finally {
      display.setDarkThemePreferred(false);
      display.dispose();
    }
  }

  @Test
  void aListFollowsASwitchEitherWay() {
    Display display = new Display();
    try {
      Shell shell = new Shell(display);
      List list = new List(shell, SWT.SINGLE | SWT.BORDER);
      display.setDarkThemePreferred(true);
      assertTrue(Win32FieldTheme.follow(list, true));
      display.setDarkThemePreferred(false);
      assertTrue(Win32FieldTheme.follow(list, false));
      shell.dispose();
    } finally {
      display.setDarkThemePreferred(false);
      display.dispose();
    }
  }
}
