package io.github.ajdailey.qlogg.app.ipc;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * The connections {@link InstanceServer} serves at once: {@link InstanceServer#MAX_UNPROVEN} that
 * have not proved the token or wait for a slot, and {@link InstanceServer#MAX_CONNECTIONS} slots
 * for authenticated ones. A peer without the token never takes a slot. Slots go to waiting
 * connections in arrival order.
 */
final class ConnectionLimits {
  private final Semaphore unproven = new Semaphore(InstanceServer.MAX_UNPROVEN);
  private final Semaphore slots = new Semaphore(InstanceServer.MAX_CONNECTIONS, true);

  /** One connection's place; used by one thread at a time. */
  final class Place implements AutoCloseable {
    private boolean slot;

    private Place() {}

    /**
     * Moves an authenticated connection to a slot, waiting for a free one.
     *
     * @param by {@link System#nanoTime} at which the wait ends
     * @return false when no slot came free in time
     * @throws InterruptedException when interrupted while waiting
     */
    boolean takeSlot(long by) throws InterruptedException {
      if (!slots.tryAcquire(by - System.nanoTime(), TimeUnit.NANOSECONDS)) {
        return false;
      }
      slot = true;
      unproven.release();
      return true;
    }

    /** Frees the place. Call once. */
    @Override
    public void close() {
      if (slot) {
        slots.release();
      } else {
        unproven.release();
      }
    }
  }

  /**
   * Waits for an unproven place, for the next connection.
   *
   * @return the place, which the caller closes
   * @throws InterruptedException when interrupted while waiting
   */
  Place admit() throws InterruptedException {
    unproven.acquire();
    return new Place();
  }

  /** Ends every wait, as the server closes; the limits do not hold afterwards. */
  void stop() {
    unproven.release();
    slots.release(InstanceServer.MAX_UNPROVEN);
  }

  /**
   * Counts the free slots.
   *
   * @return the count
   */
  int freeSlots() {
    return slots.availablePermits();
  }

  /**
   * Estimates the authenticated connections waiting for a slot.
   *
   * @return the estimate
   */
  int waitingForSlot() {
    return slots.getQueueLength();
  }
}
