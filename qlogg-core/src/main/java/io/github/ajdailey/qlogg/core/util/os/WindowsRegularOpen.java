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
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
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
  public boolean isRegular(Path file) {
    try {
      return isRegular(file, attributes(file));
    } catch (IOException e) {
      return false;
    }
  }

  @Override
  public boolean isRegular(Path file, BasicFileAttributes attributes) {
    return attributes.isRegularFile() || inPlace(file, attributes);
  }

  /**
   * Reports whether an entry the JDK calls no regular file is one all the same: a reparse point
   * that leads to its own place, as deduplication and a cloud client leave.
   */
  static boolean inPlace(Path file, BasicFileAttributes attributes) {
    return attributes.isOther()
        && !attributes.isDirectory()
        && !attributes.isSymbolicLink()
        && !ReparsePoints.leadsAway(file);
  }

  private static BasicFileAttributes attributes(Path file) throws IOException {
    return Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
  }

  /**
   * Returns the options that open a file without following a link. For a reparse point in its own
   * place there are none: {@code NOFOLLOW_LINKS} opens the point itself, and whether the bytes read
   * are then the file's depends on what made it. Data Deduplication gives them. {@link #isRegular}
   * after the open refuses a link swapped in.
   */
  private static List<OpenOption> noFollow(Path file) {
    boolean inPlace;
    try {
      inPlace = inPlace(file, attributes(file));
    } catch (IOException e) {
      // The open gives the reason.
      inPlace = false;
    }
    return inPlace ? List.<OpenOption>of() : List.<OpenOption>of(LinkOption.NOFOLLOW_LINKS);
  }

  @Override
  public FileChannel open(Path file) throws IOException {
    return checkedOpen(file, false);
  }

  /**
   * Refuses a link, then opens with {@link #noFollow}; the JDK refuses {@code NOFOLLOW_LINKS} for a
   * link swapped in between.
   */
  @Override
  public FileChannel openNoFollow(Path file) throws IOException {
    return checkedOpen(file, true);
  }

  /** Opens without delete sharing, so the file cannot be renamed or deleted while open. */
  @Override
  public FileChannel openNoFollowHeld(Path file) throws IOException {
    return checkedOpen(file, true, ExtendedOpenOption.NOSHARE_DELETE);
  }

  @Override
  public OutputStream openAppend(Path file) throws IOException {
    refuseLink(file);
    List<OpenOption> options = new ArrayList<OpenOption>(noFollow(file));
    options.add(StandardOpenOption.CREATE);
    options.add(StandardOpenOption.APPEND);
    OutputStream out = Files.newOutputStream(file, options.toArray(new OpenOption[0]));
    boolean regular = false;
    try {
      regular = isRegular(file);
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

  /** Opens for reading with extra options, refusing a link when it must not be followed. */
  private FileChannel checkedOpen(Path file, boolean noFollow, OpenOption... extra)
      throws IOException {
    List<OpenOption> options = new ArrayList<OpenOption>(List.of(extra));
    options.add(StandardOpenOption.READ);
    if (noFollow) {
      refuseLink(file);
      options.addAll(noFollow(file));
    }
    FileChannel channel = FileChannel.open(file, options.toArray(new OpenOption[0]));
    boolean regular = false;
    try {
      regular = noFollow ? isRegular(file) : Files.isRegularFile(file);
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
