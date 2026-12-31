package io.github.ajdailey.qlogg.core.util.os;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Linux, and any system {@link OsTraits#of} does not name. */
final class LinuxTraits implements OsTraits {
  static final LinuxTraits INSTANCE = new LinuxTraits();

  /** True on arm64, whose {@code open(2)} flag values differ from x86_64's. */
  static final boolean ARM64 = arm64(System.getProperty("os.arch"));

  private LinuxTraits() {}

  @Override
  public DeviceNames deviceNames() {
    return new FileNames();
  }

  @Override
  public FileConfinement confinement() {
    return new LinuxFileConfinement();
  }

  @Override
  public DialogMemory dialogMemory() {
    return NoDialogMemory.INSTANCE;
  }

  @Override
  public ForegroundRights foregroundRights() {
    return NoForegroundRights.INSTANCE;
  }

  @Override
  public FolderTrust folderTrust() {
    return PosixFolderTrust.INSTANCE;
  }

  @Override
  public RegularOpen regularOpen() {
    return PosixRegularOpen.Linux.INSTANCE;
  }

  @Override
  public Path userSettings(Map<String, String> env, Path userHome) {
    Path xdg = EnvPaths.absolute(env.get("XDG_CONFIG_HOME"));
    if (xdg == null) {
      xdg = userHome.resolve(".config");
    }
    return xdg.resolve("qlogg");
  }

  @Override
  public Path launcherDirectory(Path home) {
    return home.resolve("bin");
  }

  @Override
  public boolean macKeymap() {
    return false;
  }

  @Override
  public boolean takesCtrlShiftZero() {
    return false;
  }

  @Override
  public boolean keepFileClosedByDefault() {
    return false;
  }

  @Override
  public boolean watchServiceByDefault() {
    return true;
  }

  @Override
  public boolean fileNamesIgnoreCase() {
    return false;
  }

  @Override
  public LockKind fileLock() {
    return ARM64 ? LockKind.FLOCK_LINUX_ARM64 : LockKind.FLOCK_LINUX;
  }

  /**
   * Reports whether an {@code os.arch} value names arm64.
   *
   * @param arch the value, or null
   * @return true for {@code aarch64} or {@code arm64}
   */
  static boolean arm64(String arch) {
    return "aarch64".equals(arch) || "arm64".equals(arch);
  }

  @Override
  public boolean runsInsteadOfOpening(Path file) {
    return Files.isExecutable(file);
  }
}
