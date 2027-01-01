package io.github.ajdailey.qlogg.app.controller;

import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.text.LogText;
import io.github.ajdailey.qlogg.core.util.os.DialogMemory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Looks at the folders a file dialog reads before the dialog opens: the one it starts in, and the
 * one the system remembers ({@link DialogMemory}). A dialog reads them on the UI thread, which a
 * network share that does not answer blocks for a minute or more. Each look runs on a worker of its
 * own. One dialog waits at a time. Confined to the UI thread.
 */
final class StartFolder {
  /** The wait for both folders. */
  static final int ANSWER_MILLIS = 1000;

  private static final Logger LOG = LoggerFactory.getLogger(StartFolder.class);

  /**
   * Gets an answer from the disk or share that holds a folder. It asks for a name nobody has asked
   * for: macOS answers for the folder itself, and for known names, from memory for a while after a
   * share died. Listing the folder would ask too, but can make macOS prompt for access to it.
   */
  static final class Look implements Predicate<Path> {
    @Override
    @WorkerThread
    public boolean test(Path folder) {
      Files.exists(folder.resolve(".qlogg-" + Long.toHexString(System.nanoTime())));
      return Files.isDirectory(folder);
    }
  }

  private final Workers workers;
  private final UiDispatcher ui;
  private final Path home;
  private final DialogMemory memory;
  private final Predicate<Path> look;
  private Request running;

  /**
   * Creates the check.
   *
   * @param workers runs the looks
   * @param ui the UI-thread dispatcher
   * @param home where a dialog starts when its folder does not answer
   * @param memory the folder the system remembers, forgotten when it does not answer
   * @param look asks the disk and tells whether a folder is there, once it answered; runs on a
   *     worker
   */
  StartFolder(
      Workers workers, UiDispatcher ui, Path home, DialogMemory memory, Predicate<Path> look) {
    this.workers = workers;
    this.ui = ui;
    this.home = home;
    this.memory = memory;
    this.look = look;
  }

  /** One dialog's wait, ended by both answers or the timer, whichever comes first. */
  private final class Request implements Runnable {
    private final Path folder;
    private final Consumer<Path> open;
    private final Consumer<Path> silent;
    private volatile boolean missing;
    private boolean folderAnswered;
    private boolean memoryAnswered;

    Request(Path folder, Consumer<Path> open, Consumer<Path> silent) {
      this.folder = folder == null ? home : folder;
      this.open = open;
      this.silent = silent;
    }

    /** The timer: a folder did not answer in time. A silent memory goes before the dialog. */
    @Override
    public void run() {
      if (running != this) {
        return;
      }
      if (memoryAnswered || !forget(this)) {
        openNow();
        return;
      }
      // The system's own call can block too.
      ui.timerExec(
          ANSWER_MILLIS,
          new Runnable() {
            @Override
            public void run() {
              openNow();
            }
          });
    }

    void answered(boolean ofMemory) {
      if (ofMemory) {
        memoryAnswered = true;
      } else {
        folderAnswered = true;
      }
      if (running == this && folderAnswered && memoryAnswered) {
        ui.cancelTimer(this);
        running = null;
        open.accept(missing ? home : folder);
      }
    }

    void openNow() {
      if (running != this) {
        return;
      }
      running = null;
      if (folderAnswered) {
        open.accept(missing ? home : folder);
      } else {
        silent.accept(folder);
        open.accept(home);
      }
    }
  }

  /**
   * Opens a dialog in a folder, or in the home folder when the folder is gone or does not answer in
   * time. Does nothing while another dialog waits. The dialog always gets a folder: without one,
   * Windows goes to the one it remembers, which nothing has looked at.
   *
   * @param folder the folder, or null for the home folder
   * @param open opens the dialog in the folder given
   * @param silent receives the folder first when it did not answer
   * @return false when this dialog does not open: another one waits, or the workers are closed
   */
  boolean ask(Path folder, Consumer<Path> open, Consumer<Path> silent) {
    if (running != null) {
      return false;
    }
    final Request request = new Request(folder, open, silent);
    running = request;
    boolean started =
        workers.tryStart(
            Workers.Kind.INDEX,
            new Runnable() {
              @Override
              @WorkerThread
              public void run() {
                lookAtMemory();
                post(request, true);
              }
            });
    if (started) {
      started =
          workers.tryStart(
              Workers.Kind.INDEX,
              new Runnable() {
                @Override
                @WorkerThread
                public void run() {
                  request.missing = !look.test(request.folder);
                  post(request, false);
                }
              });
    }
    if (started) {
      ui.timerExec(ANSWER_MILLIS, request);
    } else {
      running = null;
    }
    return started;
  }

  @WorkerThread
  private void lookAtMemory() {
    try {
      Path remembered = memory.remembered();
      if (remembered != null) {
        look.test(remembered);
      }
    } catch (IOException e) {
      LOG.warn("Last dialog folder not read: {}", LogText.oneLine(e.getMessage()));
    }
  }

  @WorkerThread
  private void post(final Request request, final boolean ofMemory) {
    ui.asyncExec(
        new Runnable() {
          @Override
          public void run() {
            request.answered(ofMemory);
          }
        });
  }

  /** Forgets the remembered folder on a worker, then opens; false when the workers are closed. */
  private boolean forget(final Request request) {
    return workers.tryStart(
        Workers.Kind.INDEX,
        new Runnable() {
          @Override
          public void run() {
            try {
              memory.forget();
            } catch (IOException e) {
              LOG.warn("Last dialog folder not forgotten: {}", LogText.oneLine(e.getMessage()));
            }
            ui.asyncExec(
                new Runnable() {
                  @Override
                  public void run() {
                    request.openNow();
                  }
                });
          }
        });
  }
}
