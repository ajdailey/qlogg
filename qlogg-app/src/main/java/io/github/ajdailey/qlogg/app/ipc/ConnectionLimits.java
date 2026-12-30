package io.github.ajdailey.qlogg.app.ipc;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The connections {@link InstanceServer} serves at once: {@link InstanceServer#MAX_UNPROVEN} that
 * have not proved the token or wait for a slot, and {@link InstanceServer#MAX_CONNECTIONS} slots
 * for authenticated ones. A peer without the token never takes a slot. Slots go to waiting
 * connections in arrival order.
 *
 * <p>When every unproven place is taken, a new connection takes the place of the oldest one that
 * has not proved the token, which is aborted. One that has proved it keeps its place.
 */
final class ConnectionLimits {
  /** A connection the limits can end. */
  interface Connection {
    /** Makes the connection's thread end it soon. Called from any thread; does not block. */
    void abort();
  }

  private final Semaphore slots = new Semaphore(InstanceServer.MAX_CONNECTIONS, true);
  private final ReentrantLock lock = new ReentrantLock();

  /** Signaled when a place comes free or the limits stop. */
  private final Condition freed = lock.newCondition();

  /** The places that have not proved the token, oldest first; guarded by {@link #lock}. */
  private final Deque<Place> authenticating = new ArrayDeque<Place>();

  /** Places taken by connections without a slot; guarded by {@link #lock}. */
  private int taken;

  private boolean stopped;

  /** One connection's place; used by one thread at a time. */
  final class Place implements AutoCloseable {
    private final Connection connection;
    private volatile boolean slot;

    /** True once a newer connection has the place; guarded by {@link #lock}. */
    private boolean displaced;

    private Place(Connection connection) {
      this.connection = connection;
    }

    /**
     * Marks the connection as authenticated, so it keeps its place.
     *
     * @return false when a newer connection has the place already
     */
    boolean prove() {
      lock.lock();
      try {
        authenticating.remove(this);
        return !displaced;
      } finally {
        lock.unlock();
      }
    }

    /**
     * Moves an authenticated connection to a slot, waiting for a free one. Call after {@link
     * #prove} returned true.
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
      release();
      return true;
    }

    /**
     * Reports whether a newer connection took the place.
     *
     * @return true once it did
     */
    boolean displaced() {
      lock.lock();
      try {
        return displaced;
      } finally {
        lock.unlock();
      }
    }

    /** Frees the place, unless a newer connection has it. Call once. */
    @Override
    public void close() {
      if (slot) {
        slots.release();
      } else {
        release();
      }
    }

    private void release() {
      lock.lock();
      try {
        authenticating.remove(this);
        if (!displaced) {
          taken--;
          freed.signal();
        }
      } finally {
        lock.unlock();
      }
    }
  }

  /**
   * Gives a new connection an unproven place. When all are taken it aborts the oldest connection
   * that has not proved the token and takes its place, without waiting for that connection's
   * thread; when every one has proved it, waits for a place.
   *
   * @param connection the new connection
   * @return the place, which the caller closes
   * @throws InterruptedException when interrupted while waiting
   */
  Place admit(Connection connection) throws InterruptedException {
    Place place = new Place(connection);
    Place oldest = null;
    lock.lockInterruptibly();
    try {
      while (!stopped && taken >= InstanceServer.MAX_UNPROVEN && authenticating.isEmpty()) {
        freed.await();
      }
      if (!stopped && taken >= InstanceServer.MAX_UNPROVEN) {
        oldest = authenticating.removeFirst();
        oldest.displaced = true;
      } else {
        taken++;
      }
      authenticating.addLast(place);
    } finally {
      lock.unlock();
    }
    if (oldest != null) {
      oldest.connection.abort();
    }
    return place;
  }

  /** Ends every wait, as the server closes; the limits do not hold afterwards. */
  void stop() {
    lock.lock();
    try {
      stopped = true;
      freed.signalAll();
    } finally {
      lock.unlock();
    }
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
