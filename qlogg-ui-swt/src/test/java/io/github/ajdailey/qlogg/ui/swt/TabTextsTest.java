package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.i18n.Mnemonics;
import io.github.ajdailey.qlogg.ui.swt.platform.AtkNames;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The accessible name and help of a tab folder and its tabs read {@code &} as written. Pins against
 * VoiceOver reading the tab group as {@code x&&y.csv} and a tab's help as the doubled path, from
 * {@code CTabFolder}'s mnemonic-escaped text and tool tip.
 */
@Tag("swt")
class TabTextsTest {
  private static final String NAME = "x&y.csv";
  private static final String TIP = "/mock/a&b/x&y.csv";

  private Display display;
  private CTabFolder folder;

  @BeforeEach
  void open() {
    display = new Display();
    Shell shell = new Shell(display);
    folder = new CTabFolder(shell, SWT.TOP);
    for (int i = 0; i < 2; i++) {
      CTabItem item = new CTabItem(folder, SWT.NONE);
      item.setText(Mnemonics.literal(i + NAME));
      item.setToolTipText(Mnemonics.literal(TIP + i));
    }
    folder.setSelection(1);
    folder.setToolTipText(Mnemonics.literal(TIP + 0));
    TabTexts.attach(folder);
  }

  @AfterEach
  void close() {
    display.dispose();
  }

  private String[] answer(int child) {
    AccessibleEvent event = new AccessibleEvent(folder.getAccessible());
    event.childID = child;
    event.result = "&&";
    String[] texts = new String[2];
    TabTexts listener = new TabTexts(folder);
    listener.getName(event);
    texts[0] = event.result;
    event.result = "&&";
    listener.getHelp(event);
    texts[1] = event.result;
    return texts;
  }

  @Test
  void theFolderReadsTheSelectedTabAndEachTabItsOwnTextAndTip() {
    assertArrayEquals(new String[] {"1" + NAME, TIP + 0}, answer(ACC.CHILDID_SELF));
    assertArrayEquals(new String[] {"0" + NAME, TIP + 0}, answer(0));
    assertArrayEquals(new String[] {"1" + NAME, TIP + 1}, answer(1));
    assertArrayEquals(new String[] {"&&", "&&"}, answer(2), "no such tab");
  }

  /** AT-SPI on GTK 3 reads the name; the description is not the tool tip there. */
  @Test
  void atSpiReadsTheNamesAsWritten() throws ReflectiveOperationException {
    assumeTrue("gtk".equals(SWT.getPlatform()) && !Gtk4.active(), "ATK names: GTK 3 only");
    assertEquals("1" + NAME, AtkNames.of(folder, -1)[0], "the folder");
    assertArrayEquals(new String[] {"0" + NAME, null}, AtkNames.of(folder, 0));
    assertArrayEquals(new String[] {"1" + NAME, null}, AtkNames.of(folder, 1));
  }
}
