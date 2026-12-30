package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessMode;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Optional;

/**
 * Linux and macOS: C {@code open} with {@code O_NONBLOCK}, which returns at once for a FIFO, then
 * the type of the open descriptor, read through its {@code /proc/self/fd} or {@code /dev/fd} entry.
 * A regular file is then opened as a {@link FileChannel} through that entry, so the channel reads
 * the file the type check saw, and the descriptor is closed.
 *
 * <p>The calls go through {@code java.lang.foreign}, a preview in Java 21, so every name is
 * resolved by reflection. Where linking fails (a JDK without the names, native access denied) or
 * the descriptor folder is missing, the type is checked before a plain open and on the open file:
 * the race this class closes is then open again, and nothing else changes. The same applies to a
 * path the C call cannot name: one with a non-ASCII char where {@code sun.jnu.encoding} is not
 * UTF-8, or one whose bytes are not valid UTF-8, since its text names another file. Such a name
 * loses {@code O_NONBLOCK}. A C {@code open} that fails on a file Java can then read means the file
 * was replaced, and the open throws.
 */
final class PosixRegularOpen implements RegularOpen {
  /** The package of the API on every JDK since 21. */
  static final String FOREIGN = "java.lang.foreign.";

  /**
   * One system's constants.
   *
   * @param flags {@code O_RDONLY | O_NONBLOCK | O_CLOEXEC}
   * @param noFollow {@code O_NOFOLLOW}
   * @param descriptors the folder naming each open descriptor of this process
   */
  record Constants(int flags, int noFollow, String descriptors) {
    static final Constants LINUX = new Constants(0x800 | 0x80000, 0x20000, "/proc/self/fd");
    static final Constants LINUX_ARM64 = new Constants(0x800 | 0x80000, 0x8000, "/proc/self/fd");
    static final Constants MACOS = new Constants(0x4 | 0x1000000, 0x100, "/dev/fd");
  }

  /** Linux, linked at first use. */
  static final class Linux {
    static final PosixRegularOpen INSTANCE =
        new PosixRegularOpen(LinuxTraits.ARM64 ? Constants.LINUX_ARM64 : Constants.LINUX, FOREIGN);

    private Linux() {}
  }

  /** macOS, linked at first use. */
  static final class Mac {
    static final PosixRegularOpen INSTANCE = new PosixRegularOpen(Constants.MACOS, FOREIGN);

    private Mac() {}
  }

  private final Constants constants;
  private final Calls calls;
  private final boolean utf8Paths;

  /**
   * Links the calls.
   *
   * @param constants the system's constants
   * @param foreign the prefix of the API's class names, normally {@link #FOREIGN}; another prefix
   *     leaves the calls unlinked
   */
  PosixRegularOpen(Constants constants, String foreign) {
    this.constants = constants;
    String encoding = System.getProperty("sun.jnu.encoding", "UTF-8");
    utf8Paths = encoding.equals("UTF-8") || encoding.equals("UTF8");
    Calls linked = null;
    if (Files.isDirectory(Path.of(constants.descriptors()))) {
      try {
        linked = new Calls(foreign);
      } catch (ReflectiveOperationException
          | ClassCastException
          | IllegalArgumentException
          | LinkageError e) {
        linked = null;
      }
    }
    calls = linked;
  }

  /**
   * Reports whether the calls linked.
   *
   * @return false when opens check the type before and after a plain open
   */
  boolean linked() {
    return calls != null;
  }

  @Override
  public FileChannel open(Path file) throws IOException {
    return open(file, false);
  }

  @Override
  public FileChannel openNoFollow(Path file) throws IOException {
    return open(file, true);
  }

  private FileChannel open(Path file, boolean noFollow) throws IOException {
    if (calls == null || !named(file)) {
      return checkedOpen(file, noFollow);
    }
    int descriptor = calls.open(file, noFollow ? constants.noFollow() : 0);
    if (descriptor < 0) {
      if (noFollow && Files.isSymbolicLink(file)) {
        throw new IOException(file + " is a symbolic link");
      }
      // checkAccess names a missing or unreadable file; a file readable now was replaced.
      file.getFileSystem().provider().checkAccess(file, AccessMode.READ);
      throw new IOException(file + " cannot be opened");
    }
    try {
      Path entry = Path.of(constants.descriptors(), Integer.toString(descriptor));
      if (!Files.readAttributes(entry, BasicFileAttributes.class).isRegularFile()) {
        throw new IOException(file + " is not a regular file");
      }
      return FileChannel.open(entry, StandardOpenOption.READ);
    } finally {
      calls.close(descriptor);
    }
  }

  /** Reports whether the path's text in UTF-8, which the C call passes, is the path's own bytes. */
  private boolean named(Path file) {
    String text = file.toString();
    return ascii(text) || (utf8Paths && file.getFileSystem().getPath(text).equals(file));
  }

  private static boolean ascii(String text) {
    for (int i = 0; i < text.length(); i++) {
      if (text.charAt(i) > 0x7F) {
        return false;
      }
    }
    return true;
  }

