package io.github.ajdailey.qlogg.core.io;

import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.zip.CRC32C;

/**
 * A {@link ByteSource} over a {@link FileChannel} with positional reads; nothing is memory mapped.
 * On Windows the JDK opens the file sharing read, write and delete, so the writer can still append,
 * truncate, rename and delete it.
 */
public final class FileByteSource implements ByteSource {
  private final Path path;
  private final FileChannel channel;
  private final FileIdentity identity;
  private final SafePaths.HeldLock held;

  private FileByteSource(
      Path path, FileChannel channel, FileIdentity identity, SafePaths.HeldLock held) {
    this.path = path;
    this.channel = channel;
    this.identity = identity;
    this.held = held;
  }

  /**
   * Validates the path through {@link SafePaths#logPath} and opens its real path for reading
   * through {@link io.github.ajdailey.qlogg.core.util.os.RegularOpen}, so a FIFO swapped in after
   * the check is refused without blocking. {@link #path} is the path as given, so a symbolic link
   * stays a link.
   *
   * @param path the file
   * @param held the lock file the process holds, or null when it holds none
   * @return the open source; the caller closes it
   * @throws IOException when the path is rejected, missing or unreadable
   */
  public static FileByteSource open(Path path, SafePaths.HeldLock held) throws IOException {
    SafePaths.LogPath checked = SafePaths.logPath(path, held);
    Path real = checked.real();
    FileChannel channel = OsTraits.current().regularOpen().open(real);
    try {
      return new FileByteSource(checked.given(), channel, identify(real, channel), held);
    } catch (IOException e) {
      channel.close();
      throw e;
    }
  }

  private static FileIdentity identify(Path path, FileChannel channel) throws IOException {
    BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
    long size = channel.size();
    ByteBuffer head = ByteBuffer.allocate((int) Math.min(size, FileIdentity.HEAD_BYTES));
    while (head.hasRemaining()) {
      if (channel.read(head, head.position()) < 0) {
        break;
      }
    }
    head.flip();
    CRC32C crc = new CRC32C();
    crc.update(head);
    return new FileIdentity(
        attributes.fileKey(),
        attributes.creationTime().toMillis(),
        size,
        attributes.lastModifiedTime().toMillis(),
        crc.getValue(),
        path);
  }

  @Override
  public Path path() {
    return path;
  }

  /**
   * Returns the real path validated and opened.
   *
   * @return the real path at open
   */
  public Path realPath() {
    return identity.realPath();
  }

  /**
   * Returns the held lock the path was checked against.
   *
   * @return the lock given to {@link #open}, or null
   */
  public SafePaths.HeldLock heldLock() {
    return held;
  }

  @Override
  public long size() throws IOException {
    return channel.size();
  }

  @Override
  public int read(long position, ByteBuffer dst) throws IOException {
    return channel.read(dst, position);
  }

  @Override
  public FileIdentity identity() {
    return identity;
  }

  /**
   * Reports whether the channel is open.
   *
   * @return false after {@link #close}
   */
  public boolean isOpen() {
    return channel.isOpen();
  }

  @Override
  public void close() throws IOException {
    channel.close();
  }
}
