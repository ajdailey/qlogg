package io.github.ajdailey.qlogg.app.controller;

import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.view.ActivityIndicator;
import io.github.ajdailey.qlogg.app.view.NotificationService;
import io.github.ajdailey.qlogg.app.view.QuickFindListener;
import io.github.ajdailey.qlogg.app.view.QuickFindState;
import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import io.github.ajdailey.qlogg.core.concurrent.CancellationToken;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.index.LineIndex;
import io.github.ajdailey.qlogg.core.model.ColumnRead;
import io.github.ajdailey.qlogg.core.model.LineFinder;
import io.github.ajdailey.qlogg.core.model.LineReader;
import io.github.ajdailey.qlogg.core.model.RowCursor;
import io.github.ajdailey.qlogg.core.model.Selection;
import io.github.ajdailey.qlogg.core.search.PatternTooComplexException;
import io.github.ajdailey.qlogg.core.search.StandardMatchers;
import io.github.ajdailey.qlogg.core.text.LogText;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.ClosedChannelException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Quick find: walks occurrences of a pattern in the focused view, one at a time, from the caret,
 * without a result set. The pattern is fixed text unless {@code quickFind.regex} is on; the bar's
 * Match case box is the inverse of {@link QuickFindState#ignoreCase}. With no occurrence left in
 * the direction, a notice says so and the selection stays: there is no wrap. With {@code
 * quickFind.incremental} on, each change to the text searches forward again from where the caret
 * was when typing began. A match found is a jump of the document's navigation history; while
 * typing, only the first match is.
 *
 * <p>In column view a find searches each row's shown cells ({@link ColumnController#read}).
 *
 * <p>Each find compiles the pattern and scans on a {@code qlogg-search-} worker ({@link
 * LineFinder}) inside a document entry, holding the {@link ActivityIndicator} active until its
 * result is applied. A newer find cancels the older one, and a result whose generation is not the
 * newest is dropped. {@link #cancelRunning} also drops a result the scan already produced, so a
 * find whose tab moved or closed never reaches the window. Confined to the UI thread.
 */
public final class QuickFindController {
  /** The longest selection, in chars, that opening the bar takes as its text. */
  static final int SEED_CHARS = 1000;

  private final QuickFindHost host;
  private final Workers workers;
  private final UiDispatcher ui;
  private final ActivityIndicator activity;
  private final NotificationService notifications;
  private final List<QuickFindListener> listeners = new ArrayList<QuickFindListener>();
  private QuickFindState state = QuickFindState.CLOSED;
  private long generation;
  private CancellationToken running;
  private DocumentController runningOwner;
  private LineViewController originView;
  private long originRow = -1;
  private long originColumn;
  private boolean forward = true;
  private long seeds;
  // Navigation history.
  private boolean findIncremental;
  private boolean originRecorded;

  QuickFindController(
      QuickFindHost host,
      Workers workers,
      UiDispatcher ui,
      ActivityIndicator activity,
      NotificationService notifications) {
    this.host = host;
    this.workers = workers;
    this.ui = ui;
    this.activity = activity;
    this.notifications = notifications;
  }

  /**
   * Returns the bar's state.
   *
   * @return the latest state
   */
  public QuickFindState state() {
    return state;
  }

  /**
   * Reports whether the bar shows, so find next and previous walk quick find.
   *
   * @return true while open
   */
  public boolean isOpen() {
    return state.open();
  }

  /**
   * Adds a listener.
   *
   * @param listener called on the UI thread
   */
  public void addListener(QuickFindListener listener) {
    listeners.add(listener);
  }

  /**
   * Removes a listener.
   *
   * @param listener a listener added earlier
   */
  public void removeListener(QuickFindListener listener) {
    listeners.remove(listener);
  }

  /**
   * Shows the bar. A selection within one line of the focused view, up to {@value #SEED_CHARS}
   * chars, becomes the text when its read returns, unless the text changed meanwhile; opening does
   * not search.
   *
   * @param towardEnd the direction Enter in the field searches
   */
  public void open(boolean towardEnd) {
    originView = null;
    forward = towardEnd;
    seeds++;
    publish(withOpen(true, ""));
    seed();
  }

  private void seed() {
    LineViewController target = host.focusedView();
    if (target == null || target.isClosed()) {
      return;
    }
    Selection selection = target.selection();
    if (selection.isEmpty()
        || selection.start().line() != selection.end().line()
        || selection.end().column() - selection.start().column() > SEED_CHARS) {
      return;
    }
    final long request = seeds;
    final String before = state.text();
    target.selectedText(
        new TextListener() {
          @Override
          public void textRead(String text) {
            if (request != seeds
                || !state.open()
                || !state.text().equals(before)
                || text.equals(before)) {
              return;
            }
            publish(withText(true, text));
            host.quickFindOpened();
          }
        });
  }

  /** Finds in the direction the bar was opened for, as Enter in the field does. */
  public void submit() {
    find(forward, false);
  }

  /** Hides the bar and cancels a running find. */
  public void close() {
    seeds++;
    stopRunning();
    generation++;
    publish(withOpen(false, ""));
  }

  /**
   * Applies the options saved as preferences.
   *
   * @param incremental {@code quickFind.incremental}
   * @param regex {@code quickFind.regex}
   */
  void applyPreferences(boolean incremental, boolean regex) {
    publish(
        new QuickFindState(
            state.open(),
            state.text(),
            state.ignoreCase(),
            regex,
            incremental,
            state.running(),
            ""));
  }

  /**
   * Sets whether quick find folds case, the inverse of the bar's Match case box.
   *
   * @param ignoreCase true folds case
   */
  public void setIgnoreCase(boolean ignoreCase) {
    publish(
        new QuickFindState(
            state.open(),
            state.text(),
            ignoreCase,
            state.regex(),
            state.incremental(),
            state.running(),
            state.notice()));
  }

  /**
   * Records the field's text as the user types; with incremental find on, searches forward from
   * where typing began.
   *
   * @param text the field's text
   */
  public void setText(String text) {
    if (text.equals(state.text())) {
      return;
    }
    publish(withText(state.open(), text));
    if (state.open() && state.incremental() && !text.isEmpty()) {
      find(true, true);
    }
  }

  /** Finds the next occurrence after the selection. */
  public void next() {
    find(true, false);
  }

  /** Finds the previous occurrence before the selection. */
  public void previous() {
    find(false, false);
  }

  /**
   * Opens the bar with the focused view's selected text and finds it.
   *
   * @param towardEnd true for the next occurrence
   */
  public void findSelection(final boolean towardEnd) {
    LineViewController target = host.focusedView();
    if (target == null) {
      return;
    }
    target.selectedText(
        new TextListener() {
          @Override
          public void textRead(String text) {
            originView = null;
            publish(withText(true, text));
            forward = towardEnd;
            host.quickFindOpened();
            find(towardEnd, false);
          }
        });
  }

  /** Cancels a running find and drops its result; for shutdown, tab switches and moves. */
  void cancelRunning() {
    if (stopRunning()) {
      publish(running(false));
    }
  }

  /** Cancels a running find and drops its result without publishing; false when none runs. */
  private boolean stopRunning() {
    if (running == null) {
      return false;
    }
    running.cancel();
    running = null;
    runningOwner = null;
    generation++;
    return true;
  }

  /**
   * Cancels a running find in one document's views; for its close.
   *
   * @param owner the document
   */
  void cancelRunning(DocumentController owner) {
    if (runningOwner == owner) {
      cancelRunning();
    }
  }

  private void find(boolean towardEnd, boolean incremental) {
    final LineViewController target = host.focusedView();
    final String text = state.text();
    if (target == null || text.isEmpty() || target.isClosed()) {
      return;
    }
    Selection selection = target.selection();
    long row;
    long column;
    findIncremental = incremental;
    if (incremental) {
      if (originView != target) {
        originView = target;
        originRow = selection.start().line();
        originColumn = selection.start().column();
        originRecorded = false;
      }
      row = originRow;
      column = originColumn;
    } else {
      originView = null;
      boolean after = towardEnd && !selection.isEmpty();
      row = after ? selection.end().line() : selection.start().line();
      column = after ? selection.end().column() : selection.start().column();
      if (selection.isEmpty()) {
        row = selection.caret().line();
        column = selection.caret().column();
      }
    }
    if (column == Long.MAX_VALUE) {
      column = 0;
      row = towardEnd ? row + 1 : row;
    }
    stopRunning();
    final long started = ++generation;
    final CancellationToken token = new CancellationToken();
    running = token;
    runningOwner = target.owner();
    final long line = target.sourceLine(row);
    final long fromColumn = line < 0 ? 0 : column;
    final boolean direction = towardEnd;
    final RowCursor rows = target.rows();
    final LineIndex index = target.document().index();
    final LineReader reader = target.document().newReader();
    final ColumnRead cells = target.owner().columns().read();
    final boolean regex = state.regex();
    final boolean ignoreCase = state.ignoreCase();
    publish(running(true));
    boolean launched =
        new BusyWork(ui, activity) {
          private Scan outcome = Scan.NONE;

          @Override
          @WorkerThread
          void work() {
            outcome =
                scan(
                    target,
                    reader,
                    cells,
                    index,
                    rows,
                    text,
                    regex,
                    ignoreCase,
                    line,
                    fromColumn,
                    direction,
                    token);
          }

          @Override
          void finished(boolean completed) {
            scanned(started, target, outcome, direction);
          }
        }.start(workers, Workers.Kind.SEARCH);
    if (!launched) {
      publish(running(false));
    }
  }

  /**
   * A scan's outcome.
   *
   * @param match the match, or null
   * @param error the notice for a failure, or null
   * @param canceled true when the scan was canceled or the document was closing
   */
  private record Scan(LineFinder.Match match, String error, boolean canceled) {
    /** No match, no failure: also the outcome of a scan that threw. */
    static final Scan NONE = new Scan(null, null, false);
  }

  @WorkerThread
  private static Scan scan(
      LineViewController target,
      LineReader reader,
      ColumnRead cells,
      LineIndex index,
      RowCursor rows,
      String text,
      boolean regex,
      boolean ignoreCase,
      long line,
      long column,
      boolean forward,
      CancellationToken token) {
    if (!target.document().enter()) {
      return new Scan(null, null, true);
    }
    try {
      Pattern pattern =
          Pattern.compile(
              regex ? text : Pattern.quote(text), StandardMatchers.regexFlags(!ignoreCase));
      return new Scan(
          LineFinder.find(
              target.workers(), reader, cells, index, rows, pattern, line, column, forward, token),
          null,
          false);
    } catch (PatternSyntaxException e) {
      return new Scan(null, SearchErrors.text(e), false);
    } catch (PatternTooComplexException e) {
      return new Scan(null, UiText.SEARCH_PATTERN_TOO_COMPLEX.format(e.line() + 1), false);
    } catch (CancellationException | ClosedChannelException e) {
      return new Scan(null, null, true);
    } catch (IOException | UncheckedIOException e) {
      return new Scan(null, UiText.COPY_READ_FAILED.format(LogText.oneLine(e.getMessage())), false);
    } finally {
      target.document().exit();
    }
  }

  private void scanned(long started, LineViewController target, Scan scan, boolean forward) {
    LineFinder.Match match = scan.match();
    String error = scan.error();
    boolean canceled = scan.canceled();
    if (started != generation) {
      return;
    }
    running = null;
    runningOwner = null;
    if (canceled || target.isClosed()) {
      publish(running(false));
      return;
    }
    String notice = "";
    if (error != null) {
      notice = error;
    } else if (match == null) {
      notice = forward ? UiText.NOTICE_END_OF_FILE.text() : UiText.NOTICE_START_OF_FILE.text();
      notifications.showNotice(notice);
    } else {
      select(target, match);
    }
    publish(
        new QuickFindState(
            state.open(),
            state.text(),
            state.ignoreCase(),
            state.regex(),
            state.incremental(),
            false,
            notice));
  }

  /**
   * Selects a match as a jump of the navigation history; typing with incremental find on records
   * only the move away from where typing began.
   */
  private void select(final LineViewController target, final LineFinder.Match match) {
    Runnable move =
        new Runnable() {
          @Override
          public void run() {
            target.selectRange(
                target.revealRow(match.line()), match.startColumn(), match.endColumn());
          }
        };
    if (findIncremental && originRecorded) {
      move.run();
      return;
    }
    originRecorded = findIncremental;
    target.jump(move);
  }

  private QuickFindState withOpen(boolean open, String notice) {
    return new QuickFindState(
        open, state.text(), state.ignoreCase(), state.regex(), state.incremental(), false, notice);
  }

  private QuickFindState withText(boolean open, String text) {
    return new QuickFindState(
        open, text, state.ignoreCase(), state.regex(), state.incremental(), state.running(), "");
  }

  private QuickFindState running(boolean value) {
    return new QuickFindState(
        state.open(),
        state.text(),
        state.ignoreCase(),
        state.regex(),
        state.incremental(),
        value,
        value ? "" : state.notice());
  }

  private void publish(QuickFindState next) {
    state = next;
    for (QuickFindListener listener : new ArrayList<QuickFindListener>(listeners)) {
      listener.stateChanged(next);
    }
  }
}
