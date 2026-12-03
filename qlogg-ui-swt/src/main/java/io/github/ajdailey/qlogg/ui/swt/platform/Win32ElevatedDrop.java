package io.github.ajdailey.qlogg.ui.swt.platform;

import java.lang.invoke.MethodHandle;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Optional;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The classic file drop on win32, for an elevated QLogg. UIPI keeps an OLE drag from a
 * lower-integrity process such as Explorer from reaching an elevated window's {@code DropTarget}.
 * ole32 posts {@code WM_DROPFILES} instead to the window under the pointer that has {@code
 * WS_EX_ACCEPTFILES} and no OLE target, and UIPI passes it once the window's message filter allows
 * it. The caller creates no {@code DropTarget} after a true {@link #register}, so every drop
 * arrives as {@code WM_DROPFILES}.
 *
 * <p>{@link #register} acts only when the process token is elevated ({@code
 * GetTokenInformation(TokenElevation)}): it subclasses the shell's window through SWT's {@code
 * Control.handle}, {@code internal.Callback} and {@code internal.win32.OS}, allows {@code
 * WM_DROPFILES}, {@code WM_COPYDATA} and {@code WM_COPYGLOBALDATA} ({@code
 * ChangeWindowMessageFilterEx}) and calls {@code DragAcceptFiles}. On {@code WM_DROPFILES} the
 * window procedure reads the names ({@code DragQueryFile}, {@code DragFinish}) and passes them to
 * the receiver. SWT binds neither the token calls, the filter nor {@code DragAcceptFiles}; they are
 * linked through {@code java.lang.foreign}, a preview API in Java 21, by reflection, as in {@link
 * Win32MenuThemes}. A registration logs one INFO line naming the window. An unelevated window gets
 * none of this. A member that does not resolve or a call that fails logs one WARN, ends later
 * registrations and makes {@link #register} return false; a failure after subclassing restores
 * SWT's window procedure first. Confined to the UI thread.
 */
final class Win32ElevatedDrop implements ElevatedDrop {
  /** The package of the foreign-function API on every JDK since 21. */
  static final String FOREIGN = "java.lang.foreign.";

  static final int WM_DROPFILES = 0x0233;
  static final int WM_COPYDATA = 0x004a;
  static final int WM_COPYGLOBALDATA = 0x0049;
  static final int GWLP_WNDPROC = -4;

  /** The messages the filter lets through from a lower-integrity process. */
  private static final int[] ALLOWED = {WM_DROPFILES, WM_COPYDATA, WM_COPYGLOBALDATA};

  private static final int MSGFLT_ALLOW = 1;

  /** The {@code GetCurrentProcess} pseudo-handle. */
  private static final long CURRENT_PROCESS = -1;

  private static final int TOKEN_QUERY = 0x0008;

  /** {@code TOKEN_INFORMATION_CLASS.TokenElevation}. */
  private static final int TOKEN_ELEVATION = 20;

  private static final Logger LOG = LoggerFactory.getLogger(Win32ElevatedDrop.class);

  /** Shell data key: the shell's {@link Hook}. */
  private static final String HOOK = Win32ElevatedDrop.class.getName() + ".hook";

  /** The token's elevation, or null before the first {@link #elevated}. */
  private Boolean elevated;

  /** The {@link Calls}, the failure that stopped them, or null before the first use. */
  private Object linked;

  Win32ElevatedDrop() {}

  /**
   * Creates a drop that takes the elevation as given, without reading the token.
   *
   * @param elevated true to register as an elevated process does
   */
  Win32ElevatedDrop(boolean elevated) {
    this.elevated = elevated;
  }

  @Override
  public boolean register(Shell shell, Receiver receiver) {
    if (!elevated()) {
      return false;
    }
    Calls calls = linked();
    return calls != null && register(shell, receiver, calls.swt(), calls.foreign());
  }

  /**
   * Subclasses the shell's window with the given members; a failure logs one WARN and ends later
   * registrations.
   *
   * @param shell the main window's shell
   * @param receiver opens the files
   * @param swt SWT's members
   * @param foreign the linked calls
   * @return true when the hook is installed
   */
  boolean register(Shell shell, Receiver receiver, Swt swt, Foreign foreign) {
    try {
      Hook hook = new Hook(shell, receiver, swt, foreign);
      hook.install();
      if (LOG.isInfoEnabled()) {
        LOG.info(
            "Window 0x{} takes files dropped from unelevated programs through WM_DROPFILES",
            Long.toHexString(hook.window));
      }
      return true;
    } catch (ReflectiveOperationException
        | IllegalArgumentException
        | IllegalStateException
        | ClassCastException e) {
      failed(e);
      return false;
    }
  }

  /**
   * Reports whether a shell's window takes the classic drop.
   *
   * @param shell the shell
   * @return true after a {@link #register} that returned true
   */
  static boolean registered(Shell shell) {
    return shell.getData(HOOK) != null;
  }

  /**
   * Reports whether the process token is elevated, read at the first call.
   *
   * @return true when elevated; false when not or when a call fails
   */
  boolean elevated() {
    if (elevated == null) {
      Calls calls = linked();
      try {
        elevated = calls != null && calls.foreign().elevated();
      } catch (ReflectiveOperationException
          | IllegalArgumentException
          | IllegalStateException
          | ClassCastException e) {
        failed(e);
        elevated = false;
      }
    }
    return elevated;
  }

  /** Returns the calls, resolving and linking them once; null once a failure stopped them. */
  private Calls linked() {
    if (linked == null) {
      try {
        Foreign foreign = foreign(FOREIGN);
        foreign.link();
        linked = new Calls(swt(), foreign);
      } catch (ReflectiveOperationException
          | SecurityException
          | InaccessibleObjectException
          | IllegalArgumentException
          | IllegalStateException
          | ClassCastException
          | LinkageError e) {
        failed(e);
      }
    }
    return linked instanceof Calls calls ? calls : null;
  }

  /** The resolved SWT members and the linked Win32 calls. */
  private record Calls(Swt swt, Foreign foreign) {}

  /** Stops later registrations, with one WARN. */
  private void failed(Throwable failure) {
    Throwable cause = failure instanceof InvocationTargetException ? failure.getCause() : failure;
    boolean first = !(linked instanceof Throwable);
    linked = cause;
    if (first) {
      LOG.warn(
          "A file dropped from an unelevated program on an elevated window does not open:"
              + " a native call failed",
          cause);
    }
  }

  /**
   * Resolves SWT's members in the running SWT.
   *
   * @return the members
   * @throws ReflectiveOperationException when one is missing
   */
  static Swt swt() throws ReflectiveOperationException {
    ClassLoader loader = Shell.class.getClassLoader();
    Class<?> os = Class.forName("org.eclipse.swt.internal.win32.OS", false, loader);
    Class<?> callback = Class.forName("org.eclipse.swt.internal.Callback", false, loader);
    return new Swt(
        Control.class.getField("handle"),
        os.getMethod("GetWindowLongPtr", long.class, int.class),
        os.getMethod("SetWindowLongPtr", long.class, int.class, long.class),
        os.getMethod("CallWindowProc", long.class, long.class, int.class, long.class, long.class),
        os.getMethod("DragQueryFile", long.class, int.class, char[].class, int.class),
        os.getMethod("DragFinish", long.class),
        callback.getConstructor(Object.class, String.class, int.class),
        callback.getMethod("getAddress"),
        callback.getMethod("dispose"));
  }

  /**
   * Resolves the foreign-function API's names; no library loads.
   *
   * @param foreign the prefix of the API's class names, normally {@link #FOREIGN}
   * @return the names, to {@link Foreign#link}
   * @throws ReflectiveOperationException when a name is missing or differs
   */
  static Foreign foreign(String foreign) throws ReflectiveOperationException {
    Class<?> linker = Class.forName(foreign + "Linker");
    Class<?> lookup = Class.forName(foreign + "SymbolLookup");
    Class<?> arena = Class.forName(foreign + "Arena");
    Class<?> segment = Class.forName(foreign + "MemorySegment");
    Class<?> descriptor = Class.forName(foreign + "FunctionDescriptor");
    Class<?> values = Class.forName(foreign + "ValueLayout");
    Foreign found = new Foreign();
    found.layout = Class.forName(foreign + "MemoryLayout");
    found.option = Class.forName(foreign + "Linker$Option");
    found.linker = linker.getMethod("nativeLinker").invoke(null);
    found.javaInt = values.getField("JAVA_INT").get(null);
    found.javaLong = values.getField("JAVA_LONG").get(null);
    Class<?> layouts = Array.newInstance(found.layout, 0).getClass();
    found.libraryLookup = lookup.getMethod("libraryLookup", String.class, arena);
    found.global = arena.getMethod("global");
    found.find = lookup.getMethod("find", String.class);
    found.describe = descriptor.getMethod("of", found.layout, layouts);
    found.describeVoid = descriptor.getMethod("ofVoid", layouts);
    found.downcallHandle =
        linker.getMethod(
            "downcallHandle", segment, descriptor, Array.newInstance(found.option, 0).getClass());
    found.ofConfined = arena.getMethod("ofConfined");
    found.closeArena = arena.getMethod("close");
    found.allocate = arena.getMethod("allocate", long.class, long.class);
    found.segmentAddress = segment.getMethod("address");
    found.asByteBuffer = segment.getMethod("asByteBuffer");
    found.invoke = MethodHandle.class.getMethod("invokeWithArguments", Object[].class);
    return found;
  }

  /** SWT's members: the window handle, the window procedure calls, the drop calls, callbacks. */
  record Swt(
      Field handle,
      Method getProc,
      Method setProc,
      Method callProc,
      Method queryFile,
      Method finish,
      Constructor<?> newCallback,
      Method address,
      Method dispose) {

    /** Calls a static {@code OS} method; returns its result as a {@code long}, 0 for void. */
    long os(Method method, Object... args) throws ReflectiveOperationException {
      Object value = method.invoke(null, args);
      return value == null ? 0 : ((Number) value).longValue();
    }

    /**
     * Reads a drop's file names and releases it ({@code DragFinish}).
     *
     * @param drop the {@code HDROP}
     * @return the names in drop order
     */
    String[] names(long drop) throws ReflectiveOperationException {
      try {
        int count = (int) os(queryFile, drop, -1, null, 0);
        String[] names = new String[Math.max(count, 0)];
        for (int i = 0; i < names.length; i++) {
          int length = (int) os(queryFile, drop, i, null, 0);
          char[] name = new char[length + 1];
          os(queryFile, drop, i, name, length + 1);
          names[i] = new String(name, 0, length);
        }
        return names;
      } finally {
        os(finish, drop);
      }
    }
  }

  /**
   * The foreign-function API's names and, after {@link #link}, the shell32, user32, advapi32 and
   * kernel32 calls. A handle passes as a {@code long}, a {@code BOOL}, {@code UINT} or {@code
   * DWORD} as an {@code int}.
   */
  static final class Foreign {
    Object linker;
    Class<?> layout;
    Class<?> option;
    Object javaInt;
    Object javaLong;
    Method libraryLookup;
    Method global;
    Method find;
    Method describe;
    Method describeVoid;
    Method downcallHandle;
    Method ofConfined;
    Method closeArena;
    Method allocate;
    Method segmentAddress;
    Method asByteBuffer;
    Method invoke;
    private MethodHandle acceptFiles;
    private MethodHandle filter;
    private MethodHandle openToken;
    private MethodHandle tokenInformation;
    private MethodHandle closeHandle;

    /**
     * Links the calls.
     *
     * @throws ReflectiveOperationException when a library or symbol does not resolve, or native
     *     access is denied
     */
    void link() throws ReflectiveOperationException {
      acceptFiles = downcall("shell32", "DragAcceptFiles", "VJI");
      filter = downcall("user32", "ChangeWindowMessageFilterEx", "IJIIJ");
      openToken = downcall("advapi32", "OpenProcessToken", "IJIJ");
      tokenInformation = downcall("advapi32", "GetTokenInformation", "IJIJIJ");
      closeHandle = downcall("kernel32", "CloseHandle", "IJ");
    }

    /**
     * Reads the process token's {@code TokenElevation}.
     *
     * @return true when elevated
     * @throws IllegalStateException when a call fails
     */
    boolean elevated() throws ReflectiveOperationException {
      Object arena = ofConfined.invoke(null);
      try {
        Object token = allocate.invoke(arena, 8L, 8L);
        Object value = allocate.invoke(arena, 4L, 4L);
        Object length = allocate.invoke(arena, 4L, 4L);
        if (call(openToken, CURRENT_PROCESS, TOKEN_QUERY, address(token)) == 0) {
          throw new IllegalStateException("OpenProcessToken failed");
        }
        long handle = buffer(token).getLong(0);
        try {
          if (call(tokenInformation, handle, TOKEN_ELEVATION, address(value), 4, address(length))
              == 0) {
            throw new IllegalStateException("GetTokenInformation(TokenElevation) failed");
          }
          return buffer(value).getInt(0) != 0;
        } finally {
          call(closeHandle, handle);
        }
      } finally {
        closeArena.invoke(arena);
      }
    }

    /**
     * Lets a message through to the window from a lower-integrity process.
     *
     * @throws IllegalStateException when the filter call fails
     */
    void allow(long window, int message) throws ReflectiveOperationException {
      if (call(filter, window, message, MSGFLT_ALLOW, 0L) == 0) {
        throw new IllegalStateException(
            "ChangeWindowMessageFilterEx failed for message 0x" + Integer.toHexString(message));
      }
    }

    /** Sets the window's {@code WS_EX_ACCEPTFILES} ({@code DragAcceptFiles}). */
    void acceptFiles(long window) throws ReflectiveOperationException {
      call(acceptFiles, window, 1);
    }

    /**
     * Links a function. The signature is the result, then each parameter: {@code V} void, {@code I}
     * int, {@code J} long.
     */
    private MethodHandle downcall(String library, String name, String signature)
        throws ReflectiveOperationException {
      Object loaded = libraryLookup.invoke(null, library, global.invoke(null));
      Optional<?> symbol = (Optional<?>) find.invoke(loaded, name);
      if (symbol.isEmpty()) {
        throw new NoSuchMethodException(library + " " + name);
      }
      Object parameters = Array.newInstance(layout, signature.length() - 1);
      for (int i = 1; i < signature.length(); i++) {
        Array.set(parameters, i - 1, layout(signature.charAt(i)));
      }
      Object descriptor =
          signature.charAt(0) == 'V'
              ? describeVoid.invoke(null, parameters)
              : describe.invoke(null, layout(signature.charAt(0)), parameters);
      return (MethodHandle)
          downcallHandle.invoke(linker, symbol.get(), descriptor, Array.newInstance(option, 0));
    }

    private Object layout(char type) {
      return type == 'J' ? javaLong : javaInt;
    }

    /** Calls a linked function; returns its {@code int} result, or 0 for void. */
    private long call(MethodHandle handle, Object... arguments)
        throws ReflectiveOperationException {
      Object result = invoke.invoke(handle, (Object) arguments);
      return result == null ? 0 : ((Number) result).longValue();
    }

    private long address(Object segment) throws ReflectiveOperationException {
      return (Long) segmentAddress.invoke(segment);
    }

    private ByteBuffer buffer(Object segment) throws ReflectiveOperationException {
      return ((ByteBuffer) asByteBuffer.invoke(segment)).order(ByteOrder.nativeOrder());
    }
  }

  /**
   * One shell's subclassed window, until the shell is disposed, which restores SWT's window
   * procedure and frees the callback.
   */
  private final class Hook {
    private final Shell shell;
    private final Receiver receiver;
    private final Swt swt;
    private final Foreign foreign;
    private Object callback;
    private long window;
    private long old;

    Hook(Shell shell, Receiver receiver, Swt swt, Foreign foreign) {
      this.shell = shell;
      this.receiver = receiver;
      this.swt = swt;
      this.foreign = foreign;
    }

    /** Subclasses the window; a failure after subclassing restores SWT's window procedure. */
    void install() throws ReflectiveOperationException {
      window = swt.handle().getLong(shell);
      callback = swt.newCallback().newInstance(this, "windowProc", 4);
      long address = ((Number) swt.address().invoke(callback)).longValue();
      old = swt.os(swt.getProc(), window, GWLP_WNDPROC);
      swt.os(swt.setProc(), window, GWLP_WNDPROC, address);
      boolean installed = false;
      try {
        for (int message : ALLOWED) {
          foreign.allow(window, message);
        }
        foreign.acceptFiles(window);
        installed = true;
      } finally {
        if (!installed) {
          remove();
        }
      }
      shell.setData(HOOK, this);
      shell.addListener(
          SWT.Dispose,
          new Listener() {
            @Override
            public void handleEvent(Event event) {
              remove();
            }
          });
    }

    /** Restores SWT's window procedure and frees the callback, before SWT destroys the window. */
    private void remove() {
      try {
        swt.os(swt.setProc(), window, GWLP_WNDPROC, old);
        swt.dispose().invoke(callback);
      } catch (ReflectiveOperationException
          | IllegalArgumentException
          | IllegalStateException
          | ClassCastException e) {
        failed(e);
      }
    }

    /**
     * The window procedure: {@code WM_DROPFILES} goes to the receiver, every other message to
     * SWT's. SWT's callback passes every argument as a long.
     */
    long windowProc(long hwnd, long msg, long wParam, long lParam) {
      if (msg == WM_DROPFILES) {
        try {
          receiver.dropped(swt.names(wParam));
        } catch (ReflectiveOperationException
            | IllegalArgumentException
            | IllegalStateException
            | ClassCastException e) {
          failed(e);
        }
        return 0;
      }
      try {
        return swt.os(swt.callProc(), old, hwnd, (int) msg, wParam, lParam);
      } catch (ReflectiveOperationException
          | IllegalArgumentException
          | IllegalStateException
          | ClassCastException e) {
        failed(e);
        return 0;
      }
    }
  }
}
