package io.github.ajdailey.qlogg.app.config;

import java.io.IOException;
import java.nio.file.Path;

/**
 * A child process for {@code SessionLockTest}: takes the session lock, says so, and waits to die.
 */
public final class SessionLockMain {
  static final String HOLDING = "holding";
  static final String BUSY = "busy";

  private SessionLockMain() {}

  /**
   * Takes the lock in the given directory and blocks.
   *
   * @param args the settings directory
   * @throws IOException when the lock file fails
   * @throws InterruptedException never in practice; the test kills the process
   */
  public static void main(String[] args) throws IOException, InterruptedException {
    SessionLock lock =
        SessionLock.acquire(new SettingsLocation(SettingsMode.EXPLICIT, Path.of(args[0])));
    System.out.println(lock == null ? BUSY : HOLDING);
    System.out.flush();
    Thread.sleep(Long.MAX_VALUE);
  }
}
