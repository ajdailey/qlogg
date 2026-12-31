package io.github.ajdailey.qlogg.core.util.os;

import java.nio.file.Path;
import java.util.Map;

/**
 * What differs between the operating systems QLogg runs on: a value per question a caller asks, and
 * the system's implementation of each seam whose behavior differs. {@link #current()} is chosen
 * once from {@code os.name}; no other class in core, app or the launcher reads that property. Tests
 * take another system's answers from {@link #of(String)}.
 */
public interface OsTraits {
  /** How {@code ProcessLock} takes its lock. */
  enum LockKind {
    /** {@code FileChannel.tryLock}. */
    CHANNEL,
    /** {@code flock(2)} with the Linux constants of x86_64 and most other architectures. */
    FLOCK_LINUX,
    /** {@code flock(2)} with the Linux constants of arm64, whose {@code O_NOFOLLOW} differs. */
    FLOCK_LINUX_ARM64,
    /** {@code flock(2)} with the macOS constants. */
    FLOCK_MACOS
  }

  /**
   * Returns this process's traits.
   *
   * @return the traits for this JVM's {@code os.name}
   */
  static OsTraits current() {
    return Current.TRAITS;
  }

  /**
   * Returns a system's traits: Windows for a name starting {@code Windows}, macOS for one starting
   * {@code Mac}, and Linux for any other name, null included.
   *
   * @param osName an {@code os.name} value, or null
   * @return the traits
   */
  static OsTraits of(String osName) {
    String name = osName == null ? "" : osName;
    if (name.startsWith("Windows")) {
      return WindowsTraits.INSTANCE;
    }
    if (name.startsWith("Mac")) {
      return MacTraits.INSTANCE;
    }
    return LinuxTraits.INSTANCE;
  }

  /**
   * Returns this JVM's OS name, version and architecture, space-separated, as About shows them.
   *
   * @return the line
   */
  static String description() {
    return System.getProperty("os.name")
        + " "
        + System.getProperty("os.version")
        + " "
        + System.getProperty("os.arch");
  }

  /**
   * Returns the system's device path forms.
   *
   * @return the forms
   */
  DeviceNames deviceNames();

  /**
   * Returns how the launcher keeps SWT and browser files in the settings directory.
   *
   * @return the confinement
   */
  FileConfinement confinement();

  /**
   * Returns the foreground rights a launch passes to the running instance before a handoff.
   *
   * @return {@link WindowsForegroundRights} on Windows, else {@link NoForegroundRights}
   */
  ForegroundRights foregroundRights();

  /**
   * Returns the folder the system remembers for file dialogs.
   *
   * @return {@link MacDialogMemory} on macOS, else {@link NoDialogMemory}
   */
  DialogMemory dialogMemory();

  /**
   * Returns the check that no other account can change a settings folder or a link a settings file
   * follows.
   *
   * @return {@link WindowsFolderTrust} on Windows, else {@link PosixFolderTrust}
   */
  FolderTrust folderTrust();

  /**
   * Returns how a regular file is opened for reading or append without blocking on a FIFO.
   *
   * @return {@link WindowsRegularOpen} on Windows, else {@link PosixRegularOpen}
   */
  RegularOpen regularOpen();

  /**
   * Returns the per-user settings directory: {@code %APPDATA%\QLogg} on Windows, {@code
   * ~/Library/Application Support/QLogg} on macOS, {@code $XDG_CONFIG_HOME/qlogg} on Linux. A
   * variable that is unset, empty or not an absolute path takes its default under the home
   * directory.
   *
   * @param env the process environment
   * @param userHome the user's home directory
   * @return the directory, which need not exist
   */
  Path userSettings(Map<String, String> env, Path userHome);

  /**
   * Returns the launcher's directory, whose {@code portable.txt} or {@code qlogg.conf} also selects
   * portable mode when the installation directory has neither.
   *
   * @param home the installation directory, the parent of {@code lib/}
   * @return {@code <home>/bin}, beside the {@code bin/qlogg} script, on Linux; null elsewhere,
   *     where the launcher sits in the installation directory
   */
  Path launcherDirectory(Path home);

  /**
   * Reports whether the default key bindings are the macOS set.
   *
   * @return true on macOS
   */
  boolean macKeymap();

  /**
   * Reports whether the system can take {@code Ctrl+Shift+0} before QLogg sees it: true on Windows,
   * where it is an input-language hotkey.
   *
   * @return true on Windows
   */
  boolean takesCtrlShiftZero();

  /**
   * Reports whether {@code follow.keepClosed} defaults to on: true on Windows, where a file held
   * open can refuse a writer's rename over it.
   *
   * @return true on Windows
   */
  boolean keepFileClosedByDefault();

  /**
   * Reports whether {@code monitor.watchService} defaults to on: false on macOS, where the JDK's
   * {@code WatchService} polls the directory every 2 s and adds nothing to the monitor's own poll.
   *
   * @return false on macOS
   */
  boolean watchServiceByDefault();

  /**
   * Reports whether file names in one directory compare without regard to case: true on Windows and
   * on macOS, whose default volume formats are case-insensitive, false on Linux.
   *
   * @return true on Windows and macOS
   */
  boolean fileNamesIgnoreCase();

  /**
   * Returns how an exclusive process lock is taken.
   *
   * @return {@link LockKind#CHANNEL} on Windows, {@code flock} with the system's constants
   *     elsewhere
   */
  LockKind fileLock();

  /**
   * Reports whether opening a file with its default application runs it: on Windows an extension in
   * {@link RunnableTypes#WINDOWS} or {@code PATHEXT}, whatever the attributes, since every readable
   * file is executable there; on macOS an extension in {@link RunnableTypes#MAC} or the execute
   * bit; on Linux the execute bit. Reads the file's attributes.
   *
   * @param file the file
   * @return true when the file would run
   */
  boolean runsInsteadOfOpening(Path file);
}
