package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.app.about.UserGuide;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.text.LogText;
import io.github.ajdailey.qlogg.core.util.os.FileConfinement;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.io.IOException;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Process-wide settings applied before the Display exists. */
final class PlatformSetup {
  /** The WebView2 folder's name in the settings directory's cache folder. */
  static final String WEBVIEW2 = "webview2";

  private static final Logger LOG = LoggerFactory.getLogger(PlatformSetup.class);

  private PlatformSetup() {}

  /**
   * Keeps the files GTK SWT and the user guide's WebView2 browser write inside the settings
   * directory ({@link FileConfinement}): the WebView2 data folder is {@code
   * <settings>/cache/webview2}, created here on Windows. A cleared folder logs one INFO line, and a
   * folder that cannot be prepared one WARN.
   *
   * @param os the system
   * @param settings the settings directory
   * @return false when the user guide must not use the embedded browser, because its data folder
   *     could not be prepared
   */
  static boolean apply(OsTraits os, SettingsLocation settings) {
    return apply(os.confinement(), settings);
  }

  /**
   * Applies a given confinement as {@link #apply(OsTraits, SettingsLocation)} does.
   *
   * @param confinement the confinement
   * @param settings the settings directory
   * @return the result of {@link FileConfinement#placeBrowserData}
   */
  static boolean apply(FileConfinement confinement, final SettingsLocation settings) {
    confinement.confineHome(settings.mode() == SettingsMode.PER_USER, settings.directory());
    return confinement.placeBrowserData(
        new FileConfinement.BrowserData() {
          @Override
          public Path folder() throws IOException {
            Path folder =
                SafePaths.child(SafePaths.child(settings.directory(), UserGuide.FOLDER), WEBVIEW2);
            SafePaths.settingsDirectory(folder);
            if (SafePaths.passesLink(settings.directory(), folder)) {
              throw new IOException(folder + " leads through a link");
            }
            return folder;
          }

          @Override
          public void cleared(Path folder) {
            LOG.info(
                "Cleared WebView2 data folder {} to give the user write access",
                LogText.oneLine(folder));
          }

          @Override
          public void failed(String reason) {
            LOG.warn("No WebView2 data folder: {}", LogText.oneLine(reason));
          }
        });
  }
}
