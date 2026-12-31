package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.cli.LogLevel;
import io.github.ajdailey.qlogg.core.testkit.Poll;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongPredicate;
import java.util.logging.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The debug log file: location, level, roll-over, detach and the write-failure path. */
class FileLogTest {
  private static final Duration BOUND = Duration.ofSeconds(10);
  private static final Logger LOG = LoggerFactory.getLogger(FileLogTest.class);

  @TempDir Path temp;

  private FileLog log;

  @AfterEach
  void detach() {
    if (log != null) {
      log.detach();
    }
    LogConfigurator.endHold();
    LogConfigurator.setLevel(LogLevel.WARN);
  }

  private static List<String> names(Path directory) throws IOException {
    List<String> names = new ArrayList<String>();
    try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
      for (Path entry : entries) {
        names.add(entry.getFileName().toString());
      }
    }
    Collections.sort(names);
    return names;
  }

  private boolean fileContains(final Path file, final String text) throws InterruptedException {
    return Poll.until(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            try {
              return Files.exists(file)
                  && Files.readString(file, StandardCharsets.UTF_8).contains(text);
            } catch (IOException e) {
              return false;
            }
          }
        },
        BOUND);
  }

  @Test
  void writesDebugLinesToLogsInTheSettingsDirectory() throws Exception {
    LogConfigurator.setLevel(LogLevel.WARN);
    assertEquals(Level.INFO, LogConfigurator.level());
    log = new FileLog(temp);
    assertEquals(temp.resolve("logs"), log.directory());
    log.attach();
    assertTrue(log.attached());
    assertEquals(Level.FINE, LogConfigurator.level());
    LOG.debug("mock debug line");
    Path file = temp.resolve("logs").resolve("qlogg.log");
    assertTrue(fileContains(file, "mock debug line"));
    if (temp.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      assertEquals(
          "rwx------",
          PosixFilePermissions.toString(Files.getPosixFilePermissions(temp.resolve("logs"))));
    }
    log.detach();
    assertFalse(log.attached());
    assertEquals(Level.INFO, LogConfigurator.level());
    LOG.info("after detach");
    assertFalse(Files.readString(file, StandardCharsets.UTF_8).contains("after detach"));
    assertEquals(List.of("qlogg.log"), names(temp.resolve("logs")));
  }

  @Test
  void recordsHeldBeforeTheAttachAreWrittenFirstAndEndingTheHoldRestoresTheLevel()
      throws Exception {
    LogConfigurator.setLevel(LogLevel.WARN);
    LogConfigurator.holdForFile();
    assertEquals(Level.FINE, LogConfigurator.level());
    LOG.debug("mock held line");
    log = new FileLog(temp);
    log.attach();
    LOG.debug("mock attached line");
    LogConfigurator.endHold();
    assertEquals(Level.FINE, LogConfigurator.level());
    Path file = temp.resolve("logs").resolve("qlogg.log");
    assertTrue(fileContains(file, "mock attached line"));
    String text = Files.readString(file, StandardCharsets.UTF_8);
    assertEquals(text.indexOf("mock held line"), text.lastIndexOf("mock held line"), text);
    assertTrue(text.indexOf("mock held line") < text.indexOf("mock attached line"), text);
    log.detach();
    assertEquals(Level.INFO, LogConfigurator.level());
  }

  @Test
  void endingAHoldWithoutAFileDiscardsItsRecords() throws Exception {
    LogConfigurator.setLevel(LogLevel.WARN);
    LogConfigurator.holdForFile();
    LOG.debug("mock discarded line");
    LogConfigurator.endHold();
    assertEquals(Level.INFO, LogConfigurator.level());
    log = new FileLog(temp);
    log.attach();
    LOG.debug("mock later line");
    Path file = temp.resolve("logs").resolve("qlogg.log");
    assertTrue(fileContains(file, "mock later line"));
    assertFalse(Files.readString(file, StandardCharsets.UTF_8).contains("mock discarded line"));
  }

  // Log file per secondary instance.

  @Test
  void aProcessWithoutTheHandoffLockWritesItsOwnFile() throws Exception {
    assertEquals("qlogg.log", FileLog.fileName(true, 4242));
    assertEquals("qlogg-4242.log", FileLog.fileName(false, 4242));
    log = new FileLog(temp, FileLog.fileName(false, 4242));
    log.attach();
    LOG.debug("mock secondary line");
    assertTrue(fileContains(temp.resolve("logs").resolve("qlogg-4242.log"), "mock secondary line"));
    assertFalse(Files.exists(temp.resolve("logs").resolve("qlogg.log")));
  }

  @Test
  void traceFromTheCommandLineStaysFinerThanTheFile() throws Exception {
    LogConfigurator.setLevel(LogLevel.TRACE);
    log = new FileLog(temp);
    log.attach();
    assertEquals(Level.FINEST, LogConfigurator.level());
  }

  @Test
  void theFileRollsToItsDotOneAtTheSize() throws Exception {
    log = new FileLog(temp, FileLog.FILE, 2048);
    log.attach();
    for (int i = 0; i < 40; i++) {
      LOG.debug("mock roll line {}", i);
    }
    log.detach();
    Path logs = temp.resolve("logs");
    assertEquals(List.of("qlogg.log", "qlogg.log.1"), names(logs));
    assertTrue(Files.size(logs.resolve("qlogg.log")) <= 2048);
    assertTrue(Files.size(logs.resolve("qlogg.log.1")) <= 2048);
    assertTrue(
        Files.readString(logs.resolve("qlogg.log"), StandardCharsets.UTF_8)
            .contains("mock roll line 39"));
  }

  @Test
  void aFailedRollKeepsWritingTheFileAndWarnsOnce() throws Exception {
    // A non-empty directory where the roll moves the file makes the move fail on every OS.
    Path blocker = Files.createDirectories(temp.resolve("logs").resolve("qlogg.log.1"));
    Files.writeString(blocker.resolve("keep.txt"), "mock\n");
    long mark = LogConfigurator.RECENT.appended();
    log = new FileLog(temp, FileLog.FILE, 512);
    log.attach();
    for (int i = 0; i < 20; i++) {
      LOG.debug("mock line past the failed roll {}", i);
    }
    assertTrue(log.attached());
    Path file = temp.resolve("logs").resolve("qlogg.log");
    assertTrue(Files.size(file) > 512);
    assertTrue(fileContains(file, "mock line past the failed roll 19"));
    assertEquals(1, rollWarnings(mark));
  }

  /** Counts the failed-roll warnings in the recent lines appended after {@code mark}. */
  private static int rollWarnings(long mark) {
    int warnings = 0;
    for (String line : LogConfigurator.RECENT.linesSince(mark)) {
      if (line.contains(" WARN ") && line.contains("Debug log file not rolled over")) {
        warnings++;
      }
    }
    return warnings;
  }

  @Test
  void aFailedRollIsTriedAgainOnlyOnceTheFileGrowsByTheSize() throws Exception {
    // A non-empty directory where the roll moves the file makes the move fail on every OS.
    Path logs = Files.createDirectories(temp.resolve("logs"));
    Path blocker = Files.createDirectories(logs.resolve("qlogg.log.1"));
    Files.writeString(blocker.resolve("keep.txt"), "mock\n");
    log = new FileLog(temp, FileLog.FILE, 4096);
    log.attach();
    Path file = logs.resolve("qlogg.log");
    for (int i = 0; i < 400 && Files.size(file) <= 4096; i++) {
      LOG.debug("mock line up to the failed roll {}", i);
    }
    assertTrue(Files.size(file) > 4096);
    Files.delete(blocker.resolve("keep.txt"));
    Files.delete(blocker);
    LOG.debug("mock line after the blocker is gone");
    assertFalse(Files.exists(blocker), "the move was tried again before the file grew");
    for (int i = 0; i < 400 && !Files.exists(blocker); i++) {
      LOG.debug("mock line up to the next roll {}", i);
    }
    assertTrue(Files.isRegularFile(blocker));
    assertTrue(Files.size(file) <= 4096);
  }

  @Test
  void aFailedReopenDetachesTheFile() throws Exception {
    // A non-empty directory where the roll moves the file makes the move fail on every OS; a
    // read-only log file then makes the reopen fail.
    Path blocker = Files.createDirectories(temp.resolve("logs").resolve("qlogg.log.1"));
    Files.writeString(blocker.resolve("keep.txt"), "mock\n");
    long mark = LogConfigurator.RECENT.appended();
    log = new FileLog(temp, FileLog.FILE, 512);
    log.attach();
    LOG.debug("mock first line");
    Path file = temp.resolve("logs").resolve("qlogg.log");
    if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("r--------"));
    } else {
      Files.setAttribute(file, "dos:readonly", Boolean.TRUE);
    }
    try {
      assumeFalse(Files.isWritable(file), "the file stays writable, as for root");
      for (int i = 0; i < 20 && log.attached(); i++) {
        LOG.debug("mock line before the failed reopen {}", i);
      }
      assertFalse(log.attached());
      assertNull(LogConfigurator.file().target(), "file handler still attached");
      assertEquals(Level.INFO, LogConfigurator.level());
      boolean reported = false;
      for (String line : LogConfigurator.RECENT.linesSince(mark)) {
        reported |=
            line.contains(" ERROR ") && line.contains("Debug log file closed after a write");
      }
      assertTrue(reported);
    } finally {
      if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
      } else {
        Files.setAttribute(file, "dos:readonly", Boolean.FALSE);
      }
    }
  }

  /** Makes a FIFO, or skips where there is none. */
  private static void fifo(Path fifo) throws Exception {
    assumeTrue(fifo.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX");
    try {
      Process mkfifo = new ProcessBuilder("mkfifo", fifo.toString()).inheritIO().start();
      assumeTrue(mkfifo.waitFor() == 0, "mkfifo failed");
    } catch (IOException e) {
      assumeTrue(false, "no mkfifo");
    }
  }

  /**
   * Runs a task on its own thread; an open that blocks on {@code fifo} fails the test and is
   * released by a reader.
   */
  private static void runWithoutBlocking(Callable<Void> task, Path fifo) throws Exception {
    FutureTask<Void> run = new FutureTask<Void>(task);
    Thread thread = new Thread(run, "mock-log-writer");
    thread.start();
    try {
      run.get(BOUND.toSeconds(), TimeUnit.SECONDS);
    } finally {
      if (!run.isDone()) {
        Files.newInputStream(fifo).close();
      }
      thread.join();
    }
  }

  @Test
  void aFifoAtTheFilesNameFailsTheAttachWithoutBlocking() throws Exception {
    final Path file = Files.createDirectories(temp.resolve("logs")).resolve("qlogg.log");
    fifo(file);
    log = new FileLog(temp);
    ExecutionException failed =
        assertThrows(
            ExecutionException.class,
            new Executable() {
              @Override
              public void execute() throws Throwable {
                runWithoutBlocking(
                    new Callable<Void>() {
                      @Override
                      public Void call() throws IOException {
                        log.attach();
                        return null;
                      }
                    },
                    file);
              }
            });
    // The handler opens the folder's real path; the macOS temp folder is under a link.
    Path real = file.getParent().toRealPath().resolve(file.getFileName());
    assertEquals(real + " is not a regular file", failed.getCause().getMessage());
    assertFalse(log.attached());
  }

  /**
   * The roll cannot move the file, since a non-empty directory has the {@code .1} name, and its
   * reopen then meets a FIFO.
   */
  @Test
  void aFifoAtTheFilesNameAtARollDetachesTheFile() throws Exception {
    Path blocker = Files.createDirectories(temp.resolve("logs").resolve("qlogg.log.1"));
    Files.writeString(blocker.resolve("keep.txt"), "mock\n");
    long mark = LogConfigurator.RECENT.appended();
    log = new FileLog(temp, FileLog.FILE, 512);
    log.attach();
    LOG.debug("mock first line");
    final Path file = temp.resolve("logs").resolve("qlogg.log");
    Files.delete(file);
    fifo(file);
    runWithoutBlocking(
        new Callable<Void>() {
          @Override
          public Void call() {
            for (int i = 0; i < 20 && log.attached(); i++) {
              LOG.debug("mock line before the failed reopen {}", i);
            }
            return null;
          }
        },
        file);
    assertFalse(log.attached());
    boolean reported = false;
    for (String line : LogConfigurator.RECENT.linesSince(mark)) {
      reported |= line.contains(" ERROR ") && line.contains("is not a regular file");
    }
    assertTrue(reported);
  }

  /** Creates a file in the logs folder modified at the given time. */
  private Path logFile(String name, Instant modified) throws IOException {
    Path file = Files.writeString(temp.resolve("logs").resolve(name), "mock line\n");
    Files.setLastModifiedTime(file, FileTime.from(modified));
    return file;
  }

  @Test
  void pruneDeletesOnlyOldPerProcessFilesOfEndedProcesses() throws Exception {
    Files.createDirectories(temp.resolve("logs"));
    Instant now = Instant.parse("2026-11-02T12:00:00Z");
    Instant old = now.minus(FileLog.PRUNE_AGE).minusSeconds(60);
    Instant young = now.minus(FileLog.PRUNE_AGE).plusSeconds(60);
    Path ended = logFile("qlogg-101.log", old);
    Path recent = logFile("qlogg-102.log", young);
    Path live = logFile("qlogg-103.log", old);
    Path primary = logFile("qlogg.log", old);
    Path rolled = logFile("qlogg-101.log.1", old);
    Path liveRolled = logFile("qlogg-103.log.1", old);
    Path rolledTwice = logFile("qlogg-101.log.2", old);
    Path other = logFile("qlogg-mock.log", old);
    Path text = logFile("notes.txt", old);
    Path folder = Files.createDirectory(temp.resolve("logs").resolve("qlogg-104.log"));
    Files.setLastModifiedTime(folder, FileTime.from(old));
    log = new FileLog(temp, FileLog.fileName(true, 1));
    LongPredicate running =
        new LongPredicate() {
          @Override
          public boolean test(long pid) {
            return pid == 103;
          }
        };
    assertEquals(2, log.prune(now, running));
    assertFalse(Files.exists(ended));
    assertFalse(Files.exists(rolled));
    for (Path kept : List.of(recent, live, liveRolled, rolledTwice, primary, other, text, folder)) {
      assertTrue(Files.exists(kept), kept.toString());
    }
    assertEquals(0, log.prune(now, running));
  }

  /** Another account can put the link into a settings folder it can write. */
  @Test
  void pruneDeletesNothingThroughALinkedLogsFolder() throws Exception {
    assumeTrue(File.separatorChar == '/', "symbolic links need privileges on Windows");
    Path target = Files.createDirectory(temp.resolve("target"));
    Path old = Files.writeString(target.resolve("qlogg-101.log"), "mock");
    Files.setLastModifiedTime(old, FileTime.from(Instant.EPOCH));
    Files.createSymbolicLink(temp.resolve("logs"), target);
    log = new FileLog(temp);
    LongPredicate none =
        new LongPredicate() {
          @Override
          public boolean test(long pid) {
            return false;
          }
        };
    assertEquals(0, log.prune(Instant.now(), none));
    assertTrue(Files.exists(old));
    Files.delete(temp.resolve("logs"));
    Files.move(target, temp.resolve("logs"));
    assertEquals(1, log.prune(Instant.now(), none));
  }

  @Test
  void pruneWithoutTheLogsFolderDeletesNothing() throws Exception {
    log = new FileLog(temp);
    assertEquals(0, log.prune(Instant.now(), FileLog::running));
    assertFalse(Files.exists(temp.resolve("logs")));
    assertTrue(FileLog.running(ProcessHandle.current().pid()));
  }

  @Test
  void onlyAProcessThatCanBeQloggCountsAsRunning() {
    assertFalse(FileLog.qloggCommand(Optional.of("C:\\Windows\\System32\\svchost.exe")));
    assertFalse(FileLog.qloggCommand(Optional.of("/usr/sbin/sshd")));
    assertFalse(FileLog.qloggCommand(Optional.of("/opt/qlogg-tools/javac")));
    assertTrue(FileLog.qloggCommand(Optional.<String>empty()));
    assertTrue(FileLog.qloggCommand(Optional.of("/usr/lib/jvm/bin/java")));
    assertTrue(
        FileLog.qloggCommand(Optional.of("C:\\Program Files\\QLogg\\runtime\\bin\\JavaW.EXE")));
    assertTrue(FileLog.qloggCommand(Optional.of("C:\\Program Files\\QLogg\\qlogg.exe")));
    assertTrue(FileLog.qloggCommand(Optional.of("/Applications/QLogg.app/Contents/MacOS/QLogg")));
  }
}
