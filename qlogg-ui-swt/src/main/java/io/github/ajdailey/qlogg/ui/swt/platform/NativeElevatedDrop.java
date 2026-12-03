package io.github.ajdailey.qlogg.ui.swt.platform;

import org.eclipse.swt.widgets.Shell;

/** Drops on GTK 3, GTK 4 and cocoa: the {@code DropTarget} takes every drop. */
final class NativeElevatedDrop implements ElevatedDrop {
  @Override
  public boolean register(Shell shell, Receiver receiver) {
    return false;
  }
}
