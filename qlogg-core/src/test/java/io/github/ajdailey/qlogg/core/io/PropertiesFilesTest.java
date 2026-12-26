package io.github.ajdailey.qlogg.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PropertiesFilesTest {
  @TempDir Path temp;

  @Test
  void readsAPropertiesFile() throws IOException {
    Path file = Files.writeString(temp.resolve("qlogg.conf"), "\ufeffversion=1\n");
    assertEquals("1", PropertiesFiles.read(file, 1024).getProperty("version"));
  }

  /** Regression: a FIFO named {@code qlogg.conf} blocked the launch in the open. */
  @Test
  void aFifoIsRefusedWithoutBlocking() throws Exception {
    assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX");
    final Path fifo = temp.resolve("qlogg.conf");
    Process mkfifo;
    try {
      mkfifo = new ProcessBuilder("mkfifo", fifo.toString()).inheritIO().start();
    } catch (IOException e) {
      assumeTrue(false, "no mkfifo");
      return;
    }
    assumeTrue(mkfifo.waitFor() == 0 && Files.exists(fifo), "mkfifo failed");
    ExecutorService worker = Executors.newSingleThreadExecutor();
    try {
      Future<String> read =
          worker.submit(
              new Callable<String>() {
                @Override
                public String call() {
                  try {
                    Properties properties = PropertiesFiles.read(fifo, 1024);
                    return "read " + properties;
                  } catch (IOException e) {
                    return e.getMessage();
                  }
                }
              });
      try {
        assertEquals(fifo + " is not a regular file", read.get(30, TimeUnit.SECONDS));
      } catch (TimeoutException e) {
        try (OutputStream release = Files.newOutputStream(fifo)) {
          release.flush();
        }
        throw new AssertionError("the read blocked on the FIFO", e);
      }
    } finally {
      worker.shutdownNow();
    }
  }
}
