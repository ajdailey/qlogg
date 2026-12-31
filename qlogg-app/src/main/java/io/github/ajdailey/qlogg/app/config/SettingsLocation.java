package io.github.ajdailey.qlogg.app.config;

import io.github.ajdailey.qlogg.core.util.os.EnvPaths;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Map;

/**
 * The settings directory and how it was chosen. In order of precedence: {@code --settings <dir>};
 * {@code <qlogg.home>} when it holds {@code portable.txt} or {@code qlogg.conf} (portable); on
 * Linux, {@code <qlogg.home>/bin} when either file sits beside the {@code bin/qlogg} script
 * (portable); the per-user directory: {@code $XDG_CONFIG_HOME/qlogg} (default {@code
 * ~/.config/qlogg}) on Linux, {@code %APPDATA%\QLogg} on Windows, {@code ~/Library/Application
 * Support/QLogg} on macOS.
 *
 * @param mode how the directory was chosen
 * @param directory the directory; a per-user directory may not exist yet
 * @param home the installation directory, {@code qlogg.home}; null outside a packaged run
 */
public record SettingsLocation(SettingsMode mode, Path directory, Path home) {
  /** The settings file, which also selects portable mode. */
  public static final String SETTINGS_FILE = "qlogg.conf";

  /** The portable-mode marker the portable archives and the portable install carry. */
  public static final String PORTABLE_MARKER = "portable.txt";

  /**
   * Creates a location outside a packaged run.
   *
   * @param mode how the directory was chosen
   * @param directory the directory
   */
  public SettingsLocation(SettingsMode mode, Path directory) {
    this(mode, directory, null);
  }

  /**
   * Resolves the location from this process's properties and environment.
   *
   * @param explicit the validated {@code --settings} directory, or null
   * @return the location
   */
  public static SettingsLocation fromSystem(Path explicit) {
    return resolve(
        explicit,
        System.getProperty("qlogg.home"),
        OsTraits.current(),
        System.getenv(),
        System.getProperty("user.home"));
  }

  /**
   * Resolves the location.
   *
   * @param explicit the validated {@code --settings} directory, or null
   * @param home the {@code qlogg.home} property, or null outside a packaged run
   * @param os the system
   * @param env the process environment
   * @param userHome the {@code user.home} property
   * @return the location
   */
  public static SettingsLocation resolve(
      Path explicit, String home, OsTraits os, Map<String, String> env, String userHome) {
    Path installed = EnvPaths.absolute(home);
    if (explicit != null) {
      return new SettingsLocation(SettingsMode.EXPLICIT, explicit, installed);
    }
    if (installed != null) {
      if (marks(installed)) {
        return new SettingsLocation(SettingsMode.PORTABLE, installed, installed);
      }
      Path launcher = os.launcherDirectory(installed);
      if (launcher != null && marks(launcher)) {
        return new SettingsLocation(SettingsMode.PORTABLE, launcher, installed);
      }
    }
    return new SettingsLocation(
        SettingsMode.PER_USER, os.userSettings(env, Path.of(userHome)), installed);
  }

  /** Reports whether {@code dir} holds either portable-mode marker as a regular file. */
  private static boolean marks(Path dir) {
    return Files.isRegularFile(dir.resolve(PORTABLE_MARKER))
        || Files.isRegularFile(dir.resolve(SETTINGS_FILE));
  }

  /**
   * Returns the user's home folder. {@code HOME} comes first: on Linux a {@code --settings} or
   * portable run points {@code user.home} at the settings directory.
   *
   * @return the folder
   */
  public static Path userHome() {
    String home = System.getenv("HOME");
    if (home != null && !home.isBlank()) {
      try {
        Path path = Path.of(home);
        if (path.isAbsolute()) {
          return path;
        }
      } catch (InvalidPathException e) {
        // Not a path of this platform, as a shell on Windows can set it.
      }
    }
    return Path.of(System.getProperty("user.home", "."));
  }
}
