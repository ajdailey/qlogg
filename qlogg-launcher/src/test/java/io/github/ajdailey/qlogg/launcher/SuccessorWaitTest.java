package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.cli.StartupRequest;
import io.github.ajdailey.qlogg.app.ipc.InstanceClient;
import io.github.ajdailey.qlogg.app.ipc.InstanceServer;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingSupplier;
import org.junit.jupiter.api.io.TempDir;

/**
 * The wait for a successor after a failed handoff: its bounds, a claim that throws, and an endpoint
 * replaced inside a poll.
 */
class SuccessorWaitTest {
  private static final long WAIT_SECONDS = 30;

  @TempDir Path temp;

  private static Launcher launcher() {
    PrintStream none = new PrintStream(OutputStream.nullOutputStream());
    return new Launcher(none, none);
  }

  private static StartupRequest handoff(Path file) {
    return LauncherTest.handoff(file);
  }

  /**
   * A claim that throws after a failed handoff is tried again at the next poll. The endpoint is a
   * non-empty directory, so the claim's delete fails, as a Windows sharing violation does; the
   * directory goes once the launch has logged the failed claim.
   */
  @Test
  void aClaimThatThrowsAfterAFailedHandoffIsTriedAgain() throws Exception {
    final Path endpoint = temp.resolve("instance.endpoint");
    final CountDownLatch refused = new CountDownLatch(1);
    final CountDownLatch claimFailed = new CountDownLatch(1);
    try (Workers workers = new Workers(1, new Launcher.FailureLogger());
        LogWatch watch =
            new LogWatch(Launcher.class, "No claim after the failed handoff", claimFailed)) {
      final InstanceServer ending = InstanceServer.claim(temp);
      assertNotNull(ending);
      assertTrue(ending.start(workers));
      ending.deliverTo(
          new InstanceServer.Receiver() {
            @Override
            public boolean deliver(List<FileRequest> files, boolean follow) {
              try {
                Files.delete(endpoint);
                Files.createDirectories(endpoint.resolve("held"));
              } catch (IOException e) {
                throw new UncheckedIOException(e);
              }
              refused.countDown();
              return false;
            }
          });
      workers.start(
          Workers.Kind.IPC,
          new Runnable() {
            @Override
            public void run() {
              try {
                await(refused);
                ending.close();
                await(claimFailed);
                Files.delete(endpoint.resolve("held"));
                Files.delete(endpoint);
              } catch (IOException e) {
                throw new UncheckedIOException(e);
              }
            }
          });
      Launcher launcher = launcher();
      assertEquals(
          Launcher.Handoff.PRIMARY, launcher.handOff(temp, handoff(temp.resolve("a.log"))));
      launcher.primary().close();
    }
  }

  /**
   * With no endpoint published, the launch waits past the failed endpoint's bound for the
   * successor. The primary deletes its endpoint while it refuses, and closes once the launch has
   * read no endpoint.
   */
  @Test
  void aMissingEndpointIsWaitedForPastTheFailedEndpointsBound() throws Exception {
    final CountDownLatch missing = new CountDownLatch(1);
    try (Workers workers = new Workers(1, new Launcher.FailureLogger());
        LogWatch watch = new LogWatch(InstanceClient.class, "No endpoint to read", missing)) {
      final InstanceServer ending = refusing(workers, true);
      workers.start(
          Workers.Kind.IPC,
          new Runnable() {
            @Override
            public void run() {
              await(missing);
              ending.close();
            }
          });
      Launcher launcher = launcher().withSuccessorWait(Duration.ZERO, Duration.ofMinutes(1));
      assertEquals(
          Launcher.Handoff.PRIMARY, launcher.handOff(temp, handoff(temp.resolve("a.log"))));
      launcher.primary().close();
    }
  }

  /** With no endpoint published and the lock held, the launch runs alone at the longest wait. */
  @Test
  void aMissingEndpointBehindAHeldLockRunsAloneAtTheSuccessorBound() throws Exception {
    try (Workers workers = new Workers(1, new Launcher.FailureLogger());
        InstanceServer ending = refusing(workers, true)) {
      Launcher launcher = launcher().withSuccessorWait(Duration.ZERO, Duration.ZERO);
      assertEquals(Launcher.Handoff.ALONE, launcher.handOff(temp, handoff(temp.resolve("a.log"))));
    }
  }

