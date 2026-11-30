package io.github.ajdailey.qlogg.ui.swt;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;

/**
 * Runs an action after a primary-button press on a {@link CTabFolder}'s tab row selects another
 * tab, whatever held focus; a selection made with the keyboard, a press on the selected tab and a
 * press on a close button do not run it. {@code CTabFolder} selects the tab inside its own {@code
 * SWT.MouseDown} listener, which runs before any listener added later, so a display filter records
 * the selection before the press and a folder listener compares it after.
 */
final class TabClick {
  private final CTabFolder folder;
  private final Runnable action;
  private boolean pressed;
  private CTabItem before;

  private TabClick(CTabFolder folder, Runnable action) {
    this.folder = folder;
    this.action = action;
  }

  /**
   * Runs {@code action} on the UI thread after each press that selects another tab of {@code
   * folder}, once the folder's selection listeners have run. The filter goes with the folder.
   *
   * @param folder the tab row
   * @param action typically focuses the view the selected tab shows
   */
  static void afterSelect(CTabFolder folder, Runnable action) {
    final TabClick click = new TabClick(folder, action);
    final Display display = folder.getDisplay();
    final Listener filter =
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            click.recordPress(event);
          }
        };
    display.addFilter(SWT.MouseDown, filter);
    folder.addListener(
        SWT.MouseDown,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            click.endPress(event);
          }
        });
    folder.addListener(
        SWT.Dispose,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            display.removeFilter(SWT.MouseDown, filter);
          }
        });
  }

  private void recordPress(Event event) {
    if (event.widget == folder && event.button == 1) {
      pressed = true;
      before = folder.getSelection();
    }
  }

  private void endPress(Event event) {
    if (!pressed) {
      return;
    }
    pressed = false;
    CTabItem selected = folder.getSelection();
    CTabItem old = before;
    before = null;
    if (event.button == 1 && selected != null && selected != old) {
      action.run();
    }
  }
}
