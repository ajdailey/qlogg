package io.github.ajdailey.qlogg.app.ipc;

import java.io.IOException;

/**
 * A failed handoff that a new primary can fix, carrying the endpoint it was sent to. The message is
 * the cause's message.
 */
public final class HandoffFailedException extends IOException {
  private static final long serialVersionUID = 1L;

  private final String endpointId;

  /**
   * Creates the failure.
   *
   * @param cause the failure
   * @param endpointId the endpoint the handoff read, as {@link InstanceClient#endpointId} gives it;
   *     null when it read none
   */
  HandoffFailedException(IOException cause, String endpointId) {
    super(cause.getMessage(), cause);
    this.endpointId = endpointId;
  }

  /**
   * Returns the endpoint the handoff read, so a launch can tell a new primary from the one that
   * failed it.
   *
   * @return the endpoint's id; null when the handoff read no endpoint
   */
  public String endpointId() {
    return endpointId;
  }
}
