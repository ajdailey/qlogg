package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;

/**
 * macOS: reads and removes the application's own preference {@value #KEY} through CoreFoundation.
 * AppKit keeps the folder of the last file dialog there as bookmark data; Apple does not document
 * the key. The path is read from the data. DO NOT resolve the bookmark: that reaches for the folder
 * and hangs with it. Removing an absent key does nothing. The calls go through {@code
 * java.lang.foreign}, a preview in Java 21, so every name is resolved by reflection.
 */
final class MacDialogMemory implements DialogMemory {
  static final MacDialogMemory INSTANCE = new MacDialogMemory();

  /** The key of the last dialog's folder. */
  static final String KEY = "NSOSPLastRootDirectory";

  private static final String FOREIGN = WindowsForegroundRights.FOREIGN;
  private static final String CORE_FOUNDATION =
      "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation";
  private static final int UTF_8 = 0x08000100;

  /** Bytes for a path, above macOS's PATH_MAX of 1,024. */
  private static final long PATH_BYTES = 4096;

  private Calls calls;

  private MacDialogMemory() {}

  @Override
  public synchronized Path remembered() throws IOException {
    try {
      String path = calls().bookmarkedPath(KEY);
      return path == null ? null : Path.of(path);
    } catch (ReflectiveOperationException
        | ClassCastException
        | IllegalArgumentException
        | LinkageError e) {
      throw unavailable(e);
    }
  }

  @Override
  public synchronized void forget() throws IOException {
    boolean written;
    try {
      written = calls().remove(KEY);
    } catch (ReflectiveOperationException
        | ClassCastException
        | IllegalArgumentException
        | LinkageError e) {
      throw unavailable(e);
    }
    if (!written) {
      throw new IOException("CFPreferencesAppSynchronize failed");
    }
  }

  private Calls calls() throws ReflectiveOperationException {
    if (calls == null) {
      calls = new Calls();
    }
    return calls;
  }

  private static IOException unavailable(Throwable e) {
    Throwable cause = e instanceof InvocationTargetException ? e.getCause() : e;
    return new IOException(
        "CFPreferences is not available on Java " + Runtime.version() + ": " + cause, cause);
  }

  /** The linked calls. */
  private static final class Calls {
    private final Method invoke;
    private final Object createString;
    private final Object setValue;
    private final Object copyValue;
    private final Object typeOf;
    private final Object dataType;
    private final Object bookmarkProperty;
    private final Object copyChars;
    private final Object pathKey;
    private final Object synchronize;
    private final Object release;
    private final Object none;
    private final Object application;
    private final Method ofConfined;
    private final Method closeArena;
    private final Method allocate;
    private final Method asByteBuffer;

