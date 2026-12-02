package io.github.ajdailey.qlogg.ui.swt;

import java.nio.charset.Charset;
import java.util.List;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;

/**
 * Fills the Encoding menu's Other cascade {@link #SLICE} charsets per posted UI task, in order,
 * then runs a completion. {@link #stop} or a disposed cascade ends the fill without the completion.
 * Call on the UI thread.
 */
final class EncodingSlices implements Runnable {
  /**
   * Items added per UI turn: 7 to 30 ms a turn on GTK 4 under Xvfb, measured. One task adding the
   * runtime's 152 other charsets held the UI thread 180 to 240 ms.
   */
  static final int SLICE = 5;

  /** Adds one charset's item to a menu. */
  interface Items {
    /**
     * Adds the item.
     *
     * @param menu the Other cascade's menu
     * @param charset the charset
     */
    void add(Menu menu, Charset charset);
  }

  private final MenuItem target;
  private final List<Charset> pending;
  private final Items items;
  private final Runnable done;
  private final SwtUiDispatcher ui;
  private int next;
  private boolean stopped;

  private EncodingSlices(MenuItem target, List<Charset> pending, Items items, Runnable done) {
    this.target = target;
    this.pending = List.copyOf(pending);
    this.items = items;
    this.done = done;
    this.ui = new SwtUiDispatcher(target.getDisplay());
  }

  /**
   * Posts the first slice.
   *
   * @param target the Other cascade item
   * @param pending the charsets to add, in order
   * @param items adds each item
   * @param done runs after the last item
   * @return the fill, for {@link #stop}
   */
  static EncodingSlices start(MenuItem target, List<Charset> pending, Items items, Runnable done) {
    EncodingSlices fill = new EncodingSlices(target, pending, items, done);
    fill.ui.asyncExec(fill);
    return fill;
  }

  /** Ends the fill; a slice already posted adds nothing. */
  void stop() {
    stopped = true;
  }

  @Override
  public void run() {
    if (stopped || target.isDisposed() || target.getMenu().isDisposed()) {
      return;
    }
    Menu menu = target.getMenu();
    int end = Math.min(next + SLICE, pending.size());
    while (next < end) {
      items.add(menu, pending.get(next));
      next++;
    }
    if (next < pending.size()) {
      ui.asyncExec(this);
    } else {
      done.run();
    }
  }
}
