package io.github.ajdailey.qlogg.bootstrap;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * user32 {@code MessageBoxW} through {@code java.lang.foreign}, for a start failure before SWT can
 * load. The API is a preview in Java 21, so every name is resolved by reflection.
 */
final class WindowsMessageBox implements WindowsSystemRequirements.Box {
  /** The package of the API on every JDK since 21. */
  static final String FOREIGN = "java.lang.foreign.";

  private static final String CAPTION = "QLogg";

  /** Win32 {@code MB_OK | MB_ICONERROR | MB_SETFOREGROUND}. */
  private static final int STYLE = 0x10 | 0x10000;

  @Override
  public void show(String message) throws IOException {
    Object shown;
    try {
      Class<?> arenas = Class.forName(FOREIGN + "Arena");
      Object arena = arenas.getMethod("ofConfined").invoke(null);
      try {
        Object none = Class.forName(FOREIGN + "MemorySegment").getField("NULL").get(null);
        Object[] arguments = {none, utf16(arena, message), utf16(arena, CAPTION), STYLE};
        shown =
            MethodHandle.class
                .getMethod("invokeWithArguments", Object[].class)
                .invoke(link(FOREIGN), (Object) arguments);
      } finally {
        arenas.getMethod("close").invoke(arena);
      }
    } catch (ReflectiveOperationException
        | ClassCastException
        | IllegalArgumentException
        | LinkageError e) {
      Throwable cause = e instanceof InvocationTargetException ? e.getCause() : e;
      throw new IOException("QLogg could not show a message box: " + cause, cause);
    }
    if (Integer.valueOf(0).equals(shown)) {
      throw new IOException("QLogg could not show a message box: MessageBoxW failed");
    }
  }

  /** Copies a text as UTF-16 with a terminating zero into an arena. */
  static Object utf16(Object arena, String text) throws ReflectiveOperationException {
    byte[] bytes = text.getBytes(StandardCharsets.UTF_16LE);
    Object segment =
        Class.forName(FOREIGN + "Arena")
            .getMethod("allocate", long.class, long.class)
            .invoke(arena, bytes.length + 2L, 2L);
    ByteBuffer buffer =
        (ByteBuffer)
            Class.forName(FOREIGN + "MemorySegment").getMethod("asByteBuffer").invoke(segment);
    buffer.put(bytes).put((byte) 0).put((byte) 0);
    return segment;
  }

  /**
   * Links user32 {@code MessageBoxW}, taking three pointers and an {@code int} and returning an
   * {@code int}.
   *
   * @param foreign the prefix of the API's class names, normally {@link #FOREIGN}
   * @return the call
   * @throws ReflectiveOperationException when a name is missing or differs, user32 or the symbol
   *     does not resolve, or native access is denied
   */
  static MethodHandle link(String foreign) throws ReflectiveOperationException {
    Class<?> linkerClass = Class.forName(foreign + "Linker");
    Class<?> lookup = Class.forName(foreign + "SymbolLookup");
    Class<?> arena = Class.forName(foreign + "Arena");
    Class<?> segment = Class.forName(foreign + "MemorySegment");
    Class<?> descriptor = Class.forName(foreign + "FunctionDescriptor");
    Class<?> layout = Class.forName(foreign + "MemoryLayout");
    Class<?> option = Class.forName(foreign + "Linker$Option");
    Class<?> values = Class.forName(foreign + "ValueLayout");
    Object address = values.getField("ADDRESS").get(null);
    Object javaInt = values.getField("JAVA_INT").get(null);
    Object linker = linkerClass.getMethod("nativeLinker").invoke(null);
    Object user32 =
        lookup
            .getMethod("libraryLookup", String.class, arena)
            .invoke(null, "user32", arena.getMethod("global").invoke(null));
    Optional<?> symbol =
        (Optional<?>) lookup.getMethod("find", String.class).invoke(user32, "MessageBoxW");
    if (symbol.isEmpty()) {
      throw new NoSuchMethodException("MessageBoxW");
    }
    Object parameters = Array.newInstance(layout, 4);
    Array.set(parameters, 0, address);
    Array.set(parameters, 1, address);
    Array.set(parameters, 2, address);
    Array.set(parameters, 3, javaInt);
    Method of = descriptor.getMethod("of", layout, parameters.getClass());
    Object options = Array.newInstance(option, 0);
    return (MethodHandle)
        linkerClass
            .getMethod("downcallHandle", segment, descriptor, options.getClass())
            .invoke(linker, symbol.get(), of.invoke(null, javaInt, parameters), options);
  }
}
