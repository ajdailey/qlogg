package io.github.ajdailey.qlogg.app.ipc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.channels.SocketChannel;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/** More launches at once than {@link InstanceServer#MAX_UNPROVEN}, and a read's interrupt. */
class HandoffBurstTest {
  private static final int LAUNCHES = 100;

  @TempDir Path temp;

  private final List<Throwable> failures = new CopyOnWriteArrayList<Throwable>();

  /** Regression: each launch past the limit ended the oldest one still proving the token. */
  @Test
  void everyLaunchOfABurstIsTaken() throws Exception {
    final AtomicInteger received = new AtomicInteger();
    Workers workers =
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
              received.incrementAndGet();
              return true;
            }
          });
      List<Thread> launches = new ArrayList<Thread>();
      for (int i = 0; i < LAUNCHES; i++) {
        final List<FileRequest> launch = List.of(new FileRequest(temp.resolve(i + ".log"), 0));
        Thread thread =
            new Thread(
                new Runnable() {
                  @Override
                  public void run() {
                    try {
                      InstanceClient.handOff(temp, launch, false);
                    } catch (IOException e) {
                      failures.add(e);
                    }
                  }
                },
                "mock-launch-" + i);
        launches.add(thread);
        thread.start();
      }
      assertTrue(server.start(workers));
      for (Thread launch : launches) {
        launch.join();
      }
    } finally {
      assertTrue(workers.close(Workers.CLOSE_BOUND));
    }
    assertTrue(failures.isEmpty(), failures.size() + " failed: " + failures);
    assertEquals(LAUNCHES, received.get());
  }

  /** Regression: the wait spun until the deadline while the interrupt flag was set. */
  @Test
  void anInterruptEndsAReadAndStaysSet() throws Exception {
    InstanceServer server = InstanceServer.claim(temp);
    assertNotNull(server);
    try (server;
        SocketChannel silent =
            SocketChannel.open(
                new InetSocketAddress(
                    InetAddress.getLoopbackAddress(), Endpoint.read(temp).port()));
        LineChannel line =
            LineChannel.accepted(silent, System.nanoTime() + Duration.ofDays(1).toNanos())) {
      Thread.currentThread().interrupt();
      IOException e =
          assertThrows(
              IOException.class,
              new Executable() {
                @Override
                public void execute() throws Throwable {
                  line.readLine();
                }
              });
      assertTrue(Thread.interrupted());
      assertFalse(e.getMessage().isEmpty());
    } finally {
      Thread.interrupted();
    }
  }
}