  /**
   * Checks the type before a plain open, which can then block on a FIFO swapped in, and after.
   * {@code NOFOLLOW_LINKS} makes the JDK pass {@code O_NOFOLLOW}.
   */
  private static FileChannel checkedOpen(Path file, boolean noFollow) throws IOException {
    LinkOption[] links =
        noFollow ? new LinkOption[] {LinkOption.NOFOLLOW_LINKS} : new LinkOption[0];
    BasicFileAttributes before = Files.readAttributes(file, BasicFileAttributes.class, links);
    if (before.isSymbolicLink()) {
      throw new IOException(file + " is a symbolic link");
    }
    if (!before.isRegularFile()) {
      throw new IOException(file + " is not a regular file");
    }
    FileChannel channel =
        noFollow
            ? FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)
            : FileChannel.open(file, StandardOpenOption.READ);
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

  /** C {@code open} and {@code close}, linked by reflection. */
  private final class Calls {
    private final Method invoke;
    private final Object open;
    private final Object close;
    private final Method ofConfined;
    private final Method closeArena;
    private final Method allocateBytes;
    private final Method asByteBuffer;

    Calls(String foreign) throws ReflectiveOperationException {
      invoke = MethodHandle.class.getMethod("invokeWithArguments", Object[].class);
      Class<?> linkerClass = Class.forName(foreign + "Linker");
      Object linker = linkerClass.getMethod("nativeLinker").invoke(null);
      Class<?> option = Class.forName(foreign + "Linker$Option");
      Class<?> descriptor = Class.forName(foreign + "FunctionDescriptor");
      Class<?> layout = Class.forName(foreign + "MemoryLayout");
      Class<?> segment = Class.forName(foreign + "MemorySegment");
      Class<?> arena = Class.forName(foreign + "Arena");
      Class<?> valueLayout = Class.forName(foreign + "ValueLayout");
      Class<?> lookupClass = Class.forName(foreign + "SymbolLookup");

      Object javaInt = valueLayout.getField("JAVA_INT").get(null);
      Object address = valueLayout.getField("ADDRESS").get(null);
      Object lookup = linkerClass.getMethod("defaultLookup").invoke(linker);
      Method find = lookupClass.getMethod("find", String.class);
      Method describe = descriptor.getMethod("of", layout, arrayOf(layout, 0).getClass());
      Method downcall =
          linkerClass.getMethod(
              "downcallHandle", segment, descriptor, arrayOf(option, 0).getClass());
      open =
          downcall.invoke(
              linker,
              symbol(find, lookup, "open"),
              describe.invoke(null, javaInt, arrayOf(layout, 2, address, javaInt)),
              arrayOf(option, 0));
      close =
          downcall.invoke(
              linker,
              symbol(find, lookup, "close"),
              describe.invoke(null, javaInt, arrayOf(layout, 1, javaInt)),
              arrayOf(option, 0));
      ofConfined = arena.getMethod("ofConfined");
      closeArena = arena.getMethod("close");
      allocateBytes = arena.getMethod("allocate", long.class, long.class);
      asByteBuffer = segment.getMethod("asByteBuffer");
    }

    /** Opens a file read-only and non-blocking with extra flags; returns the descriptor, or -1. */
    int open(Path file, int extra) throws IOException {
      byte[] name = file.toString().getBytes(StandardCharsets.UTF_8);
      try {
        Object arena = ofConfined.invoke(null);
        try {
          Object path = allocateBytes.invoke(arena, name.length + 1L, 1L);
          ((ByteBuffer) asByteBuffer.invoke(path)).put(name).put((byte) 0);
          return call(open, path, constants.flags() | extra);
        } finally {
          closeArena.invoke(arena);
        }
      } catch (ReflectiveOperationException | ClassCastException | IllegalArgumentException e) {
        throw new IOException("open of " + file + " failed: " + e, e);
      }
    }

    /** Closes a descriptor; a failure leaves nothing to do. */
    void close(int descriptor) {
      try {
        call(close, descriptor);
      } catch (ReflectiveOperationException | ClassCastException | IllegalArgumentException e) {
        // The descriptor stays open until the process exits.
      }
    }

    private int call(Object handle, Object... arguments) throws ReflectiveOperationException {
      return (int) invoke.invoke(handle, (Object) arguments);
    }
  }

  private static Object symbol(Method find, Object lookup, String name)
      throws ReflectiveOperationException {
    Optional<?> found = (Optional<?>) find.invoke(lookup, name);
    if (found.isEmpty()) {
      throw new NoSuchMethodException(name);
    }
    return found.get();
  }

  /** Makes an array of a class only known at run time. */
  private static Object arrayOf(Class<?> type, int length, Object... elements) {
    Object array = Array.newInstance(type, length);
    for (int i = 0; i < elements.length; i++) {
      Array.set(array, i, elements[i]);
    }
    return array;
  }
}
