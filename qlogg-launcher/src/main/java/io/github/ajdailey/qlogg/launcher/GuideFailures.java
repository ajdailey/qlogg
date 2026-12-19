package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.ui.swt.MainWindow;
import io.github.ajdailey.qlogg.ui.swt.MainWindowSlot;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Passes a browser failure from {@link UiFailures} to the user guide window of every open main
 * window ({@link MainWindow#failGuide}). Holds the slots, so a window a theme switch rebuilt is
 * reached too. Confined to the UI thread.
 */
final class GuideFailures implements UiFailures.BrowserFailures {
  private final List<MainWindowSlot> slots = new ArrayList<MainWindowSlot>();

  /**
   * Adds a main window's slot, dropping those whose window is disposed.
   *
   * @param slot the slot
   */
  void add(MainWindowSlot slot) {
    for (Iterator<MainWindowSlot> i = slots.iterator(); i.hasNext(); ) {
      if (i.next().window().shell().isDisposed()) {
        i.remove();
      }
    }
    slots.add(slot);
  }

  @Override
  public void fail(String reason) {
    for (MainWindowSlot slot : new ArrayList<MainWindowSlot>(slots)) {
      MainWindow window = slot.window();
      if (!window.shell().isDisposed()) {
        window.failGuide(reason);
      }
    }
  }
}
