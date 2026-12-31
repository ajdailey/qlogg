package io.github.ajdailey.qlogg.app.controller;

import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Looks at the folder a file dialog starts in before the dialog opens. The Windows and macOS
 * dialogs read their start folder on the UI thread, which a network share that does not answer
 * blocks for a minute or more. One dialog waits at a time. Confined to the UI thread.
 */
final class StartFolder {
  /** The wait for the folder before the dialog starts in the home folder. */
  static final int ANSWER_MILLIS = 1000;

  /** Reads a folder from the disk. */
  static final class Look implements Consumer<Path> {
    @Override
    @WorkerThread
    public void accept(Path folder) {
      Files.isDirectory(folder);
    }
  }

  private final Workers workers;
  private final UiDispatcher ui;
  private final Path home;
  private final Consumer<Path> look;
  private Request running;

  /**
   * Creates the check.
   *
   * @param workers runs the look at a folder
   * @param ui the UI-thread dispatcher
   * @param home where a dialog starts when its folder does not answer
   * @param look reads the folder from the disk and returns once it answered; runs on a worker
   */
  StartFolder(Workers workers, UiDispatcher ui, Path home, Consumer<Path> look) {
    this.look = look;
    this.workers = workers;
    this.ui = ui;
    this.home = home;
  }

  /** One dialog's wait, ended by the folder's answer or the timer, whichever comes first. */
  private final class Request implements Runnable {
    private final Path folder;
    private final Consumer<Path> open;
    private final Consumer<Path> silent;

    Request(Path folder, Consumer<Path> open, Consumer<Path> silent) {
      this.folder = folder;
      this.open = open;
      this.silent = silent;
    }

    /** The timer: no answer in time. */
    @Override
    public void run() {
      if (running == this) {
        running = null;
        silent.accept(folder);
        open.accept(home);
      }
    }

    void answered() {
      if (running == this) {
        ui.cancelTimer(this);
        running = null;
        open.accept(folder);
      }
    }
  }

  /**
   * Opens a dialog in a folder, or in the home folder when the folder does not answer in time. Does
   * nothing while another dialog waits.
   *
   * @param folder the folder, or null for none, which opens at once
   * @param open opens the dialog in the folder given
   * @param silent receives the folder first when it did not answer
   */
  void ask(final Path folder, Consumer<Path> open, Consumer<Path> silent) {
    if (running != null) {
      return;
    }
    if (folder == null) {
      open.accept(null);
      return;
    }
    final Request request = new Request(folder, open, silent);
    running = request;
    boolean started =
        workers.tryStart(
            Workers.Kind.INDEX,
            new Runnable() {
              @Override
              public void run() {
                look.accept(folder);
                ui.asyncExec(
                    new Runnable() {
                      @Override
                      public void run() {
                        request.answered();
                      }
                    });
              }
            });
    if (started) {
      ui.timerExec(ANSWER_MILLIS, request);
    } else {
      running = null;
    }
  }
}