    Calls() throws ReflectiveOperationException {
      invoke = MethodHandle.class.getMethod("invokeWithArguments", Object[].class);
      Class<?> linkerClass = Class.forName(FOREIGN + "Linker");
      Class<?> option = Class.forName(FOREIGN + "Linker$Option");
      Class<?> descriptor = Class.forName(FOREIGN + "FunctionDescriptor");
      Class<?> layout = Class.forName(FOREIGN + "MemoryLayout");
      Class<?> segment = Class.forName(FOREIGN + "MemorySegment");
      Class<?> arena = Class.forName(FOREIGN + "Arena");
      Class<?> values = Class.forName(FOREIGN + "ValueLayout");
      Class<?> lookupClass = Class.forName(FOREIGN + "SymbolLookup");
      Class<?> addressLayout = Class.forName(FOREIGN + "AddressLayout");
      Object linker = linkerClass.getMethod("nativeLinker").invoke(null);
      Object javaInt = values.getField("JAVA_INT").get(null);
      Object javaLong = values.getField("JAVA_LONG").get(null);
      Object javaByte = values.getField("JAVA_BYTE").get(null);
      Object address = values.getField("ADDRESS").get(null);
      Object library =
          lookupClass
              .getMethod("libraryLookup", String.class, arena)
              .invoke(null, CORE_FOUNDATION, arena.getMethod("global").invoke(null));
      Method find = lookupClass.getMethod("find", String.class);
      Object[] noOptions = {Array.newInstance(option, 0)};
      Class<?> layouts = Array.newInstance(layout, 0).getClass();
      Method of = descriptor.getMethod("of", layout, layouts);
      Method ofVoid = descriptor.getMethod("ofVoid", layouts);
      Method downcall =
          linkerClass.getMethod("downcallHandle", segment, descriptor, noOptions[0].getClass());
      createString =
          downcall.invoke(
              linker,
              symbol(find, library, "CFStringCreateWithCString"),
              of.invoke(null, address, array(layout, address, address, javaInt)),
              noOptions[0]);
      setValue =
          downcall.invoke(
              linker,
              symbol(find, library, "CFPreferencesSetAppValue"),
              ofVoid.invoke(null, array(layout, address, address, address)),
              noOptions[0]);
      copyValue =
          downcall.invoke(
              linker,
              symbol(find, library, "CFPreferencesCopyAppValue"),
              of.invoke(null, address, array(layout, address, address)),
              noOptions[0]);
      typeOf =
          downcall.invoke(
              linker,
              symbol(find, library, "CFGetTypeID"),
              of.invoke(null, javaLong, array(layout, address)),
              noOptions[0]);
      dataType =
          downcall.invoke(
              linker,
              symbol(find, library, "CFDataGetTypeID"),
              of.invoke(null, javaLong, array(layout)),
              noOptions[0]);
      bookmarkProperty =
          downcall.invoke(
              linker,
              symbol(find, library, "CFURLCreateResourcePropertyForKeyFromBookmarkData"),
              of.invoke(null, address, array(layout, address, address, address)),
              noOptions[0]);
      copyChars =
          downcall.invoke(
              linker,
              symbol(find, library, "CFStringGetCString"),
              of.invoke(null, javaByte, array(layout, address, address, javaLong, javaInt)),
              noOptions[0]);
      synchronize =
          downcall.invoke(
              linker,
              symbol(find, library, "CFPreferencesAppSynchronize"),
              of.invoke(null, javaByte, array(layout, address)),
              noOptions[0]);
      release =
          downcall.invoke(
              linker,
              symbol(find, library, "CFRelease"),
              ofVoid.invoke(null, array(layout, address)),
              noOptions[0]);
      none = segment.getField("NULL").get(null);
      Method reinterpret = segment.getMethod("reinterpret", long.class);
      Method get = segment.getMethod("get", addressLayout, long.class);
      // Each constant is a pointer to its string.
      application =
          get.invoke(
              reinterpret.invoke(symbol(find, library, "kCFPreferencesCurrentApplication"), 8L),
              address,
              0L);
      pathKey =
          get.invoke(reinterpret.invoke(symbol(find, library, "kCFURLPathKey"), 8L), address, 0L);
      ofConfined = arena.getMethod("ofConfined");
      closeArena = arena.getMethod("close");
      allocate = arena.getMethod("allocate", long.class, long.class);
      asByteBuffer = segment.getMethod("asByteBuffer");
    }

    /** Removes a preference of this application and writes the change; false when that failed. */
    boolean remove(String key) throws ReflectiveOperationException {
      Object name = string(key);
      if (none.equals(name)) {
        return false;
      }
      try {
        call(setValue, name, none, application);
        return !Byte.valueOf((byte) 0).equals(call(synchronize, application));
      } finally {
        release(name);
      }
    }

    /** Returns the path in a preference that holds bookmark data, or null. */
    String bookmarkedPath(String key) throws ReflectiveOperationException {
      Object name = string(key);
      if (none.equals(name)) {
        return null;
      }
      Object value = none;
      Object path = none;
      try {
        value = call(copyValue, name, application);
        if (none.equals(value) || !call(typeOf, value).equals(call(dataType))) {
          return null;
        }
        path = call(bookmarkProperty, none, pathKey, value);
        return none.equals(path) ? null : text(path);
      } finally {
        release(path);
        release(value);
        release(name);
      }
    }

    private void release(Object reference) throws ReflectiveOperationException {
      if (!none.equals(reference)) {
        call(release, reference);
      }
    }

    private String text(Object string) throws ReflectiveOperationException {
      Object arena = ofConfined.invoke(null);
      try {
        Object chars = allocate.invoke(arena, PATH_BYTES, 1L);
        if (Byte.valueOf((byte) 0).equals(call(copyChars, string, chars, PATH_BYTES, UTF_8))) {
          return null;
        }
        ByteBuffer bytes = (ByteBuffer) asByteBuffer.invoke(chars);
        int length = 0;
        while (bytes.get(length) != 0) {
          length++;
        }
        byte[] name = new byte[length];
        bytes.get(name);
        return new String(name, StandardCharsets.UTF_8);
      } finally {
        closeArena.invoke(arena);
      }
    }

    private Object string(String text) throws ReflectiveOperationException {
      byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
      Object arena = ofConfined.invoke(null);
      try {
        Object chars = allocate.invoke(arena, bytes.length + 1L, 1L);
        ((ByteBuffer) asByteBuffer.invoke(chars)).put(bytes).put((byte) 0);
        return call(createString, none, chars, UTF_8);
      } finally {
        closeArena.invoke(arena);
      }
    }

    private Object call(Object handle, Object... arguments) throws ReflectiveOperationException {
      return invoke.invoke(handle, (Object) arguments);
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
    private static Object array(Class<?> type, Object... elements) {
      Object array = Array.newInstance(type, elements.length);
      for (int i = 0; i < elements.length; i++) {
        Array.set(array, i, elements[i]);
      }
      return array;
    }
  }
}
