package io.github.ajdailey.qlogg.ui.swt;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;

/**
 * The order shells were last activated in, from an {@code SWT.Activate} filter on the Display, plus
 * the order {@link #raised} records. On win32 it is the stacking order of a main window's tool
 * windows, which the user raises only by activating them; {@link RebuildState} reads it before a
 * rebuild and stacks the reopened windows the same way. Confined to the UI thread.
 */
final class ActivationOrder {
  /** Shells, least recently activated first; disposed ones are dropped at each change. */
  private final List<Shell> shells = new ArrayList<Shell>();

  /**
   * Starts recording.
   *
   * @param display the Display
   */
  ActivationOrder(Display display) {
    display.addFilter(
        SWT.Activate,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (event.widget instanceof Shell shell) {
              raise(shell);
            }
          }
        });
  }

  /**
   * Orders shells by their last activation, most recent first; shells never activated follow in the
   * given order.
   *
   * @param candidates the shells
   * @return the shells, top first
   */
  List<Shell> topFirst(List<Shell> candidates) {
    List<Shell> ordered = new ArrayList<Shell>();
    for (int i = shells.size() - 1; i >= 0; i--) {
      if (candidates.contains(shells.get(i))) {
        ordered.add(shells.get(i));
      }
    }
    for (Shell shell : candidates) {
      if (!ordered.contains(shell)) {
        ordered.add(shell);
      }
    }
    return ordered;
  }

  /**
   * Records shells as raised in a given order, as if activated bottom first.
   *
   * @param topFirst the shells, top first
   */
  void raised(List<Shell> topFirst) {
    for (int i = topFirst.size() - 1; i >= 0; i--) {
      raise(topFirst.get(i));
    }
  }

  private void raise(Shell shell) {
    shells.remove(shell);
    shells.add(shell);
    for (Iterator<Shell> each = shells.iterator(); each.hasNext(); ) {
      if (each.next().isDisposed()) {
        each.remove();
      }
    }
  }
}
