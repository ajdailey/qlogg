package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.app.config.SessionStore;
import io.github.ajdailey.qlogg.core.io.AtomicFiles;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.io.SettingsLinks;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Copies of the session that a start after an internal error skips, since that start's quit saves
 * its own tabs over it: {@code <settings>/logs/session-<time>-<pid>.conf}, owner-only, named as
 * {@link CrashLog} names its files. Each start has its own copy, so a second error does not replace
 * the first one's. Blocking; no SWT.
 */
final class SessionCopy {
  /** Copies kept in the logs folder. */
  static final int KEEP = 10;

  private static final Pattern NAME =
      Pattern.compile("session-[0-9]{8}T[0-9]{9}Z-[0-9]{1,18}\\.conf");

  private SessionCopy() {}

  /**
   * Copies the saved session, then deletes the copies past the newest {@link #KEEP}.
   *
   * @param settings the settings directory
   * @param time the start's time
   * @param pid the process id
   * @return the copy, or null when no session is saved
   * @throws IOException when the session cannot be read or the copy cannot be written
   */
  static Path keep(Path settings, Instant time, long pid) throws IOException {
    try (InputStream in = SettingsLinks.open(SafePaths.child(settings, SessionStore.FILE))) {
      Path folder = SafePaths.settingsDirectory(SafePaths.child(settings, FileLog.FOLDER));
      Path copy = SafePaths.child(folder, "session-" + CrashLog.stamp(time, pid) + ".conf");
      AtomicFiles.writeOwnerOnly(copy, in.readAllBytes());
      CrashLog.prune(folder, NAME, KEEP);
      return copy;
    } catch (NoSuchFileException e) {
      return null;
    }
  }
}
