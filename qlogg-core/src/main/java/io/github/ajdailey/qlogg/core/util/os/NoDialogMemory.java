package io.github.ajdailey.qlogg.core.util.os;

import java.nio.file.Path;

/**
 * Windows and Linux: a dialog that is given a start folder goes there, so nothing is forgotten.
 * Windows remembers a folder too, for a dialog without one and for SWT's folder dialog, which only
 * suggests its own.
 */
final class NoDialogMemory implements DialogMemory {
  static final NoDialogMemory INSTANCE = new NoDialogMemory();

  private NoDialogMemory() {}

  @Override
  public Path remembered() {
    return null;
  }

  @Override
  public void forget() {}
}
