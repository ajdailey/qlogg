package io.github.ajdailey.qlogg.app.view;

import java.nio.file.Path;
import java.util.function.Consumer;

/** Finds the folder a file or folder dialog can start in without blocking the UI thread. */
public interface StartFolders {
  /** What a dialog asks for. */
  enum Kind {
    /** Files to read. */
    OPEN,
    /** A file to write. */
    SAVE,
    /** A folder. */
    FOLDER
  }

  /**
   * Opens a dialog once its folder answered, else in the home folder after a notice. Nothing opens
   * when the window closed or another dialog shows by then, which the notice then says. Call on the
   * UI thread.
   *
   * @param kind what the dialog asks for
   * @param folder the folder, or null for the home folder
   * @param notice shows a line in the window that asks; called before {@code open}
   * @param open opens the dialog in the folder given
   */
  void ask(Kind kind, Path folder, Consumer<String> notice, Consumer<Path> open);
}
