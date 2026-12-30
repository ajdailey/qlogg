package io.github.ajdailey.qlogg.app.ipc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import java.io.IOException;
import java.nio.channels.SocketChannel;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/** A failed accept is tried again, and a stop or an interrupt ends the pause before that. */
class AcceptRetryTest {
  /** Longer than any test run, so a pause that is not ended hangs the test. */
  private static final Duration LONG = Duration.ofDays(1);

  @TempDir Path temp;

  private final AtomicInteger accepts = new AtomicInteger();

  @Test
  void aHandoffIsTakenAfterFailedAccepts() throws Exception {
    final List<Throwable> failures = new CopyOnWriteArrayList<Throwable>();
    final List<List<FileRequest>> received = new CopyOnWriteArrayList<List<FileRequest>>();
    final Workers workers =
        new Workers(
            2,
            new Thread.UncaughtExceptionHandler() {
              @Override
              public void uncaughtException(Thread thread, Throwable error) {
                failures.add(error);
              }
            });
    try (InstanceServer server = InstanceServer.claim(temp)) {
      assertNotNull(server);
      server.deliverTo(
          new InstanceServer.Receiver() {
            @Override
            public boolean deliver(List<FileRequest> files, boolean follow) {
              received.add(files);
              return true;
            }
          });
      final AcceptRetry.Acceptor listener = server.listener();
      final AcceptRetry.Acceptor failing =
          new AcceptRetry.Acceptor() {
            @Override
            public SocketChannel next() throws IOException {
              if (accepts.incrementAndGet() <= 3) {
                throw new IOException("Too many open files");
              }
              return listener.next();
            }
          };
      assertTrue(
          workers.tryStart(
              Workers.Kind.IPC,
              new Runnable() {
                @Override
                public void run() {
                  server.accept(workers, failing);
                }
              }));
      List<FileRequest> launch = List.of(new FileRequest(temp.resolve("a.log"), 0));
      InstanceClient.handOff(temp, launch, false);
      assertEquals(List.of(launch), received);
    } finally {
      assertTrue(workers.close(Workers.CLOSE_BOUND));
    }
    assertTrue(failures.isEmpty(), failures.toString());
  }

  @Test
  void aStopEndsThePause() throws Exception {
    final AcceptRetry retry = new AcceptRetry(LONG);
    assertNull(
        retry.next(
            new AcceptRetry.Acceptor() {
              @Override
              public SocketChannel next() throws IOException {
                accepts.incrementAndGet();
                retry.stop();
                throw new IOException("mock failure");
              }
            }));
    assertEquals(1, accepts.get());
  }

  @Test
  void closingTheServerStopsTheRetry() throws Exception {
    final InstanceServer server = InstanceServer.claim(temp);
    assertNotNull(server);
    AcceptRetry.Acceptor closing =
        new AcceptRetry.Acceptor() {
          @Override
          public SocketChannel next() throws IOException {
            accepts.incrementAndGet();
            server.close();
            throw new IOException("mock failure");
          }
        };
    server.accept(null, closing);
    assertEquals(1, accepts.get());
  }

  @Test
  void anInterruptEndsThePause() {
    final AcceptRetry retry = new AcceptRetry(LONG);
    assertThrows(
        InterruptedException.class,
        new Executable() {
          @Override
          public void execute() throws Throwable {
            retry.next(
                new AcceptRetry.Acceptor() {
                  @Override
                  public SocketChannel next() throws IOException {
                    accepts.incrementAndGet();
                    Thread.currentThread().interrupt();
                    throw new IOException("mock failure");
                  }
                });
          }
        });
    assertEquals(1, accepts.get());
  }
}
