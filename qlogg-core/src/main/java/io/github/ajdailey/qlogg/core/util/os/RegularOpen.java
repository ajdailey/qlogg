package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * Opens a regular file for reading or append without blocking on a file that is not one. A FIFO
 * swapped in for the file between a type check and the open would block a plain open until a writer
 * opens it. One implementation per system: {@link PosixRegularOpen} on Linux and macOS, {@link
 * WindowsRegularOpen} on Windows.
 */
public interface RegularOpen {
  /**
   * Reports whether an entry is a regular file itself. On Windows a file that is a reparse point in
   * its own place counts: one on a deduplicated volume or of a cloud client.
   *
   * @param file the entry
   * @return false for a link, a FIFO, a device, a folder, a missing entry and one that cannot be
   *     read
   */
  boolean isRegular(Path file);

  /**
   * Answers as {@link #isRegular(Path)} from attributes already read, as a folder walk has them.
   *
   * @param file the entry
   * @param attributes its attributes, read without following a link
   * @return true for a regular file itself
   */
  boolean isRegular(Path file, BasicFileAttributes attributes);

  /**
   * Opens a file for reading, following links.
   *
   * @param file the file
   * @return the channel, positioned at 0; the caller closes it
   * @throws java.nio.file.NoSuchFileException when the file is missing
   * @throws java.nio.file.AccessDeniedException when it is not readable
   * @throws IOException {@code <file> is not a regular file} for a FIFO, device, directory or other
   *     file, without blocking; or another failure to open
   */
  FileChannel open(Path file) throws IOException;

  /**
   * Opens a file for reading as {@link #open}, except that a symbolic link at the path is refused,
   * not followed. Links before the last name are followed.
   *
   * @param file the file
   * @return the channel, positioned at 0; the caller closes it
   * @throws java.nio.file.NoSuchFileException when the file is missing
   * @throws IOException as {@link #open}, and {@code <file> is a symbolic link} for a link
   */
  FileChannel openNoFollow(Path file) throws IOException;

  /**
   * Opens a file for reading as {@link #openNoFollow}, and where the system can, keeps other
   * processes from renaming or deleting it while the channel is open. Only Windows can; elsewhere
   * the caller compares the file before the open and after the read.
   *
   * @param file the file
   * @return the channel, positioned at 0; the caller closes it
   * @throws java.nio.file.NoSuchFileException when the file is missing
   * @throws IOException as {@link #openNoFollow}
   */
  FileChannel openNoFollowHeld(Path file) throws IOException;

  /**
   * Opens a file for append, creating it when missing, {@code rw-------} on POSIX. A symbolic link
   * at the path is refused, not followed.
   *
   * @param file the file
   * @return the stream, unbuffered; an interrupt of the writing thread does not close it. The
   *     caller closes it
   * @throws java.nio.file.AccessDeniedException when it is not writable
   * @throws IOException {@code <file> is not a regular file} for a FIFO, device or other file, and
   *     {@code <file> is a symbolic link} for a link, without blocking; or another failure to open
   */
  OutputStream openAppend(Path file) throws IOException;
}
