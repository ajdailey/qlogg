package io.github.ajdailey.qlogg.app.config;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * Resolves the file and folder paths {@code qlogg.conf}, {@code qlogg_session.conf} and {@code
 * positions.conf} hold, and relativizes them for writing. The base is the installation directory
 * ({@link SettingsLocation#home}), or the settings directory in a run without one.
 *
 * <p>In {@link SettingsMode#PORTABLE} and {@link SettingsMode#EXPLICIT} mode {@link #write} gives a
 * path that is the base or under it, by the base's name as given or its real path, relative to the
 * base, {@code /} separated, {@code .} for the base itself; any other path, and every path in
 * {@link SettingsMode#PER_USER} mode, stays as given. {@link #read} resolves a relative value
 * against the base's real path in every mode, never the working directory; an absolute value is
 * only normalized, so a hand-edited {@code C:/logs/a.log} reads as {@code C:\logs\a.log} and
 * matches the path of an open tab; a value with a root but no drive, such as {@code \mock} on
 * Windows, stays as stored.
 *
 * <p>Only the text of a stored path is compared. DO NOT resolve its real path here: every stored
 * path passes at each start before the window and at each save, and one on a network share that
 * hangs would stop both. The base is the only path read, once. Thread-safe.
 */
public final class InstallPaths {
  private final Path base;
  private final boolean relativizes;
  private volatile Path realBase;

  /**
   * Creates the paths of a location; nothing is read until the first call.
   *
   * @param location the settings location
   */
  public InstallPaths(SettingsLocation location) {
    Path home = location.home() == null ? location.directory() : location.home();
    this.base = home.toAbsolutePath().normalize();
    this.relativizes = location.mode() != SettingsMode.PER_USER;
  }

  /**
   * Returns a stored value as an absolute path.
   *
   * @param stored the value; blank for none
   * @return a value without a root resolved against the base and normalized, an absolute value
   *     normalized, any other value unchanged
   */
  public String read(String stored) {
    if (stored.isBlank()) {
      return stored;
    }
    try {
      Path path = Path.of(stored);
      if (path.isAbsolute()) {
        return path.normalize().toString();
      }
      return path.getRoot() != null ? stored : realBase().resolve(path).normalize().toString();
    } catch (InvalidPathException e) {
      return stored;
    }
  }

  /**
   * Returns the value to store for a path.
   *
   * @param path an absolute path; empty for none
   * @return the path relative to the base where the mode allows and it is inside, else unchanged
   */
  public String write(String path) {
    if (!relativizes || path.isEmpty()) {
      return path;
    }
    Path given;
    try {
      given = Path.of(path);
    } catch (InvalidPathException e) {
      return path;
    }
    if (!given.isAbsolute()) {
      return path;
    }
    Path normal = given.normalize();
    Path inside;
    if (normal.startsWith(base)) {
      inside = base.relativize(normal);
    } else if (normal.startsWith(realBase())) {
      inside = realBase().relativize(normal);
    } else {
      return path;
    }
    StringBuilder text = new StringBuilder();
    for (Path name : inside) {
      if (text.length() > 0) {
        text.append('/');
      }
      text.append(name);
    }
    return text.length() == 0 ? "." : text.toString();
  }

  /**
   * Reports whether a stored value differs from the value {@link #write} gives for it, so a save
   * rewrites it.
   *
   * @param stored the value
   * @return false in {@link SettingsMode#PER_USER} mode
   */
  public boolean stale(String stored) {
    return relativizes && !write(read(stored)).equals(stored);
  }

  private Path realBase() {
    Path known = realBase;
    if (known != null) {
      return known;
    }
    try {
      known = base.toRealPath();
      realBase = known;
      return known;
    } catch (IOException e) {
      return base;
    }
  }
}
