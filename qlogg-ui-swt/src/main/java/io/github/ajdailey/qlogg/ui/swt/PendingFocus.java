package io.github.ajdailey.qlogg.ui.swt;

import java.util.ArrayList;
import java.util.List;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;

/**
 * The region areas that focus cycle moves in one shell focused and whose FocusIn has not arrived,
 * oldest first. A {@link WindowFocusCycle} counts the next move from the newest one, so two moves
 * handled before the first FocusIn move focus two regions. A FocusIn inside a pending area drops
 * that area and every older one; a FocusIn anywhere else in the shell, such as a click or Tab,
 * drops them all. Where pending areas nest, the innermost area holding the FocusIn is the one it
 * arrived in. Used on the UI thread.
 */
final class PendingFocus {
  private final Shell shell;
  private final List<Control> areas = new ArrayList<Control>();

  /**
   * Creates an empty list that follows the shell's FocusIn events until the shell is disposed.
   *
   * @param shell the window
   */
  PendingFocus(Shell shell) {
    this.shell = shell;
    final Display display = shell.getDisplay();
    final Listener focusIn =
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (event.widget instanceof Control control) {
              arrived(control);
            }
          }
        };
    display.addFilter(SWT.FocusIn, focusIn);
    shell.addListener(
        SWT.Dispose,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            display.removeFilter(SWT.FocusIn, focusIn);
          }
        });
  }

  /**
   * Returns the newest pending area.
   *
   * @return the area, or null when every move's FocusIn has arrived
   */
  Control newest() {
    return areas.isEmpty() ? null : areas.get(areas.size() - 1);
  }

  /**
   * Adds an area a move is about to focus.
   *
   * @param area the region's area
   */
  void add(Control area) {
    areas.add(area);
  }

  /**
   * Drops an area whose move did not take focus.
   *
   * @param area the area last {@linkplain #add added}
   */
  void drop(Control area) {
    int index = areas.lastIndexOf(area);
    if (index >= 0) {
      areas.remove(index);
    }
  }

  private void arrived(Control control) {
    if (areas.isEmpty() || control.isDisposed() || control.getShell() != shell) {
      return;
    }
    // The oldest entry of the innermost area that holds the control.
    int match = -1;
    for (int i = 0; i < areas.size(); i++) {
      Control area = areas.get(i);
      if (WindowFocusCycle.holds(area, control)
          && (match < 0
              || area != areas.get(match) && WindowFocusCycle.holds(areas.get(match), area))) {
        match = i;
      }
    }
    if (match >= 0) {
      areas.subList(0, match + 1).clear();
    } else {
      areas.clear();
    }
  }
}
