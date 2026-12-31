package io.github.ajdailey.qlogg.app.controller;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.PositionStore;
import io.github.ajdailey.qlogg.app.config.Session;
import io.github.ajdailey.qlogg.app.config.SessionStore;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import io.github.ajdailey.qlogg.core.concurrent.OpenTurns;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.io.PathCase;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.model.DocumentServices;
import io.github.ajdailey.qlogg.core.model.LogDocument;
import io.github.ajdailey.qlogg.core.model.MarkComments;
import io.github.ajdailey.qlogg.core.search.MutableLineSet;
import io.github.ajdailey.qlogg.core.text.LogText;
import io.github.ajdailey.qlogg.core.watch.FileChange;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Opens, pastes, reopens and restores documents for one window on {@code qlogg-index-} workers and
 * hands each opened {@link LogDocument} to an {@link OpenListener} on the UI thread.
 *
 * <p>Claim protocol: the worker adds each opened document to {@code unclaimed}, then checks {@link
 * #close}'s flag and closes the document itself when it is set. The UI-side task delivers the
 * document only while the flag is clear and only when it removes it from {@code unclaimed}. After
 * {@link #close}, {@link #closeUnclaimed} on a worker closes what is left. Whichever of the worker,
 * the UI task and the sweep removes a document owns it, so a document opened after the window
 * closes is never leaked. Open and restore loops stop before their next file once closed.
 *
 * <p>{@link OpenTurns} opens the files of one open or restore in order and goes on past a file that
 * does not answer. Such a file is delivered late: in its place among the tabs ({@link OpenOrder}),
 * without taking the focus.
 *
 * <p>Every method except {@link #closeUnclaimed} runs on the UI thread. Listener calls run on the
 * UI thread and never after {@link #close}.
 */
final class DocumentOpener {
  /** Receives the outcome of each open on the UI thread, while the window is open. */
  interface OpenListener {
    /** A file or pasted text opened; the listener owns the document and must close it. */
    void opened(LogDocument document, Opening opening);

    /**
     * A file did not open; {@code path} is the path as requested, {@code message} names it and the
     * reason. {@code requested} is true for a {@link Source#COMMAND} open.
     */
    void openFailed(Path path, String message, boolean requested);

    /** Pasted text did not open. */
    void pasteFailed(String message);

    /**
     * A tab's file reopened; the listener owns the document and must close it.
     *
     * @param old the tab's controller
     * @param document the reopened document
     * @param change the change on disk, or null for a reload
     * @param carried how the marks reached the document; its map moves the caret and history
     */
    void reopened(
        DocumentController old, LogDocument document, FileChange change, LineCarry.Carried carried);

    /** A tab's file did not reopen; {@code change} is null for a reload. */
    void reopenFailed(DocumentController old, FileChange change, String message);

    /**
     * A restored rotated set left out marks whose member is absent from the set; called after the
     * tab's {@link #opened}.
     */
    default void marksLeftOut(Path path, long marks) {}

    /**
     * Shows the tab a restore ends on: the session's active tab, else the last restored one; called
     * after every restored tab's {@link #opened}.
     */
    void restoredActive(Path path);

    /**
     * The session's last tab was handled, except those that have not answered yet; called after
     * {@link #restoredActive}.
     */
    default void restoreFinished() {}

    /**
     * A session's file did not open for good or was given up, so its entry leaves the session. An
     * entry whose file opened comes with {@link Opening#entry}.
     *
     * @param tab the session's entry
     */
    default void dropped(Session.Tab tab) {}

    /**
     * Ends {@link #adopt}; called on the UI thread.
     *
     * @param document the restored document
     * @param taken true when the tab took it over or was closed; false when that failed, so the
     *     session's entry has to stay
     * @param complete false when marks were left out and no other call reported it
     */
    default void adopted(LogDocument document, boolean taken, boolean complete) {}

    /**
     * Returns the entry of the restored session whose file could not be opened, for a file the user
     * opens.
     *
     * @param request the file
     * @return the entry, or null
     */
    Session.Tab keptEntry(FileRequest request);

    /**
     * Returns the window's shown tab.
     *
     * @return the tab, or null
     */
    DocumentController shownTab();

    /**
     * Returns the window's tab of a file.
     *
     * @param path the document's path
     * @return the tab, or null
     */
    DocumentController tabOf(Path path);

    /**
     * The files an open or restore went on past changed: one more has not answered, or one did.
     *
     * @param files those still waited for, empty for none
     */
    default void waiting(List<Path> files) {}

    /**
     * A session's file did not open although it may still be there, so its entry has to stay.
     * Called in place of {@link #dropped}.
     *
     * @param tab the session's entry
     */
    default void unreachable(Session.Tab tab) {}

    /** Session files were not started, since too many others do not answer; each entry stays. */
    default void notTried(int files) {}

    /** A drop held folders, which were not opened; called after the drop's files. */
    default void foldersSkipped() {}

    /**
     * The final file of an open did not open; {@code path} is the last one that did, delivered with
     * {@link Opening#last} false, or null when none did. Called after every file's {@link #opened}
     * or {@link #openFailed}.
     *
     * @param path the last file opened, or null
     * @param source what started the open
     */
    default void openEnded(Path path, Source source) {}
  }

  /** What started an open. */
  enum Source {
    /** A command in the window: File > Open, a recent file, a drop, a path at the caret. */
    COMMAND,
    /** The command line of the launch that created the window; one open per window. */
    LAUNCH,
    /** Another launch, or a file the system opens with QLogg. */
    HANDOFF,
    /** A session restore. */
    SESSION
  }

  /**
   * How an opened document is shown.
   *
   * @param line the 1-based line to go to, or 0
   * @param follow true to follow
   * @param marksCopied true when session marks were added
   * @param marksComplete false when the {@code RESULTS} share refused part of them
   * @param source what started the open; {@link Source#COMMAND} for pasted text
   * @param timeOffset the restored tab's time offset in nanoseconds, else 0
   * @param syncGroup the restored tab's time sync group number, else 0
   * @param last true for the final file of an open and for pasted text; false for the earlier files
   *     of a multi-file open, a late file and a restored tab
   * @param late the order the file belongs in when it is late, else null
   * @param index the file's position in {@code late}
   * @param entry the session's entry whose parts the document holds: a restored tab's, or a kept
   *     one of a file the user opened; else null
   */
  record Opening(
      long line,
      boolean follow,
      boolean marksCopied,
      boolean marksComplete,
      Source source,
      long timeOffset,
      int syncGroup,
      boolean last,
      OpenOrder late,
      int index,
      Session.Tab entry) {}

  /** A file's turn and its position in the order of its open. */
  private record Place(OpenTurns.Turn<LogDocument> turn, OpenOrder order, int index) {}

  /**
   * A file the open went on past.
   *
   * @param entry the session's entry, or for a file the user opened one to save it with
   * @param restored true for an entry of the restored session
   */
  private record Waiting(Place place, Path path, Session.Tab entry, boolean restored) {}

  private static final Logger LOG = LoggerFactory.getLogger(DocumentOpener.class);

  private static final int MARK_COPY_BATCH = 4096;

  private final Workers workers;
  private final UiDispatcher ui;
  private final ConfigStore config;
  private final OpenListener listener;
  private final BooleanSupplier keepClosed;
  private final AtomicInteger waiting;
  private final PathCase names;
  private final boolean ignoreCase;
  private final BooleanSupplier closing =
      new BooleanSupplier() {
        @Override
        public boolean getAsBoolean() {
          return closed;
        }
      };

  /** Confined to the UI thread. */
  private final List<Waiting> waitingFiles = new ArrayList<Waiting>();

  private final Set<LogDocument> unclaimed = ConcurrentHashMap.newKeySet();
  // Set on the UI thread before the close sweep; read by workers after adding to unclaimed.
  private volatile boolean closed;

  /**
   * Creates an opener.
   *
   * @param workers the thread owner
   * @param ui the UI-thread dispatcher
   * @param config the settings store; its {@code PositionStore} holds forced encodings, and its
   *     file name case rule spells each opened path and finds a rotated set's files
   * @param listener receives the opened documents
   * @param keepClosed read at each open: true opens the file only for each read
   * @param waiting the count of files that have not answered, shared by the windows
   */
  DocumentOpener(
      Workers workers,
      UiDispatcher ui,
      ConfigStore config,
      OpenListener listener,
      BooleanSupplier keepClosed,
      AtomicInteger waiting) {
    this.keepClosed = keepClosed;
    this.waiting = waiting;
    this.names = config.pathCase();
    this.ignoreCase = names.ignoreCase();
    this.workers = workers;
    this.ui = ui;
    this.config = config;
    this.listener = listener;
  }

  /**
   * Opens files one after another ({@link OpenTurns}), each with its remembered forced encoding.
   *
   * @param files the files, in the order given
   * @param follow true to follow each one
   * @param source what started the open
   * @param services the services the documents open with
   * @return false when no worker started, so no listener call follows
   */
  boolean open(List<FileRequest> files, boolean follow, Source source, DocumentServices services) {
    return open(files, follow, source, false, services);
  }

  /**
   * Opens dropped paths as {@link #open} does, skipping folders on the worker; when it skips one,
   * {@link OpenListener#foldersSkipped} follows.
   *
   * @param paths the dropped paths, in the order given
   * @param services the services the documents open with
   */
  void openDropped(List<Path> paths, DocumentServices services) {
    List<FileRequest> files = new ArrayList<FileRequest>();
    for (Path path : paths) {
      files.add(new FileRequest(path, 0));
    }
    open(files, false, Source.COMMAND, true, services);
  }

  private boolean open(
      List<FileRequest> files,
      final boolean follow,
      final Source source,
      final boolean dropped,
      final DocumentServices services) {
    if (closed || files.isEmpty()) {
      return false;
    }
    final List<FileRequest> requests = List.copyOf(files);
    final DocumentController shownNow = files.size() == 1 ? listener.shownTab() : null;
    final List<Session.Tab> entries = new ArrayList<Session.Tab>();
    for (FileRequest request : requests) {
      entries.add(listener.keptEntry(request));
    }
    boolean started =
        workers.tryStart(
            Workers.Kind.INDEX,
            new Runnable() {
              @Override
              public void run() {
                final AtomicBoolean skipped = new AtomicBoolean();
                LogDocument delivered = null;
                boolean lastDelivered = false;
                OpenTurns<LogDocument> turns = new OpenTurns<LogDocument>(workers, waiting);
                final OpenOrder order = new OpenOrder(requests.size(), shownNow);
                List<Waiting> late = new ArrayList<Waiting>();
                for (int i = 0; i < requests.size() && !closed; i++) {
                  final FileRequest request = requests.get(i);
                  final int index = i;
                  final boolean last = i == requests.size() - 1;
                  final Session.Tab entry = entries.get(i);
                  OpenTurns.Turn<LogDocument> turn =
                      turns.next(
                          new OpenTurns.OneFile<LogDocument>() {
                            @Override
                            @WorkerThread
                            public LogDocument open(OpenTurns.Turn<LogDocument> mine) {
                              if (dropped && Files.isDirectory(request.path())) {
                                if (mine.arrive()) {
                                  skipped.set(true);
                                } else {
                                  postFoldersSkipped();
                                }
                                return null;
                              }
                              Place place = new Place(mine, order, index);
                              try {
                                return load(
                                    request.path(),
                                    request.line(),
                                    follow || entry != null && entry.follow(),
                                    entry,
                                    services,
                                    source,
                                    last,
                                    request.rotated(),
                                    place);
                              } finally {
                                postEnded(place);
                              }
                            }
                          },
                          OpenTurns.MAX_ALL);
                  if (turn == null) {
                    break;
                  }
                  if (turn.skipped()) {
                    failed(
                        request.path(),
                        new IOException(UiText.OPEN_TOO_MANY_SILENT.text()),
                        source,
                        turn);
                  } else if (turn.late()) {
                    late.add(
                        new Waiting(
                            new Place(turn, order, index),
                            request.path(),
                            opened(request, follow),
                            false));
                  } else if (turn.document() != null) {
                    delivered = turn.document();
                    lastDelivered = last;
                  }
                }
                postWaiting(late);
                if (!lastDelivered) {
                  final Path shown = delivered == null ? null : delivered.path();
                  post(
                      new Runnable() {
                        @Override
                        public void run() {
                          listener.openEnded(shown, source);
                        }
                      });
                }
                if (skipped.get()) {
                  postFoldersSkipped();
                }
              }
            });
    if (!started) {
      LOG.warn("Cannot open {} files: workers are closed", requests.size());
    }
    return started;
  }

  /**
   * Encodes and charges text on a worker, at most {@code limit} UTF-8 bytes; a refusal reports
   * {@link OpenListener#pasteFailed} with {@link UiText#NOTICE_CLIPBOARD_TOO_LARGE}.
   *
   * @param name the tab's name
   * @param text the text
   * @param limit the largest text in UTF-8 bytes
   * @param services the services the document opens with
   */
  void paste(
      final String name, final String text, final long limit, final DocumentServices services) {
    if (closed) {
      return;
    }
    boolean started =
        workers.tryStart(
            Workers.Kind.INDEX,
            new Runnable() {
              @Override
              public void run() {
                pasted(name, text, limit, services);
              }
            });
    if (!started) {
      LOG.debug("Clipboard not opened: workers are closed");
    }
  }

  /**
   * Reopens a tab's file on a worker. A reload ({@code change} null) copies the old document's
   * marks and their comments into the new one on the worker; a roll-over ({@code ROLLED}) and a
   * change of {@code rotated} copy them through a {@link LineCarry} map.
   *
   * @param old the tab's controller
   * @param change the change on disk, or null for a reload
   * @param rotated true to open the rotated set, false for one file
   * @param services the services the document opens with
   * @return false when no worker started, so no listener call follows
   */
  boolean reopen(
      final DocumentController old,
      final FileChange change,
      final boolean rotated,
      final DocumentServices services) {
    if (closed) {
      return false;
    }
    final boolean toggled = rotated != (old.document().files() != null);
    final Path path = LineCarry.reopenPath(old.document(), toggled);
    return workers.tryStart(
        Workers.Kind.INDEX,
        new Runnable() {
          @Override
          public void run() {
            try {
              final LogDocument document = openRemembered(path, services, rotated);
              if (!register(document)) {
                return;
              }
              final LineCarry.Carried carried =
                  LineCarry.carry(old.document(), document, change, toggled, closing);
              deliver(
                  document,
                  new Runnable() {
                    @Override
                    public void run() {
                      listener.reopened(old, document, change, carried);
                    }
                  });
            } catch (IOException e) {
              final String message = LogText.message(e);
              // A reopen a check started runs again at the next check while the tab is open; a
              // reload runs again only when the file changes, so its failure warns.
              if (change != null && !closed && !old.document().status().closed()) {
                LOG.debug(
                    "Cannot reload {} yet, retrying at the next check: {}",
                    LogText.oneLine(path),
                    message);
              } else {
                LOG.warn("Cannot reload {}: {}", LogText.oneLine(path), message);
              }
              post(
                  new Runnable() {
                    @Override
                    public void run() {
                      listener.reopenFailed(old, change, message);
                    }
                  });
            }
          }
        });
  }

  /**
   * Opens a session's tabs one after another ({@link OpenTurns}), each with its name, follow state
   * and marks, then reports the active tab. An entry that is not a path is logged and skipped.
   *
   * @param session the session
   * @param services the services the documents open with
   */
  void restore(Session session, final DocumentServices services) {
    if (closed || session.tabs().isEmpty()) {
      return;
    }
    final List<Path> paths = new ArrayList<Path>();
    final List<Session.Tab> tabs = new ArrayList<Session.Tab>();
    for (Session.Tab tab : session.tabs()) {
      if (tab.derived() != null) {
        // Filter tabs derive again once their parent opens (SessionFilterTabs).
        continue;
      }
      try {
        paths.add(Path.of(tab.path()));
        tabs.add(tab);
      } catch (InvalidPathException e) {
        LOG.warn("Session entry is not a path: {}", LogText.oneLine(e.getReason()));
        listener.dropped(tab);
      }
    }
    final Session.Tab shown = session.active() >= 0 ? session.tabs().get(session.active()) : null;
    boolean started =
        workers.tryStart(
            Workers.Kind.INDEX,
            new Runnable() {
              @Override
              public void run() {
                try {
                  restoreTabs();
                } finally {
                  // Launch files wait for this call (ApplicationController.openAtLaunch).
                  post(
                      new Runnable() {
                        @Override
                        public void run() {
                          listener.restoreFinished();
                        }
                      });
                }
              }

              @WorkerThread
              private void restoreTabs() {
                LogDocument activeDocument = null;
                LogDocument delivered = null;
                OpenTurns<LogDocument> turns = new OpenTurns<LogDocument>(workers, waiting);
                final OpenOrder order = new OpenOrder(tabs.size(), null);
                List<Waiting> late = new ArrayList<Waiting>();
                List<Session.Tab> skipped = new ArrayList<Session.Tab>();
                Set<Path> silent = new HashSet<Path>();
                for (int i = 0; i < tabs.size() && !closed; i++) {
                  final Session.Tab tab = tabs.get(i);
                  final int index = i;
                  OpenTurns.Turn<LogDocument> turn =
                      turns.next(
                          new OpenTurns.OneFile<LogDocument>() {
                            @Override
                            @WorkerThread
                            public LogDocument open(OpenTurns.Turn<LogDocument> mine) {
                              return restoreTab(
                                  paths.get(index), tab, services, new Place(mine, order, index));
                            }
                          },
                          // A file of another folder is tried past the limit too.
                          silent.contains(paths.get(i).getParent())
                              ? OpenTurns.MAX_SESSION
                              : OpenTurns.MAX_ALL);
                  if (turn == null) {
                    break;
                  }
                  if (turn.skipped()) {
                    skipped.add(tab);
                  } else if (turn.late()) {
                    late.add(new Waiting(new Place(turn, order, index), paths.get(i), tab, true));
                    silent.add(paths.get(i).getParent());
                  }
                  LogDocument document = turn.document();
                  if (document != null) {
                    delivered = document;
                  }
                  if (tab == shown) {
                    activeDocument = document;
                  }
                }
                postSkipped(skipped);
                postWaiting(late);
                if (activeDocument == null) {
                  activeDocument = delivered;
                }
                if (activeDocument != null) {
                  final Path target = activeDocument.path();
                  post(
                      new Runnable() {
                        @Override
                        public void run() {
                          listener.restoredActive(target);
                        }
                      });
                }
              }
            });
    if (!started) {
      LOG.warn("Session not restored: workers are closed");
    }
  }

  /** Keeps the session's files that were not started. */
  @WorkerThread
  private void postSkipped(final List<Session.Tab> skipped) {
    if (skipped.isEmpty()) {
      return;
    }
    LOG.warn("{} session files not opened: too many files do not answer", skipped.size());
    post(
        new Runnable() {
          @Override
          public void run() {
            for (Session.Tab tab : skipped) {
              listener.unreachable(tab);
            }
            listener.notTried(skipped.size());
          }
        });
  }

  /** Opens one session tab and reports its name; runs on its worker. */
  @WorkerThread
  private LogDocument restoreTab(
      Path file, final Session.Tab tab, DocumentServices services, Place place) {
    LogDocument document = null;
    try {
      document =
          load(file, 0, tab.follow(), tab, services, Source.SESSION, false, tab.rotated(), place);
      return document;
    } finally {
      if (document == null) {
        postNotOpened(tab, gone(file), place.turn());
      }
      postEnded(place);
    }
  }

  @WorkerThread
  private void postNotOpened(
      final Session.Tab tab, final boolean gone, final OpenTurns.Turn<LogDocument> turn) {
    post(
        new Runnable() {
          @Override
          public void run() {
            if (turn.dropped()) {
              return;
            }
            if (gone) {
              listener.dropped(tab);
            } else {
              listener.unreachable(tab);
            }
          }
        });
  }

  /**
   * Reports whether a file is not there: its folder answers and holds other names, or the name is a
   * folder's. An empty folder does not count: on Linux a drive that is not mounted leaves one.
   */
  @WorkerThread
  private static boolean gone(Path file) {
    if (Files.isDirectory(file)) {
      return true;
    }
    Path folder = file.toAbsolutePath().getParent();
    if (folder == null || !Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
      return false;
    }
    try (DirectoryStream<Path> names = Files.newDirectoryStream(folder)) {
      return names.iterator().hasNext();
    } catch (IOException | DirectoryIteratorException e) {
      return false;
    }
  }

  /** Returns a session entry for a file the user opened. */
  private static Session.Tab opened(FileRequest request, boolean follow) {
    return new Session.Tab(
        request.path().toAbsolutePath().normalize().toString(),
        "",
        follow,
        new long[0],
        List.of(),
        0,
        0,
        request.rotated(),
        List.of(),
        null);
  }

  /** Ends a file's place after its other posts, so it is waited for no more. */
  @WorkerThread
  private void postEnded(final Place place) {
    post(
        new Runnable() {
          @Override
          public void run() {
            place.order().end(place.index());
            boolean removed = false;
            for (Waiting file : new ArrayList<Waiting>(waitingFiles)) {
              if (file.place().order() == place.order() && file.place().index() == place.index()) {
                removed |= waitingFiles.remove(file);
              }
            }
            if (removed) {
              listener.waiting(waitingPaths());
            }
          }
        });
  }

  private List<Path> waitingPaths() {
    List<Path> files = new ArrayList<Path>();
    for (Waiting file : waitingFiles) {
      files.add(file.path());
    }
    return files;
  }

  /**
   * A file the user opened that is waited for.
   *
   * @param entry a session entry to save it with
   * @param earlier the open tab it goes right of, or null
   * @param later without {@code earlier}, the open tab it goes left of, or null for the last place
   */
  record WaitingTab(Session.Tab entry, DocumentController earlier, DocumentController later) {}

  /** Returns the files the user opened that are waited for, in the order of their opens. */
  List<WaitingTab> openedAndWaiting(WindowTabs tabs) {
    List<WaitingTab> entries = new ArrayList<WaitingTab>();
    for (Waiting file : waitingFiles) {
      if (!file.restored()) {
        OpenOrder order = file.place().order();
        int index = file.place().index();
        entries.add(
            new WaitingTab(file.entry(), order.earlier(index, tabs), order.later(index, tabs)));
      }
    }
    return entries;
  }

  @WorkerThread
  private void postFoldersSkipped() {
    post(
        new Runnable() {
          @Override
          public void run() {
            listener.foldersSkipped();
          }
        });
  }

  /**
   * Lets a document a session restored take over a tab of its file that another open showed first:
   * the tab's marks and comments join the session's, and the tab keeps its place, line and labels
   * as at a reload. A set shown for a session's single file stays and takes the marks. When the tab
   * is replaced meanwhile, its replacement is taken over instead. Call on the UI thread; {@link
   * OpenListener#adopted} follows unless the window closes.
   *
   * @param shown the open tab
   * @param document the restored document, owned by this opener from here on
   * @param complete false when the document lacks marks of its entry already
   * @return false when the workers are closed, and the caller keeps the document
   */
  boolean adopt(
      final DocumentController shown, final LogDocument document, final boolean complete) {
    return workers.tryStart(
        Workers.Kind.INDEX,
        new Runnable() {
          @Override
          public void run() {
            if (!register(document)) {
              return;
            }
            boolean ended = false;
            try {
              LogDocument open = shown.document();
              boolean set = open.files() != null && document.files() == null;
              LineCarry.Carried carried =
                  set
                      ? LineCarry.intoSet(document, open, closing)
                      : LineCarry.carry(
                          open,
                          document,
                          null,
                          (open.files() == null) != (document.files() == null),
                          closing);
              ended = carried != null;
              if (ended) {
                deliverAdopted(shown, document, set, carried, complete);
              }
            } finally {
              if (!ended) {
                closeDropped(document);
                post(
                    new Runnable() {
                      @Override
                      public void run() {
                        listener.adopted(document, false, true);
                      }
                    });
              }
            }
          }
        });
  }

  @WorkerThread
  private void deliverAdopted(
      final DocumentController shown,
      final LogDocument document,
      final boolean set,
      final LineCarry.Carried carried,
      final boolean complete) {
    deliver(
        document,
        new Runnable() {
          @Override
          public void run() {
            DocumentController now = listener.tabOf(document.path());
            if (now != null && now != shown) {
              if (!adopt(now, document, complete)) {
                closeLater(document);
                listener.adopted(document, false, true);
              }
              return;
            }
            boolean kept = complete && carried.marksComplete();
            if (now == null || set) {
              closeLater(document);
            }
            if (now != null && set) {
              shown.marksAdded();
            } else if (now != null) {
              listener.reopened(
                  shown,
                  document,
                  null,
                  new LineCarry.Carried(carried.map(), kept, carried.droppedMarks()));
              kept = true;
            }
            listener.adopted(document, true, kept || now == null);
          }
        });
  }

  /** Closes a document no listener is to receive, on its own worker. */
  @WorkerThread
  private void closeDropped(LogDocument document) {
    if (unclaimed.remove(document)) {
      document.close(LogDocument.CLOSE_BOUND);
    }
  }

  private void closeLater(LogDocument document) {
    if (!workers.tryStart(Workers.Kind.LIFECYCLE, document::close)) {
      LOG.warn("Cannot close {}: workers are closed", LogText.oneLine(document.path()));
    }
  }

  /** Reports the files that still have not answered, if any. */
  @WorkerThread
  private void postWaiting(final List<Waiting> late) {
    if (late.isEmpty()) {
      return;
    }
    post(
        new Runnable() {
          @Override
          public void run() {
            boolean added = false;
            for (Waiting file : late) {
              if (!file.place().order().ended(file.place().index())) {
                LOG.warn("Still waiting for {}", LogText.oneLine(file.path()));
                added |= waitingFiles.add(file);
              }
            }
            if (added) {
              listener.waiting(waitingPaths());
            }
          }
        });
  }

  /** Reports whether a file {@link OpenListener#waiting} named has not answered yet. */
  boolean waitsForFiles() {
    return !waitingFiles.isEmpty();
  }

  /**
   * Stops waiting for the files {@link OpenListener#waiting} named: one that answers later is
   * closed without a tab, and a session entry counts as handled. Call on the UI thread.
   *
   * @return the files given up
   */
  List<Path> giveUpWaiting() {
    List<Path> files = waitingPaths();
    List<Waiting> dropped = new ArrayList<Waiting>(waitingFiles);
    waitingFiles.clear();
    for (Waiting file : dropped) {
      file.place().turn().drop();
      LOG.info("No longer waiting for {}", LogText.oneLine(file.path()));
      if (file.restored()) {
        listener.dropped(file.entry());
      }
    }
    if (!files.isEmpty()) {
      listener.waiting(List.of());
    }
    return files;
  }

  /**
   * Stops delivering documents: running opens close what they open from now on and start no further
   * file. Call on the UI thread before {@link #closeUnclaimed}.
   */
  void close() {
    closed = true;
  }

  /**
   * Reports whether {@link #close} ran.
   *
   * @return true once closed
   */
  boolean isClosed() {
    return closed;
  }

  /**
   * Closes documents a worker opened but the listener never received; runs on a worker after {@link
   * #close}.
   */
  @WorkerThread
  void closeUnclaimed() {
    for (LogDocument document : new ArrayList<LogDocument>(unclaimed)) {
      if (unclaimed.remove(document)) {
        document.close(LogDocument.CLOSE_BOUND);
      }
    }
  }

  /** Counts documents opened but not yet delivered or closed. */
  int unclaimedCount() {
    return unclaimed.size();
  }

  /**
   * Opens a file as {@link #read} does. An unchecked exception goes on to the thread's handler,
   * after the file was reported as not opened.
   */
  @WorkerThread
  private LogDocument load(
      Path path,
      long line,
      boolean follow,
      Session.Tab tab,
      DocumentServices services,
      Source source,
      boolean last,
      boolean rotated,
      Place place) {
    boolean ended = false;
    try {
      LogDocument document = read(path, line, follow, tab, services, source, last, rotated, place);
      ended = true;
      return document;
    } finally {
      if (!ended) {
        failed(path, new IOException(UiText.OPEN_INTERNAL_ERROR.text()), source, place.turn());
      }
    }
  }

  /**
   * Opens a file and adds a restored tab's marks and their comments; runs on a worker.
   *
   * @param tab the restored tab, or null
   * @param last the delivered {@link Opening#last}
   * @param rotated true to open the rotated set
   * @param place the file's turn and its position in the open
   * @return the document, or null when it did not open or the window closed
   */
  @WorkerThread
  private LogDocument read(
      Path path,
      long line,
      boolean follow,
      Session.Tab tab,
      DocumentServices services,
      Source source,
      boolean last,
      boolean rotated,
      Place place) {
    try {
      final LogDocument document = openRemembered(path, services, rotated);
      if (!register(document)) {
        return null;
      }
      boolean copied = false;
      boolean marksComplete = true;
      long leftOut = 0;
      if (tab != null && tab.marks().length > 0) {
        copied = true;
        marksComplete =
            SessionStore.addRanges(tab.marks(), SessionStore.lineLimit(document), document.marks());
        marksComplete &= document.markComments().addAll(tab.comments(), document.marks());
      }
      if (tab != null && !tab.members().isEmpty()) {
        copied = true;
        SetSessions.Restored restored = SetSessions.restore(document, tab.members(), closing);
        marksComplete &= restored.complete();
        leftOut = restored.droppedMarks();
      }
      boolean inTime = place.turn().arrive();
      if (place.turn().dropped()) {
        closeDropped(document);
        return null;
      }
      place.order().opened(place.index(), document.path());
      final Opening opening =
          new Opening(
              line,
              follow,
              copied,
              marksComplete,
              source,
              tab == null ? 0 : tab.timeOffset(),
              tab == null ? 0 : tab.syncGroup(),
              last && inTime,
              inTime ? null : place.order(),
              place.index(),
              tab);
      deliver(
          document,
          new Runnable() {
            @Override
            public void run() {
              if (place.turn().dropped()) {
                closeLater(document);
              } else {
                listener.opened(document, opening);
              }
            }
          });
      if (leftOut > 0) {
        final Path shown = document.path();
        final long marks = leftOut;
        post(
            new Runnable() {
              @Override
              public void run() {
                if (!place.turn().dropped()) {
                  listener.marksLeftOut(shown, marks);
                }
              }
            });
      }
      return document;
    } catch (IOException e) {
      failed(path, e, source, place.turn());
      return null;
    }
  }

  @WorkerThread
  private void failed(
      final Path path, IOException e, Source source, final OpenTurns.Turn<LogDocument> turn) {
    final String message = OpenFailure.text(path, e);
    if (LOG.isWarnEnabled()) {
      LOG.warn("{} ({})", message, LogText.oneLine(path));
    }
    final boolean requested = source == Source.COMMAND;
    post(
        new Runnable() {
          @Override
          public void run() {
            if (!turn.dropped()) {
              listener.openFailed(path, message, requested);
            }
          }
        });
  }

  @WorkerThread
  private void pasted(String name, String text, long limit, DocumentServices services) {
    try {
      final LogDocument document = LogDocument.ofText(name, text, limit, services);
      if (!register(document)) {
        return;
      }
      final Opening opening =
          new Opening(0, false, false, true, Source.COMMAND, 0, 0, true, null, 0, null);
      deliver(
          document,
          new Runnable() {
            @Override
            public void run() {
              listener.opened(document, opening);
            }
          });
    } catch (IOException e) {
      final String message =
          e instanceof LogDocument.PastedTextException refused
              ? UiText.NOTICE_CLIPBOARD_TOO_LARGE.format(
                  mebibytes(refused.size()), mebibytes(refused.limit()))
              : LogText.message(e);
      LOG.warn("Clipboard text not opened: {}", message);
      post(
          new Runnable() {
            @Override
            public void run() {
              listener.pasteFailed(message);
            }
          });
    }
  }

  /**
   * Adds an opened document to {@code unclaimed}; when the window closed meanwhile, closes it
   * instead, unless the sweep already removed it. Runs on the worker that opened it.
   *
   * @return false when the caller drops the document
   */
  @WorkerThread
  private boolean register(LogDocument document) {
    unclaimed.add(document);
    if (!closed) {
      return true;
    }
    if (unclaimed.remove(document)) {
      document.close(LogDocument.CLOSE_BOUND);
    }
    return false;
  }

  /** Posts the delivery of a document; it runs only when the UI task claims the document. */
  private void deliver(final LogDocument document, final Runnable claimed) {
    ui.asyncExec(
        new Runnable() {
          @Override
          public void run() {
            if (!closed && unclaimed.remove(document)) {
              claimed.run();
            }
          }
        });
  }

  /** Posts a listener call that runs only while the window is open. */
  private void post(final Runnable call) {
    ui.asyncExec(
        new Runnable() {
          @Override
          public void run() {
            if (!closed) {
              call.run();
            }
          }
        });
  }

  /**
   * Opens a file, or the rotated set it belongs to, with its remembered encoding override; a
   * remembered timestamp format skips the format detection. A set reads the base file's entry.
   * Where names ignore case, the document's path is the on-disk spelling, so the tab title, the
   * open-tab lookup and new stored entries use it.
   */
  @WorkerThread
  private LogDocument openRemembered(Path given, DocumentServices services, boolean rotated)
      throws IOException {
    Path path = names.onDisk(given);
    Path key = rotated ? RotatedTabs.base(path, ignoreCase) : path;
    PositionStore.Entry entry;
    try {
      // A set's base file is named only: MemberLinks checks its link before anything reads it.
      Path named =
          rotated
              ? key.toAbsolutePath().normalize()
              : SafePaths.logPath(key, services.heldLock()).given();
      entry = config.positions().get(named);
    } catch (IOException e) {
      entry = PositionStore.Entry.NONE;
    }
    if (rotated) {
      return LogDocument.openRotated(
          path,
          forcedEncoding(key, entry),
          services,
          entry.timeFormat().isEmpty(),
          keepClosed.getAsBoolean(),
          ignoreCase);
    }
    return LogDocument.open(
        path,
        forcedEncoding(path, entry),
        services,
        entry.timeFormat().isEmpty(),
        keepClosed.getAsBoolean());
  }

  /**
   * Returns a file's remembered encoding override, or null for detection. A remembered name this
   * runtime does not support logs a WARN naming it and gives null.
   */
  private static Charset forcedEncoding(Path path, PositionStore.Entry entry) {
    Charset charset = entry.charset();
    if (charset == null && !entry.encoding().isEmpty()) {
      LOG.warn(
          "Remembered encoding {} of {} is not supported; detecting the encoding",
          LogText.oneLine(entry.encoding()),
          LogText.oneLine(path));
    }
    return charset;
  }

  /**
   * Copies the marks, then the comments of the marks copied; false when the budget refused part.
   */
  static boolean copyMarksAndComments(LogDocument from, LogDocument to) {
    boolean marks = copyMarks(from.marks(), to.marks());
    List<MarkComments.Comment> comments = from.markComments().list(0, MarkComments.MAX_COMMENTS);
    return to.markComments().addAll(comments, to.marks()) && marks;
  }

  /**
   * Copies marks into a reopened document; runs on a worker.
   *
   * @return false when the {@code RESULTS} share refused part of them, which keeps the earlier part
   */
  static boolean copyMarks(MutableLineSet from, MutableLineSet to) {
    long[] batch = new long[MARK_COPY_BATCH];
    long next = 0;
    while (true) {
      int count = from.fill(next, batch);
      if (count == 0) {
        return true;
      }
      if (!to.addSorted(batch, count)) {
        return false;
      }
      if (count < batch.length) {
        return true;
      }
      next = batch[count - 1] + 1;
    }
  }

  private static double mebibytes(long bytes) {
    return bytes / (double) (1L << 20);
  }
}
