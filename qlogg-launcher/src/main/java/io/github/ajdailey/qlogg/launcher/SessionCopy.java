package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.app.config.Session;
import io.github.ajdailey.qlogg.app.config.SessionStore;
import io.github.ajdailey.qlogg.core.io.AtomicFiles;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.io.SettingsLinks;
import io.github.ajdailey.qlogg.core.text.LogText;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Copies of the session that a start after an internal error skips, since that start's quit saves
 * its own tabs over it: {@code <settings>/logs/session-<time>-<pid>.conf}, owner-only, named as
 * {@link CrashLog} names its files. Each start has its own copy, so a second error does not replace
 * the first one's. Blocking; no SWT.
 */
final class SessionCopy {
  /** Copies kept in the logs folder. */
  static final int KEEP = 10;

  private static final Logger LOG = LoggerFactory.getLogger(SessionCopy.class);

  private static final Pattern NAME =
      Pattern.compile("session-[0-9]{8}T[0-9]{9}Z-[0-9]{1,18}\\.conf");

  private SessionCopy() {}

  /**
   * What {@link #keep} did.
   *
   * @param copy the copy, or null when there is none
   * @param failed true when a session with tabs could not be copied; the caller must not save over
   *     it
   */
  record Result(Path copy, boolean failed) {
    static final Result NONE = new Result(null, false);
  }

  /**
   * Copies the saved session when it has tabs, then deletes the copies past the newest {@link
   * #KEEP}. A failure logs one WARN.
   *
   * @param settings the settings directory
   * @param sessions the session store in it
   * @param time the start's time
   * @param pid the process id
   * @return the copy, or why there is none
   */
  static Result keep(Path settings, SessionStore sessions, Instant time, long pid) {
    boolean tabs = false;
    for (Session window : sessions.loadWindows()) {
      tabs |= !window.tabs().isEmpty();
    }
    if (!tabs) {
      return Result.NONE;
    }
    try (InputStream in = SettingsLinks.open(SafePaths.child(settings, SessionStore.FILE))) {
      byte[] content = in.readNBytes(SessionStore.MAX_BYTES);
      Path folder = SafePaths.settingsDirectory(SafePaths.child(settings, FileLog.FOLDER));
      Path copy = SafePaths.child(folder, "session-" + CrashLog.stamp(time, pid) + ".conf");
      AtomicFiles.writeOwnerOnly(copy, content);
      CrashLog.prune(settings, NAME, KEEP, copy);
      return new Result(copy, false);
    } catch (IOException e) {
      LOG.warn("Cannot keep a copy of the session: {}", LogText.oneLine(LogText.message(e)));
      return new Result(null, true);
    }
  }
}
