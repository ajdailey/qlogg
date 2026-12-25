package io.github.ajdailey.qlogg.app.ipc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.testkit.Poll;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/** The single-instance handoff over loopback, client and server in this JVM. */
class HandoffTest {
  private static final Duration BOUND = Duration.ofSeconds(20);
  private static final int LAUNCHES = 16;

  @TempDir Path temp;

  private final List<Throwable> failures = new CopyOnWriteArrayList<Throwable>();
  private final List<List<FileRequest>> received = new CopyOnWriteArrayList<List<FileRequest>>();
  private final List<Boolean> follows = new CopyOnWriteArrayList<Boolean>();
  private Workers workers;
  private InstanceServer server;

  @BeforeEach
  void setUp() {
    workers =
        new Workers(
            2,
            new Thread.UncaughtExceptionHandler() {
              @Override
              public void uncaughtException(Thread thread, Throwable error) {
                failures.add(error);
              }
            });
  }

  @AfterEach
  void tearDown() {
    if (server != null) {
      server.close();
    }
    assertTrue(workers.close(Workers.CLOSE_BOUND));
    assertTrue(failures.isEmpty(), failures.toString());
  }

  private void startPrimary() throws IOException {
    startPrimary(InstanceServer.claim(temp));
  }

  private void startPrimary(InstanceServer claimed) throws IOException {
    startWithoutWindow(claimed);
    openWindow();
  }

  /** A primary accepting handoffs whose first window has not opened. */
  private void startWithoutWindow(InstanceServer claimed) {
    server = claimed;
    assertNotNull(server);
    assertTrue(server.start(workers));
  }

  private void openWindow() {
    server.deliverTo(
        new InstanceServer.Receiver() {
          @Override
          public boolean deliver(List<FileRequest> files, boolean follow) {
            received.add(files);
            follows.add(follow);
            return true;
          }
        });
  }

  /** Runs one handoff of {@code name} on a worker; a failure lands in {@code errors}. */
  private void launch(String name, final List<Throwable> errors) {
    final List<FileRequest> sent = files(name);
    workers.start(
        Workers.Kind.IPC,
        new Runnable() {
          @Override
          public void run() {
            try {
              InstanceClient.handOff(temp, sent, false);
            } catch (IOException e) {
              errors.add(e);
            }
          }
        });
  }

