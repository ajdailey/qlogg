package io.github.ajdailey.qlogg.app.config;

import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.core.io.ProcessLock;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/**
 * The {@link ProcessLock} on {@value #FILE}: an instance that finds it held neither restores nor
 * writes {@value SessionStore#FILE} and does not write the window placement in {@code qlogg.conf}.
 * The OS releases it when the process dies. The log path checks reject the file through {@link
 * #heldLock}.
 */
public final class SessionLock implements AutoCloseable {
  /** The file name in the settings directory. */
  public static final String FILE = "qlogg_session.lock";

  /** How long {@link #acquire} waits out a holder. */
  public static final Duration WAIT = Duration.ofSeconds(1);

  private static final long POLL_MILLIS = 50;

  private final ProcessLock lock;
  private final SafePaths.HeldLock heldLock;

  private SessionLock(ProcessLock lock, SafePaths.HeldLock heldLock) {
    this.lock = lock;
    this.heldLock = heldLock;
  }

  /**
   * Takes the lock, polling for up to {@link #WAIT}. Blocking.
   *
   * @param location the settings directory, created first in per-user mode
   * @return the lock, or null when another holder kept it for the whole wait or the thread was
   *     interrupted
   * @throws IOException when the file cannot be created or locked
   */
  public static SessionLock acquire(SettingsLocation location) throws IOException {
    Path dir = location.directory();
    if (location.mode() == SettingsMode.PER_USER && !Files.isDirectory(dir)) {
      SafePaths.settingsDirectory(dir);
    }
    Path file = SafePaths.child(dir, FILE);
    long deadline = System.nanoTime() + WAIT.toNanos();
    while (true) {
      ProcessLock taken = ProcessLock.tryAcquire(file);
      if (taken != null) {
        try {
          return new SessionLock(
              taken, SafePaths.HeldLock.of(file, UiText.SESSION_LOCK_REFUSED.text()));
        } catch (IOException e) {
          taken.close();
          throw e;
        }
      }
      if (System.nanoTime() >= deadline) {
        return null;
      }
      try {
        Thread.sleep(POLL_MILLIS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return null;
      }
    }
  }

  /**
   * Returns the lock file for the log path checks, which reject it under any name.
   *
   * @return the held lock
   */
  public SafePaths.HeldLock heldLock() {
    return heldLock;
  }

  /**
   * Releases the lock; a second call does nothing. Callable from any thread.
   *
   * @throws IOException when the release fails
   */
  @Override
  public void close() throws IOException {
    lock.close();
  }
}
