package io.github.ajdailey.qlogg.dist;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A started process whose merged output a reader thread queues line by line. {@link #seen} holds
 * every line the awaits consumed; an await that reports the end of output has consumed every line
 * the process wrote.
 */
final class ChildRun implements AutoCloseable {
  static final long BOUND_SECONDS = 60;

  final Process process;
  final List<String> seen = new ArrayList<String>();
  private final BlockingQueue<String> lines = new LinkedBlockingQueue<String>();
  private final Thread reader;
  private final long started = System.nanoTime();
  private boolean ended;

  ChildRun(List<String> command, Map<String, String> env, boolean clearEnv) throws IOException {
    ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
    if (clearEnv) {
      builder.environment().clear();
    }
    builder.environment().putAll(env);
    process = builder.start();
    final InputStream in = process.getInputStream();
    reader =
        new Thread(
            new Runnable() {
              @Override
              public void run() {
                try (BufferedReader r =
                    new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                  String line = r.readLine();
                  while (line != null) {
                    lines.add(line);
                    line = r.readLine();
                  }
                } catch (IOException e) {
                  lines.add("read failed: " + e);
                }
              }
            },
            "smoke-reader");
    reader.setDaemon(true);
    reader.start();
  }

  /**
   * Returns the first line matching the pattern, or null at the end of output or after the bound.
   */
  Matcher await(Pattern pattern) throws InterruptedException {
    return next(pattern);
  }

  /** Consumes output to its end; returns false if the bound passed first. */
  boolean awaitEnd() throws InterruptedException {
    next(null);
    return ended;
  }

  private Matcher next(Pattern pattern) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND_SECONDS);
    while (!ended && System.nanoTime() < deadline) {
      // Checked before the poll: once the reader has ended, every line it read is in the queue.
      boolean readerDone = !reader.isAlive();
      String line = lines.poll(readerDone ? 0 : 100, TimeUnit.MILLISECONDS);
      if (line == null) {
        ended = readerDone;
      } else {
        seen.add(line);
        if (pattern != null) {
          Matcher m = pattern.matcher(line);
          if (m.find()) {
            return m;
          }
        }
      }
    }
    return null;
  }

  /** The exit code or {@code running}, the time since the start and {@link #seen}. */
  String describe() {
    String exit = process.isAlive() ? "running" : Integer.toString(process.exitValue());
    long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    return "exit " + exit + " at " + millis + " ms, output " + seen;
  }

  /**
   * Destroys the process's descendants, then the process. On macOS the bootstrap relaunches a child
   * JVM, which outlives a parent destroyed alone.
   */
  @Override
  public void close() throws InterruptedException {
    List<ProcessHandle> descendants = new ArrayList<ProcessHandle>();
    Iterator<ProcessHandle> found = process.descendants().iterator();
    while (found.hasNext()) {
      descendants.add(found.next());
    }
    for (ProcessHandle descendant : descendants) {
      descendant.destroy();
    }
    process.destroy();
    if (!process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS)) {
      process.destroyForcibly();
      process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS);
    }
    for (ProcessHandle descendant : descendants) {
      try {
        descendant.onExit().get(BOUND_SECONDS, TimeUnit.SECONDS);
      } catch (ExecutionException | TimeoutException e) {
        descendant.destroyForcibly();
      }
    }
  }
}
