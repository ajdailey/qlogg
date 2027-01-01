package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.app.about.UserGuide;
import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.cli.SessionMode;
import io.github.ajdailey.qlogg.app.cli.StartupRequest;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.ErrorExitMarker;
import io.github.ajdailey.qlogg.app.config.Options;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.Session;
import io.github.ajdailey.qlogg.app.config.SessionLock;
import io.github.ajdailey.qlogg.app.config.WindowState;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.HandoffGroups;
import io.github.ajdailey.qlogg.app.controller.WindowSet;
import io.github.ajdailey.qlogg.app.ipc.InstanceServer;
import io.github.ajdailey.qlogg.app.log.EventLoopWatchdog;
import io.github.ajdailey.qlogg.app.log.LogFiles;
import io.github.ajdailey.qlogg.app.theme.Palette;
import io.github.ajdailey.qlogg.app.theme.ThemeController;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.core.concurrent.MemoryBudget;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.index.IndexSettings;
import io.github.ajdailey.qlogg.core.index.Indexer;
import io.github.ajdailey.qlogg.core.io.BlockCache;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.model.DocumentServices;
import io.github.ajdailey.qlogg.core.search.SearchEngine;
import io.github.ajdailey.qlogg.core.search.SearchSettings;
import io.github.ajdailey.qlogg.core.search.StandardMatchers;
import io.github.ajdailey.qlogg.core.text.LogText;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import io.github.ajdailey.qlogg.ui.swt.AppMenu;
import io.github.ajdailey.qlogg.ui.swt.ErrorExitBox;
import io.github.ajdailey.qlogg.ui.swt.MainWindow;
import io.github.ajdailey.qlogg.ui.swt.MainWindowSlot;
import io.github.ajdailey.qlogg.ui.swt.ModalShells;
import io.github.ajdailey.qlogg.ui.swt.SwtThemeService;
import io.github.ajdailey.qlogg.ui.swt.SwtUiDispatcher;
import io.github.ajdailey.qlogg.ui.swt.WindowViews;
import io.github.ajdailey.qlogg.ui.swt.platform.SystemPrograms;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Composes the application and runs the SWT event loop on the calling thread, which becomes the UI
 * thread. The theme resolves before the first Shell: light and dark, and system on win32, also set
 * the native controls' theme ({@link SwtThemeService#open}), and cocoa pins the application
 * appearance to the resolved side in every mode; on win32 a later switch rebuilds each main window
 * through its {@link MainWindowSlot} ({@link WindowViews}). Startup after the Display exists does
 * not block it: the command-line files open on workers once the first window is shown, each in a
 * tab, following with {@code -f}; each further window of a restored session opens with its tabs.
 * When {@link EventLoopWatchdog#enabled} is true at start ({@code -d 2} and above, or the debug log
 * file attached), an {@link EventLoopWatchdog} logs UI-thread stalls, at INFO for a stall that
 * began before the "Main window open" line and at WARN for a later one. A primary instance's {@link
 * InstanceServer} accepts handoffs from the start of {@link #run} and, once the command-line files
 * are on their way, delivers handed files to {@link WindowSet#receiveHandoff}, whose grouped
 * requests open once no modal dialog shows ({@link ModalShells#whenClear}); quit closes it after
 * the session save and before the workers, and so does a run that ends before the first window. A
 * launch without {@code -m} first takes {@link SessionLock} and holds it until the quit has saved
 * the session, or until {@link #run} returns; when another instance holds it, the launch restores
 * no session and saves neither the session nor its window placement. A lock file that cannot be
 * created or locked leaves the launch restoring, with a WARN. A JVM shutdown hook ({@link
 * ShutdownHook}) runs the quit when the process is ended without it. {@link UiFailures} handles a
 * failure of a UI-thread task and passes a browser failure to the guide windows ({@link
 * GuideFailures}); its quit writes the crash file and the {@link ErrorExitMarker}. The first launch
 * after that shows a notice naming the crash file and records that in the marker; a launch that
 * would restore the session and finds the marker skips the session's tabs and windows and, as the
 * session owner, deletes the marker. A failure that leaves {@code readAndDispatch} goes to {@link
 * UiFailures} too; when the quit it runs throws, the loop ends at once. After that quit, unless it
 * threw, the {@link ExitNotice} shows the error and the crash file. A primary with the debug log
 * file attached deletes other processes' old log files on a lifecycle worker ({@link
 * FileLog#prune}). The loop ends when every window is disposed. Then {@link
 * MainWindow#awaitClosedBrowsers} lets closed guide browsers finish their first page, the Display
 * is disposed and {@link #run} returns.
 */
final class Gui {
  private static final Logger LOG = LoggerFactory.getLogger(Gui.class);

  /** Receives the composed application once the window is open; for tests. */
  interface Observer {
    /**
     * Called on the UI thread after the window opens.
     *
     * @param window the main window
     * @param controller the application controller
     * @param workers the thread owner
     */
    void opened(MainWindow window, ApplicationController controller, Workers workers);
  }

  private final StartupRequest request;
  private final ConfigStore config;
  private final Preferences preferences;
  private final PrintStream err;
  private final Observer observer;
  private final InstanceServer server;
  private final LogFiles logFiles;
  private final SystemPrograms programs;
  private SessionLock sessionLock;
  private WindowViews views;
  private final GuideFailures guides = new GuideFailures();
  private ExitNotice exitNotice;
  private String message;
  private String scriptNotice;
  private boolean browserData = true;

  Gui(
      StartupRequest request,
      ConfigStore config,
      Preferences preferences,
      PrintStream err,
      Observer observer,
      SystemPrograms programs) {
    this(request, config, preferences, err, observer, null, LogFiles.NONE, programs);
  }

  /**
   * Creates the composition.
   *
   * @param server the handoff listener when this instance is the primary, else null; {@link #run}
   *     closes it
   * @param logFiles the debug log file
   * @param programs starts every window's desktop programs
   */
  Gui(
      StartupRequest request,
      ConfigStore config,
      Preferences preferences,
      PrintStream err,
      Observer observer,
      InstanceServer server,
      LogFiles logFiles,
      SystemPrograms programs) {
    this.request = request;
    this.config = config;
    this.preferences = preferences;
    this.err = err;
    this.observer = observer;
    this.server = server;
    this.logFiles = logFiles;
    this.programs = programs;
  }

  /**
   * Sets what the start script said, which the first window shows once.
   *
   * @param text the sentence, or null for none
   * @return this composition
   */
  Gui withScriptNotice(String text) {
    scriptNotice = text;
    return this;
  }

  /**
   * Sets a message the first window shows once the command line's files are requested.
   *
   * @param text the message, or null for none
   * @return this composition
   */
  Gui withMessage(String text) {
    message = text;
    return this;
  }

  /**
   * Sets whether the user guide's browser has its data folder ({@link PlatformSetup#apply}).
   *
   * @param placed false sends Help > User Guide straight to its fallback; true by default
   * @return this composition
   */
  Gui withBrowserData(boolean placed) {
    browserData = placed;
    return this;
  }

  /**
   * Sets what shows the message after a quit for UI-thread failures.
   *
   * @param notice the notice; {@link ErrorExitBox} by default
   * @return this composition
   */
  Gui withExitNotice(ExitNotice notice) {
    exitNotice = notice;
    return this;
  }

  /**
   * Runs until the main window closes.
   *
   * @return 0, {@link Launcher#EXIT_SWT} when the Display cannot be created, or {@link
   *     Launcher#EXIT_UI_FAILURE} when {@link UiFailures} ran the quit, also when that quit threw
   */
  int run() {
    Workers workers =
        new Workers(Runtime.getRuntime().availableProcessors(), new Launcher.FailureLogger());
    Display display = null;
    try {
      if (server != null) {
        server.start(workers);
      }
      boolean without = false;
      if (!request.multi()) {
        try {
          sessionLock = SessionLock.acquire(config.location());
          without = sessionLock == null;
        } catch (IOException e) {
          LOG.warn(
              "Session lock unavailable; restoring without it: {}",
              LogText.oneLine(e.getMessage()));
        }
        if (without) {
          LOG.info("Another instance owns the session; this one runs without it");
        }
      }
      Options options = preferences.options();
      config.positions().load();
      // View colors.
      config.schemes().load();
      boolean restore =
          !without
              && (request.session() == SessionMode.LOAD
                  || (request.session() == SessionMode.DEFAULT
                      && request.files().isEmpty()
                      && options.loadLastSession()));
      ErrorExitMarker marker = new ErrorExitMarker(config.location());
      ErrorExitMarker.State errorExit = marker.read();
      boolean skipped = restore && errorExit != ErrorExitMarker.State.ABSENT;
      boolean notice = errorExit == ErrorExitMarker.State.PENDING;
      Path crashFile =
          notice ? CrashLog.resolve(config.location().directory(), marker.crashFile()) : null;
      SessionCopy.Result sessionCopy = SessionCopy.Result.NONE;
      if (skipped && !request.multi()) {
        sessionCopy =
            SessionCopy.keep(
                config.location().directory(),
                config.sessions(),
                Instant.now(),
                ProcessHandle.current().pid());
        marker.clear();
      } else if (notice) {
        marker.markShown();
      }
      List<Session> sessions = restore && !skipped ? config.sessions().loadWindows() : List.of();
      try {
        // The first Display reference loads SWT's natives; a failed load also reaches here.
        Display.setAppName("QLogg");
        display = new Display();
      } catch (LinkageError | SWTError e) {
        err.println("qlogg: SWT failed to start: " + LogText.message(e));
        LOG.debug("SWT failed to start", e);
        return Launcher.EXIT_SWT;
      }
      return runWindows(
          display,
          workers,
          options,
          restore,
          without,
          skipped,
          notice,
          crashFile,
          sessionCopy,
          sessions,
          marker);
    } finally {
      if (server != null) {
        server.close();
      }
      // A quit closed them already; a second close would wait again for a file that hangs.
      if (!workers.isClosed()) {
        workers.close();
      }
      if (display != null) {
        MainWindow.awaitClosedBrowsers(display);
        display.dispose();
      }
      releaseSession();
    }
  }

  private void releaseSession() {
    if (sessionLock == null) {
      return;
    }
    try {
      sessionLock.close();
    } catch (IOException e) {
      LOG.warn("Cannot release the session lock: {}", LogText.oneLine(e.getMessage()));
    }
  }

  /**
   * Composes the application on the Display and runs the event loop until every window closes.
   *
   * @return the exit status
   */
  private int runWindows(
      final Display display,
      Workers workers,
      Options options,
      boolean restore,
      boolean without,
      boolean skipped,
      boolean notice,
      Path crashFile,
      SessionCopy.Result sessionCopy,
      List<Session> sessions,
      ErrorExitMarker marker) {
    MemoryBudget budget = MemoryBudget.fromRuntime();
    DocumentServices services =
        new DocumentServices(
            workers,
            new Indexer(workers, IndexSettings.defaults(workers.cpuThreads(), budget)),
            new SearchEngine(
                workers,
                StandardMatchers.INSTANCE,
                SearchSettings.defaults(workers.cpuThreads(), budget)
                    .withMaxResults(preferences.maxResults())),
            BlockCache.fromBudget(budget),
            budget,
            options.defaultCharset(),
            SafePaths.HeldLock.both(
                server == null ? null : server.heldLock(),
                sessionLock == null ? null : sessionLock.heldLock()));
    final SwtThemeService system = SwtThemeService.open(display, preferences.theme());
    views = new WindowViews(display, programs);
    system.setWindows(views);
    final Palette palette =
        ThemeController.resolve(
            preferences.theme(),
            system.systemDark(),
            config.schemes().schemes().find(preferences.view().colors()));
    warmTimeZone(workers);
    // Per-process log pruning.
    if (server != null && logFiles instanceof FileLog fileLog && fileLog.attached()) {
      pruneLogs(workers, fileLog);
    }
    final SwtUiDispatcher ui = new SwtUiDispatcher(display);
    final WindowSet set = new WindowSet(workers, ui, services, config, preferences, system);
    set.setLogging(LogConfigurator.RECENT, logFiles);
    UiFailures failures =
        new UiFailures(
            System::nanoTime,
            set::quit,
            marker,
            new CrashLog(config.location().directory()),
            guides);
    display.setRuntimeExceptionHandler(failures::runtime);
    display.setErrorHandler(failures::error);
    set.setEmbeddedGuide(
        UserGuide.embedded(config.location().mode(), OsTraits.current(), browserData));
    set.setFactory(
        new WindowSet.Factory() {
          @Override
          public ApplicationController create(
              WindowSet owner, WindowGeometry.Request at, boolean maximized) {
            WindowState remembered = owner.settings().state().window();
            return openWindow(
                display,
                owner,
                palette,
                at,
                new WindowGeometry.Request(null, null, remembered.width(), remembered.height()),
                maximized);
          }
        });
    // macOS application menu.
    AppMenu.hook(display, set);
    set.setHandoffHold(
        new HandoffGroups.Hold() {
          @Override
          public void whenClear(Runnable task) {
            ModalShells.whenClear(ui, display, task);
          }
        });
    WindowState remembered = firstWindow(sessions, preferences.state().window());
    final MainWindow window = new MainWindow(display, set.keymap(), palette, programs);
    MainWindowSlot slot = views.add(window);
    ApplicationController controller = new ApplicationController(set, slot);
    slot.attach(controller);
    guides.add(slot);
    window.place(
        new WindowGeometry.Request(request.x(), request.y(), request.width(), request.height()),
        new WindowGeometry.Request(
            remembered.x(), remembered.y(), remembered.width(), remembered.height()));
    boolean sized =
        request.x() != null
            || request.y() != null
            || request.width() != null
            || request.height() != null;
    if (remembered.maximized() && !sized) {
      window.shell().setMaximized(true);
    }
    // Command-line placement, -m windows and windows without the session lock are not saved back.
    if (request.multi() || without) {
      set.rememberNoWindow();
    } else if (sized) {
      set.keepPlacement(controller, remembered);
    }
    window.open();
    final EventLoopWatchdog watchdog =
        EventLoopWatchdog.enabled()
            ? new EventLoopWatchdog(
                workers,
                ui,
                display.getThread(),
                EventLoopWatchdog.INTERVAL_MILLIS,
                EventLoopWatchdog.BOUND_MILLIS,
                EventLoopWatchdog.LOGGING)
            : null;
    // Runs after the loop's first dispatch, which paints the window.
    ui.asyncExec(
        new Runnable() {
          @Override
          public void run() {
            logGeometry(window.shell());
            if (watchdog != null) {
              watchdog.windowOpened();
            }
          }
        });
    if (watchdog != null) {
      watchdog.start();
    }
    Thread hook = registerHook(set, ui, workers);
    try {
      // After the quit's session save, before the instance lock: a new primary takes both at once.
      set.addQuitListener(this::releaseSession);
      if (server != null) {
        set.addQuitListener(server::close);
      }
      if (!sessions.isEmpty()) {
        controller.restoreSession(sessions.get(0));
        for (int i = 1; i < sessions.size(); i++) {
          ApplicationController more = set.openWindow(sessions.get(i).window());
          if (more != null) {
            more.restoreSession(sessions.get(i));
          }
        }
        controller.windowActivated();
      }
      controller.setSessionOwner(restore && !request.multi() && !sessionCopy.failed());
      if (notice) {
        controller.noticeErrorExit(skipped, crashFile);
      }
      if (sessionCopy.failed()) {
        controller.noticeSessionNotKept();
      } else if (sessionCopy.copy() != null) {
        controller.noticeSessionKept(sessionCopy.copy());
      }
      controller.openAtLaunch(request.files(), request.follow());
      if (message != null) {
        controller.noticeUnopenedNames(message);
      }
      if (scriptNotice != null) {
        controller.noticeStartScript(scriptNotice);
      }
      CmdStreams.closeAfterWindow();
      if (server != null) {
        server.deliverTo(
            new InstanceServer.Receiver() {
              @Override
              public boolean deliver(final List<FileRequest> files, final boolean follow) {
                if (set.isQuitting()) {
                  return false;
                }
                ui.asyncExec(
                    new Runnable() {
                      @Override
                      public void run() {
                        set.receiveHandoff(files, follow);
                      }
                    });
                return true;
              }
            });
      }
      if (observer != null) {
        observer.opened(window, controller, workers);
      }
      int status = loop(display, failures, views::anyOpen);
      if (failures.failed() && !failures.quitFailed()) {
        showExitNotice(display, failures.exitText());
      }
      return status;
    } finally {
      removeHook(hook);
    }
  }

  /** Shows the exit notice; a failure to show it is logged at WARN. */
  private void showExitNotice(final Display display, String text) {
    ExitNotice notice = exitNotice;
    if (notice == null) {
      notice =
          new ExitNotice() {
            @Override
            public void show(String message) {
              ErrorExitBox.show(display, message);
            }
          };
    }
    try {
      notice.show(text);
    } catch (Exception | SWTError e) {
      LOG.warn(
          "Exit notice not shown: {}",
          LogText.oneLine(e.getClass().getSimpleName() + ": " + e.getMessage()));
    }
  }

  /**
   * Returns the first window's saved bounds: the session's when it saved any, else the single
   * geometry of {@code qlogg.conf}.
   */
  static WindowState firstWindow(List<Session> sessions, WindowState conf) {
    if (sessions.isEmpty()) {
      return conf;
    }
    WindowState saved = sessions.get(0).window();
    boolean known =
        saved.x() != null || saved.y() != null || saved.width() != null || saved.height() != null;
    return known ? saved : conf;
  }

  /** Creates, places and opens a window after the first one. */
  private ApplicationController openWindow(
      Display display,
      WindowSet set,
      Palette palette,
      WindowGeometry.Request request,
      WindowGeometry.Request persisted,
      boolean maximized) {
    MainWindow window = new MainWindow(display, set.keymap(), palette, programs);
    MainWindowSlot slot = views.add(window);
    ApplicationController controller = new ApplicationController(set, slot);
    slot.attach(controller);
    guides.add(slot);
    window.place(request, persisted);
    if (maximized) {
      window.shell().setMaximized(true);
    }
    window.open();
    return controller;
  }

  /**
   * Loads the default time zone's rules on a {@code qlogg-lifecycle-} worker, so the first file
   * open does not read the JDK time-zone data on the UI thread for the status bar's modified time.
   */
  private static void warmTimeZone(Workers workers) {
    workers.tryStart(
        Workers.Kind.LIFECYCLE,
        new Runnable() {
          @Override
          public void run() {
            ZoneId.systemDefault().getRules();
          }
        });
  }

  /** Runs {@link FileLog#prune} on a {@code qlogg-lifecycle-} worker. */
  private static void pruneLogs(Workers workers, final FileLog fileLog) {
    boolean started =
        workers.tryStart(
            Workers.Kind.LIFECYCLE,
            new Runnable() {
              @Override
              public void run() {
                fileLog.prune(Instant.now(), FileLog::running);
              }
            });
    if (!started) {
      LOG.debug("Old log files not pruned: workers are closed");
    }
  }

  /**
   * Runs the event loop until no main window is open, or until the quit {@link UiFailures} ran
   * failed. A runtime exception or error that leaves {@code readAndDispatch} goes to {@code
   * failures}; the loop continues. The caller disposes the Display, which disposes the shells left.
   *
   * @param display the Display
   * @param failures the Display's handlers
   * @param open reports whether any main window is open, a rebuilt one included
   * @return 0, or {@link Launcher#EXIT_UI_FAILURE} once {@code failures} ran the quit
   */
  static int loop(Display display, UiFailures failures, BooleanSupplier open) {
    while (open.getAsBoolean() && !failures.quitFailed()) {
      if (!dispatch(display, failures)) {
        display.sleep();
      }
    }
    return failures.failed() ? Launcher.EXIT_UI_FAILURE : 0;
  }

  /** Runs one {@code readAndDispatch}; true after a failure, so the loop checks before sleeping. */
  private static boolean dispatch(Display display, UiFailures failures) {
    try {
      return display.readAndDispatch();
    } catch (RuntimeException e) {
      failures.runtime(e);
      return true;
    } catch (Error e) {
      failures.error(e);
      return true;
    }
  }

  /** Registers the JVM shutdown hook that quits when the process is ended without a quit. */
  private Thread registerHook(
      final WindowSet set, final SwtUiDispatcher ui, final Workers workers) {
    CountDownLatch finished = new CountDownLatch(1);
    set.addFinishListener(finished::countDown);
    Runnable release =
        new Runnable() {
          @Override
          public void run() {
            if (server != null) {
              server.close();
            }
          }
        };
    Thread hook =
        workers.shutdownHook(
            new ShutdownHook(
                new Runnable() {
                  @Override
                  public void run() {
                    ui.asyncExec(
                        new Runnable() {
                          @Override
                          public void run() {
                            set.quit();
                          }
                        });
                  }
                },
                finished,
                release,
                ShutdownHook.BOUND,
                workers::liveThreadNames));
    Runtime.getRuntime().addShutdownHook(hook);
    return hook;
  }

  /** Removes the hook after an ordered quit; the JVM may already be running it. */
  private static void removeHook(Thread hook) {
    try {
      Runtime.getRuntime().removeShutdownHook(hook);
    } catch (IllegalStateException e) {
      LOG.debug("Shutdown in progress; the hook stays");
    }
  }

  private static void logGeometry(Shell shell) {
    if (shell.isDisposed() || !LOG.isInfoEnabled()) {
      return;
    }
    Rectangle area = shell.getClientArea();
    Point location = shell.getLocation();
    LOG.info(
        "Main window open: client area {}x{}, location {},{}",
        area.width,
        area.height,
        location.x,
        location.y);
  }
}
