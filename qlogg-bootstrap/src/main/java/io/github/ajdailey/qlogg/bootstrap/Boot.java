package io.github.ajdailey.qlogg.bootstrap;

import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Startup on Java 21 and later: maps the platform to a target, checks its {@link
 * SystemRequirements}, relaunches on macOS when needed, prepares the SWT natives, and runs {@code
 * io.github.ajdailey.qlogg.launcher.Main} through a {@link NestedJarClassLoader} over the target's
 * fragment and the application jars.
 *
 * <p>Sets {@code swt.library.path} to the natives directory, so SWT never extracts a library
 * itself, and {@code qlogg.home} to the jar's installation directory: the parent of {@code lib/}
 * when the jar sits in one, else the jar's own directory.
 */
public final class Boot {
  /** Exit status for a {@code --settings} value that cannot be a folder. */
  public static final int EXIT_USAGE = 1;

  /** Exit status for an unsupported Java, platform or launch mode. */
  public static final int EXIT_UNSUPPORTED = 2;

  /** Exit status when the SWT natives cannot be prepared. */
  public static final int EXIT_NATIVES = 3;

  /** Exit status when the system fails a platform requirement, such as glibc 2.34 on Linux. */
  public static final int EXIT_SYSTEM_REQUIREMENTS = 5;

  private static final String LAUNCHER = "io.github.ajdailey.qlogg.launcher.Main";

  /** The launcher's command-line error for a {@code --settings} value that is not a path. */
  static final String INVALID_SETTINGS = "qlogg: --settings is not a valid path";

  private Boot() {}

  /**
   * Starts QLogg and returns when the launcher returns, or with a nonzero status when startup fails
   * before the launcher runs. After a macOS relaunch it returns the child's status. Under {@code
   * qlogg.cmd} the arguments come from the environment ({@link CmdArguments}).
   *
   * @param given the arguments Java received
   * @return the exit status
   * @throws Exception when the launcher fails with an exception it does not handle
   */
  public static int start(String[] given) throws Exception {
    Map<String, String> env = System.getenv();
    String[] args = CmdArguments.of(given, System.getProperty(CmdArguments.LAUNCHER), env);
    Target target = Target.current();
    if (target == null) {
      System.err.println(Target.unsupportedMessage());
      return EXIT_UNSUPPORTED;
    }
    SystemRequirements requirements = SystemRequirements.of(target, env, System.err);
    String failure = requirements.check();
    if (failure != null) {
      requirements.report(failure);
      return EXIT_SYSTEM_REQUIREMENTS;
    }
    Path jar = ownJar();
    if (jar == null) {
      System.err.println("QLogg must be started from qlogg.jar.");
      return EXIT_UNSUPPORTED;
    }
    MacRelaunch.Decision decision =
        MacRelaunch.decide(
            target, env, ProcessHandle.current().pid(), System.getProperty(MacRelaunch.RELAUNCHED));
    if (decision == MacRelaunch.Decision.FAIL) {
      System.err.println("QLogg could not start on the macOS main thread.");
      return EXIT_UNSUPPORTED;
    }
    if (decision == MacRelaunch.Decision.RELAUNCH) {
      return MacRelaunch.relaunch(jar, args);
    }
    if ("true".equals(System.getProperty(MacRelaunch.RELAUNCHED))) {
      MacRelaunch.watchParent(System.in);
    }
    return run(target, jar, env, args, requirements);
  }

  private static int run(
      Target target,
      Path jar,
      Map<String, String> env,
      String[] args,
      SystemRequirements requirements)
      throws Exception {
    Path home = home(jar);
    // The zip file systems back the class loader and stay open until the process exits.
    FileSystem outer = FileSystems.newFileSystem(jar);
    BootIndex index = BootIndex.read(outer);
    FileSystem fragment = FileSystems.newFileSystem(outer.getPath(BootIndex.fragment(target)));
    Path fragmentRoot = fragment.getPath("/");
    try {
      // A value that cannot be a folder ends the start before the natives are prepared.
      settingsDirectory(settingsArgument(args));
    } catch (InvalidPathException | IOException e) {
      reportSettings(e, System.err);
      return EXIT_USAGE;
    }
    NativesLocation location;
    try {
      location =
          NativesLocation.resolve(
              home, target, index.swtVersion(), env, System.getProperty("user.home"));
      Natives.prepare(
          location.dir(), location.writable(), outer, fragmentRoot, target, index.natives(target));
    } catch (Natives.MismatchException e) {
      requirements.report(e.getMessage());
      return EXIT_NATIVES;
    } catch (IOException | InvalidPathException e) {
      requirements.report("QLogg cannot prepare the SWT natives: " + nativesReason(e));
      return EXIT_NATIVES;
    }
    System.setProperty("swt.library.path", location.dir().toString());
    System.setProperty("qlogg.home", home.toString());

    List<NestedJarClassLoader.Root> roots = new ArrayList<NestedJarClassLoader.Root>();
    roots.add(new NestedJarClassLoader.Root("swt-" + target.id() + ".jar", fragmentRoot));
    for (String lib : index.libs()) {
      FileSystem fs = FileSystems.newFileSystem(outer.getPath(BootIndex.LIB + lib));
      roots.add(new NestedJarClassLoader.Root(lib, fs.getPath("/")));
    }
    NestedJarClassLoader loader = new NestedJarClassLoader(roots);
    Thread.currentThread().setContextClassLoader(loader);
    Method main = Class.forName(LAUNCHER, true, loader).getMethod("main", String[].class);
    try {
      main.invoke(null, (Object) args);
    } catch (InvocationTargetException e) {
      Throwable cause = e.getCause();
      if (cause instanceof Exception exception) {
        throw exception;
      }
      if (cause instanceof Error error) {
        throw error;
      }
      throw e;
    }
    return 0;
  }

