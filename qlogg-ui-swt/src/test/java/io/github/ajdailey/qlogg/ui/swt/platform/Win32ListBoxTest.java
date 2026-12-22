package io.github.ajdailey.qlogg.ui.swt.platform;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * {@link Win32ListBox}: every SWT internal it reflects on still exists in this SWT. A failure after
 * an SWT upgrade names the member that went away.
 */
@Tag("swt")
@EnabledOnOs(OS.WINDOWS)
class Win32ListBoxTest {
  @Test
  void theWin32MembersResolve() throws ReflectiveOperationException {
    Win32ListBox.resolve();
  }
}
