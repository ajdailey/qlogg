package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import io.github.ajdailey.qlogg.core.text.LogText;
import java.util.HashSet;
import java.util.Set;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.browser.ProgressAdapter;
import org.eclipse.swt.browser.ProgressEvent;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps a {@link Browser} whose first page has not loaded alive past its window, one per Display.
 * {@link #hold} moves the browser to a hidden shell that is never opened ({@link
 * MainWindow#iconShell}), and the browser is disposed after its first {@code completed} event, or
 * when {@link #BOUND_MILLIS} pass without one. The hidden shell is disposed with its last browser.
 * Once the Display's own dispose has begun, a browser is disposed with its window. Call on the UI
 * thread.
 *
 * <p>SWT's Edge creates the WebView2 controller after the {@code Browser} constructor returns and
 * adds the dispose listener that closes it only once the controller exists. A dispose before then
 * reaches {@code DestroyWindow} on the window WebView2 is still building on, which held the UI
 * thread past 120 s on a Windows CI runner. The rule applies on every platform: elsewhere it holds
 * a closed browser hidden until its first page loads.
 */
final class BrowserRetirement {
  /**
   * Time a held browser waits for its first page: the WebView2 start of a new browser control on
   * win32 measured up to 16 s.
   */
  static final int BOUND_MILLIS = 60_000;

  private static final Logger LOG = LoggerFactory.getLogger(BrowserRetirement.class);

  private static final String KEY = "qlogg.browserRetirement";

  private final Display display;
  private final Set<Browser> held = new HashSet<Browser>();
  private int bound = BOUND_MILLIS;
  private Shell holder;
  private boolean ending;

  private BrowserRetirement(Display display) {
    this.display = display;
    display.addListener(
        SWT.Dispose,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            ending = true;
          }
        });
  }

  /**
   * Returns the Display's retirement, created at the first call.
   *
   * @param display the Display
   * @return the retirement
   */
  static BrowserRetirement of(Display display) {
    Object found = display.getData(KEY);
    if (found instanceof BrowserRetirement retirement) {
      return retirement;
    }
    BrowserRetirement created = new BrowserRetirement(display);
    display.setData(KEY, created);
    return created;
  }

  /**
   * Dispatches events until no browser is held. Each held browser's bound ends the wait.
   *
   * @param display the Display, on its thread
   */
  static void drain(Display display) {
    if (display.isDisposed() || !(display.getData(KEY) instanceof BrowserRetirement retirement)) {
      return;
    }
    while (!retirement.held.isEmpty() && !display.isDisposed()) {
      try {
        if (!display.readAndDispatch()) {
          display.sleep();
        }
      } catch (Exception | SWTError e) {
        LOG.warn(
            "Event failed while closed browsers finish loading: {}",
            LogText.oneLine(e.getClass().getSimpleName() + ": " + e.getMessage()));
      }
    }
  }

  /**
   * Moves a browser whose first page has not loaded to the hidden shell, to be disposed after its
   * first {@code completed} event or the bound. A browser SWT cannot move, or one closed by the
   * Display's dispose, stays where it is.
   *
   * @param browser the browser, not yet disposed
   * @param ui runs the dispose and the bound
   */
  void hold(final Browser browser, UiDispatcher ui) {
    if (ending) {
      return;
    }
    if (holder == null || holder.isDisposed()) {
      holder = MainWindow.iconShell(display);
    }
    if (!browser.setParent(holder)) {
      LOG.debug("Closed browser not moved; disposed with its window");
      releaseHolder();
      return;
    }
    held.add(browser);
    final Runnable release =
        new Runnable() {
          @Override
          public void run() {
            release(browser);
          }
        };
    browser.addListener(
        SWT.Dispose,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            held.remove(browser);
          }
        });
    browser.addProgressListener(
        new ProgressAdapter() {
          @Override
          public void completed(ProgressEvent event) {
            ui.asyncExec(release);
          }
        });
    ui.timerExec(bound, release);
  }

  private void release(Browser browser) {
    try {
      if (!browser.isDisposed()) {
        browser.dispose();
      }
    } catch (SWTException | SWTError e) {
      LOG.debug("Closed browser dispose failed: {}", LogText.oneLine(e.getMessage()));
    } finally {
      held.remove(browser);
      releaseHolder();
    }
  }

  private void releaseHolder() {
    if (held.isEmpty() && holder != null && !holder.isDisposed()) {
      holder.dispose();
      holder = null;
    }
  }

  /**
   * Returns the browsers held.
   *
   * @return the live set
   */
  Set<Browser> held() {
    return held;
  }

  /**
   * Sets the bound for browsers held from now on.
   *
   * @param millis the bound
   */
  void setBound(int millis) {
    bound = millis;
  }
}