  /**
   * Returns why the natives failed: {@link #reason}, and what is wrong when that is a path alone,
   * as for {@link AccessDeniedException}. Windows reports a file in place of a parent folder as
   * {@link NoSuchFileException}.
   *
   * @param failure the failure
   * @return the text, on one line
   */
  static String nativesReason(Exception failure) {
    if (!(failure instanceof IOException io)) {
      return failure.getMessage();
    }
    if (io instanceof AccessDeniedException denied && denied.getReason() == null) {
      return reason(io) + ": access denied";
    }
    if (io instanceof NoSuchFileException missing && missing.getReason() == null) {
      return reason(io) + ": a folder on this path is missing or is a file";
    }
    if (io instanceof FileAlreadyExistsException existing && existing.getReason() == null) {
      return reason(io) + ": a file is in the folder's place";
    }
    if (io instanceof NotDirectoryException other && other.getReason() == null) {
      return reason(io) + ": not a folder";
    }
    if (io instanceof FileSystemException file && file.getReason() == null) {
      return reason(io) + ": " + io.getClass().getSimpleName();
    }
    return reason(io);
  }

  /**
   * Returns the {@code --settings} value, as {@code --settings <dir>} or {@code --settings=<dir>},
   * from the options before {@code --}.
   *
   * @param args the command line
   * @return the last value given, or null
   */
  static String settingsArgument(String[] args) {
    String value = null;
    for (int i = 0; i < args.length; i++) {
      String arg = args[i];
      if (arg.equals("--")) {
        break;
      }
      if (arg.equals("--settings") && i + 1 < args.length) {
        value = args[i + 1];
        i++;
      } else if (arg.startsWith("--settings=")) {
        value = arg.substring("--settings=".length());
      }
    }
    return value;
  }

  /**
   * Validates a {@code --settings} value: made absolute and normalized, created owner-only when
   * missing, then resolved to its real path, which must be a directory. An existing directory keeps
   * its permissions.
   *
   * @param value the option value, or null
   * @return the directory, or null when value is null
   * @throws InvalidPathException when the value is empty, holds a NUL or is not a path, which the
   *     launcher's command line reports as {@code --settings is not a valid path}
   * @throws IOException when the directory cannot be created or is not a directory
   */
  static Path settingsDirectory(String value) throws IOException {
    if (value == null) {
      return null;
    }
    if (value.isEmpty() || value.indexOf('\0') >= 0) {
      throw new InvalidPathException(value, "not a path");
    }
    Path dir = Path.of(value).toAbsolutePath().normalize();
    if (!Files.exists(dir)) {
      Natives.createMissingOwnerOnly(dir);
    }
    Path real = dir.toRealPath();
    if (!Files.isDirectory(real)) {
      throw new IOException(real + " is not a folder");
    }
    return real;
  }

  /**
   * Prints a {@link #settingsDirectory} failure as the launcher prints it: {@value
   * #INVALID_SETTINGS} and the help hint for a value that is not a path, else {@code qlogg:
   * --settings: <reason>}.
   *
   * @param failure an {@link InvalidPathException} or {@link IOException}
   * @param err where the lines go
   */
  static void reportSettings(Exception failure, PrintStream err) {
    if (failure instanceof IOException io) {
      err.println("qlogg: --settings: " + reason(io));
    } else {
      err.println(INVALID_SETTINGS);
      err.println("Try 'qlogg --help'.");
    }
  }

  /**
   * Returns a failure's message on one line, each control character replaced with a space, or its
   * simple class name when it has no message.
   */
  static String reason(IOException error) {
    String text = error.getMessage();
    if (text == null || text.isBlank()) {
      return error.getClass().getSimpleName();
    }
    StringBuilder line = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      line.append(Character.isISOControl(c) ? ' ' : c);
    }
    return line.toString();
  }

  /**
   * Returns {@code qlogg.home} for a jar location.
   *
   * @param jar the universal jar
   * @return the parent of {@code lib/} when the jar sits in one, else the jar's directory
   */
  static Path home(Path jar) {
    Path dir = jar.toAbsolutePath().getParent();
    if (dir == null) {
      return jar.toAbsolutePath();
    }
    Path name = dir.getFileName();
    if (name != null && name.toString().equals("lib") && dir.getParent() != null) {
      return dir.getParent();
    }
    return dir;
  }

  private static Path ownJar() throws URISyntaxException {
    CodeSource source = Boot.class.getProtectionDomain().getCodeSource();
    if (source == null || source.getLocation() == null) {
      return null;
    }
    Path path = Path.of(source.getLocation().toURI());
    return Files.isRegularFile(path) ? path : null;
  }
}
