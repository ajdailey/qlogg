package io.github.ajdailey.qlogg.core.util.os;

import java.nio.file.Path;

/** Windows and Linux: a dialog starts in the folder it is given, so nothing is forgotten. */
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
