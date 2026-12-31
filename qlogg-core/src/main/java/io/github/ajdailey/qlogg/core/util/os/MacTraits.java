package io.github.ajdailey.qlogg.core.util.os;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** macOS. */
final class MacTraits implements OsTraits {
  static final MacTraits INSTANCE = new MacTraits();

  private MacTraits() {}

  @Override
  public DeviceNames deviceNames() {
    return new MacDeviceNames();
  }

  @Override
  public FileConfinement confinement() {
    return new MacFileConfinement();
  }

  @Override
  public DialogMemory dialogMemory() {
    return MacDialogMemory.INSTANCE;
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
    return PosixRegularOpen.Mac.INSTANCE;
  }

  @Override
  public Path userSettings(Map<String, String> env, Path userHome) {
    return userHome.resolve("Library").resolve("Application Support").resolve("QLogg");
  }

  @Override
  public Path launcherDirectory(Path home) {
    return null;
  }

  @Override
  public boolean macKeymap() {
    return true;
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
    return false;
  }

  @Override
  public boolean fileNamesIgnoreCase() {
    return true;
  }

  @Override
  public LockKind fileLock() {
    return LockKind.FLOCK_MACOS;
  }

  @Override
  public boolean runsInsteadOfOpening(Path file) {
    Path name = file.getFileName();
    return (name != null && RunnableTypes.mac(name.toString())) || Files.isExecutable(file);
  }
}
