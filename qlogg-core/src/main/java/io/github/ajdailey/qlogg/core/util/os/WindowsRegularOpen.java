package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Windows: a path in the file namespace opens no FIFO (named pipes live under {@code \\.\pipe\},
 * which the device-name check refuses), so a plain open cannot block. The type is checked on the
 * open file.
 */
final class WindowsRegularOpen implements RegularOpen {
  static final WindowsRegularOpen INSTANCE = new WindowsRegularOpen();

  private WindowsRegularOpen() {}

  @Override
  public FileChannel open(Path file) throws IOException {
    return checkedOpen(file);
  }

  /**
   * Refuses a link, then opens with {@code NOFOLLOW_LINKS}, which the JDK refuses for a link
   * swapped in between.
   */
  @Override
  public FileChannel openNoFollow(Path file) throws IOException {
    return checkedOpen(file, LinkOption.NOFOLLOW_LINKS);
  }

  private static FileChannel checkedOpen(Path file, LinkOption... links) throws IOException {
    if (links.length > 0 && Files.isSymbolicLink(file)) {
      throw new IOException(file + " is a symbolic link");
    }
    OpenOption[] options = new OpenOption[links.length + 1];
    options[0] = StandardOpenOption.READ;
    System.arraycopy(links, 0, options, 1, links.length);
    FileChannel channel = FileChannel.open(file, options);
    boolean regular = false;
    try {
      regular = Files.isRegularFile(file, links);
      if (!regular) {
        throw new IOException(file + " is not a regular file");
      }
      return channel;
    } finally {
      if (!regular) {
        channel.close();
      }
    }
  }
}
