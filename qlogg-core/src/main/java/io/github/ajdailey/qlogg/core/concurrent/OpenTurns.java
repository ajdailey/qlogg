package io.github.ajdailey.qlogg.core.concurrent;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Opens files in the order given, each on a {@code qlogg-index-} worker of its own, and goes on
 * past a file that does not answer, such as one on a network share that hangs. Java cannot end such
 * a call, so its worker stays until the system answers and then delivers the file late.
 *
 * <p>The first file that does not answer is waited for {@link #PATIENCE}, each later one {@link
 * #LATER_PATIENCE}. A file is not started at all once as many files as the caller allows are
 * unanswered: the JDK backs blocked virtual threads with at most 256 platform threads, and with all
 * of them blocked the whole program stops.
 *
 * <p>{@link Workers} owns every thread; its close waits a bounded time for them and interrupts the
 * rest. Confined to one worker.
 *
 * @param <T> what an open gives, such as a document
 */
public final class OpenTurns<T> {
  /** The wait for the first file that does not answer. */
  public static final Duration PATIENCE = Duration.ofSeconds(5);

  /** The wait for each file after one that did not answer. */
  public static final Duration LATER_PATIENCE = Duration.ofMillis(250);

  /**
   * Unanswered files, over all windows, past which a session's further files of a folder without an
   * answer are not started.
   */
  public static final int MAX_SESSION = 128;

  /** Most files being opened at once over all windows, unanswered ones included. */
  public static final int MAX_ALL = 200;

  /**
   * Opens one file.
   *
   * @param <T> what the open gives
   */
  public interface OneFile<T> {
    /**
     * Opens the file and posts its delivery; runs on the file's worker. Calls {@link Turn#arrive}
     * once, after the last read of the file and before the first post.
     *
     * @param turn the file's turn
     * @return the document, or null when it did not open
     */
    T open(Turn<T> turn);
  }

  /**
   * One file's turn: it arrives in time, or the sequence goes on and it is late.
   *
   * @param <T> what the open gives
   */
  public static final class Turn<T> {
    private final CountDownLatch ended = new CountDownLatch(1);
    private boolean arrived;
    private boolean late;
    private boolean over;
    private volatile boolean dropped;
    private volatile boolean skipped;
    private volatile T document;

    /**
     * Reports the file read. In time, the sequence waits for the rest of {@link OneFile#open}.
     *
     * @return false when the sequence went on without it
     */
    public synchronized boolean arrive() {
      arrived = true;
      return !late;
    }

    private synchronized boolean giveUp(OpenSlots slots) {
      if (arrived || over) {
        return false;
      }
      late = true;
      slots.silent();
      return true;
    }

    private synchronized void end(OpenSlots slots) {
      over = true;
      slots.leave(late);
      ended.countDown();
    }

    /**
     * Reports whether the sequence went on without this file.
     *
     * @return true when late
     */
    public synchronized boolean late() {
      return late;
    }

    /**
     * Reports whether the file has answered by now, late or not.
     *
     * @return true once its open ended
     */
    public synchronized boolean answered() {
      return over;
    }

    /**
     * Reports whether the file was not started, since too many others have not answered.
     *
     * @return true when nothing runs for it
     */
    public boolean skipped() {
      return skipped;
    }

    /** Drops a file that has not answered: its late answer is closed and not reported. */
    public void drop() {
      dropped = true;
    }

    /**
     * Reports whether {@link #drop} ran.
     *
     * @return true once dropped
     */
    public boolean dropped() {
      return dropped;
    }

    /**
     * Returns the opened document.
     *
     * @return the document, or null when it did not open or is late
     */
    public T document() {
      return late() ? null : document;
    }
  }

  private final Workers workers;
  private final OpenSlots slots;
  private boolean unanswered;

  /**
   * Creates the sequence of one open.
   *
   * @param workers the thread owner
   * @param slots the count of files being opened, shared by every open of the program
   */
  public OpenTurns(Workers workers, OpenSlots slots) {
    this.workers = workers;
    this.slots = slots;
  }

  /**
   * Opens the next file and waits for it.
   *
   * @param file the file
   * @param most the unanswered files past which it is not started, such as {@link #MAX_SESSION}
   * @return its turn, or null when the workers are closed
   */
  public Turn<T> next(final OneFile<T> file, int most) {
    final Turn<T> turn = new Turn<T>();
    try {
      if (!slots.enter(most)) {
        turn.skipped = true;
        return turn;
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
    boolean started =
        workers.tryStart(
            Workers.Kind.INDEX,
            new Runnable() {
              @Override
              public void run() {
                try {
                  turn.document = file.open(turn);
                } finally {
                  turn.end(slots);
                }
              }
            });
    if (!started) {
      slots.leave(false);
      return null;
    }
    Duration limit = unanswered ? LATER_PATIENCE : PATIENCE;
    try {
      if (!turn.ended.await(limit.toMillis(), TimeUnit.MILLISECONDS)) {
        if (turn.giveUp(slots)) {
          unanswered = true;
        } else {
          // It arrived in this moment and only has its posts left.
          turn.ended.await();
        }
      }
    } catch (InterruptedException e) {
      // Workers.close interrupts what still runs.
      Thread.currentThread().interrupt();
      return null;
    }
    return turn;
  }
}
