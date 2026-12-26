package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.ipc.InstanceServer;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Launches as real processes: the lock's contract is between processes. */
class LauncherProcessTest {
  private static final long BOUND_SECONDS = 60;
  private static final String END = "end of output";
  private static final String PRIMARY = "PRIMARY";
  private static final String HANDED = "HANDED";
  private static final long LOG_WAIT_SECONDS = 10;

  @TempDir Path temp;

  /** One {@link LaunchMain}. */
  private static final class Child {
    private final Process process;
    private final BufferedWriter in;
    private final BlockingQueue<String> lines = new LinkedBlockingQueue<String>();
    private final List<String> log = Collections.synchronizedList(new ArrayList<String>());
    private final CountDownLatch logEnded = new CountDownLatch(1);

    Child(Path directory, Workers workers, String... mode) throws IOException {
      List<String> command = new ArrayList<String>();
      command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
      command.add("-XX:TieredStopAtLevel=1");
      command.add("--enable-native-access=ALL-UNNAMED");
      command.add("-Djava.util.logging.config.file=" + logConfiguration());
      command.add("-cp");
      command.add(System.getProperty("java.class.path"));
      command.add(LaunchMain.class.getName());
      command.add(directory.toString());
      command.addAll(List.of(mode));
      process = new ProcessBuilder(command).start();
      in =
          new BufferedWriter(
              new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
      workers.start(
          Workers.Kind.IPC,
          new Runnable() {
            @Override
            public void run() {
              readOutput();
            }
          });
      workers.start(
          Workers.Kind.IPC,
          new Runnable() {
            @Override
            public void run() {
              readLog();
            }
          });
    }

    private static String logConfiguration() throws IOException {
      try {
        return Path.of(
                LauncherProcessTest.class.getResource("/launch-main-logging.properties").toURI())
            .toString();
      } catch (URISyntaxException e) {
        throw new IOException(e);
      }
    }

    /** Keeps standard error, where the child's logging configuration writes. */
    private void readLog() {
      try (BufferedReader err =
          new BufferedReader(
              new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
        String line = err.readLine();
        while (line != null) {
          log.add(line);
          line = err.readLine();
        }
      } catch (IOException e) {
        log.add(e.toString());
      } finally {
        logEnded.countDown();
      }
    }

    /** Returns the log, waiting a bounded time for the child to end it. */
    List<String> log() throws InterruptedException {
      logEnded.await(LOG_WAIT_SECONDS, TimeUnit.SECONDS);
      synchronized (log) {
        return new ArrayList<String>(log);
      }
    }

    private void readOutput() {
      try (BufferedReader out =
          new BufferedReader(
              new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
        String line = out.readLine();
        while (line != null) {
          lines.add(line);
          line = out.readLine();
        }
      } catch (IOException e) {
        lines.add(e.toString());
      }
      lines.add(END);
    }

    void send(String line) throws IOException {
      in.write(line);
      in.newLine();
      in.flush();
    }

    /** Returns the first line starting with {@code prefix}, without it; logs are skipped. */
    String await(String prefix) throws InterruptedException {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND_SECONDS);
      while (true) {
        String line = lines.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
        if (line == null || END.equals(line)) {
          return "missing: " + prefix;
        }
        if (line.startsWith(prefix)) {
          return line.substring(prefix.length());
        }
      }
    }

    void end() throws InterruptedException {
      process.destroyForcibly();
      assertTrue(process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS));
    }
  }

  /**
   * The primary closes once every launch has failed its claim and one request is in delivery, so
   * the launches fail their handoffs together.
   */
  @Test
  void sixteenLaunchesOfAnEndingPrimaryLeaveOnePrimaryAndTheRestHanded() throws Exception {
    int launches = 16;
    List<Child> children = new ArrayList<Child>();
    final CountDownLatch delivering = new CountDownLatch(1);
    final CountDownLatch closed = new CountDownLatch(1);
    try (Workers workers = new Workers(1, new Launcher.FailureLogger())) {
      try {
        for (int i = 0; i < launches; i++) {
          children.add(new Child(temp, workers));
        }
        for (Child child : children) {
          assertEquals("", child.await(LaunchMain.READY));
        }
        try (InstanceServer ending = InstanceServer.claim(temp)) {
          assertNotNull(ending);
          assertTrue(ending.start(workers));
          ending.deliverTo(
              new InstanceServer.Receiver() {
                @Override
                public boolean deliver(List<FileRequest> files, boolean follow) {
                  delivering.countDown();
                  try {
                    closed.await(BOUND_SECONDS, TimeUnit.SECONDS);
                  } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                  }
                  return false;
                }
              });
          for (Child child : children) {
            child.send("");
          }
          awaitHanding(children);
          assertTrue(delivering.await(BOUND_SECONDS, TimeUnit.SECONDS));
          ending.close();
        } finally {
          closed.countDown();
        }
        assertOnePrimaryAndTheRestHanded(children);
      } finally {
        for (Child child : children) {
          child.end();
        }
      }
    }
  }

