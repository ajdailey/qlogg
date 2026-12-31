package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.config.Session;
import io.github.ajdailey.qlogg.app.config.SessionStore;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SessionCopyTest {
  @TempDir Path temp;

  private SessionStore sessions() {
    return new SessionStore(new SettingsLocation(SettingsMode.EXPLICIT, temp));
  }

  private String save(String... names) throws Exception {
    Session.Tab[] tabs = new Session.Tab[names.length];
    for (int i = 0; i < names.length; i++) {
      tabs[i] = new Session.Tab(temp.resolve(names[i]).toString(), "", false, new long[0]);
    }
    assertTrue(sessions().save(new Session(List.of(tabs), 0)));
    return Files.readString(temp.resolve(SessionStore.FILE));
  }

  private SessionCopy.Result keep(Instant time, long pid) {
    return SessionCopy.keep(temp, sessions(), time, pid);
  }

  @Test
  void aSecondErrorKeepsTheFirstOnesCopy() throws Exception {
    String one = save("one.log");
    Path first = keep(Instant.parse("2026-12-19T14:25:01.123Z"), 42).copy();
    assertEquals(
        temp.resolve(FileLog.FOLDER).resolve("session-20261219T142501123Z-42.conf").toRealPath(),
        first.toRealPath());
    String two = save("two.log");
    Path second = keep(Instant.parse("2026-12-19T14:26:01.123Z"), 43).copy();
    assertEquals(one, Files.readString(first));
    assertEquals(two, Files.readString(second));
  }

  @Test
  void aSessionWithoutTabsTakesNoCopysPlace() throws Exception {
    assertEquals(SessionCopy.Result.NONE, keep(Instant.EPOCH, 7));
    save();
    assertEquals(SessionCopy.Result.NONE, keep(Instant.EPOCH, 7));
    assertFalse(Files.exists(temp.resolve(FileLog.FOLDER)));
  }

  @Test
  void aFolderThatCannotTakeTheCopyIsReported() throws Exception {
    save("one.log");
    Files.writeString(temp.resolve(FileLog.FOLDER), "mock file in the folder's place");
    SessionCopy.Result result = keep(Instant.EPOCH, 7);
    assertTrue(result.failed());
    assertNull(result.copy());
  }

  @Test
  void theNewestCopiesStayAndCrashFilesAreNotCounted() throws Exception {
    save("one.log");
    Path crash = new CrashLog(temp).write(new Error("mock error"), Instant.EPOCH, 7);
    Path first = keep(Instant.ofEpochSecond(100), 7).copy();
    Path last = first;
    for (int i = 1; i <= SessionCopy.KEEP; i++) {
      last = keep(Instant.ofEpochSecond(100 + i), 7).copy();
    }
    assertFalse(Files.exists(first));
    assertTrue(Files.exists(last));
    assertTrue(Files.exists(crash));
    // The clock set back: the copy just made sorts first and stays.
    assertTrue(Files.exists(keep(Instant.ofEpochSecond(1), 7).copy()));
  }
}
