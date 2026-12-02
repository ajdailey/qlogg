package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.Shell;

/**
 * Files dropped on a main window by the classic drop, beside its {@code DropTarget}, from {@link
 * PlatformTraits#elevatedDrop}: {@link Win32ElevatedDrop} on win32, where UIPI blocks an OLE drop
 * from unelevated Explorer into an elevated QLogg; {@link NativeElevatedDrop} elsewhere. Call on
 * the UI thread.
 */
public interface ElevatedDrop {
  /** The running platform's implementation. */
  ElevatedDrop PLATFORM = PlatformTraits.PLATFORM.elevatedDrop();

  /**
   * Passes files dropped on the shell to {@code receiver} until the shell is disposed, when the
   * process runs elevated; call once, after creating the shell.
   *
   * @param shell the main window's shell
   * @param receiver opens the files
   */
  void register(Shell shell, Receiver receiver);

  /** Takes a drop's file names. */
  interface Receiver {
    /**
     * Opens the dropped files.
     *
     * @param names the dropped paths as the platform gives them
     */
    void dropped(String[] names);
  }
}
