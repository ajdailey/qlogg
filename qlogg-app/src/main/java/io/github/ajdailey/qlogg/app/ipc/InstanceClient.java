package io.github.ajdailey.qlogg.app.ipc;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.core.text.LogText;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A launch's side of the single-instance handoff: reads {@code instance.endpoint}, connects to the
 * loopback port, proves the token through HMAC over fresh nonces after the primary has proved it,
 * and sends the files. Blocking; the launcher calls it before the Display exists. A client that
 * receives anything but a valid proof sends nothing further, so no file reaches a process that does
 * not hold the token. An endpoint {@link EndpointFile} refuses is waited on as a missing one is.
 */
public final class InstanceClient {
  /**
   * How long a missing endpoint file, or one {@link EndpointFile} refuses, is waited for: the
   * primary writes it right after binding.
   */
  public static final Duration ENDPOINT_WAIT = Duration.ofSeconds(2);

  /** Longest connect. */
  public static final Duration CONNECT_BOUND = Duration.ofSeconds(1);

  /**
   * Longest whole exchange. It covers a primary still starting, which holds the request up to
   * {@link InstanceServer#WINDOW_BOUND}, and the wait in its socket backlog.
   */
  public static final Duration EXCHANGE_BOUND = Duration.ofSeconds(35);

  private static final long ENDPOINT_POLL_MILLIS = 50;

  private static final Logger LOG = LoggerFactory.getLogger(InstanceClient.class);

  private InstanceClient() {}

  /**
   * Hands files to the primary instance.
   *
   * @param directory the settings directory
   * @param files absolute paths, at most {@link Protocol#MAX_OPEN}; a {@code rotated} first file
   *     sends {@code ROTATED 1}, which a primary without rotated sets answers with ERR
   * @param follow {@code -f}
   * @throws IOException when any step fails or the primary answers ERR; the files are then not
   *     known to have reached it
   */
  public static void handOff(Path directory, List<FileRequest> files, boolean follow)
      throws IOException {
    handOff(directory, files, follow, EXCHANGE_BOUND);
  }

  /**
   * Hands files to the primary instance.
   *
   * @param directory the settings directory
   * @param files absolute paths, at most {@link Protocol#MAX_OPEN}; a {@code rotated} first file
   *     sends {@code ROTATED 1}, which a primary without rotated sets answers with ERR
   * @param follow {@code -f}
   * @param bound the longest exchange
   * @throws IOException when any step fails or the primary answers ERR; the files are then not
   *     known to have reached it
   */
  static void handOff(Path directory, List<FileRequest> files, boolean follow, Duration bound)
      throws IOException {
    if (files.size() > Protocol.MAX_OPEN) {
      throw new IOException("More than " + Protocol.MAX_OPEN + " files");
    }
    Endpoint endpoint = awaitEndpoint(directory);
    long deadline = System.nanoTime() + bound.toNanos();
    try (LineChannel line = LineChannel.connect(endpoint.port(), CONNECT_BOUND, deadline)) {
      byte[] nonceC = Protocol.secret();
      line.writeLine(Protocol.HELLO + Protocol.encode(nonceC));
      String proof = line.readLine();
      String[] parts =
          proof.startsWith(Protocol.PROOF)
              ? proof.substring(Protocol.PROOF.length()).split(" ", -1)
              : new String[0];
      if (parts.length != 2) {
        throw new IOException("The listener did not prove the token");
      }
      byte[] nonceS = Protocol.decode(parts[0]);
      if (nonceS.length != Protocol.SECRET_BYTES
          || !Protocol.matches(
              Protocol.proof(endpoint.token(), "server", nonceC, nonceS),
              Protocol.decode(parts[1]))) {
        throw new IOException("The listener did not prove the token");
      }
      line.writeLine(
          Protocol.AUTH
              + Protocol.encode(Protocol.proof(endpoint.token(), "client", nonceS, nonceC)));
      line.writeLine(Protocol.FOLLOW + (follow ? "1" : "0"));
      if (!files.isEmpty() && files.get(0).rotated()) {
        line.writeLine(Protocol.ROTATED);
      }
      for (FileRequest file : files) {
        line.writeLine(
            Protocol.OPEN
                + Protocol.encode(file.path().toString().getBytes(StandardCharsets.UTF_8))
                + " "
                + file.line());
      }
      line.writeLine(Protocol.END);
      String reply = line.readLine();
      if (!Protocol.OK.equals(reply)) {
        throw new IOException("The primary instance refused the files");
      }
    }
  }

  /**
   * Identifies the primary {@code instance.endpoint} names now, so a launch whose handoff failed
   * can tell a new primary from the one that failed it.
   *
   * @param directory the settings directory
   * @return a value each claim changes; null when no endpoint can be read
   */
  public static String endpointId(Path directory) {
    try {
      Endpoint endpoint = Endpoint.read(directory);
      return endpoint.port() + " " + Protocol.encode(endpoint.token());
    } catch (IOException e) {
      if (LOG.isDebugEnabled()) {
        LOG.debug("No endpoint to read: {}", LogText.oneLine(e.getMessage()));
      }
      return null;
    }
  }

  private static Endpoint awaitEndpoint(Path directory) throws IOException {
    long deadline = System.nanoTime() + ENDPOINT_WAIT.toNanos();
    while (true) {
      try {
        return Endpoint.read(directory);
      } catch (NoSuchFileException | EndpointFile.EndpointRefusal e) {
        if (System.nanoTime() >= deadline) {
          throw e instanceof EndpointFile.EndpointRefusal
              ? e
              : new IOException("No endpoint file", e);
        }
        try {
          Thread.sleep(ENDPOINT_POLL_MILLIS);
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw new IOException("Interrupted", interrupted);
        }
      }
    }
  }
}
