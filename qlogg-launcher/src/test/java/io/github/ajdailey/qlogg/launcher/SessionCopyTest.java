package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.config.SessionStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SessionCopyTest {
  @TempDir Path temp;

  @Test
  void aSecondErrorKeepsTheFirstOnesCopy() throws Exception {
    Path session = temp.resolve(SessionStore.FILE);
    Files.writeString(session, "mock=one");
    Path first = SessionCopy.keep(temp, Instant.parse("2026-12-19T14:25:01.123Z"), 42);
    assertEquals(
        temp.resolve(FileLog.FOLDER).resolve("session-20261219T142501123Z-42.conf"), first);
    Files.writeString(session, "mock=two");
    Path second = SessionCopy.keep(temp, Instant.parse("2026-12-19T14:26:01.123Z"), 43);
    assertEquals("mock=one", Files.readString(first));
    assertEquals("mock=two", Files.readString(second));
    assertEquals("mock=two", Files.readString(session));
  }

  @Test
  void noSessionMakesNoCopy() throws Exception {
    assertNull(SessionCopy.keep(temp, Instant.EPOCH, 7));
    assertFalse(Files.exists(temp.resolve(FileLog.FOLDER)));
  }

  @Test
  void theNewestCopiesStayAndCrashFilesAreNotCounted() throws Exception {
    Files.writeString(temp.resolve(SessionStore.FILE), "mock=one");
    Path crash = new CrashLog(temp).write(new Error("mock error"), Instant.EPOCH, 7);
    Path first = null;
    Path last = null;
    for (int i = 0; i <= SessionCopy.KEEP; i++) {
      last = SessionCopy.keep(temp, Instant.ofEpochSecond(i), 7);
      first = first == null ? last : first;
    }
    assertFalse(Files.exists(first));
    assertTrue(Files.exists(last));
    assertTrue(Files.exists(crash));
  }
}
