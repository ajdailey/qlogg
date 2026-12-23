package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.app.view.MainView;
import io.github.ajdailey.qlogg.ui.swt.platform.SystemPrograms;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Records each launch and starts no program: {@link #launch} returns false and {@link
 * #launchAsText} {@code NO_PROGRAM}, so the callers' failure notices run.
 */
final class RecordingPrograms implements SystemPrograms {
  /** The targets and files in call order. */
  final List<String> launched = new CopyOnWriteArrayList<String>();

  @Override
  public boolean launch(String target) {
    launched.add(target);
    return false;
  }

  @Override
  public MainView.TextLaunch launchAsText(Path file) {
    launched.add(file.toString());
    return MainView.TextLaunch.NO_PROGRAM;
  }
}
