package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.Shell;

/**
 * Files dropped on a main window by the classic drop, in place of its {@code DropTarget}, from
 * {@link PlatformTraits#elevatedDrop}: {@link Win32ElevatedDrop} on win32, where UIPI blocks an OLE
 * drop from unelevated Explorer into an elevated QLogg; {@link NativeElevatedDrop} elsewhere. Call
 * on the UI thread.
 */
public interface ElevatedDrop {
  /** The running platform's implementation. */
  ElevatedDrop PLATFORM = PlatformTraits.PLATFORM.elevatedDrop();

  /**
   * Passes files dropped on the shell to {@code receiver} until the shell is disposed, when the
   * process runs elevated; call once, after creating the shell and before creating its {@code
   * DropTarget}. The caller must not create a {@code DropTarget} on the shell after a true return:
   * ole32 delivers a drop to a registered OLE target, which UIPI then blocks, and posts {@code
   * WM_DROPFILES} only to a window with none.
   *
   * @param shell the main window's shell
   * @param receiver opens the files
   * @return true when the classic drop is installed; false when not elevated, on another platform,
   *     or after a failure
   */
  boolean register(Shell shell, Receiver receiver);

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
