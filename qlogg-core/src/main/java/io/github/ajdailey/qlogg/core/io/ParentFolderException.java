package io.github.ajdailey.qlogg.core.io;

import java.io.IOException;

/**
 * Thrown by {@link SafePaths#settingsDirectory} when the folder passes its own check but another
 * account can rename or replace a folder or link above it ({@code FolderTrust.ancestorRefusal}).
 */
public final class ParentFolderException extends IOException {
  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param refusal the reason, naming the folder or link and the account
   */
  public ParentFolderException(String refusal) {
    super(refusal);
  }
}
