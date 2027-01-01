package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.app.cli.CommandLine;
import io.github.ajdailey.qlogg.app.cli.CommandLineException;
import io.github.ajdailey.qlogg.app.cli.CommandLineParser;
import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.cli.StartupRequest;
import io.github.ajdailey.qlogg.app.cli.Version;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.ipc.HandoffConfigurationException;
import io.github.ajdailey.qlogg.app.ipc.HandoffFailedException;
import io.github.ajdailey.qlogg.app.ipc.InstanceClient;
import io.github.ajdailey.qlogg.app.ipc.InstanceServer;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.text.LogText;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import io.github.ajdailey.qlogg.ui.swt.platform.LaunchDocuments;
import io.github.ajdailey.qlogg.ui.swt.platform.SystemPrograms;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Parses the command line, configures logging, resolves the settings directory and loads the
 * settings, configures the platform, runs the single-instance handoff, opens the debug log file
 * with {@code -l} or {@code log.file}, then hands over to {@link Gui}. All of it runs before the
 * Display exists, so the UI thread never waits on it. Exit statuses: 0 normal or files handed to
 * the running instance, 1 bad command line or settings directory (a refused per-user folder also
 * shows its reason in a {@link StartNotice}), 3 SWT failed to load, 4 UI-thread failures quit the
 * application ({@link UiFailures}).
 *
 * <p>Without {@code -m}, a launch that takes the instance lock becomes the primary and {@link Gui}
 * accepts handoffs; otherwise it hands its files to the primary, waiting for a primary still
 * starting, and exits 0. A launch tries up to 3 handoffs, each after the first once a new primary
 * has written its endpoint, and becomes the primary when it claims the lock a quitting primary
 * released ({@link #awaitSuccessor}). A {@link HandoffConfigurationException} skips that wait. A
 * handoff that fails with no successor, or a settings directory another user owns or can write,
 * logs one WARN and the launch opens its own window without the handoff ({@code Handoff.ALONE}),
 * which restores and saves the session and window placement only if it takes the session lock
 * ({@link Gui}). A handing launch without file arguments first collects the files the platform
 * sends as open-document events ({@link HandoffDocuments}) and keeps them if it then becomes the
 * primary or runs alone; a primary that claims the lock at once receives them through {@code
 * AppMenu}.
 *
 * <p>Records logged after the command line parses and before the debug log file opens are kept
 * ({@link LogConfigurator#holdForFile}) and written into the file first; a launch that hands off or
 * opens no file discards them.
 */
public final class Launcher {
  /** What {@code bin/qlogg} says about this start, for the first window; unset for nothing. */
  static final String NOTICE_PROPERTY = "qlogg.notice";

  static final int EXIT_USAGE = 1;
  static final int EXIT_SWT = 3;
  static final int EXIT_UI_FAILURE = 4;

  /** Handoffs one launch tries; each one after the first needs a new primary. */
  private static final int HANDOFF_ATTEMPTS = 3;

  private static final long SUCCESSOR_POLL_MILLIS = 50;

  private static final Runnable NOTHING =
      new Runnable() {
        @Override
        public void run() {}
      };

  private static final Logger LOG = LoggerFactory.getLogger(Launcher.class);

  private final PrintStream out;
  private final PrintStream err;

  /**
   * Creates the launcher.
   *
   * @param out receives help and version text
   * @param err receives command-line errors
   */
  public Launcher(PrintStream out, PrintStream err) {
    this.out = out;
    this.err = err;
  }

  /**
   * Runs QLogg to completion. A nonzero status is returned before the Display exists, or after
   * {@link UiFailures} ran the quit.
   *
   * @param args the command line
   * @return the exit status
   */
  public int run(String[] args) {
    return run(args, List.of());
  }

  /**
   * Runs QLogg to completion. After a wildcard expansion the launch opens no command-line file
   * ({@link UnopenedNames}). Names it does not open are logged at WARN and shown in a status bar
   * notice in this launch's window, which opens beside a running instance rather than handing off
   * to it.
   *
   * @param args the command line
   * @param expanded the patterns the Java launcher expanded in {@code args}
   * @return the exit status
   */
  public int run(String[] args, List<String> expanded) {
    CommandLine line;
    try {
      line = new CommandLineParser(Path.of("").toAbsolutePath()).parse(args);
    } catch (CommandLineException e) {
      err.println("qlogg: " + e.getMessage());
      err.println("Try 'qlogg --help'.");
      return EXIT_USAGE;
    }
    if (line.action() == CommandLine.Action.HELP) {
      out.print(CommandLineParser.usage());
      return 0;
    }
    if (line.action() == CommandLine.Action.VERSION) {
      out.println("qlogg " + Version.get());
      return 0;
    }
    LogConfigurator.setLevel(line.logLevel());
    LogConfigurator.holdForFile();
    try {
      return start(line, new UnopenedNames(expanded, line.unpassed()));
    } finally {
      LogConfigurator.endHold();
    }
  }

  /** Runs the launch after the command line parsed; ends the log hold before {@link Gui}. */
  private int start(CommandLine line, UnopenedNames unopened) {
    Thread.setDefaultUncaughtExceptionHandler(new FailureLogger());
    StartupRequest request = unopened.apply(line.request());
    String message = unopened.message();
    if (LOG.isDebugEnabled()) {
      for (FileRequest file : request.files()) {
        LOG.debug("Command-line file: {}", LogText.oneLine(file.path()));
      }
    }
    SettingsFolderCheck.warnOnLookupFailure(OsTraits.current().folderTrust());
    Path settings = null;
    if (request.settingsDirectory() != null) {
      settings = SettingsFolderCheck.explicit(request.settingsDirectory(), err);
      if (settings == null) {
        return EXIT_USAGE;
      }
    }
    SettingsLocation location = SettingsLocation.fromSystem(settings);
    StartNotice notice = refusalNotice != null ? refusalNotice : new DesktopStartNotice();
    if (!SettingsFolderCheck.check(location, err, notice)) {
      return EXIT_USAGE;
    }
    boolean browserData = PlatformSetup.apply(OsTraits.current(), location);
    if (LOG.isInfoEnabled()) {
      LOG.info(
          "QLogg {} on Java {} from {}",
          LogText.oneLine(Version.get()),
          LogText.oneLine(Runtime.version()),
          LogText.oneLine(System.getProperty("java.home")));
    }
    ConfigStore config = new ConfigStore(location);
    Preferences preferences = config.load();
    InstanceServer server = null;
    if (!request.multi()) {
      showsMessage = message != null;
      Handoff handoff = handOff(location.directory(), request);
      request = sent;
      if (handoff == Handoff.HANDED) {
        return 0;
      }
      server = handoff == Handoff.PRIMARY ? primary : null;
    }
    try {
      FileLog logFile =
          new FileLog(
              location.directory(),
              FileLog.fileName(server != null, ProcessHandle.current().pid()));
      if (line.logToFile() || preferences.options().debugLogFile()) {
        try {
          logFile.attach();
        } catch (IOException e) {
          LOG.warn("Cannot open the debug log file: {}", LogText.oneLine(e.getMessage()));
        }
      }
      LogConfigurator.endHold();
      return new Gui(
              request, config, preferences, err, null, server, logFile, SystemPrograms.DESKTOP)
          .withMessage(message)
          .withScriptNotice(System.getProperty(NOTICE_PROPERTY))
          .withBrowserData(browserData)
          .run();
    } catch (IOException e) {
      err.println("qlogg: " + LogText.message(e));
      return EXIT_USAGE;
    } finally {
      if (server != null) {
        server.close();
      }
    }
  }

  /** What the single-instance step decided. */
  enum Handoff {
    /** The files went to the running instance. */
    HANDED,
    /** This launch is the primary; {@link #primary} holds the listener. */
    PRIMARY,
    /** This launch opens its own window without the handoff. */
    ALONE
  }

  private InstanceServer primary;

  private LaunchDocuments documentEvents = HandoffDocuments.PLATFORM;

  /** Null for a {@link DesktopStartNotice}, created only past the command line. */
  private StartNotice refusalNotice;

  private Duration publishedWait = InstanceClient.ENDPOINT_WAIT;

  private Duration successorWait = InstanceClient.SUCCESSOR_WAIT;

  private Runnable betweenEndpointReads = NOTHING;

  /** The request {@link #handOff} sent or would send: the command line, with macOS's files. */
  private StartupRequest sent;

  /** True when this launch has a message about names it did not open; {@link #handOff} reads it. */
  private boolean showsMessage;

  /**
   * Returns the listener of a launch that became the primary.
   *
   * @return the listener, or null
   */
  InstanceServer primary() {
    return primary;
  }

  /**
   * Returns the request {@link #handOff} sent or would send; {@link Gui} runs it.
   *
   * @return the request, or null before {@link #handOff}
   */
  StartupRequest sent() {
    return sent;
  }

  /**
   * Sets where a handing launch that names no file takes the platform's open-document events from.
   *
   * @param events the events; {@link HandoffDocuments#PLATFORM} by default
   * @return this launcher
   */
  Launcher withDocumentEvents(LaunchDocuments events) {
    documentEvents = events;
    return this;
  }

  /**
   * Sets where a refused per-user settings folder is shown besides standard error.
   *
   * @param notice the notice; a {@link DesktopStartNotice} by default
   * @return this launcher
   */
  Launcher withRefusalNotice(StartNotice notice) {
    refusalNotice = notice;
    return this;
  }

  /**
   * Sets the bounds of {@link #awaitSuccessor}.
   *
   * @param published how long the failed primary's endpoint may stay published; {@link
   *     InstanceClient#ENDPOINT_WAIT} by default
   * @param successor the longest wait; {@link InstanceClient#SUCCESSOR_WAIT} by default
   * @return this launcher
   */
  Launcher withSuccessorWait(Duration published, Duration successor) {
    publishedWait = published;
    successorWait = successor;
    return this;
  }

  /**
   * Sets a step {@link #awaitSuccessor} runs in each poll between reading the endpoint and checking
   * whether an endpoint file is present.
   *
   * @param step the step; does nothing by default
   * @return this launcher
   */
  Launcher withBetweenEndpointReads(Runnable step) {
    betweenEndpointReads = step;
    return this;
  }

  /**
   * Becomes the primary instance, or hands the files to it. A launch with a message about names it
   * did not open runs {@link Handoff#ALONE} beside a running primary instead, so the message shows
   * in its own window.
   */
  Handoff handOff(Path directory, StartupRequest request) {
    sent = request;
    try {
      SafePaths.settingsDirectory(directory);
    } catch (IOException e) {
      LOG.warn("Single-instance handoff off: {}", LogText.oneLine(e.getMessage()));
      return Handoff.ALONE;
    }
    try {
      primary = InstanceServer.claim(directory);
    } catch (IOException e) {
      LOG.warn("Single-instance handoff off: {}", LogText.oneLine(e.getMessage()));
      return Handoff.ALONE;
    }
    if (primary != null) {
      return Handoff.PRIMARY;
    }
    if (showsMessage) {
      LOG.info("An instance is running; this launch opens its own window for its message");
      return Handoff.ALONE;
    }
    sent = HandoffDocuments.beforeHandoff(request, documentEvents);
    grantForeground();
    for (int attempt = 1; ; attempt++) {
      try {
        InstanceClient.handOff(directory, sent.files(), sent.follow());
        if (LOG.isInfoEnabled()) {
          LOG.info("Handed {} files to the running instance", sent.files().size());
        }
        return Handoff.HANDED;
      } catch (IOException e) {
        boolean next =
            e instanceof HandoffFailedException failed
                && attempt < HANDOFF_ATTEMPTS
                && awaitSuccessor(directory, failed.endpointId());
        if (primary != null) {
          return Handoff.PRIMARY;
        }
        if (!next) {
          LOG.warn(
              "Handoff to the running instance failed; opening a window: {}",
              LogText.oneLine(e.getMessage()));
          return Handoff.ALONE;
        }
      }
    }
  }

  /**
   * Polls for what follows a failed handoff: this launch claims the lock, leaving {@link #primary}
   * set, or another launch claims it and writes a new endpoint. Launches fail together when a
   * primary ends, some before it releases the lock, so one claim attempt is not enough. A claim
   * that throws is logged at debug and tried again at the next poll: on Windows another launch's
   * read can hold the endpoint file the claim deletes.
   *
   * <p>The wait ends after {@code publishedWait} while an endpoint file is present, the failed one
   * or one {@code EndpointFile} refuses, and after {@code successorWait} while none is: a successor
   * that has taken the lock but not yet written its endpoint gets the longer bound. A primary that
   * dies releases the lock to the next poll's claim, so neither bound delays that takeover. A poll
   * ends the wait only when its reading, the endpoint and whether a file is present, matches the
   * previous poll's: a successor can delete the failed endpoint and write its own between the two
   * reads of one poll, which reads as no endpoint with a file present.
   *
   * @param tried the endpoint the failed handoff read, or null
   * @return false when neither happened within the bounds
   */
  private boolean awaitSuccessor(Path directory, String tried) {
    long start = System.nanoTime();
    String previous = null;
    try {
      while (true) {
        try {
          primary = InstanceServer.claim(directory);
          if (primary != null) {
            return true;
          }
        } catch (IOException e) {
          if (LOG.isDebugEnabled()) {
            LOG.debug("No claim after the failed handoff: {}", LogText.oneLine(e.getMessage()));
          }
        }
        String now = InstanceClient.endpointId(directory);
        if (now != null && !now.equals(tried)) {
          return true;
        }
        betweenEndpointReads.run();
        long waited = System.nanoTime() - start;
        boolean missing = InstanceClient.endpointMissing(directory);
        String reading = missing + " " + now;
        boolean steady = reading.equals(previous);
        previous = reading;
        Duration bound = missing ? successorWait : publishedWait;
        if (steady && waited >= bound.toNanos()) {
          return false;
        }
        Thread.sleep(SUCCESSOR_POLL_MILLIS);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  /** Lets the running instance raise its window; a failure leaves the handoff to go ahead. */
  private static void grantForeground() {
    try {
      OsTraits.current().foregroundRights().grantAny();
    } catch (IOException e) {
      if (LOG.isDebugEnabled()) {
        LOG.debug(
            "The running instance may not come to the front: {}", LogText.oneLine(e.getMessage()));
      }
    }
  }

  /** Logs a failure that escaped a task or a thread. */
  static final class FailureLogger implements Thread.UncaughtExceptionHandler {
    @Override
    public void uncaughtException(Thread thread, Throwable error) {
      LOG.error("Unhandled failure on thread {}", LogText.oneLine(thread.getName()), error);
    }
  }
}
