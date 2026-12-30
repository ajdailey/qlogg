package io.github.ajdailey.qlogg.app.ipc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Which connection {@link ConnectionLimits} ends for a new one, and which it keeps. */
class ConnectionLimitsTest {
  private static final long BOUND_SECONDS = 30;

  /** No grace, so a full set displaces at once. */
  private final ConnectionLimits limits = new ConnectionLimits(Duration.ZERO);

  private final List<Mock> aborted = new ArrayList<Mock>();

  /** Records its abort. */
  private final class Mock implements ConnectionLimits.Connection {
    @Override
    public void abort() {
      aborted.add(this);
    }
  }

  private List<ConnectionLimits.Place> fill(List<Mock> connections) throws InterruptedException {
    List<ConnectionLimits.Place> places = new ArrayList<ConnectionLimits.Place>();
    for (int i = 0; i < InstanceServer.MAX_UNPROVEN; i++) {
      Mock connection = new Mock();
      connections.add(connection);
      places.add(limits.admit(connection));
    }
    assertTrue(aborted.isEmpty());
    return places;
  }

  @Test
  void aNewConnectionTakesThePlaceOfTheOldestUnprovenOne() throws Exception {
    List<Mock> connections = new ArrayList<Mock>();
    List<ConnectionLimits.Place> places = fill(connections);
    assertTrue(places.get(0).prove());
    limits.admit(new Mock());
    assertEquals(1, aborted.size());
    assertSame(connections.get(1), aborted.get(0));
    assertTrue(places.get(1).displaced());
    assertFalse(places.get(1).prove());
    assertFalse(places.get(0).displaced());
    // The displaced place is the new connection's: closing it frees nothing.
    places.get(1).close();
    limits.admit(new Mock());
    assertEquals(2, aborted.size());
    assertSame(connections.get(2), aborted.get(1));
    places.get(3).close();
    limits.admit(new Mock());
    assertEquals(2, aborted.size());
  }

  @Test
  void aNewConnectionWaitsWhileEveryPlaceIsProven() throws Exception {
    List<ConnectionLimits.Place> places = fill(new ArrayList<Mock>());
    for (ConnectionLimits.Place place : places) {
      assertTrue(place.prove());
    }
    FutureTask<ConnectionLimits.Place> admit =
        new FutureTask<ConnectionLimits.Place>(
            new Callable<ConnectionLimits.Place>() {
              @Override
              public ConnectionLimits.Place call() throws InterruptedException {
                return limits.admit(new Mock());
              }
            });
    Thread accept = new Thread(admit, "mock-accept");
    accept.start();
    try {
      assertTrue(places.get(5).takeSlot(System.nanoTime() + TimeUnit.SECONDS.toNanos(1)));
      assertTrue(admit.get(BOUND_SECONDS, TimeUnit.SECONDS).prove());
      assertTrue(aborted.isEmpty());
      assertEquals(InstanceServer.MAX_CONNECTIONS - 1, limits.freeSlots());
    } finally {
      limits.stop();
      accept.join();
    }
  }

  /** The first connection's grace has passed only when it is displaced. */
  @Test
  void aConnectionKeepsItsPlaceForTheGrace() throws Exception {
    Duration grace = Duration.ofMillis(300);
    ConnectionLimits patient = new ConnectionLimits(grace);
    long start = System.nanoTime();
    for (int i = 0; i < InstanceServer.MAX_UNPROVEN; i++) {
      patient.admit(new Mock());
    }
    patient.admit(new Mock());
    assertEquals(1, aborted.size());
    assertTrue(System.nanoTime() - start >= grace.toNanos());
  }

  /** A grace no test outlasts: only the freed place, the stop or the interrupt ends the wait. */
  @Test
  void aFreedPlaceAStopOrAnInterruptEndsTheWaitForTheGrace() throws Exception {
    for (int end = 0; end < 3; end++) {
      final ConnectionLimits patient = new ConnectionLimits(Duration.ofDays(1));
      ConnectionLimits.Place first = patient.admit(new Mock());
      for (int i = 1; i < InstanceServer.MAX_UNPROVEN; i++) {
        patient.admit(new Mock());
      }
      FutureTask<ConnectionLimits.Place> admit =
          new FutureTask<ConnectionLimits.Place>(
              new Callable<ConnectionLimits.Place>() {
                @Override
                public ConnectionLimits.Place call() throws InterruptedException {
                  return patient.admit(new Mock());
                }
              });
      Thread accept = new Thread(admit, "mock-accept");
      accept.start();
      switch (end) {
        case 0 -> first.close();
        case 1 -> patient.stop();
        default -> accept.interrupt();
      }
      if (end < 2) {
        assertTrue(admit.get(BOUND_SECONDS, TimeUnit.SECONDS).prove());
      } else {
        ExecutionException e =
            assertThrows(
                ExecutionException.class,
                new Executable() {
                  @Override
                  public void execute() throws Throwable {
                    admit.get(BOUND_SECONDS, TimeUnit.SECONDS);
                  }
                });
        assertInstanceOf(InterruptedException.class, e.getCause());
      }
      accept.join();
    }
    assertTrue(aborted.isEmpty());
  }

  @Test
  void stopEndsTheWaitForAPlace() throws Exception {
    for (ConnectionLimits.Place place : fill(new ArrayList<Mock>())) {
      assertTrue(place.prove());
    }
    limits.stop();
    assertTrue(limits.admit(new Mock()).prove());
    assertTrue(aborted.isEmpty());
  }
}
