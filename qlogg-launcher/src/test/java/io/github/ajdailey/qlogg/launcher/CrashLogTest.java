package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CrashLogTest {
  @TempDir Path temp;

  @Test
  void theNameCarriesTheUtcTimeAndThePid() {
    assertEquals(
        "crash-20261219T142501123Z-42.log",
        CrashLog.fileName(Instant.parse("2026-12-19T14:25:01.123Z"), 42));
  }

  @Test
  void onlyACrashFileNameResolves() {
    String name = CrashLog.fileName(Instant.EPOCH, 7);
    assertEquals(temp.resolve(FileLog.FOLDER).resolve(name), CrashLog.resolve(temp, name));
    assertNull(CrashLog.resolve(temp, null));
    assertNull(CrashLog.resolve(temp, "qlogg.log"));
    assertNull(CrashLog.resolve(temp, "../" + name));
  }

  @Test
  void aLinkedLogsFolderTakesTheFileAndLosesNone() throws Exception {
    assumeTrue(File.separatorChar == '/', "symbolic links need privileges on Windows");
    Path target = Files.createDirectory(temp.resolve("target"));
    Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rwx------"));
    Files.createSymbolicLink(temp.resolve(FileLog.FOLDER), target);
    CrashLog log = new CrashLog(temp);
    Path first = log.write(new Error("mock error"), Instant.EPOCH, 7);
    for (int i = 1; i <= CrashLog.KEEP; i++) {
      log.write(new Error("mock error"), Instant.ofEpochSecond(i), 7);
    }
    assertTrue(Files.exists(first));
  }

  @Test
  void aWriteKeepsTheNewestCrashFiles() throws Exception {
    Path other =
        Files.writeString(
            Files.createDirectory(temp.resolve(FileLog.FOLDER)).resolve(FileLog.FILE), "mock");
    CrashLog log = new CrashLog(temp);
    Path first = null;
    Path last = null;
    for (int i = 0; i <= CrashLog.KEEP; i++) {
      Path written = log.write(new Error("mock error"), Instant.ofEpochSecond(i), 7);
      first = first == null ? written : first;
      last = written;
    }
    assertFalse(Files.exists(first));
    assertTrue(Files.exists(last));
    assertTrue(Files.exists(other));
    int count = 0;
    try (DirectoryStream<Path> files =
        Files.newDirectoryStream(temp.resolve(FileLog.FOLDER), "crash-*.log")) {
      for (Path file : files) {
        count++;
      }
    }
    assertEquals(CrashLog.KEEP, count);
  }
}
