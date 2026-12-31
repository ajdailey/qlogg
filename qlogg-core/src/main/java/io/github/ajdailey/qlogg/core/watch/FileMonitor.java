package io.github.ajdailey.qlogg.core.watch;

import io.github.ajdailey.qlogg.core.concurrent.OperationHandle;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;

/**
 * Watches files by name. Each {@link #watch} runs a {@code qlogg-follow-} thread that calls its
 * listener every {@code pollMillis} and, with {@code useWatchService}, also when the parent
 * directory reports an event for the file name, or for any name the watch's predicate accepts. The
 * poll stays on while directory events work, because a {@code WatchService} misses events on
 * network mounts and polls on macOS.
 *
 * <p>One {@link WatchService} serves every watched directory; a {@code qlogg-follow-} thread
 * dispatches its events and ends when the last watch ends or the workers close. One worker
 * registers and cancels directories, so {@link #watch} does no I/O and a directory that hangs holds
 * up no watch. A directory that cannot be registered is polled only. Lock order: {@code lock}
 * alone; it is never held during a listener or predicate call, a registration or a cancel.
 *
 * <p>An exception from the listener does not end the watch: it goes to the thread's
 * uncaught-exception handler, once until a check completes, and the next check runs as usual.
 */
public final class FileMonitor {
  /** Least interval between two listener calls of one watch. */
  public static final long MIN_GAP_MILLIS = 50;

  private static final long DISPATCH_SLICE_MILLIS = 250;

  /** The wait of a watch for its directory's registration, and of its end for the release. */
  private static final long DIRECTORY_WAIT_MILLIS = 250;

  private final Workers workers;
  private volatile MonitorSettings settings;
  private final ReentrantLock lock = new ReentrantLock();
  private final Map<Path, List<Watch>> watches = new HashMap<Path, List<Watch>>();
  private final Map<Path, WatchKey> keys = new HashMap<Path, WatchKey>();
  private WatchService service;

  /** Directories the service did not register, polled only until a new watch asks again. */
  private final Set<Path> refused = new HashSet<Path>();

  private final Map<Path, CountDownLatch> releases = new HashMap<Path, CountDownLatch>();
  private boolean reconciling;

  /**
   * Creates the monitor.
   *
   * @param workers runs the watch and dispatch threads
   * @param settings poll interval and directory events
   */
  public FileMonitor(Workers workers, MonitorSettings settings) {
    this.workers = workers;
    this.settings = settings;
  }

  /**
   * Starts watching a path. Returns at once.
   *
   * @param path the file, absolute
   * @param listener receives the checks on the watch's thread
   * @return the handle; {@code cancel} stops the watch within one check
   * @throws RejectedExecutionException after the workers close
   */
  public OperationHandle watch(Path path, MonitorListener listener) {
    final Path name = path.getFileName();
    return watch(
        path,
        new Predicate<Path>() {
          @Override
          public boolean test(Path event) {
            return name != null && name.equals(event);
          }
        },
        listener);
  }

  /**
   * Starts watching a path, woken also by a directory event for any name in the path's directory
   * that {@code names} accepts, for example every member of a rotation series. Returns at once.
   *
   * @param path the file, absolute; the listener receives this path
   * @param names tests the file name of each directory event, on the dispatcher thread
   * @param listener receives the checks on the watch's thread
   * @return the handle; {@code cancel} stops the watch within one check
   * @throws RejectedExecutionException after the workers close
   */
  public OperationHandle watch(Path path, Predicate<Path> names, MonitorListener listener) {
    Watch watch = new Watch(path, names, listener);
    workers.start(Workers.Kind.FOLLOW, watch);
    return watch;
  }

  /**
   * Replaces the settings. The interval applies from each watch's next wait; directory events apply
   * to watches started afterwards.
   *
   * @param next the settings
   */
  public void setSettings(MonitorSettings next) {
    settings = next;
  }

  /**
   * Counts the directories registered with the {@code WatchService}.
   *
   * @return directories
   */
  public int watchedDirectories() {
    lock.lock();
    try {
      int count = 0;
      for (Path directory : keys.keySet()) {
        if (watches.containsKey(directory)) {
          count++;
        }
      }
      return count;
    } finally {
      lock.unlock();
    }
  }

