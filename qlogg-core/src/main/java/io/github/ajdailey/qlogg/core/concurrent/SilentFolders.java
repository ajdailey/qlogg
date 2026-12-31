package io.github.ajdailey.qlogg.core.concurrent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Tells which files of one restore lie where nothing answers, such as on a share that hangs. It
 * compares paths only and never asks the disk. Confined to one worker.
 */
public final class SilentFolders {
  private final List<Path> paths = new ArrayList<Path>();
  private final List<OpenTurns.Turn<?>> turns = new ArrayList<OpenTurns.Turn<?>>();

  /** Creates the record of one restore. */
  public SilentFolders() {}

  /**
   * Records a file that was started.
   *
   * @param path the file
   * @param turn its turn, asked for its answer at each {@link #silent}
   */
  public void add(Path path, OpenTurns.Turn<?> turn) {
    paths.add(path);
    turns.add(turn);
  }

  /**
   * Reports whether no file answered in the nearest folder above a file that has a recorded one.
   * The root {@code /} counts for nothing: every mount lies below it.
   *
   * @param path the file
   * @return false also when no file was recorded in any folder above it
   */
  public boolean silent(Path path) {
    for (Path folder = path.getParent(); folder != null; folder = folder.getParent()) {
      if (folder.toString().equals("/")) {
        return false;
      }
      boolean known = false;
      for (int i = 0; i < paths.size(); i++) {
        if (paths.get(i).startsWith(folder)) {
          if (turns.get(i).answered()) {
            return false;
          }
          known = true;
        }
      }
      if (known) {
        return true;
      }
    }
    return false;
  }
}
