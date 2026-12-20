package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Keeping the files SWT and the embedded browser write inside the settings directory, one
 * implementation per system. The launcher calls every method on every system before the Display
 * exists.
 */
public interface FileConfinement {
  /** The SWT property naming the WebView2 user data folder. */
  String EDGE_DATA_DIR = "org.eclipse.swt.browser.EdgeDataDir";

  /**
   * Moves {@code user.home} to the settings directory in explicit and portable mode on Linux, so
   * GTK SWT writes its {@code .swt/trims.prefs} there instead of the user's home. Does nothing
   * elsewhere.
   *
   * @param perUser true in per-user mode
   * @param settings the settings directory
   */
  void confineHome(boolean perUser, Path settings);

  /**
   * Prepares the WebView2 data folder on Windows, in every mode: sets {@link #EDGE_DATA_DIR} to it
   * and grants the user running QLogg full access to it, inherited by everything inside. WebView2
   * writes the folder as that user even when QLogg runs elevated. Returns true elsewhere without
   * touching {@code data}.
   *
   * @param data names and creates the folder, and receives a clear or a failure
   * @return true when the embedded browser may use the folder; false after {@link
   *     BrowserData#failed}
   */
  boolean placeBrowserData(BrowserData data);

  /**
   * Reports whether Help > User Guide shows the copy in the embedded browser. On Linux in explicit
   * and portable mode it does not: WebKitGTK and Mesa write their cache and data under the user's
   * home, outside the settings directory.
   *
   * @param perUser true in per-user mode
   * @return false on Linux outside per-user mode
   */
  boolean embedsGuide(boolean perUser);

  /** Names the WebView2 data folder and receives a clear of it or a failure to prepare it. */
  interface BrowserData {
    /**
     * Returns the folder, created.
     *
     * @return {@code <settings>/cache/webview2}
     * @throws IOException when the folder cannot be named or created
     */
    Path folder() throws IOException;

    /**
     * Receives notice that the folder's contents were deleted, so WebView2 recreates them writable
     * by the user; called at most once per {@link #placeBrowserData}, and not for an empty folder.
     *
     * @param folder the folder
     */
    void cleared(Path folder);

    /**
     * Receives the reason the folder cannot be used; called at most once per {@link
     * #placeBrowserData}.
     *
     * @param reason the failure, possibly multi-line
     */
    void failed(String reason);
  }
}