  /**
   * Adds a watch to its directory and waits a short time for the registration. One worker at a time
   * registers and cancels directories ({@link #reconcile}), so a directory on a network share that
   * hangs holds up no watch: each one polls.
   *
   * @return true when the directory reports events
   */
  private boolean register(Watch watch) throws InterruptedException {
    Path directory = watch.path.getParent();
    if (!settings.useWatchService() || directory == null) {
      return false;
    }
    lock.lock();
    try {
      List<Watch> list = watches.get(directory);
      if (list == null) {
        list = new ArrayList<Watch>();
        watches.put(directory, list);
      }
      list.add(watch);
      if (keys.containsKey(directory)) {
        return true;
      }
      refused.remove(directory);
      startReconcile();
    } finally {
      lock.unlock();
    }
    return watch.registered.await(DIRECTORY_WAIT_MILLIS, TimeUnit.MILLISECONDS);
  }

  /** Removes a watch, and waits a short time for the release of a directory nobody watches. */
  private void unregister(Watch watch) {
    Path directory = watch.path.getParent();
    CountDownLatch released;
    lock.lock();
    try {
      List<Watch> list = watches.get(directory);
      if (list == null || !list.remove(watch) || !list.isEmpty()) {
        return;
      }
      watches.remove(directory);
      refused.remove(directory);
      if (!keys.containsKey(directory)) {
        return;
      }
      released = releases.get(directory);
      if (released == null) {
        released = new CountDownLatch(1);
        releases.put(directory, released);
      }
      startReconcile();
    } finally {
      lock.unlock();
    }
    boolean interrupted = Thread.interrupted();
    try {
      // On Windows a registered directory is open and cannot be deleted.
      if (!released.await(DIRECTORY_WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
        return;
      }
    } catch (InterruptedException e) {
      interrupted = true;
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt();
      }
    }
  }

  /** Called with the lock held. */
  private void startReconcile() {
    if (!reconciling) {
      reconciling =
          workers.tryStart(
              Workers.Kind.FOLLOW,
              new Runnable() {
                @Override
                public void run() {
                  reconcile();
                }
              });
    }
  }

  /**
   * Registers each watched directory without a key and cancels each key nobody watches, one after
   * another and without the lock during the call: the JDK runs both on one thread of its own.
   */
  private void reconcile() {
    while (true) {
      Path directory = null;
      WatchKey cancel = null;
      WatchService using = null;
      lock.lock();
      try {
        for (Map.Entry<Path, WatchKey> entry : keys.entrySet()) {
          if (!watches.containsKey(entry.getKey())) {
            directory = entry.getKey();
            cancel = entry.getValue();
            break;
          }
        }
        if (cancel != null) {
          keys.remove(directory);
        } else {
          for (Path wanted : watches.keySet()) {
            if (!keys.containsKey(wanted) && !refused.contains(wanted)) {
              directory = wanted;
              break;
            }
          }
          using = directory == null ? null : startService(directory);
          if (using == null) {
            reconciling = false;
            return;
          }
        }
      } finally {
        lock.unlock();
      }
      if (cancel != null) {
        cancel(cancel);
        released(directory);
      } else {
        registered(directory, using, registerDirectory(directory, using));
      }
    }
  }

  private static void cancel(WatchKey key) {
    try {
      key.cancel();
    } catch (ClosedWatchServiceException e) {
      // The service closed, which canceled the key.
    }
  }

  /** Reads the directory; null when it is polled only. */
  private static WatchKey registerDirectory(Path directory, WatchService using) {
    try {
      return directory.register(
          using,
          StandardWatchEventKinds.ENTRY_CREATE,
          StandardWatchEventKinds.ENTRY_DELETE,
          StandardWatchEventKinds.ENTRY_MODIFY);
    } catch (IOException | UnsupportedOperationException | ClosedWatchServiceException e) {
      return null;
    }
  }

  private void registered(Path directory, WatchService using, WatchKey key) {
    lock.lock();
    try {
      if (key != null && service == using) {
        keys.put(directory, key);
      } else {
        refused.add(directory);
      }
      for (Watch watch : watches.getOrDefault(directory, List.of())) {
        watch.registered.countDown();
      }
    } finally {
      lock.unlock();
    }
  }

  private void released(Path directory) {
    lock.lock();
    try {
      CountDownLatch released = releases.remove(directory);
      if (released != null) {
        released.countDown();
      }
    } finally {
      lock.unlock();
    }
  }

  /** Called with the lock held; starts the service and its dispatcher on first use, else null. */
  private WatchService startService(Path directory) {
    if (service != null) {
      return service;
    }
    try {
      final WatchService started = directory.getFileSystem().newWatchService();
      boolean dispatching =
          workers.tryStart(
              Workers.Kind.FOLLOW,
              new Runnable() {
                @Override
                public void run() {
                  dispatch(started);
                }
              });
      if (!dispatching) {
        started.close();
        return null;
      }
      service = started;
      return started;
    } catch (IOException | UnsupportedOperationException e) {
      return null;
    }
  }

