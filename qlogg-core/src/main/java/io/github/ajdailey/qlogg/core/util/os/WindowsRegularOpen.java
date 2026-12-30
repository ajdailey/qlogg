package io.github.ajdailey.qlogg.core.util.os;

import com.sun.nio.file.ExtendedOpenOption;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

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

  /** Opens without delete sharing, so the file cannot be renamed or deleted while open. */
  @Override
  public FileChannel openNoFollowHeld(Path file) throws IOException {
    return checkedOpen(file, LinkOption.NOFOLLOW_LINKS, ExtendedOpenOption.NOSHARE_DELETE);
  }

  @Override
  public OutputStream openAppend(Path file) throws IOException {
    refuseLink(file);
    OutputStream out =
        Files.newOutputStream(
            file, StandardOpenOption.CREATE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS);
    boolean regular = false;
    try {
      regular = Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS);
      if (!regular) {
        throw new IOException(file + " is not a regular file");
      }
      return out;
    } finally {
      if (!regular) {
        out.close();
      }
    }
  }

  private static void refuseLink(Path file) throws IOException {
    if (Files.isSymbolicLink(file)) {
      throw new IOException(file + " is a symbolic link");
    }
  }

  /** Opens for reading with extra options; {@code NOFOLLOW_LINKS} among them refuses a link. */
  private static FileChannel checkedOpen(Path file, OpenOption... extra) throws IOException {
    boolean noFollow = List.of(extra).contains(LinkOption.NOFOLLOW_LINKS);
    if (noFollow) {
      refuseLink(file);
    }
    LinkOption[] links =
        noFollow ? new LinkOption[] {LinkOption.NOFOLLOW_LINKS} : new LinkOption[0];
    OpenOption[] options = new OpenOption[extra.length + 1];
    options[0] = StandardOpenOption.READ;
    System.arraycopy(extra, 0, options, 1, extra.length);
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
