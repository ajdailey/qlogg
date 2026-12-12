package io.github.ajdailey.qlogg.app.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** {@link HandoffGroups}: grouping by quiet time, what closes a group, the hold and a quit. */
class HandoffGroupsTest {
  /** Records timers; {@link #elapse} stands in for the clock passing every armed delay. */
  private static final class Timers implements UiDispatcher {
    final List<Runnable> armed = new ArrayList<Runnable>();
    final List<Integer> delays = new ArrayList<Integer>();

    @Override
    public void asyncExec(Runnable task) {
      throw new IllegalStateException("no asyncExec expected");
    }

    @Override
    public void timerExec(int delayMillis, Runnable task) {
      armed.add(task);
      delays.add(delayMillis);
    }

    @Override
    public void cancelTimer(Runnable task) {
      int at = armed.indexOf(task);
      if (at >= 0) {
        armed.remove(at);
        delays.remove(at);
      }
    }

    @Override
    public boolean isUiThread() {
      return true;
    }

    void elapse() {
      List<Runnable> due = new ArrayList<Runnable>(armed);
      armed.clear();
      delays.clear();
      for (Runnable task : due) {
        task.run();
      }
    }
  }

  /** A hold that keeps each task until the test releases it. */
  private static final class Held implements HandoffGroups.Hold {
    final List<Runnable> tasks = new ArrayList<Runnable>();

    @Override
    public void whenClear(Runnable task) {
      tasks.add(task);
    }

    void release() {
      tasks.remove(0).run();
    }
  }

  /** An opened request. */
  private record Opened(List<FileRequest> files, boolean follow) {}

  private static final Object WINDOW = new Object();

  private final Timers timers = new Timers();
  private final List<Opened> opened = new ArrayList<Opened>();
  private final HandoffGroups groups =
      new HandoffGroups(
          timers,
          new HandoffGroups.Opener() {
            @Override
            public void open(List<FileRequest> files, boolean follow) {
              opened.add(new Opened(files, follow));
            }
          });

  private static FileRequest file(String name) {
    return new FileRequest(Path.of(name).toAbsolutePath(), 0);
  }

  private List<List<FileRequest>> openedFiles() {
    List<List<FileRequest>> files = new ArrayList<List<FileRequest>>();
    for (Opened each : opened) {
      files.add(each.files());
    }
    return files;
  }

  @Test
  void sixHandoffsInsideTheQuietTimeOpenAsOneRequestInArrivalOrder() {
    List<FileRequest> expected = new ArrayList<FileRequest>();
    for (int i = 0; i < 6; i++) {
      FileRequest each = file("f" + i + ".log");
      expected.add(each);
      groups.add(List.of(each), false, WINDOW);
    }
    assertTrue(opened.isEmpty());
    assertEquals(List.of(HandoffGroups.QUIET_MILLIS), timers.delays);
    timers.elapse();
    assertEquals(List.of(new Opened(expected, false)), opened);
  }

  @Test
  void aHandoffAfterTheQuietTimeIsANewRequest() {
    FileRequest a = file("a.log");
    FileRequest b = file("b.log");
    groups.add(List.of(a), false, WINDOW);
    timers.elapse();
    groups.add(List.of(b), false, WINDOW);
    assertEquals(List.of(List.of(a)), openedFiles());
    timers.elapse();
    assertEquals(List.of(List.of(a), List.of(b)), openedFiles());
  }

  @Test
  void aHandoffWithAnotherFollowClosesTheGroup() {
    FileRequest a = file("a.log");
    FileRequest b = file("b.log");
    FileRequest c = file("c.log");
    FileRequest d = file("d.log");
    groups.add(List.of(a), false, WINDOW);
    groups.add(List.of(b), true, WINDOW);
    groups.add(List.of(c), true, WINDOW);
    groups.add(List.of(d), false, WINDOW);
    timers.elapse();
    assertEquals(
        List.of(
            new Opened(List.of(a), false),
            new Opened(List.of(b, c), true),
            new Opened(List.of(d), false)),
        opened);
  }

  @Test
  void aHandoffForAnotherWindowClosesTheGroup() {
    FileRequest a = file("a.log");
    FileRequest b = file("b.log");
    groups.add(List.of(a), false, WINDOW);
    groups.add(List.of(b), false, new Object());
    timers.elapse();
    assertEquals(List.of(List.of(a), List.of(b)), openedFiles());
  }

  @Test
  void eachFileKeepsItsLineAndRotated() {
    FileRequest a = new FileRequest(Path.of("a.log").toAbsolutePath(), 30, true);
    FileRequest b = new FileRequest(Path.of("b.log").toAbsolutePath(), 0, false);
    FileRequest c = new FileRequest(Path.of("c.log").toAbsolutePath(), 7, false);
    groups.add(List.of(a), false, WINDOW);
    groups.add(List.of(b, c), false, WINDOW);
    timers.elapse();
    assertEquals(List.of(List.of(a, b, c)), openedFiles());
  }

  @Test
  void heldRequestsOpenOneAtATimeInArrivalOrder() {
    Held hold = new Held();
    groups.setHold(hold);
    FileRequest a = file("a.log");
    FileRequest b = file("b.log");
    groups.add(List.of(a), false, WINDOW);
    groups.add(List.of(b), true, WINDOW);
    timers.elapse();
    assertEquals(1, hold.tasks.size());
    assertTrue(opened.isEmpty());
    hold.release();
    assertEquals(List.of(List.of(a)), openedFiles());
    hold.release();
    assertEquals(List.of(List.of(a), List.of(b)), openedFiles());
  }

  @Test
  void aQuitDuringTheWaitDropsEveryWaitingHandoffWithAWarn() {
    Held hold = new Held();
    groups.setHold(hold);
    try (CapturedLog log = new CapturedLog(WindowSet.class)) {
      groups.add(List.of(file("held.log")), false, WINDOW);
      groups.add(List.of(file("queued1.log"), file("queued2.log")), true, WINDOW);
      groups.add(List.of(file("grouped.log")), false, WINDOW);
      groups.stop();
      assertTrue(timers.armed.isEmpty());
      hold.release();
      groups.add(List.of(file("late.log")), false, WINDOW);
      timers.elapse();
      assertTrue(opened.isEmpty());
      assertTrue(hold.tasks.isEmpty());
      // The pending group, the held request, the queued one, then the handoff after the stop.
      assertEquals(
          List.of(
              "WARNING Handed launch of 1 files not opened: quitting",
              "WARNING Handed launch of 1 files not opened: quitting",
              "WARNING Handed launch of 2 files not opened: quitting",
              "WARNING Handed launch of 1 files not opened: quitting"),
          log.records());
    }
  }
}
