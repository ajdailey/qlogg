package io.github.ajdailey.qlogg.app.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/** The session file's lock between processes and within one JVM. */
class SessionLockTest {
  private static final long BOUND_SECONDS = 60;

  @TempDir Path temp;

  private SettingsLocation location() {
    return new SettingsLocation(SettingsMode.EXPLICIT, temp);
  }

  /** Starts a {@link SessionLockMain} on {@link #temp}; null when the JVM path is unknown. */
  private Process child() throws IOException {
    String java = ProcessHandle.current().info().command().orElse(null);
    if (java == null) {
      return null;
    }
    return new ProcessBuilder(
            java,
            "--enable-native-access=ALL-UNNAMED",
            "-cp",
            System.getProperty("java.class.path"),
            SessionLockMain.class.getName(),
            temp.toString())
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start();
  }

  @Test
  void aChildHoldingTheLockKeepsItFromThisProcessUntilItEnds() throws Exception {
    Process child = child();
    if (child == null) {
      return;
    }
    try (BufferedReader out =
        new BufferedReader(new InputStreamReader(child.getInputStream(), StandardCharsets.UTF_8))) {
      assertEquals(SessionLockMain.HOLDING, out.readLine());
      assertNull(SessionLock.acquire(location()));
    } finally {
      child.destroyForcibly();
      assertTrue(child.waitFor(BOUND_SECONDS, TimeUnit.SECONDS));
    }
    // Windows releases a killed process's locks shortly after it ends.
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND_SECONDS);
    SessionLock lock = SessionLock.acquire(location());
    while (lock == null && System.nanoTime() < deadline) {
      lock = SessionLock.acquire(location());
    }
    assertNotNull(lock);
    lock.close();
  }

  @Test
  void aChildIsRefusedWhileThisProcessHoldsTheLock() throws Exception {
    try (SessionLock lock = SessionLock.acquire(location())) {
      assertNotNull(lock);
      Process child = child();
      if (child == null) {
        return;
      }
      try (BufferedReader out =
          new BufferedReader(
              new InputStreamReader(child.getInputStream(), StandardCharsets.UTF_8))) {
        assertEquals(SessionLockMain.BUSY, out.readLine());
      } finally {
        child.destroyForcibly();
        assertTrue(child.waitFor(BOUND_SECONDS, TimeUnit.SECONDS));
      }
    }
  }

  @Test
  void aSecondAcquireInTheJvmIsNullUntilClose() throws Exception {
    SessionLock first = SessionLock.acquire(location());
    assertNotNull(first);
    assertNull(SessionLock.acquire(location()));
    first.close();
    first.close();
    try (SessionLock second = SessionLock.acquire(location())) {
      assertNotNull(second);
    }
  }

  @Test
  void theHeldFileIsRefusedAsALogFile() throws Exception {
    final Path file = temp.resolve(SessionLock.FILE);
    try (SessionLock lock = SessionLock.acquire(location())) {
      assertNotNull(lock);
      final SafePaths.HeldLock held = SafePaths.HeldLock.both(null, lock.heldLock());
      IOException refused =
          assertThrows(
              IOException.class,
              new Executable() {
                @Override
                public void execute() throws IOException {
                  SafePaths.logPath(file, held);
                }
              });
      assertEquals(UiText.SESSION_LOCK_REFUSED.text(), refused.getMessage());
    }
  }

  @Test
  void aPerUserDirectoryIsCreatedFirst() throws Exception {
    Path directory = temp.resolve("missing").resolve("qlogg");
    Files.createDirectories(directory.getParent());
    try (SessionLock lock =
        SessionLock.acquire(new SettingsLocation(SettingsMode.PER_USER, directory))) {
      assertNotNull(lock);
      assertTrue(Files.exists(directory.resolve(SessionLock.FILE)));
    }
  }

  @Test
  void aMissingExplicitDirectoryFails() {
    final Path directory = temp.resolve("missing");
    assertThrows(
        IOException.class,
        new Executable() {
          @Override
          public void execute() throws IOException {
            SessionLock.acquire(new SettingsLocation(SettingsMode.EXPLICIT, directory));
          }
        });
  }
}
