package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;

/**
 * Opens a regular file for reading without blocking on a file that is not one. A FIFO swapped in
 * for the file between a type check and the open would block a plain open until a writer opens it.
 * One implementation per system: {@link PosixRegularOpen} on Linux and macOS, {@link
 * WindowsRegularOpen} on Windows.
 */
public interface RegularOpen {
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
}