  private void awaitHeld(final int count) throws InterruptedException {
    assertTrue(
        Poll.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return server.heldRequests() == count;
              }
            },
            BOUND));
  }

  private void awaitOutcomes(final int count, final List<Throwable> errors)
      throws InterruptedException {
    assertTrue(
        Poll.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return received.size() + errors.size() == count;
              }
            },
            BOUND));
  }

  private List<FileRequest> files(String... names) {
    List<FileRequest> files = new ArrayList<FileRequest>();
    for (int i = 0; i < names.length; i++) {
      files.add(new FileRequest(temp.resolve(names[i]).toAbsolutePath(), i * 10));
    }
    return files;
  }

  @Test
  void filesAndFollowReachThePrimary() throws Exception {
    startPrimary();
    List<FileRequest> sent = files("a.log", "b \u00e9 c.log");
    InstanceClient.handOff(temp, sent, true);
    assertEquals(List.of(sent), received);
    assertEquals(List.of(Boolean.TRUE), follows);
  }

  @Test
  void rotatedFilesReachThePrimaryAsRotated() throws Exception {
    startPrimary();
    List<FileRequest> sent = new ArrayList<FileRequest>();
    for (FileRequest file : files("a.log", "b.log")) {
      sent.add(new FileRequest(file.path(), file.line(), true));
    }
    InstanceClient.handOff(temp, sent, true);
    assertEquals(List.of(sent), received);
  }

  /**
   * A primary that predates rotated sets answers ERR to the {@code ROTATED} line; the client then
   * fails, which makes the launch open its own window.
   */
  @Test
  void aPrimaryWithoutRotatedSetsRefusesTheRotatedLine() throws Exception {
    final byte[] token = Protocol.secret();
    try (ServerSocketChannel old = ServerSocketChannel.open()) {
      old.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
      int port = ((InetSocketAddress) old.getLocalAddress()).getPort();
      new Endpoint(port, token).write(temp);
      final List<String> seen = new CopyOnWriteArrayList<String>();
      workers.start(
          Workers.Kind.IPC,
          new Runnable() {
            @Override
            public void run() {
              try (LineChannel line =
                  LineChannel.accepted(old.accept(), System.nanoTime() + BOUND.toNanos())) {
                byte[] nonceC = Protocol.decode(line.readLine().substring(Protocol.HELLO.length()));
                byte[] nonceS = Protocol.secret();
                line.writeLine(
                    Protocol.PROOF
                        + Protocol.encode(nonceS)
                        + " "
                        + Protocol.encode(Protocol.proof(token, "server", nonceC, nonceS)));
                line.readLine();
                seen.add(line.readLine());
                String next = line.readLine();
                seen.add(next);
                if (!next.startsWith(Protocol.OPEN) && !next.equals(Protocol.END)) {
                  while (!Protocol.END.equals(line.readLine())) {
                    // Skipped up to END, as the server does.
                  }
                  line.writeLine(Protocol.ERR);
                }
              } catch (IOException e) {
                seen.add("closed");
              }
            }
          });
      final List<FileRequest> sent = new ArrayList<FileRequest>();
      sent.add(new FileRequest(temp.resolve("a.log").toAbsolutePath(), 0, true));
      assertThrows(
          IOException.class,
          new Executable() {
            @Override
            public void execute() throws Throwable {
              InstanceClient.handOff(temp, sent, false);
            }
          });
      assertEquals(List.of(Protocol.FOLLOW + "0", Protocol.ROTATED), seen.subList(0, 2));
    }
  }

  @Test
  void aLaunchWithoutFilesStillHandsOff() throws Exception {
    startPrimary();
    InstanceClient.handOff(temp, List.of(), false);
    assertEquals(List.of(List.of()), received);
  }

  @Test
  void aWrongTokenIsRefusedAndNothingIsOpened() throws Exception {
    startPrimary();
    Endpoint real = Endpoint.read(temp);
    new Endpoint(real.port(), Protocol.secret()).write(temp);
    assertThrows(
        IOException.class,
        new Executable() {
          @Override
          public void execute() throws Throwable {
            InstanceClient.handOff(temp, files("a.log"), false);
          }
        });
    assertTrue(received.isEmpty());
  }

  @Test
  void aPeerWithoutTheTokenGetsNoReplyAndOpensNothing() throws Exception {
    startPrimary();
    Endpoint endpoint = Endpoint.read(temp);
    long deadline = System.nanoTime() + InstanceServer.EXCHANGE_BOUND.toNanos() * 2;
    try (LineChannel line = LineChannel.connect(endpoint.port(), Duration.ofSeconds(1), deadline)) {
      line.writeLine(Protocol.HELLO + Protocol.encode(Protocol.secret()));
      assertTrue(line.readLine().startsWith(Protocol.PROOF));
      line.writeLine(Protocol.AUTH + Protocol.encode(Protocol.secret()));
      assertThrows(
          IOException.class,
          new Executable() {
            @Override
            public void execute() throws Throwable {
              line.readLine();
            }
          });
    }
    assertTrue(received.isEmpty());
  }

  @Test
  void aListenerWithoutTheTokenReceivesNoFile() throws Exception {
    try (ServerSocketChannel fake = ServerSocketChannel.open()) {
      fake.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
      int port = ((InetSocketAddress) fake.getLocalAddress()).getPort();
      new Endpoint(port, Protocol.secret()).write(temp);
      final List<String> seen = new CopyOnWriteArrayList<String>();
      workers.start(
          Workers.Kind.IPC,
          new Runnable() {
            @Override
            public void run() {
              try (LineChannel line =
                  LineChannel.accepted(fake.accept(), System.nanoTime() + BOUND.toNanos())) {
                seen.add(line.readLine());
                line.writeLine(
                    Protocol.PROOF
                        + Protocol.encode(Protocol.secret())
                        + " "
                        + Protocol.encode(new byte[32]));
                while (true) {
                  seen.add(line.readLine());
                }
              } catch (IOException e) {
                seen.add("closed");
              }
            }
          });
      assertThrows(
          IOException.class,
          new Executable() {
            @Override
            public void execute() throws Throwable {
              InstanceClient.handOff(temp, files("secret.log"), false);
            }
          });
      assertTrue(
          Poll.until(
              new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                  return seen.contains("closed");
                }
              },
              BOUND));
      assertEquals(2, seen.size(), seen.toString());
      assertTrue(seen.get(0).startsWith(Protocol.HELLO));
    }
  }

  @Test
  void aStaleEndpointWithoutTheLockIsReplaced() throws Exception {
    int deadPort;
    try (ServerSocketChannel gone = ServerSocketChannel.open()) {
      gone.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
      deadPort = ((InetSocketAddress) gone.getLocalAddress()).getPort();
    }
    byte[] staleToken = Protocol.secret();
    new Endpoint(deadPort, staleToken).write(temp);
    startPrimary();
    // The new server may bind the freed port again, so the token shows the replacement.
    assertFalse(Arrays.equals(staleToken, Endpoint.read(temp).token()));
    InstanceClient.handOff(temp, files("a.log"), false);
    assertEquals(1, received.size());
  }

  @Test
  void aStaleEndpointBehindALiveLockFailsSoTheLaunchOpensItsOwnWindow() throws Exception {
    startPrimary();
    int deadPort;
    try (ServerSocketChannel gone = ServerSocketChannel.open()) {
      gone.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
      deadPort = ((InetSocketAddress) gone.getLocalAddress()).getPort();
    }
    new Endpoint(deadPort, Protocol.secret()).write(temp);
    assertNull(InstanceServer.claim(temp));
    HandoffFailedException failed =
        assertThrows(
            HandoffFailedException.class,
            new Executable() {
              @Override
              public void execute() throws Throwable {
                InstanceClient.handOff(temp, files("a.log"), false);
              }
            });
    assertEquals(InstanceClient.endpointId(temp), failed.endpointId());
    assertTrue(received.isEmpty());
  }

  @Test
  void aMissingEndpointIsWaitedForThenFails() throws Exception {
    startPrimary();
    Endpoint.delete(temp);
    long start = System.nanoTime();
    HandoffFailedException failed =
        assertThrows(
            HandoffFailedException.class,
            new Executable() {
              @Override
              public void execute() throws Throwable {
                InstanceClient.handOff(temp, files("a.log"), false);
              }
            });
    long waited = System.nanoTime() - start;
    assertNull(failed.endpointId());
    assertTrue(waited >= InstanceClient.ENDPOINT_WAIT.toNanos(), Long.toString(waited));
    assertTrue(waited < BOUND.toNanos(), Long.toString(waited));
  }

  @Test
  void sixteenLaunchesAllReachARunningPrimary() throws Exception {
    startPrimary();
    List<Throwable> errors = new CopyOnWriteArrayList<Throwable>();
    for (int i = 0; i < LAUNCHES; i++) {
      launch("launch" + i + ".log", errors);
    }
    awaitOutcomes(LAUNCHES, errors);
    assertTrue(errors.isEmpty(), errors.toString());
    assertEquals(LAUNCHES, received.size());
  }

  @Test
  void sixteenLaunchesWaitForTheFirstWindowThenAllArrive() throws Exception {
    startWithoutWindow(InstanceServer.claim(temp));
    List<Throwable> errors = new CopyOnWriteArrayList<Throwable>();
    for (int i = 0; i < LAUNCHES; i++) {
      launch("launch" + i + ".log", errors);
    }
    awaitHeld(InstanceServer.MAX_CONNECTIONS);
    assertTrue(received.isEmpty());
    openWindow();
    awaitOutcomes(LAUNCHES, errors);
    assertTrue(errors.isEmpty(), errors.toString());
    assertEquals(LAUNCHES, received.size());
    assertEquals(0, server.heldRequests());
  }

  @Test
  void heldFilesArriveInArrivalOrder() throws Exception {
    startWithoutWindow(InstanceServer.claim(temp));
    List<Throwable> errors = new CopyOnWriteArrayList<Throwable>();
    List<List<FileRequest>> expected = new ArrayList<List<FileRequest>>();
    for (int i = 0; i < InstanceServer.MAX_CONNECTIONS; i++) {
      launch("launch" + i + ".log", errors);
      expected.add(files("launch" + i + ".log"));
      awaitHeld(i + 1);
    }
    openWindow();
    awaitOutcomes(expected.size(), errors);
    assertTrue(errors.isEmpty(), errors.toString());
    assertEquals(expected, received);
  }

  @Test
  void aPrimaryQuittingBeforeItsWindowRefusesEveryLaunch() throws Exception {
    startWithoutWindow(InstanceServer.claim(temp));
    List<Throwable> errors = new CopyOnWriteArrayList<Throwable>();
    int launches = InstanceServer.MAX_CONNECTIONS + 2;
    for (int i = 0; i < launches; i++) {
      launch("launch" + i + ".log", errors);
    }
    awaitHeld(InstanceServer.MAX_CONNECTIONS);
    server.close();
    awaitOutcomes(launches, errors);
    assertEquals(launches, errors.size());
    assertTrue(received.isEmpty());
  }

  @Test
  void aWindowThatDoesNotOpenInTimeRefusesTheHeldFiles() throws Exception {
    startWithoutWindow(InstanceServer.claim(temp, Duration.ofMillis(200)));
    assertThrows(
        IOException.class,
        new Executable() {
          @Override
          public void execute() throws Throwable {
            InstanceClient.handOff(temp, files("late.log"), false);
          }
        });
    assertEquals(0, server.heldRequests());
    openWindow();
    assertTrue(received.isEmpty());
    InstanceClient.handOff(temp, files("after.log"), false);
    assertEquals(List.of(files("after.log")), received);
  }

  @Test
  void aPrimaryThatNeverAnswersEndsTheHandoff() throws Exception {
    try (ServerSocketChannel silent = ServerSocketChannel.open()) {
      silent.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
      int port = ((InetSocketAddress) silent.getLocalAddress()).getPort();
      new Endpoint(port, Protocol.secret()).write(temp);
      IOException failure =
          assertThrows(
              IOException.class,
              new Executable() {
                @Override
                public void execute() throws Throwable {
                  InstanceClient.handOff(temp, files("a.log"), false, Duration.ofMillis(200));
                }
              });
      assertEquals("Timed out", failure.getMessage());
    }
  }

  @Test
  void aPeerWithoutTheTokenIsNotHeld() throws Exception {
    startWithoutWindow(InstanceServer.claim(temp));
    Endpoint endpoint = Endpoint.read(temp);
    long deadline = System.nanoTime() + BOUND.toNanos();
    try (LineChannel line = LineChannel.connect(endpoint.port(), Duration.ofSeconds(1), deadline)) {
      line.writeLine(Protocol.HELLO + Protocol.encode(Protocol.secret()));
      assertTrue(line.readLine().startsWith(Protocol.PROOF));
      line.writeLine(Protocol.AUTH + Protocol.encode(Protocol.secret()));
      assertThrows(
          IOException.class,
          new Executable() {
            @Override
            public void execute() throws Throwable {
              line.readLine();
            }
          });
    }
    assertEquals(0, server.heldRequests());
  }

  @Test
  void theClientOutlastsTheHoldSoItReadsTheRefusal() {
    assertTrue(InstanceClient.EXCHANGE_BOUND.compareTo(InstanceServer.WINDOW_BOUND) > 0);
    assertTrue(InstanceClient.EXCHANGE_BOUND.compareTo(InstanceServer.EXCHANGE_BOUND) > 0);
  }

  /** Copies {@code from} to {@code to} until either ends, then closes both. */
  private static Runnable pump(final SocketChannel from, final SocketChannel to) {
    return new Runnable() {
      @Override
      public void run() {
        ByteBuffer buffer = ByteBuffer.allocate(4096);
        try {
          while (from.read(buffer) >= 0) {
            buffer.flip();
            while (buffer.hasRemaining()) {
              to.write(buffer);
            }
            buffer.clear();
          }
        } catch (IOException e) {
          // The other pump closed the channels.
        } finally {
          closeQuietly(from);
          closeQuietly(to);
        }
      }
    };
  }

  private static void closeQuietly(SocketChannel channel) {
    try {
      channel.close();
    } catch (IOException e) {
      // Closing a relay channel at the end of a test.
    }
  }

  /**
   * A first exchange the primary's side drops before END, here a relay that closes the connection
   * after HELLO, is tried once more and the primary takes the launch once.
   */
  @Test
  void anExchangeDroppedBeforeEndIsRetriedAndTakenOnce() throws Exception {
    startPrimary();
    final Endpoint real = Endpoint.read(temp);
    final List<String> seen = new CopyOnWriteArrayList<String>();
    try (ServerSocketChannel relay = ServerSocketChannel.open()) {
      relay.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
      int port = ((InetSocketAddress) relay.getLocalAddress()).getPort();
      new Endpoint(port, real.token()).write(temp);
      workers.start(
          Workers.Kind.IPC,
          new Runnable() {
            @Override
            public void run() {
              try {
                try (LineChannel first =
                    LineChannel.accepted(relay.accept(), System.nanoTime() + BOUND.toNanos())) {
                  seen.add(first.readLine());
                }
                SocketChannel launch = relay.accept();
                SocketChannel primary =
                    SocketChannel.open(
                        new InetSocketAddress(InetAddress.getLoopbackAddress(), real.port()));
                seen.add("relayed");
                workers.start(Workers.Kind.IPC, pump(primary, launch));
                pump(launch, primary).run();
              } catch (IOException e) {
                seen.add("relay failed: " + e.getMessage());
              }
            }
          });
      List<FileRequest> sent = files("retried.log");
      InstanceClient.handOff(temp, sent, false);
      assertEquals(2, seen.size(), seen.toString());
      assertTrue(seen.get(0).startsWith(Protocol.HELLO), seen.toString());
      assertEquals("relayed", seen.get(1));
      real.write(temp);
      List<FileRequest> marker = files("marker.log");
      InstanceClient.handOff(temp, marker, false);
      assertEquals(List.of(sent, marker), received);
    }
  }

  /** An exchange that fails after the client wrote END is not tried again. */
  @Test
  void anExchangeFailedAfterEndIsNotRetried() throws Exception {
    final byte[] token = Protocol.secret();
    final List<String> seen = new CopyOnWriteArrayList<String>();
    try (ServerSocketChannel fake = ServerSocketChannel.open()) {
      fake.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
      int port = ((InetSocketAddress) fake.getLocalAddress()).getPort();
      new Endpoint(port, token).write(temp);
      workers.start(
          Workers.Kind.IPC,
          new Runnable() {
            @Override
            public void run() {
              try (LineChannel line =
                  LineChannel.accepted(fake.accept(), System.nanoTime() + BOUND.toNanos())) {
                String hello = line.readLine();
                byte[] nonceC = Protocol.decode(hello.substring(Protocol.HELLO.length()));
                byte[] nonceS = Protocol.secret();
                line.writeLine(
                    Protocol.PROOF
                        + Protocol.encode(nonceS)
                        + " "
                        + Protocol.encode(Protocol.proof(token, "server", nonceC, nonceS)));
                String next = line.readLine();
                while (!Protocol.END.equals(next)) {
                  next = line.readLine();
                }
                seen.add(next);
              } catch (IOException e) {
                seen.add("fake failed: " + e.getMessage());
              }
            }
          });
      assertThrows(
          HandoffFailedException.class,
          new Executable() {
            @Override
            public void execute() throws Throwable {
              InstanceClient.handOff(temp, files("once.log"), false);
            }
          });
      assertEquals(List.of(Protocol.END), seen);
      // A retry connects before handOff returns, so its connection would wait in the backlog.
      fake.configureBlocking(false);
      assertNull(fake.accept());
    }
    assertTrue(received.isEmpty());
  }

  @Test
  void closeRemovesTheEndpointAndReleasesTheLock() throws Exception {
    startPrimary();
    assertTrue(Files.exists(temp.resolve(Endpoint.FILE)));
    server.close();
    server.close();
    assertFalse(Files.exists(temp.resolve(Endpoint.FILE)));
    server = InstanceServer.claim(temp);
    assertNotNull(server);
  }

  @Test
  void theEndpointIsOwnerOnly() throws Exception {
    startPrimary();
    Path endpoint = temp.resolve(Endpoint.FILE);
    if (endpoint.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      assertEquals(
          "rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(endpoint)));
    }
  }

  @Test
  void openLinesMustNameAbsolutePaths() {
    assertNull(
        InstanceServer.parseOpen(
            Protocol.encode("relative.log".getBytes(StandardCharsets.UTF_8)) + " 0"));
    assertNull(InstanceServer.parseOpen("not base64! 0"));
    assertNull(InstanceServer.parseOpen(Protocol.encode(new byte[] {(byte) 0xff, '/'}) + " 0"));
    Path absolute = temp.resolve("x.log").toAbsolutePath();
    assertEquals(
        new FileRequest(absolute, 7),
        InstanceServer.parseOpen(
            Protocol.encode(absolute.toString().getBytes(StandardCharsets.UTF_8)) + " 7"));
    assertNull(
        InstanceServer.parseOpen(
            Protocol.encode(absolute.toString().getBytes(StandardCharsets.UTF_8)) + " -1"));
  }

  /**
   * Another account that can write the settings directory cannot create an endpoint the user owns.
   */
  @Test
  void aGroupWritableSettingsDirectoryKeepsTheHandoff() throws Exception {
    if (!temp.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      return;
    }
    Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rwxrwxr-x"));
    startPrimary();
    List<FileRequest> sent = files("a.log");
    InstanceClient.handOff(temp, sent, false);
    assertEquals(List.of(sent), received);
  }

  /**
   * A primary killed with SIGKILL (or TerminateProcess) leaves its endpoint behind; the OS releases
   * its lock, so the next launch becomes the primary instead of handing off to a dead port.
   */
  @Test
  void aKilledPrimaryReleasesTheLock() throws Exception {
    String java = ProcessHandle.current().info().command().orElse(null);
    if (java == null) {
      return;
    }
    Process child =
        new ProcessBuilder(
                java,
                "--enable-native-access=ALL-UNNAMED",
                "-cp",
                System.getProperty("java.class.path"),
                ClaimMain.class.getName(),
                temp.toString())
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start();
    try (BufferedReader out =
        new BufferedReader(new InputStreamReader(child.getInputStream(), StandardCharsets.UTF_8))) {
      assertEquals(ClaimMain.READY, out.readLine());
      assertNull(InstanceServer.claim(temp));
      child.destroyForcibly();
      assertTrue(child.waitFor(BOUND.toSeconds(), TimeUnit.SECONDS));
    }
    assertTrue(Files.exists(temp.resolve(Endpoint.FILE)));
    // Windows releases a terminated process's locks shortly after the process ends.
    long deadline = System.nanoTime() + BOUND.toNanos();
    InstanceServer claimed = InstanceServer.claim(temp);
    while (claimed == null && System.nanoTime() < deadline) {
      Thread.sleep(50);
      claimed = InstanceServer.claim(temp);
    }
    startPrimary(claimed);
    InstanceClient.handOff(temp, files("after.log"), false);
    assertEquals(1, received.size());
  }
}
