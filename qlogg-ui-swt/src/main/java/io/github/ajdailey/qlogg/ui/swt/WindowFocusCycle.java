package io.github.ajdailey.qlogg.ui.swt;

import java.util.ArrayList;
import java.util.List;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;

/**
 * The {@link FocusCycle} of one shell. A tab row takes focus through {@code forceFocus}, because
 * {@code CTabFolder.setFocus} passes it to a child such as the chevron's tool bar.
 */
final class WindowFocusCycle implements FocusCycle {
  private record Region(Control area, Control target, boolean tabRow) {}

  private final Shell shell;
  private final List<Region> regions = new ArrayList<Region>();

  /**
   * Creates an empty cycle.
   *
   * @param shell the window whose regions it holds
   */
  WindowFocusCycle(Shell shell) {
    this.shell = shell;
  }

  @Override
  public void addRegion(Control area, Control target) {
    regions.add(new Region(area, target, false));
  }

  @Override
  public void addTabRow(CTabFolder tabs) {
    regions.add(new Region(tabs, tabs, true));
  }

  @Override
  public boolean move(boolean forward) {
    Control focus = shell.getDisplay().getFocusControl();
    if (focus != null && focus.getShell() != shell) {
      return false;
    }
    int count = regions.size();
    int current = -1;
    for (int i = 0; i < count; i++) {
      if (holds(regions.get(i), focus)) {
        current = i;
        break;
      }
    }
    int start = current >= 0 ? current : forward ? -1 : count;
    for (int step = 1; step <= count; step++) {
      int index = Math.floorMod(start + (forward ? step : -step), count);
      if (index == current) {
        return false;
      }
      Region region = regions.get(index);
      if (shown(region) && focus(region)) {
        return true;
      }
    }
    return false;
  }

  private static boolean holds(Region region, Control focus) {
    if (region.area() == null || region.area().isDisposed()) {
      return false;
    }
    for (Control control = focus; control != null; control = control.getParent()) {
      if (control == region.area()) {
        return true;
      }
      if (control instanceof Shell) {
        return false;
      }
    }
    return false;
  }

  private static boolean shown(Region region) {
    Control target = region.target();
    if (target == null || target.isDisposed() || !target.isVisible() || !target.isEnabled()) {
      return false;
    }
    // A SashForm hides a pane behind a maximized one by giving it zero size, not by hiding it.
    for (Control control = target; !(control instanceof Shell); control = control.getParent()) {
      Point size = control.getSize();
      if (size.x <= 0 || size.y <= 0) {
        return false;
      }
    }
    return !region.tabRow() || ((CTabFolder) target).getItemCount() > 0;
  }

  private static boolean focus(Region region) {
    return region.tabRow() ? region.target().forceFocus() : region.target().setFocus();
  }
}
