package io.github.ajdailey.qlogg.ui.swt;

import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.widgets.Control;

/**
 * The regions of one window that Focus Next Region and Focus Previous Region visit, in the order
 * they are added. A window builds a cycle from what it shows when a move runs. A region whose
 * target is disposed, hidden or disabled, or has zero size itself or in a parent, is skipped, and
 * so is a tab row with no tab. Used on the UI thread.
 */
interface FocusCycle {
  /**
   * Adds a region.
   *
   * @param area the region's control; focus on it or on a control inside it is in the region
   * @param target the control a move into the region focuses, {@code area} or a control inside it
   */
  void addRegion(Control area, Control target);

  /**
   * Adds a tab row. A move into it focuses the folder itself, which marks its selected tab, so
   * Shift+F10 then opens that tab's context menu and the arrow keys select a neighbor.
   *
   * @param tabs the tab row
   */
  void addTabRow(CTabFolder tabs);

  /**
   * Moves keyboard focus to the region after or before the one that holds it, wrapping at the ends;
   * from outside every region, to the first or the last. While an earlier move's FocusIn has not
   * arrived, the region that move focused counts as holding the focus. Does nothing while the focus
   * is in another shell.
   *
   * @param forward true for the next region, false for the previous one
   * @return true when a region took focus
   */
  boolean move(boolean forward);
}