  /**
   * Connections held by a killed primary fail together; one launch claims, the rest hand over. The
   * kill follows every launch's failed claim and the first request at the primary.
   */
  @Test
  void sixteenLaunchesOfAKilledPrimaryLeaveOnePrimaryAndTheRestHanded() throws Exception {
    int launches = 16;
    List<Child> children = new ArrayList<Child>();
    try (Workers workers = new Workers(1, new Launcher.FailureLogger())) {
      Child holder = new Child(temp, workers, LaunchMain.HOLD);
      try {
        assertEquals("", holder.await(LaunchMain.HOLDING));
        for (int i = 0; i < launches; i++) {
          children.add(new Child(temp, workers));
        }
        for (Child child : children) {
          assertEquals("", child.await(LaunchMain.READY));
        }
        for (Child child : children) {
          child.send("");
        }
        awaitHanding(children);
        assertEquals("", holder.await(LaunchMain.HELD));
        holder.end();
        assertOnePrimaryAndTheRestHanded(children);
      } finally {
        holder.end();
        for (Child child : children) {
          child.end();
        }
      }
    }
  }

  /** Waits for each launch to fail its claim and start its handoff. */
  private static void awaitHanding(List<Child> children) throws InterruptedException {
    for (Child child : children) {
      assertEquals("", child.await(LaunchMain.HANDING));
    }
  }

  /** Reads each launch's outcome, then has the primary count what it received. */
  private static void assertOnePrimaryAndTheRestHanded(List<Child> children) throws Exception {
    List<String> outcomes = new ArrayList<String>();
    Child primary = null;
    for (Child child : children) {
      String outcome = child.await(LaunchMain.OUTCOME);
      outcomes.add(outcome);
      if (PRIMARY.equals(outcome)) {
        primary = child;
      }
    }
    String why = outcomes + aloneLogs(children, outcomes);
    assertEquals(1, Collections.frequency(outcomes, PRIMARY), why);
    assertEquals(children.size() - 1, Collections.frequency(outcomes, HANDED), why);
    primary.send("");
    assertEquals(String.valueOf(children.size() - 1), primary.await(LaunchMain.RECEIVED));
  }

  /** Returns the log of each launch that was neither PRIMARY nor HANDED; empty when none. */
  private static String aloneLogs(List<Child> children, List<String> outcomes)
      throws InterruptedException {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < children.size(); i++) {
      String outcome = outcomes.get(i);
      if (PRIMARY.equals(outcome) || HANDED.equals(outcome)) {
        continue;
      }
      text.append(System.lineSeparator()).append("launch ").append(i).append(' ').append(outcome);
      appendCollapsed(text, children.get(i).log());
    }
    return text.toString();
  }

  /** Appends log lines, folding a run of lines that differ only in their timestamp into one. */
  private static void appendCollapsed(StringBuilder text, List<String> log) {
    String previous = null;
    int repeats = 0;
    for (String line : log) {
      String message = line.substring(line.indexOf(' ') + 1);
      if (message.equals(previous)) {
        repeats++;
        continue;
      }
      appendRepeats(text, repeats);
      repeats = 0;
      previous = message;
      text.append(System.lineSeparator()).append("  ").append(line);
    }
    appendRepeats(text, repeats);
  }

  private static void appendRepeats(StringBuilder text, int repeats) {
    if (repeats > 0) {
      text.append(" (").append(repeats).append(" more)");
    }
  }

  /** A document on the lock file is refused, so the primary keeps its lock and endpoint. */
  @Test
  void aPrimaryAskedToOpenTheLockFileKeepsTheLock() throws Exception {
    assertRouteKeepsTheLock("tab");
  }

  @Test
  void aPrimaryAskedToImportFiltersFromTheLockFileKeepsTheLock() throws Exception {
    assertRouteKeepsTheLock("filterImport");
  }

  @Test
  void aPrimaryAskedToImportHighlightersFromTheLockFileKeepsTheLock() throws Exception {
    assertRouteKeepsTheLock("highlightImport");
  }

  /** A write replaces the name's file, and the lock stays on the old one. */
  @Test
  void aPrimaryAskedToExportOverTheLockFileKeepsTheLock() throws Exception {
    assertRouteKeepsTheLock("export");
  }

  /** In a group-writable portable folder, accepted with a warning, the endpoint decides. */
  @Test
  void aSecondLaunchHandsOffInAnAcceptedGroupWritableSettingsDirectory() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"));
    Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rwxrwxr-x"));
    try (Workers workers = new Workers(1, new Launcher.FailureLogger())) {
      Child primary = new Child(temp, workers, LaunchMain.ACCEPT);
      Child second = new Child(temp, workers, LaunchMain.ACCEPT);
      try {
        assertEquals("", primary.await(LaunchMain.READY));
        primary.send("");
        assertEquals(PRIMARY, primary.await(LaunchMain.OUTCOME));
        assertEquals("", second.await(LaunchMain.READY));
        second.send("");
        assertEquals(HANDED, second.await(LaunchMain.OUTCOME));
        primary.send("");
        assertEquals("1", primary.await(LaunchMain.RECEIVED));
      } finally {
        second.end();
        primary.end();
      }
    }
  }

  private void assertRouteKeepsTheLock(String route) throws Exception {
    try (Workers workers = new Workers(1, new Launcher.FailureLogger())) {
      Child primary = new Child(temp, workers);
      Child second = new Child(temp, workers);
      try {
        assertEquals("", primary.await(LaunchMain.READY));
        primary.send("");
        assertEquals(PRIMARY, primary.await(LaunchMain.OUTCOME));
        primary.send(LaunchMain.ROUTE + route);
        assertEquals(route, primary.await(LaunchMain.DONE));
        assertEquals("", second.await(LaunchMain.READY));
        second.send("");
        assertEquals(HANDED, second.await(LaunchMain.OUTCOME));
        primary.send("");
        assertEquals("1", primary.await(LaunchMain.RECEIVED));
      } finally {
        second.end();
        primary.end();
      }
    }
  }
}