  /**
   * A refusing primary whose endpoint stays published sends the launch alone at the published
   * bound, without the longest wait, once two polls read the same.
   */
  @Test
  void aStillPublishedEndpointRunsAloneAtThePublishedBound() throws Exception {
    final AtomicInteger polls = new AtomicInteger();
    try (Workers workers = new Workers(1, new Launcher.FailureLogger());
        InstanceServer ending = refusing(workers, false)) {
      final Launcher launcher =
          launcher()
              .withSuccessorWait(Duration.ZERO, Duration.ofHours(1))
              .withBetweenEndpointReads(
                  new Runnable() {
                    @Override
                    public void run() {
                      polls.incrementAndGet();
                    }
                  });
      Launcher.Handoff outcome =
          assertTimeoutPreemptively(
              Duration.ofSeconds(30),
              new ThrowingSupplier<Launcher.Handoff>() {
                @Override
                public Launcher.Handoff get() {
                  return launcher.handOff(temp, handoff(temp.resolve("a.log")));
                }
              });
      assertEquals(Launcher.Handoff.ALONE, outcome);
      assertEquals(2, polls.get());
    }
  }

  /**
   * A successor that replaces the failed endpoint between the two reads of a poll gets the launch:
   * that poll reads the failed endpoint, then a file present, and the next poll reads the new
   * endpoint. The published bound is zero, so a poll that ended the wait would send it alone.
   */
  @Test
  void anEndpointReplacedInsideAPollIsHandedTo() throws Exception {
    final CountDownLatch delivered = new CountDownLatch(1);
    final AtomicReference<InstanceServer> successor = new AtomicReference<InstanceServer>();
    try (final Workers workers = new Workers(1, new Launcher.FailureLogger())) {
      final InstanceServer ending = refusing(workers, false);
      try {
        Launcher launcher =
            launcher()
                .withSuccessorWait(Duration.ZERO, Duration.ofHours(1))
                .withBetweenEndpointReads(
                    new Runnable() {
                      @Override
                      public void run() {
                        if (successor.get() == null) {
                          successor.set(succeed(ending, workers, delivered));
                        }
                      }
                    });
        assertEquals(
            Launcher.Handoff.HANDED, launcher.handOff(temp, handoff(temp.resolve("a.log"))));
        await(delivered);
      } finally {
        ending.close();
        if (successor.get() != null) {
          successor.get().close();
        }
      }
    }
  }

  /** Closes a primary and claims its successor, which takes every handoff. */
  private InstanceServer succeed(
      InstanceServer ending, Workers workers, final CountDownLatch delivered) {
    ending.close();
    try {
      InstanceServer next = InstanceServer.claim(temp);
      assertNotNull(next);
      assertTrue(next.start(workers));
      next.deliverTo(
          new InstanceServer.Receiver() {
            @Override
            public boolean deliver(List<FileRequest> files, boolean follow) {
              delivered.countDown();
              return true;
            }
          });
      return next;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Claims the lock and refuses every handoff, deleting the endpoint first when asked. */
  private InstanceServer refusing(Workers workers, final boolean deleteEndpoint)
      throws IOException {
    InstanceServer server = InstanceServer.claim(temp);
    assertNotNull(server);
    assertTrue(server.start(workers));
    server.deliverTo(
        new InstanceServer.Receiver() {
          @Override
          public boolean deliver(List<FileRequest> files, boolean follow) {
            if (deleteEndpoint) {
              try {
                Files.deleteIfExists(temp.resolve("instance.endpoint"));
              } catch (IOException e) {
                throw new UncheckedIOException(e);
              }
            }
            return false;
          }
        });
    return server;
  }

  private static void await(CountDownLatch latch) {
    try {
      assertTrue(latch.await(WAIT_SECONDS, TimeUnit.SECONDS));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** Counts a latch down at each debug record of a logger whose message starts with a prefix. */
  private static final class LogWatch extends Handler implements AutoCloseable {
    private final Logger logger;
    private final Level level;
    private final String prefix;
    private final CountDownLatch seen;

    LogWatch(Class<?> source, String prefix, CountDownLatch seen) {
      this.logger = Logger.getLogger(source.getName());
      this.level = logger.getLevel();
      this.prefix = prefix;
      this.seen = seen;
      logger.setLevel(Level.FINE);
      logger.addHandler(this);
    }

    @Override
    public void publish(LogRecord record) {
      if (record.getMessage() != null && record.getMessage().startsWith(prefix)) {
        seen.countDown();
      }
    }

    @Override
    public void flush() {}

    @Override
    public void close() {
      logger.removeHandler(this);
      logger.setLevel(level);
    }
  }
}
