package io.github.ajdailey.qlogg.app.ipc;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.io.ProcessLock;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.text.LogText;
import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The primary instance's side of the single-instance handoff. {@link #claim} takes a {@link
 * ProcessLock} on {@code instance.lock}, which the OS releases when the process dies, so a stale
 * {@code instance.endpoint} never decides liveness: the holder deletes any endpoint file, binds an
 * ephemeral port on the loopback address and writes the new endpoint with a fresh token. The
 * holder's {@link SafePaths#logPath} rejects the lock file, so no open, import or export replaces
 * it.
 *
 * <p>{@link #start} accepts on a {@code qlogg-ipc-} thread and serves each connection on its own. A
 * connection takes one of {@link #MAX_CONNECTIONS} slots once it authenticates; at most {@link
 * #MAX_UNPROVEN} more authenticate or wait for a slot. When those places are full, a new connection
 * waits for one, or takes the place of the oldest one that has not proved the token within {@link
 * ConnectionLimits#GRACE}. A failed accept is tried again after a pause ({@link AcceptRetry});
 * launches not yet accepted wait in the socket backlog of {@link #BACKLOG}. Authentication and the
 * request run within {@link #EXCHANGE_BOUND}, the wait for a slot not counted. A peer that fails
 * authentication gets no reply and no file is opened. Each path must be absolute; the {@link
 * Receiver} opens it like a command-line path; {@code ROTATED 1} before the first {@code OPEN}
 * marks every file {@link FileRequest#rotated}. A malformed request gets {@code ERR} once the rest
 * of it is read, up to {@code END}. A request is taken only once its {@code END} is read.
 *
 * <p>Until {@link #deliverTo} names the {@link Receiver}, each authenticated request stays on its
 * open connection, so at most {@link #MAX_CONNECTIONS} requests of {@link Protocol#MAX_OPEN} files
 * are held. {@code deliverTo} releases them in arrival order and each client then gets {@code OK}.
 * A request still held at {@link #close}, or {@link #WINDOW_BOUND} after {@link #claim}, gets
 * {@code ERR}.
 *
 * <p>{@link #close} stops accepting, deletes the endpoint, then releases the lock, in that order,
 * so a new primary never loses its own endpoint file. Close it before {@link Workers#close}, which
 * waits for the accept thread.
 */
public final class InstanceServer implements AutoCloseable {
  /** Receives the files of a handoff. */
  public interface Receiver {
    /**
     * Takes the files; called on a {@code qlogg-ipc-} thread.
     *
     * @param files absolute paths with their {@code +line:N}
     * @param follow {@code -f} of the launch that sent them
     * @return false when the instance is quitting and takes nothing
     */
    boolean deliver(List<FileRequest> files, boolean follow);
  }

  /** Most authenticated connections served at once. */
  public static final int MAX_CONNECTIONS = 4;

  /** Most connections authenticating or waiting for a slot at once. */
  public static final int MAX_UNPROVEN = 32;

  /** Connections the socket backlog keeps waiting to be accepted. */
  public static final int BACKLOG = 128;

  /**
   * Longest read of one client's authentication and request, from accept and without the wait for a
   * slot; shorter than {@link InstanceClient#EXCHANGE_BOUND}. It covers a launch or primary stalled
   * for seconds by paging.
   */
  public static final Duration EXCHANGE_BOUND = Duration.ofSeconds(20);

  /**
   * How long after {@link #claim} requests are held for {@link #deliverTo}; shorter than {@link
   * InstanceClient#EXCHANGE_BOUND}, so a client reads the {@code ERR} rather than timing out.
   */
  public static final Duration WINDOW_BOUND = Duration.ofSeconds(30);

  /** Most lines read after a refused line: the {@code OPEN} lines and {@code END}. */
  private static final int SKIPPED_LINES = Protocol.MAX_OPEN + 1;

  private static final Logger LOG = LoggerFactory.getLogger(InstanceServer.class);

  /** The receiver before {@link #deliverTo}. */
  private static final Receiver REFUSE =
      new Receiver() {
        @Override
        public boolean deliver(List<FileRequest> files, boolean follow) {
          return false;
        }
      };

  private final Path directory;
  private final ProcessLock lock;
  private final SafePaths.HeldLock heldLock;
  private final ServerSocketChannel server;
  private final byte[] token;
  private final long windowDeadline;
  private final AtomicBoolean closed = new AtomicBoolean();
  private final ConnectionLimits limits = new ConnectionLimits();
  private final RefusalLog refusals = new RefusalLog();
  private final AcceptRetry retry = new AcceptRetry(AcceptRetry.PAUSE);
  private final CountDownLatch released = new CountDownLatch(1);
  private final Queue<Held> held = new ConcurrentLinkedQueue<Held>();
  private final ReentrantLock delivering = new ReentrantLock();
  private volatile Receiver receiver = REFUSE;

  private InstanceServer(
      Path directory,
      ProcessLock lock,
      SafePaths.HeldLock heldLock,
      ServerSocketChannel server,
      byte[] token,
      long windowDeadline) {
    this.directory = directory;
    this.lock = lock;
    this.heldLock = heldLock;
    this.server = server;
    this.token = token;
    this.windowDeadline = windowDeadline;
  }

  /**
   * Returns the lock file this server holds, for {@code DocumentServices}: every log path check
   * rejects it under any name.
   *
   * @return the held lock; it outlasts {@link #close}, so a check after close still rejects the
   *     file
   */
  public SafePaths.HeldLock heldLock() {
    return heldLock;
  }

  /**
   * Becomes the primary instance for a settings directory when no live instance is.
   *
   * @param directory the settings directory
   * @return the server, bound, its endpoint written; null when a live instance holds the lock
   * @throws IOException when the lock file, the port or the endpoint file fails
   */
  public static InstanceServer claim(Path directory) throws IOException {
    return claim(directory, WINDOW_BOUND);
  }

  /**
   * Becomes the primary instance for a settings directory when no live instance is.
   *
   * @param directory the settings directory
   * @param windowBound how long requests are held for {@link #deliverTo}
   * @return the server, bound, its endpoint written; null when a live instance holds the lock
   * @throws IOException when the lock file, the port or the endpoint file fails
   */
  static InstanceServer claim(Path directory, Duration windowBound) throws IOException {
    ProcessLock lock = ProcessLock.tryAcquire(SafePaths.child(directory, Endpoint.LOCK));
    if (lock == null) {
      return null;
    }
    InstanceServer claimed = null;
    ServerSocketChannel server = null;
    try {
      Endpoint.delete(directory);
      server = ServerSocketChannel.open();
      server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), BACKLOG);
      int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
      byte[] token = Protocol.secret();
      new Endpoint(port, token).write(directory);
      long windowDeadline = System.nanoTime() + windowBound.toNanos();
      SafePaths.HeldLock held =
          SafePaths.HeldLock.of(
              SafePaths.child(directory, Endpoint.LOCK), UiText.INSTANCE_LOCK_REFUSED.text());
      claimed = new InstanceServer(directory, lock, held, server, token, windowDeadline);
      return claimed;
    } finally {
      if (claimed == null) {
        if (server != null) {
          server.close();
        }
        lock.close();
      }
    }
  }

  /**
   * Starts accepting handoffs; requests wait for {@link #deliverTo}.
   *
   * @param workers starts the {@code qlogg-ipc-} threads
   * @return false when the workers are closed
   */
  public boolean start(final Workers workers) {
    return workers.tryStart(
        Workers.Kind.IPC,
        new Runnable() {
          @Override
          public void run() {
            accept(workers, listener());
          }
        });
  }

  /**
   * Returns the source of this server's connections.
   *
   * @return the acceptor over the server socket
   */
  AcceptRetry.Acceptor listener() {
    return new AcceptRetry.Acceptor() {
      @Override
      public SocketChannel next() throws IOException {
        return server.accept();
      }
    };
  }

  /**
   * Names the receiver and releases the held requests to it. Does not block, so the UI thread may
   * call it.
   *
   * @param target takes the files, from now on
   */
  public void deliverTo(Receiver target) {
    receiver = target;
    released.countDown();
  }

  /**
   * Counts the requests waiting for {@link #deliverTo}.
   *
   * @return the count
   */
  int heldRequests() {
    return held.size();
  }

  /**
   * Returns the connection limits.
   *
   * @return the limits
   */
  ConnectionLimits limits() {
    return limits;
  }

  /**
   * Accepts connections until {@link #close} or an interrupt, which stays set. After a failed
   * accept it pauses and tries again.
   *
   * @param workers starts a {@code qlogg-ipc-} thread per connection
   * @param acceptor the source of the connections
   */
  void accept(Workers workers, AcceptRetry.Acceptor acceptor) {
    while (true) {
      final LineChannel line;
      final ConnectionLimits.Place place;
      try {
        line = retry.next(acceptor);
        if (line == null) {
          return;
        }
        place = admit(line);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        LOG.debug("Handoff listener interrupted");
        return;
      }
      boolean started =
          workers.tryStart(
              Workers.Kind.IPC,
              new Runnable() {
                @Override
                public void run() {
                  try {
                    serve(line, place);
                  } finally {
                    if (place.displaced()) {
                      refusals.displaced(System.nanoTime());
                    }
                    place.close();
                  }
                }
              });
      if (!started) {
        place.close();
        closeQuietly(line);
      }
    }
  }

  /** Gives a connection its place; an interrupt closes the connection. */
  private ConnectionLimits.Place admit(LineChannel line) throws InterruptedException {
    ConnectionLimits.Place place = null;
    try {
      place = limits.admit(line);
      return place;
    } finally {
      if (place == null) {
        closeQuietly(line);
      }
    }
  }

  private void serve(LineChannel accepted, ConnectionLimits.Place place) {
    long start = System.nanoTime();
    long deadline = start + EXCHANGE_BOUND.toNanos();
    try (LineChannel line = accepted) {
      line.extendDeadline(deadline);
      if (!authenticate(line)) {
        refusals.refused(System.nanoTime());
        return;
      }
      if (!place.prove()) {
        return;
      }
      long proven = System.nanoTime();
      boolean served = place.takeSlot(start + WINDOW_BOUND.toNanos()) && !closed.get();
      line.extendDeadline(deadline + System.nanoTime() - proven);
      List<FileRequest> files = new ArrayList<FileRequest>();
      Request request = served ? readRequest(line, files) : null;
      if (request == null) {
        skipToEnd(line);
      }
      boolean taken = request != null && hand(files, request.follow());
      line.extendDeadline(System.nanoTime() + EXCHANGE_BOUND.toNanos());
      line.writeLine(taken ? Protocol.OK : Protocol.ERR);
      if (!served) {
        LOG.info("Handoff refused: no free slot, or the instance is quitting");
      } else if (request == null) {
        LOG.warn("Handoff refused: malformed request");
      } else if (LOG.isInfoEnabled()) {
        LOG.info("Handoff of {} files {}", files.size(), taken ? "taken" : "refused");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      LOG.debug("Handoff interrupted while waiting for a slot");
    } catch (IOException e) {
      LOG.debug("Handoff connection ended: {}", LogText.oneLine(e.getMessage()));
    }
  }

  /**
   * Reads and discards lines up to {@code END}, at most {@link #SKIPPED_LINES}, so the {@code ERR}
   * that follows is not lost: closing a socket with unread bytes resets the connection, and on
   * Windows the reset discards a reply the client has not read. The deadline or a {@link
   * LineChannel} bound ends the skip early.
   */
  private static void skipToEnd(LineChannel line) {
    try {
      int skipped = 0;
      while (skipped < SKIPPED_LINES && !Protocol.END.equals(line.readLine())) {
        skipped++;
      }
    } catch (IOException e) {
      LOG.debug("Refused request ended: {}", LogText.oneLine(e.getMessage()));
    }
  }

  /** A request in arrival order; {@link #taken} is guarded by {@link #delivering}. */
  private static final class Held {
    private final List<FileRequest> files;
    private final boolean follow;
    private boolean taken;

    private Held(List<FileRequest> files, boolean follow) {
      this.files = files;
      this.follow = follow;
    }
  }

  /**
   * Queues a request, waits for {@link #deliverTo}, then delivers everything queued, in order. An
   * interrupt ends the wait as the window's end does and stays set.
   *
   * @param files the requested files
   * @param follow {@code -f} of the launch that sent them
   * @return true when the receiver took the files
   */
  boolean hand(List<FileRequest> files, boolean follow) {
    Held request = new Held(files, follow);
    held.add(request);
    boolean open = false;
    try {
      open = released.await(windowDeadline - System.nanoTime(), TimeUnit.NANOSECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      LOG.debug("Held handoff interrupted");
    }
    // A request already polled is in a delivery; the lock in deliverHeld waits for its outcome.
    if ((!open || closed.get()) && held.remove(request)) {
      return false;
    }
    deliverHeld();
    return request.taken;
  }

  private void deliverHeld() {
    delivering.lock();
    try {
      Held next = held.poll();
      while (next != null) {
        next.taken = !closed.get() && receiver.deliver(next.files, next.follow);
        next = held.poll();
      }
    } finally {
      delivering.unlock();
    }
  }

  /** Runs HELLO, PROOF and AUTH; false when the peer's proof is wrong. */
  private boolean authenticate(LineChannel line) throws IOException {
    String hello = line.readLine();
    if (!hello.startsWith(Protocol.HELLO)) {
      return false;
    }
    byte[] nonceC = Protocol.decode(hello.substring(Protocol.HELLO.length()));
    if (nonceC.length != Protocol.SECRET_BYTES) {
      return false;
    }
    byte[] nonceS = Protocol.secret();
    line.writeLine(
        Protocol.PROOF
            + Protocol.encode(nonceS)
            + " "
            + Protocol.encode(Protocol.proof(token, "server", nonceC, nonceS)));
    String auth = line.readLine();
    return auth.startsWith(Protocol.AUTH)
        && Protocol.matches(
            Protocol.proof(token, "client", nonceS, nonceC),
            Protocol.decode(auth.substring(Protocol.AUTH.length())));
  }

  /** A well-formed request's {@code FOLLOW} flag. */
  private record Request(boolean follow) {}

  /**
   * Reads FOLLOW, the OPEN lines and END.
   *
   * @return the request, or null when a line is malformed
   */
  private static Request readRequest(LineChannel line, List<FileRequest> files) throws IOException {
    String follow = line.readLine();
    if (!follow.equals(Protocol.FOLLOW + "0") && !follow.equals(Protocol.FOLLOW + "1")) {
      return null;
    }
    boolean rotated = false;
    while (true) {
      String next = line.readLine();
      if (next.equals(Protocol.ROTATED) && !rotated && files.isEmpty()) {
        rotated = true;
        continue;
      }
      if (next.equals(Protocol.END)) {
        return new Request(follow.endsWith("1"));
      }
      if (!next.startsWith(Protocol.OPEN) || files.size() == Protocol.MAX_OPEN) {
        return null;
      }
      FileRequest request = parseOpen(next.substring(Protocol.OPEN.length()));
      if (request == null) {
        return null;
      }
      files.add(rotated ? new FileRequest(request.path(), request.line(), true) : request);
    }
  }

  /** Parses {@code <base64url path> <line>}; null when malformed or not absolute. */
  static FileRequest parseOpen(String text) {
    int space = text.indexOf(' ');
    if (space < 0) {
      return null;
    }
    byte[] bytes = Protocol.decode(text.substring(0, space));
    try {
      String name =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(ByteBuffer.wrap(bytes))
              .toString();
      long number = Long.parseLong(text.substring(space + 1));
      Path path = Path.of(name);
      if (number < 0 || name.indexOf('\0') >= 0 || !path.isAbsolute()) {
        return null;
      }
      return new FileRequest(path, number);
    } catch (CharacterCodingException | NumberFormatException | InvalidPathException e) {
      return null;
    }
  }

  /**
   * Stops accepting, refuses the held requests, deletes the endpoint file and releases the lock; a
   * second call does nothing. Callable from any thread.
   */
  @Override
  public void close() {
    if (!closed.compareAndSet(false, true)) {
      return;
    }
    released.countDown();
    limits.stop();
    retry.stop();
    closeQuietly(server);
    try {
      Endpoint.delete(directory);
    } catch (IOException e) {
      LOG.warn("Cannot delete the handoff endpoint: {}", LogText.oneLine(e.getMessage()));
    }
    try {
      lock.close();
    } catch (IOException e) {
      LOG.debug("Cannot release the instance lock: {}", LogText.oneLine(e.getMessage()));
    }
  }

  private static void closeQuietly(Closeable channel) {
    try {
      channel.close();
    } catch (IOException e) {
      LOG.debug("Close failed: {}", LogText.oneLine(e.getMessage()));
    }
  }
}
