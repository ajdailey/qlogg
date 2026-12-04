package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.i18n.Mnemonics;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;

/**
 * A {@link CTabFolder}'s accessible name and help with {@code &} as written. {@code CTabFolder}
 * answers the folder's name with the selected tab's text, a tab's name with its text and help with
 * the tool tip, all mnemonic-escaped ({@link Mnemonics#literal}), so a screen reader reads {@code
 * &&} on every platform. This listener runs after {@code CTabFolder}'s and answers the same text
 * through {@link Mnemonics#plain}. Call on the UI thread.
 */
final class TabTexts extends AccessibleAdapter {
  private final CTabFolder folder;

  TabTexts(CTabFolder folder) {
    this.folder = folder;
  }

  /**
   * Adds the listener to a folder's accessible.
   *
   * @param folder the folder
   */
  static void attach(CTabFolder folder) {
    folder.getAccessible().addAccessibleListener(new TabTexts(folder));
  }

  private CTabItem item(int childId) {
    if (folder.isDisposed()) {
      return null;
    }
    if (childId == ACC.CHILDID_SELF) {
      return folder.getSelection();
    }
    return childId >= 0 && childId < folder.getItemCount() ? folder.getItem(childId) : null;
  }

  @Override
  public void getName(AccessibleEvent event) {
    CTabItem item = item(event.childID);
    if (item != null) {
      event.result = Mnemonics.plain(item.getText());
    }
  }

  /**
   * The folder's tool tip, which {@code CTabFolder} sets to the tip of the tab under the pointer.
   */
  @Override
  public void getHelp(AccessibleEvent event) {
    if (folder.isDisposed()) {
      return;
    }
    if (event.childID == ACC.CHILDID_SELF) {
      event.result = Mnemonics.plain(folder.getToolTipText());
    } else {
      CTabItem item = item(event.childID);
      if (item != null) {
        event.result = Mnemonics.plain(item.getToolTipText());
      }
    }
  }
}
