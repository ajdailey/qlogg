package io.github.ajdailey.qlogg.ui.swt.platform;

import io.github.ajdailey.qlogg.app.view.MainView;
import java.nio.file.Path;

/**
 * Starts desktop programs: the application the system associates with a file, folder or web
 * address, and the one it associates with {@code .txt} files. Every desktop launch in the views
 * goes through the instance {@code WindowViews} holds.
 */
public interface SystemPrograms {
  /** The desktop's programs, through SWT's program registry. */
  SystemPrograms DESKTOP = new SwtSystemPrograms();

  /**
   * Opens a file, folder or web address in the application the system associates with it.
   *
   * @param target the path or address
   * @return false when no application took it
   */
  boolean launch(String target);

  /**
   * Opens a file in the application the system associates with {@code .txt} files.
   *
   * @param file the file
   * @return the outcome
   */
  MainView.TextLaunch launchAsText(Path file);
}
