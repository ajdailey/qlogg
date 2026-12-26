package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.core.io.ParentFolderException;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.text.LogText;
import io.github.ajdailey.qlogg.core.util.os.FolderTrust;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Checks the settings folder at launch through {@link SafePaths#settingsDirectory}. A refused
 * per-user folder ends the launch with {@code qlogg: <reason>} and {@link
 * UiText#SETTINGS_FOLDER_REFUSED} in a {@link StartNotice}. A refused portable or {@code
 * --settings} folder, and any folder whose parent folders or links are refused ({@link
 * ParentFolderException}), stays in use with one WARN through {@link SafePaths#acceptUntrusted},
 * which exempts it and every folder under it; links in it are still not followed. A parent's
 * permissions are often outside the user's control, so a refused parent never ends the launch.
 */
final class SettingsFolderCheck {
  private static final Logger LOG = LoggerFactory.getLogger(SettingsFolderCheck.class);

  private SettingsFolderCheck() {}

  /**
   * Logs one WARN when the accounts the folder checks trust do not resolve.
   *
   * @param trust the system's checks
   */
  static void warnOnLookupFailure(FolderTrust trust) {
    String lookup = trust.userLookupFailure();
    if (lookup != null) {
      LOG.warn(
          "Settings folder owners not checked: {}; only other accounts' write access is",
          LogText.oneLine(lookup));
    }
  }

  /**
   * Validates a {@code --settings} folder, creating it owner-only when missing.
   *
   * @param requested the folder as given
   * @param err receives {@code qlogg: --settings: <reason>} when it cannot be a folder or cannot be
   *     accepted
   * @return the folder's real path, or null when the launch must exit 1
   */
  static Path explicit(Path requested, PrintStream err) {
    try {
      return SafePaths.settingsDirectory(requested);
    } catch (IOException e) {
      if (!Files.isDirectory(requested)) {
        err.println("qlogg: --settings: " + LogText.oneLine(LogText.message(e)));
        return null;
      }
      Path accepted = accept(requested, "--settings folder", e);
      if (accepted == null) {
        err.println("qlogg: --settings: " + LogText.oneLine(LogText.message(e)));
      }
      return accepted;
    }
  }

  /**
   * Checks a portable or per-user settings folder, not from {@code --settings}. A missing per-user
   * folder has only its parents checked; when they are refused, it is created and accepted.
   *
   * @param location the settings location
   * @param err receives {@code qlogg: <reason>} for a refused per-user folder
   * @param notice shows {@link UiText#SETTINGS_FOLDER_REFUSED} for a refused per-user folder
   * @return false when the launch must exit 1
   */
  static boolean check(SettingsLocation location, PrintStream err, StartNotice notice) {
    Path folder = location.directory();
    if (location.mode() == SettingsMode.EXPLICIT) {
      return true;
    }
    String what = location.mode() == SettingsMode.PORTABLE ? "Portable folder" : "Settings folder";
    try {
      if (!Files.isDirectory(folder)) {
        String parents = SafePaths.parentRefusal(folder);
        if (parents != null) {
          accept(folder, what, new ParentFolderException(parents));
        }
        return true;
      }
      SafePaths.settingsDirectory(folder);
      return true;
    } catch (IOException e) {
      if (location.mode() != SettingsMode.PORTABLE && !(e instanceof ParentFolderException)) {
        String reason = LogText.oneLine(LogText.message(e));
        err.println("qlogg: " + reason);
        notice.show(UiText.SETTINGS_FOLDER_REFUSED.format(reason));
        return false;
      }
      accept(folder, what, e);
      return true;
    }
  }

  /** Accepts a refused folder with one WARN; returns its real path, or null when it vanished. */
  private static Path accept(Path folder, String what, IOException refusal) {
    LOG.warn(
        "{} in use although {}; symbolic links in it are not followed",
        LogText.oneLine(what),
        LogText.oneLine(LogText.message(refusal)));
    try {
      SafePaths.acceptUntrusted(folder);
      return SafePaths.settingsDirectory(folder);
    } catch (IOException e) {
      LOG.warn("{} not accepted: {}", LogText.oneLine(what), LogText.oneLine(LogText.message(e)));
      return null;
    }
  }
}