  /** Runs on the dispatcher thread until no directory is registered or the workers close. */
  private void dispatch(WatchService watching) {
    try {
      while (true) {
        WatchKey key = watching.poll(DISPATCH_SLICE_MILLIS, TimeUnit.MILLISECONDS);
        if (key != null) {
          deliver(key);
        }
        if (finished(watching, false)) {
          return;
        }
      }
    } catch (ClosedWatchServiceException e) {
      finished(watching, true);
    } catch (InterruptedException e) {
      finished(watching, true);
      Thread.currentThread().interrupt();
    }
  }

  /**
   * Closes the service when forced, idle or the workers close; true when the dispatcher ends. Later
   * watches start a new service.
   */
  private boolean finished(WatchService watching, boolean force) {
    lock.lock();
    try {
      boolean idle = watches.isEmpty() && keys.isEmpty() && !reconciling;
      if (!force && service == watching && !idle && !workers.isClosed()) {
        return false;
      }
      if (service == watching) {
        service = null;
        keys.clear();
        watches.clear();
        refused.clear();
        for (CountDownLatch released : releases.values()) {
          released.countDown();
        }
        releases.clear();
      }
    } finally {
      lock.unlock();
    }
    try {
      // Closing cancels the keys and releases the native handle.
      watching.close();
    } catch (IOException e) {
      // Nothing else to do.
    }
    return true;
  }

  /** Tests the names outside the lock, so a predicate never runs with it held. */
  private void deliver(WatchKey key) {
    List<WatchEvent<?>> events = key.pollEvents();
    key.reset();
    List<Watch> list;
    lock.lock();
    try {
      Object watchable = key.watchable();
      List<Watch> registered = watchable instanceof Path directory ? watches.get(directory) : null;
      if (registered == null) {
        return;
      }
      list = new ArrayList<Watch>(registered);
    } finally {
      lock.unlock();
    }
    for (Watch watch : list) {
      for (WatchEvent<?> event : events) {
        if (event.kind() == StandardWatchEventKinds.OVERFLOW
            || (event.context() instanceof Path name && watch.names.test(name))) {
          watch.wake.release();
          break;
        }
      }
    }
  }

  /** One watched path and its thread. */
  private final class Watch implements OperationHandle, Runnable {
    final Path path;
    final Predicate<Path> names;
    final MonitorListener listener;
    final Semaphore wake = new Semaphore(0);
    final CountDownLatch done = new CountDownLatch(1);
    final CountDownLatch registered = new CountDownLatch(1);
    volatile boolean canceled;

    Watch(Path path, Predicate<Path> names, MonitorListener listener) {
      this.path = path;
      this.names = names;
      this.listener = listener;
    }

    @Override
    public void cancel() {
      canceled = true;
      wake.release();
    }

    @Override
    public boolean isDone() {
      return done.getCount() == 0;
    }

    @Override
    public boolean await(long timeoutMillis) throws InterruptedException {
      return done.await(timeoutMillis, TimeUnit.MILLISECONDS);
    }

    @Override
    public void run() {
      boolean failing = false;
      try {
        register(this);
        while (!canceled) {
          long started = System.nanoTime();
          try {
            listener.possiblyChanged(path);
            failing = false;
          } catch (Exception e) {
            if (!failing) {
              Thread self = Thread.currentThread();
              self.getUncaughtExceptionHandler().uncaughtException(self, e);
            }
            failing = true;
          }
          long spent = (System.nanoTime() - started) / 1_000_000L;
          if (spent < MIN_GAP_MILLIS && pause(MIN_GAP_MILLIS - spent)) {
            break;
          }
          if (wake.tryAcquire(settings.pollMillis(), TimeUnit.MILLISECONDS)) {
            wake.drainPermits();
          }
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } finally {
        unregister(this);
        done.countDown();
      }
    }

    /** Sleeps unless canceled meanwhile; true when canceled. */
    private boolean pause(long millis) throws InterruptedException {
      long deadline = System.nanoTime() + millis * 1_000_000L;
      while (!canceled) {
        long left = deadline - System.nanoTime();
        if (left <= 0) {
          return false;
        }
        if (wake.tryAcquire(left, TimeUnit.NANOSECONDS)) {
          wake.release();
          return canceled;
        }
      }
      return true;
    }
  }
}
