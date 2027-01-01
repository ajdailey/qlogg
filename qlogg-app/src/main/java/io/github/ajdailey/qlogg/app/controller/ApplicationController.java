package io.github.ajdailey.qlogg.app.controller;

import io.github.ajdailey.qlogg.app.cli.CommandLineParser;
import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.command.Keymap;
import io.github.ajdailey.qlogg.app.config.ColumnSettings;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.FollowSettings;
import io.github.ajdailey.qlogg.app.config.FontSettings;
import io.github.ajdailey.qlogg.app.config.Options;
import io.github.ajdailey.qlogg.app.config.PositionStore;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.Session;
import io.github.ajdailey.qlogg.app.config.SessionStore;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.UiState;
import io.github.ajdailey.qlogg.app.config.ViewOptions;
import io.github.ajdailey.qlogg.app.config.WindowState;
import io.github.ajdailey.qlogg.app.highlight.ColorLabel;
import io.github.ajdailey.qlogg.app.highlight.HighlightFile;
import io.github.ajdailey.qlogg.app.highlight.HighlightSettings;
import io.github.ajdailey.qlogg.app.highlight.LabelState;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.scratch.TransformListener;
import io.github.ajdailey.qlogg.app.scratch.Transforms;
import io.github.ajdailey.qlogg.app.search.FilterFile;
import io.github.ajdailey.qlogg.app.search.PredefinedFilter;
import io.github.ajdailey.qlogg.app.search.SearchHistory;
import io.github.ajdailey.qlogg.app.theme.Palette;
import io.github.ajdailey.qlogg.app.theme.ThemeController;
import io.github.ajdailey.qlogg.app.theme.ThemeMode;
import io.github.ajdailey.qlogg.app.theme.ThemeService;
import io.github.ajdailey.qlogg.app.view.MainView;
import io.github.ajdailey.qlogg.app.view.SearchOptions;
import io.github.ajdailey.qlogg.app.view.SearchViewState;
import io.github.ajdailey.qlogg.app.view.StartFolders;
import io.github.ajdailey.qlogg.app.view.StatusText;
import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.io.PathCase;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.model.DocumentServices;
import io.github.ajdailey.qlogg.core.model.HighlightSet;
import io.github.ajdailey.qlogg.core.model.LogDocument;
import io.github.ajdailey.qlogg.core.model.Visibility;
import io.github.ajdailey.qlogg.core.search.MatchMode;
import io.github.ajdailey.qlogg.core.text.BidiControls;
import io.github.ajdailey.qlogg.core.text.LogText;
import io.github.ajdailey.qlogg.core.time.TimestampFormat;
import io.github.ajdailey.qlogg.core.watch.FileChange;
import io.github.ajdailey.qlogg.core.watch.FileMonitor;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One main window: its tabs and window commands, with the settings, saves and shutdown of the
 * {@link WindowSet} it belongs to. Confined to the UI thread; workers report back through the
 * {@link UiDispatcher}. Each open file is one tab with its own {@link DocumentController}; one tab
 * is shown at a time.
 *
 * <p>Files open on a {@code qlogg-index-} worker, one after another in the order given ({@link
 * LogDocument#open} validates the path, reads the head and detects the encoding); each opens a tab
 * after the existing ones and is shown, so the last file given ends shown. A file already open in a
 * tab shows that tab instead. Indexing and the {@link FileMonitor} watch start when the tab opens.
 * A failure is logged at WARN and shown as a one-line error.
 *
 * <p>Reload ({@code F5}) and a file truncated, replaced or modified on disk reopen the path on a
 * worker; the new controller takes the old one's tab, follow state and search text, and the old one
 * closes. Results start empty. A reload keeps the caret's line, the color labels and the marks
 * (copied on the worker; the first completed indexing drops marks past the last line); a reopen
 * after a change on disk starts without marks and labels. A reopen that fails keeps the tab and its
 * content and resumes the document's checks, so it runs again at the next check that finds a file
 * to reopen; a run of failures shows one notice, and each failed reload its own.
 *
 * <p>Open from clipboard reads the clipboard's text on the UI thread, then {@link
 * LogDocument#ofText} encodes and charges it on a worker, at most {@link #MAX_PASTED_BYTES}. A
 * pasted document has no path: it is never watched, followed or reloaded, and the path commands do
 * nothing on it. Tab names set by Rename Tab are kept per path for the session.
 *
 * <p>Commands of a view go to the focused view of the shown tab: the main view or the filtered
 * view, whichever the user last focused. While the quick find bar is open, find next and previous
 * walk quick find, otherwise the search's matches.
 *
 * <p>A change of the settings, the tabs, a tab's follow state or marks saves every window {@link
 * #SAVE_DELAY_MILLIS} after the last one ({@link WindowSet#flushSettings}). A file opens at {@code
 * +line:N}, else following, else at its remembered position, with its remembered forced encoding.
 * The search history, the predefined filters, the highlighters, the theme, the view options and the
 * follow options live in the settings. Highlight settings apply to every tab at once; the theme's
 * palette goes to the views through {@link #theme}.
 *
 * <p>Closing a tab detaches its controllers on the UI thread, which cancels their search, quick
 * find, reads and mark toggle, then {@link LogDocument#close} on a worker waits for every operation
 * before it closes the file. Closing the window and quitting are {@link WindowSet#close} and {@link
 * WindowSet#quit}. The UI thread never waits.
 */
public final class ApplicationController
    implements DocumentHost,
        QuickFindHost,
        ViewFeaturesHost,
        TimeFeaturesHost,
        RecentFilesHost,
        FolderSearchHost {
  /** Points of the window's height that {@code +} and {@code -} move the split. */
  public static final int SPLIT_STEP = 5;

  /** Largest text Open from Clipboard accepts, in UTF-8 bytes. */
  public static final long MAX_PASTED_BYTES = 16L << 20;

  /** Longest tab name. */
  public static final int TAB_NAME_CHARS = 128;

  /** Longest predefined filter name made by Save as Filter. */
  public static final int FILTER_NAME_CHARS = 64;

  private static final Logger LOG = LoggerFactory.getLogger(ApplicationController.class);

  private final WindowSet set;
  private long droppedComments;
  // True from a session restore's start to its restoreFinished; launch files wait for it.
  private boolean restoring;

  /** The kind of this window's dialog whose folder is being looked at, or null. */
  private StartFolders.Kind asking;

  /** The tabs the running restore opened. */
  private final Set<DocumentController> restoredTabs = new HashSet<DocumentController>();

  /** The tab the restore showed first; another active tab before its end is the user's choice. */
  private DocumentController restoreShown;

  /** Most files Forget Unreachable Files names. */
  private static final int MAX_NAMED = 10;

  private final StartFolder startFolder;
  private final List<Adoption> adoptions = new ArrayList<Adoption>();

  private List<FileRequest> launchFiles = List.of();
  private boolean launchFollow;
  private final Workers workers;
  private final UiDispatcher ui;
  private final MainView view;
  private final WindowTitle title;
  private final ConfigStore config;
  private final AtomicReference<Preferences> preferences;
  private final List<ApplicationListener> listeners = new ArrayList<ApplicationListener>();
  private final QuickFindController quickFind;
  private final ThemeController theme;
  private final FileMonitor monitor;
  // Tab order, placement and Rename Tab names; documents is its read-only view.
  private final WindowTabs tabs = new WindowTabs(listeners);
  private final List<DocumentController> documents = tabs.list();
  private final List<DocumentController> reopening = new ArrayList<DocumentController>();
  private DocumentController active;
  private LineViewController focused;
  private int pastes;
  private boolean shuttingDown;
  // Open, paste, reload and session restore workers, and the claim of what they open.
  private final DocumentOpener opener;
  // About, licenses, log, debug log file, folders, issue report and user guide.
  private final HelpController help;
  // Wrap, folding, block selection, save, scratchpad, search across files, selectors.
  private final ViewFeatures features;
  // Timestamps.
  private final TimeFeatures time;
  // Columns.
  private final ColumnFeatures columns;
  // Tab data dot.
  private final TabDataModel tabData = new TabDataModel();
  // Recently Closed, Open All and the command palette.
  private final RecentFiles recent;
  private CommandPalette palette;
  // Always on Top.
  private final AlwaysOnTop alwaysOnTop;
  // Positions, recent files, toggles, folders, window placement and dialog sizes; saves.
  private final RememberedState remembered;
  // Copy Path, Copy File Name, Open Containing Folder and Open in Editor.
  private final PathCommands paths;
  private final OpenPathAtCaret openPath;

  /**
   * Creates the only window of a new {@link WindowSet} with a system setting that is always light.
   *
   * @param workers the thread owner
   * @param ui the UI-thread dispatcher
   * @param view the main window
   * @param services shared document services
   * @param config the settings store; its directory is shown in About
   * @param preferences the settings loaded at startup
   */
  public ApplicationController(
      Workers workers,
      UiDispatcher ui,
      MainView view,
      DocumentServices services,
      ConfigStore config,
      Preferences preferences) {
    this(workers, ui, view, services, config, preferences, ThemeService.LIGHT);
  }

  /**
   * Creates the only window of a new {@link WindowSet}.
   *
   * @param workers the thread owner
   * @param ui the UI-thread dispatcher
   * @param view the main window
   * @param services shared document services
   * @param config the settings store; its directory is shown in About
   * @param preferences the settings loaded at startup
   * @param system the system's light or dark setting
   */
  public ApplicationController(
      Workers workers,
      UiDispatcher ui,
      MainView view,
      DocumentServices services,
      ConfigStore config,
      Preferences preferences,
      ThemeService system) {
    this(new WindowSet(workers, ui, services, config, preferences, system), view);
  }

  /**
   * Creates a window in a set.
   *
   * @param set the windows it shares the settings with
   * @param view the window
   */
  public ApplicationController(WindowSet set, MainView view) {
    this.set = set;
    this.workers = set.workers();
    this.ui = set.ui();
    this.view = view;
    this.title = new WindowTitle(view);
    this.config = set.config();
    this.preferences = set.preferences();
    this.remembered = new RememberedState(set, config, this::isShuttingDown);
    Preferences current = preferences.get();
    this.quickFind = new QuickFindController(this, workers, ui, view, view);
    quickFind.applyPreferences(current.quickFindIncremental(), current.quickFindRegex());
    this.theme = set.theme();
    this.features =
        new ViewFeatures(this, new FolderSearchController(this, ui, view, view), workers, ui, view);
    this.time = new TimeFeatures(this, set.timeSync(), workers, ui, view, config);
    this.columns = new ColumnFeatures(this, config);
    this.monitor = set.monitor();
    startFolder =
        new StartFolder(
            workers,
            ui,
            SettingsLocation.userHome(),
            config.dialogMemory(),
            new StartFolder.Look());
    this.opener =
        new DocumentOpener(
            workers,
            ui,
            config,
            new Claims(),
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return preferences.get().follow().keepClosed();
              }
            },
            set.filesWaiting());
    this.help = new HelpController(set, view, this::isShuttingDown);
    this.paths = new PathCommands(workers, ui, view, help, this::isShuttingDown);
    this.openPath =
        new OpenPathAtCaret(this, this::focusedView, workers, ui, view, this::isShuttingDown);
    // Recently Closed and Open All.
    this.recent = new RecentFiles(this, workers, ui, view, config.pathCase());
    // Tab data dot.
    addListener(tabData);
    // Always on Top.
    this.alwaysOnTop = new AlwaysOnTop(view, remembered::scheduleSave);
    set.register(this);
  }

  /**
   * Returns the windows this one belongs to.
   *
   * @return the set
   */
  public WindowSet windowSet() {
    return set;
  }

  private void refreshAllHighlights() {
    set.refreshAllHighlights();
  }

  /** Recolors this window's tabs. */
  void refreshHighlights() {
    for (DocumentController document : documents) {
      document.refreshHighlights();
    }
  }

  /**
   * Returns the theme, which pushes palette changes to the views.
   *
   * @return the controller
   */
  public ThemeController theme() {
    return theme;
  }

  /**
   * Sets {@code ui.theme}, saves it and applies the palette and the native theme.
   *
   * @param mode the theme
   */
  public void setTheme(ThemeMode mode) {
    setPreferences(preferences.get().withTheme(mode));
    theme.setMode(mode);
  }

  @Override
  public Palette palette() {
    return theme.palette();
  }

  @Override
  public HighlightSettings highlightSettings() {
    return preferences.get().highlights();
  }

  /**
   * Replaces the highlight settings, saves them and recolors the shown document.
   *
   * @param settings the settings
   */
  public void setHighlightSettings(HighlightSettings settings) {
    setPreferences(preferences.get().withHighlights(settings));
    refreshAllHighlights();
  }

  /**
   * Switches a highlighter set on or off.
   *
   * @param id the set's id
   */
  public void toggleHighlightSet(String id) {
    clearAutoHighlightSet();
    setHighlightSettings(highlightSettings().toggle(id));
  }

  /**
   * Applies a numbered color label to the focused view's selected text.
   *
   * @param label 0 to {@link ColorLabel#COUNT} - 1
   */
  public void applyColorLabel(final int label) {
    final DocumentController document = active;
    LineViewController target = focusedView();
    if (document == null || target == null) {
      return;
    }
    target.selectedText(
        new TextListener() {
          @Override
          public void textRead(String text) {
            document.applyLabel(label, text);
          }
        });
  }

  /** Removes the color label of the focused view's selected text. */
  public void removeColorLabel() {
    final DocumentController document = active;
    LineViewController target = focusedView();
    if (document == null || target == null) {
      return;
    }
    target.selectedText(
        new TextListener() {
          @Override
          public void textRead(String text) {
            document.removeLabel(text);
          }
        });
  }

  /**
   * Reads highlighter sets from a user-chosen file on a worker.
   *
   * @param path the file
   * @param listener receives the sets or the failure
   */
  public void importHighlights(Path path, SettingsFileListener<HighlightSet> listener) {
    runHighlightFile(path, null, listener);
  }

  /**
   * Writes highlighter sets to a user-chosen file on a worker, atomically.
   *
   * @param path the file
   * @param sets the sets
   * @param listener receives the end or the failure
   */
  public void exportHighlights(
      Path path, List<HighlightSet> sets, SettingsFileListener<HighlightSet> listener) {
    runHighlightFile(path, List.copyOf(sets), listener);
  }

  /** Imports when {@code sets} is null, else exports them. */
  private void runHighlightFile(
      final Path path,
      final List<HighlightSet> sets,
      final SettingsFileListener<HighlightSet> listener) {
    final SafePaths.HeldLock held = set.services().heldLock();
    boolean started =
        workers.tryStart(
            Workers.Kind.LIFECYCLE,
            new Runnable() {
              @Override
              public void run() {
                List<HighlightSet> result = sets;
                String failure = null;
                try {
                  if (sets == null) {
                    result = HighlightFile.read(path, held);
                  } else {
                    HighlightFile.write(path, sets, held);
                  }
                } catch (IOException e) {
                  failure = PathFormText.message(e);
                  LOG.warn(
                      "Highlighter file {} not {}: {}",
                      LogText.oneLine(path),
                      sets == null ? "read" : "written",
                      LogText.oneLine(e.getMessage()));
                }
                postFileResult(result, failure, listener);
              }
            });
    if (!started) {
      LOG.debug("Highlighter file not processed: workers are closed");
    }
  }

  /** Reports a settings file task's end on the UI thread; a shutdown drops it. */
  private <T> void postFileResult(
      final List<T> done, final String failure, final SettingsFileListener<T> listener) {
    ui.asyncExec(
        new Runnable() {
          @Override
          public void run() {
            if (shuttingDown) {
              return;
            }
            if (failure == null) {
              listener.done(done);
            } else {
              listener.failed(failure);
            }
          }
        });
  }

  /**
   * Returns the current settings.
   *
   * @return the settings
   */
  public Preferences preferences() {
    return preferences.get();
  }

  /**
   * Replaces the settings; a worker saves them {@link #SAVE_DELAY_MILLIS} after the last change.
   *
   * @param changed the new settings
   */
  public void setPreferences(Preferences changed) {
    set.setPreferences(changed);
  }

  /** Reports whether the saved session keeps files that could not be opened. */
  boolean keepsUnreachable() {
    return !set.unreachable().isEmpty();
  }

  private void forgetUnreachable() {
    final List<Session.Tab> kept = set.unreachable();
    if (kept.isEmpty()) {
      return;
    }
    StringBuilder names = new StringBuilder();
    for (int i = 0; i < Math.min(kept.size(), MAX_NAMED); i++) {
      names.append('\n').append(BidiControls.visible(LogText.oneLine(kept.get(i).path())));
    }
    if (kept.size() > MAX_NAMED) {
      names.append('\n').append(UiText.FORGET_MORE.format(kept.size() - MAX_NAMED));
    }
    view.confirm(
        UiText.FORGET_TITLE.text(),
        UiText.FORGET_MESSAGE.format(names),
        UiText.FORGET_BUTTON.text(),
        new Runnable() {
          @Override
          public void run() {
            set.unrestoredTabs().forget(kept);
            remembered.scheduleSave();
          }
        });
  }

  private void clearHistory() {
    setPreferences(preferences.get().withSearchHistory(List.of()));
    set.forgetHistory(
        new Consumer<Boolean>() {
          @Override
          public void accept(Boolean removed) {
            if (!removed && !shuttingDown) {
              view.showNotice(UiText.NOTICE_HISTORY_NOT_REMOVED.text());
            }
          }
        });
  }

  /** Reports whether an operation of the shown tab runs, which Stop ends first. */
  @Override
  public boolean busy() {
    return active != null && active.busy();
  }

  /** Returns session entries for the files the user opened that have not answered. */
  List<DocumentOpener.WaitingTab> openedAndWaiting() {
    return opener.openedAndWaiting(tabs);
  }

  /**
   * Reports whether the user was told of files that have not answered.
   *
   * @return true while Stop has files to give up
   */
  public boolean waitsForFiles() {
    return opener.waitsForFiles();
  }

  /** Stops waiting for the files that have not answered and drops them from the saved session. */
  private void giveUpWaiting() {
    List<Path> files = opener.giveUpWaiting();
    if (!files.isEmpty()) {
      view.showNotice(
          waitingNotice(files, UiText.NOTICE_OPEN_DROPPED, UiText.NOTICE_OPEN_DROPPED_MORE));
    }
  }

  private static String waitingNotice(List<Path> files, UiText one, UiText more) {
    Path name = files.get(0).getFileName();
    String first = BidiControls.visible((name == null ? files.get(0) : name).toString());
    return files.size() == 1 ? one.format(first) : more.format(first, files.size() - 1);
  }

  /**
   * Returns quick find.
   *
   * @return the controller
   */
  public QuickFindController quickFind() {
    return quickFind;
  }

  /**
   * Adds a listener.
   *
   * @param listener called on the UI thread
   */
  public void addListener(ApplicationListener listener) {
    listeners.add(listener);
  }

  /**
   * Returns each tab's data state.
   *
   * @return this window's model
   */
  public TabDataModel tabData() {
    return tabData;
  }

  /**
   * Returns the shown document.
   *
   * @return its controller, or null
   */
  public DocumentController activeDocument() {
    return active;
  }

  /**
   * Returns the open documents in tab order.
   *
   * @return an unmodifiable view
   */
  public List<DocumentController> documents() {
    return documents;
  }

  @Override
  public List<DocumentController> allDocuments() {
    List<DocumentController> all = new ArrayList<DocumentController>();
    for (ApplicationController window : set.windows()) {
      all.addAll(window.documents);
    }
    return all;
  }

  @Override
  public DocumentServices services() {
    return set.services();
  }

  @Override
  public PathCase pathCase() {
    return config.pathCase();
  }

  /**
   * Records which view has focus, so its commands go to it.
   *
   * @param view the main or filtered view of the shown document
   */
  public void setFocusedView(LineViewController view) {
    focused = view;
  }

  /**
   * Returns the view commands go to: the focused view of the shown document, else its main view.
   *
   * @return the view, or null with no document
   */
  public LineViewController focusedView() {
    if (active == null) {
      return null;
    }
    if (focused != null && !focused.isClosed() && focused.owner() == active) {
      return focused;
    }
    return active;
  }

  @Override
  public SearchOptions initialOptions() {
    return remembered.searchOptions();
  }

  @Override
  public void searchRan(String text, SearchOptions options) {
    remembered.rememberSearchOptions(options);
    Preferences current = preferences.get();
    List<String> history = current.searchHistory();
    if (options.range()) {
      history = SearchHistory.add(history, options.rangeEnd(), current.historySize());
    }
    history = SearchHistory.add(history, text, current.historySize());
    if (!history.equals(current.searchHistory())) {
      setPreferences(current.withSearchHistory(history));
    }
  }

  @Override
  public boolean runSearchOnAdd() {
    return preferences.get().runSearchOnAdd();
  }

  @Override
  public boolean followOnOverscroll() {
    return preferences.get().follow().onOverscroll();
  }

  /**
   * Replaces the follow options and saves them.
   *
   * @param settings the options
   */
  public void setFollowSettings(FollowSettings settings) {
    setPreferences(preferences.get().withFollow(settings));
  }

  /**
   * Replaces the search history and its size.
   *
   * @param history most recent first
   * @param size 1 to {@link SearchHistory#MAX_SIZE}
   */
  public void setSearchHistory(List<String> history, int size) {
    int bounded = Math.max(1, Math.min(SearchHistory.MAX_SIZE, size));
    setPreferences(preferences.get().withHistorySize(bounded).withSearchHistory(history));
  }

  /**
   * Replaces the predefined filters.
   *
   * @param filters in menu order
   */
  public void setFilters(List<PredefinedFilter> filters) {
    setPreferences(preferences.get().withFilters(filters));
  }

  /**
   * Sets the quick find options and saves them.
   *
   * @param incremental {@code quickFind.incremental}
   * @param regex {@code quickFind.regex}
   */
  public void setQuickFindOptions(boolean incremental, boolean regex) {
    setPreferences(preferences.get().withQuickFind(incremental, regex));
    quickFind.applyPreferences(incremental, regex);
  }

  /**
   * Reads filters from a user-chosen file on a worker.
   *
   * @param path the file
   * @param listener receives the filters or the failure
   */
  public void importFilters(
      final Path path, final SettingsFileListener<PredefinedFilter> listener) {
    runFilterFile(path, null, listener);
  }

  /**
   * Writes filters to a user-chosen file on a worker, atomically.
   *
   * @param path the file
   * @param filters the filters
   * @param listener receives the end or the failure
   */
  public void exportFilters(
      final Path path,
      final List<PredefinedFilter> filters,
      final SettingsFileListener<PredefinedFilter> listener) {
    runFilterFile(path, List.copyOf(filters), listener);
  }

  /** Imports when {@code filters} is null, else exports them. */
  private void runFilterFile(
      final Path path,
      final List<PredefinedFilter> filters,
      final SettingsFileListener<PredefinedFilter> listener) {
    final SafePaths.HeldLock held = set.services().heldLock();
    boolean started =
        workers.tryStart(
            Workers.Kind.LIFECYCLE,
            new Runnable() {
              @Override
              public void run() {
                List<PredefinedFilter> result = filters;
                String failure = null;
                try {
                  if (filters == null) {
                    result = FilterFile.read(path, held);
                  } else {
                    FilterFile.write(path, filters, held);
                  }
                } catch (IOException e) {
                  failure = PathFormText.message(e);
                  LOG.warn(
                      "Filter file {} not {}: {}",
                      LogText.oneLine(path),
                      filters == null ? "read" : "written",
                      LogText.oneLine(e.getMessage()));
                }
                postFileResult(result, failure, listener);
              }
            });
    if (!started) {
      LOG.debug("Filter file not processed: workers are closed");
    }
  }

  /**
   * Opens the command-line files, a tab each, at their {@code +line:N} when given.
   *
   * @param files the command-line files
   */
  public void open(List<FileRequest> files) {
    open(files, false);
  }

  /**
   * Opens files on a worker, a tab each in the order given, at their {@code +line:N} when given.
   *
   * @param files the files
   * @param follow true to follow each one, as {@code -f} asks; {@code follow.onLoad} also does
   */
  public void open(final List<FileRequest> files, final boolean follow) {
    open(files, follow, DocumentOpener.Source.COMMAND);
  }

  /**
   * Opens the files the launch's command line names, as {@link #open(List, boolean)} does; a file
   * that does not open is named in a notice. During a session restore the open starts once the
   * restore ends, so the last file that opens is the active tab.
   *
   * @param files the command-line files
   * @param follow true to follow each one, as {@code -f} asks
   */
  public void openAtLaunch(List<FileRequest> files, boolean follow) {
    if (restoring) {
      launchFiles = List.copyOf(files);
      launchFollow = follow;
      if (!files.isEmpty()) {
        title.hold();
      }
      return;
    }
    open(files, follow, DocumentOpener.Source.LAUNCH);
  }

  /**
   * Opens files on a worker; for a {@link DocumentOpener.Source#HANDOFF}, a file another window
   * shows already is shown there instead of opening a second tab. Returns false when no open
   * started, so no listener call follows.
   */
  private boolean open(List<FileRequest> files, boolean follow, DocumentOpener.Source source) {
    return !shuttingDown && opener.open(files, follow, source, set.services());
  }

  /**
   * Opens a file on a worker in a new tab, or shows its tab when it is open already.
   *
   * @param path the path as given
   * @param line the 1-based line to go to once indexed, or 0
   */
  public void openFile(Path path, long line) {
    open(List.of(new FileRequest(path, line)), false);
  }

  /**
   * Shows a document the opener delivered: a new tab, or the tab or other window that shows its
   * file already. The opening position is {@code +line:N}, else follow, else the remembered
   * position.
   */
  private void opened(LogDocument document, DocumentOpener.Opening opening) {
    long line = opening.line();
    boolean follow = opening.follow();
    DocumentController shown = find(document.path());
    ApplicationController holder =
        opening.source() == DocumentOpener.Source.HANDOFF && shown == null
            ? set.holderOf(document.path())
            : null;
    if (holder != null) {
      closeOnWorker(document);
      holder.showHanded(document.path(), line, follow, opening.late() == null);
      return;
    }
    boolean created = shown == null;
    boolean adopting =
        shown != null && adopts(opening) && opener.adopt(shown, document, opening.marksComplete());
    if (adopting) {
      adoptions.add(new Adoption(document, opening));
    } else if (shown != null) {
      closeOnWorker(document);
      if (document.files() != null && shown.document().files() == null) {
        // A rotated open of a file shown alone turns its tab into the set.
        reopen(shown, null, true);
      }
    } else {
      shown = create(document);
      tabs.open(shown, set.derivedTabs(), opening.late(), opening.index());
      if (opening.marksCopied()) {
        shown.restore(LabelState.EMPTY, document.marks().size() > 0);
        if (!opening.marksComplete()) {
          view.queueNotice(UiText.NOTICE_MARKS_NOT_KEPT.text());
        }
      }
      start(shown);
      remembered.rememberRecent(document);
      shown.time().setOffset(opening.timeOffset());
      set.timeSync().restore(opening.syncGroup(), shown);
      for (String notice : RotatedTabs.leftOutNotices(document)) {
        view.queueNotice(notice);
      }
    }
    Session.Tab entry = opening.entry();
    if (entry != null && !entry.name().isEmpty() && tabs.name(shown) == null) {
      setTabName(shown, entry.name());
    }
    boolean session = opening.source() == DocumentOpener.Source.SESSION;
    boolean empty = active == null;
    // A burst builds the views for its last tab only, and for its first in an empty window.
    boolean asked = opening.late() != null && opening.late().shows(active);
    if (created && session && restoring) {
      restoredTabs.add(shown);
    }
    boolean twice = restoring && opening.late() == null && restoredTabs.contains(shown);
    if (created || !session || twice) {
      // A session's document leaves a tab the user opened as it is; a file can be in it twice.
      present(shown, line, follow, empty || opening.last() || asked, session);
    }
    if (session && empty) {
      restoreShown = active;
    }
    if (opening.last() && opening.source() == DocumentOpener.Source.LAUNCH) {
      endLaunchHold();
    }
    if (entry != null && !adopting) {
      entryOpened(entry, shown);
    }
  }

  /** Ends a session entry whose tab holds everything in it. */
  private void entryOpened(Session.Tab entry, DocumentController tab) {
    set.unrestoredTabs().restored(entry);
    set.derivedTabs().sessions().opened(entry, tab);
    if (!restoring) {
      // A late or a kept file: its filter tabs open now, without the focus.
      set.derivedTabs().sessions().restored(this, true);
      remembered.scheduleSave();
    }
  }

  /** A document with parts of a session's entry, which an open tab of its file must take. */
  private static boolean adopts(DocumentOpener.Opening opening) {
    return opening.marksCopied() || opening.timeOffset() != 0 || opening.syncGroup() > 0;
  }

  /** An open tab taking over a restored document of its file; the entry stays saved until then. */
  private static final class Adoption {
    private final LogDocument document;
    private final DocumentOpener.Opening opening;

    Adoption(LogDocument document, DocumentOpener.Opening opening) {
      this.document = document;
      this.opening = opening;
    }
  }

  /**
   * Ends the title hold of the launch open a session restore held, and writes the title it skipped;
   * does nothing during the restore or a window close. Only the end of the {@link
   * DocumentOpener.Source#LAUNCH} open calls it, so another open that ends first leaves the hold
   * on.
   */
  private void endLaunchHold() {
    if (!restoring && !shuttingDown) {
      title.release();
      title.catchUp(active);
    }
  }

  /**
   * Receives what the opener delivers; every call runs on the UI thread while the window is open.
   */
  private final class Claims implements DocumentOpener.OpenListener {
    @Override
    public void opened(LogDocument document, DocumentOpener.Opening opening) {
      ApplicationController.this.opened(document, opening);
    }

    @Override
    public void openFailed(Path path, String message, boolean requested) {
      if (requested) {
        view.showError(UiText.OPEN_FAILED_TITLE.text(), message);
      } else {
        view.queueNotice(message);
      }
      for (ApplicationListener listener : new ArrayList<ApplicationListener>(listeners)) {
        listener.documentOpenFailed(path);
      }
    }

    @Override
    public void pasteFailed(String message) {
      view.showNotice(message);
    }

    @Override
    public void foldersSkipped() {
      view.showNotice(UiText.NOTICE_FOLDERS_NOT_OPENED.text());
    }

    @Override
    public void openEnded(Path path, DocumentOpener.Source source) {
      if (path != null) {
        show(path);
      }
      if (source == DocumentOpener.Source.LAUNCH) {
        endLaunchHold();
      }
    }

    @Override
    public void reopened(
        DocumentController old,
        LogDocument document,
        FileChange change,
        LineCarry.Carried carried) {
      ApplicationController.this.reopened(old, document, change, carried);
    }

    @Override
    public void marksLeftOut(Path path, long marks) {
      DocumentController controller = find(path);
      if (controller != null) {
        view.queueNotice(
            UiText.NOTICE_SET_MARKS_NOT_RESTORED.format(controller.state().title(), marks));
      }
    }

    @Override
    public void reopenFailed(DocumentController old, FileChange change, String message) {
      ApplicationController.this.reopenFailed(old, change, message);
    }

    @Override
    public void restoredActive(Path path) {
      // A filter tab the restore shows is the session's shown tab; the path is the last file's.
      boolean filterTab = active != null && !active.ownsDocument();
      if (active == null || active == restoreShown && !filterTab) {
        show(path);
        restoreShown = active;
      }
    }

    private void show(Path path) {
      DocumentController controller = find(path);
      if (controller != null) {
        activate(controller);
      }
    }

    @Override
    public DocumentController shownTab() {
      return active;
    }

    @Override
    public DocumentController tabOf(Path path) {
      return find(path);
    }

    @Override
    public void adopted(LogDocument document, boolean taken, boolean complete) {
      Adoption adoption = null;
      for (Adoption running : adoptions) {
        if (running.document == document) {
          adoption = running;
        }
      }
      if (adoption == null) {
        return;
      }
      adoptions.remove(adoption);
      if (!complete) {
        view.queueNotice(UiText.NOTICE_MARKS_NOT_KEPT.text());
      }
      Path path = document.path();
      DocumentController tab = find(path);
      if (taken && tab != null) {
        if (tab.time().offset() == 0) {
          tab.time().setOffset(adoption.opening.timeOffset());
        }
        if (set.timeSync().sessionNumber(tab) == 0) {
          set.timeSync().restore(adoption.opening.syncGroup(), tab);
        }
      }
      Session.Tab entry = adoption.opening.entry();
      if (taken && tab != null) {
        entryOpened(entry, tab);
      } else if (taken) {
        dropped(entry);
      } else {
        set.unrestoredTabs().keep(entry);
      }
      if (!taken) {
        Path name = path.getFileName();
        view.queueNotice(
            UiText.NOTICE_MARKS_NOT_ADDED.format(
                BidiControls.visible((name == null ? path : name).toString())));
      }
    }

    @Override
    public void dropped(Session.Tab tab) {
      set.unrestoredTabs().forget(List.of(tab));
      if (!restoring) {
        remembered.scheduleSave();
      }
    }

    @Override
    public Session.Tab keptEntry(FileRequest request) {
      return set.keptEntry(request, ApplicationController.this);
    }

    @Override
    public void waiting(List<Path> files) {
      view.restingNotice(
          files.isEmpty()
              ? ""
              : waitingNotice(files, UiText.NOTICE_OPEN_WAITING, UiText.NOTICE_OPEN_WAITING_MORE));
      remembered.scheduleSave();
    }

    @Override
    public void notTried(int files) {
      view.queueNotice(UiText.NOTICE_OPEN_NOT_TRIED.format(files));
    }

    @Override
    public void unreachable(Session.Tab tab) {
      set.unrestoredTabs().keep(tab);
    }

    @Override
    public void restoreFinished() {
      // Cleared first, so a failure below does not keep the launch files waiting.
      restoring = false;
      restoredTabs.clear();
      remembered.scheduleSave();
      noticeDroppedComments();
      set.derivedTabs().sessions().restored(ApplicationController.this, false);
      List<FileRequest> files = launchFiles;
      launchFiles = List.of();
      if (!open(files, launchFollow, DocumentOpener.Source.LAUNCH)) {
        endLaunchHold();
      }
    }
  }

  /**
   * Shows a tab, at a line when given, following when asked or by {@code follow.onLoad}; with
   * {@code show} false the tab takes the line, position and follow state without being shown. A
   * rotated set opens at its end and follows; a {@code restored} one follows only when asked.
   */
  private void present(
      DocumentController shown, long line, boolean follow, boolean show, boolean restored) {
    LogDocument document = shown.document();
    if (show) {
      activate(shown);
    }
    boolean following = follow || preferences.get().follow().onLoad();
    // A set has no remembered position: its line numbers move at every roll-over.
    boolean atEnd = line <= 0 && document.files() != null;
    following |= atEnd && !restored;
    if (line > 0) {
      shown.jumpToLine(line);
    } else if (!following && atEnd) {
      shown.openAtEnd();
    } else if (!following && !document.inMemory()) {
      PositionStore.Entry position = config.positions().get(document.path());
      if (!position.equals(PositionStore.Entry.NONE)) {
        shown.restorePosition(position.top(), position.line(), position.column());
      }
    }
    if (following) {
      shown.setFollowing(true);
    }
    remembered.scheduleSave();
  }

  /**
   * Opens the clipboard's text in a new tab; the text is encoded and charged on a worker. A
   * clipboard without text, or text over {@link #MAX_PASTED_BYTES} or the {@code PASTED} share,
   * shows a notice.
   */
  public void openClipboard() {
    final String text = view.clipboardText();
    if (shuttingDown) {
      return;
    }
    if (text == null || text.isEmpty()) {
      view.showNotice(UiText.NOTICE_CLIPBOARD_EMPTY.text());
      return;
    }
    opener.paste(UiText.CLIPBOARD_TAB.format(++pastes), text, MAX_PASTED_BYTES, set.services());
  }

  /**
   * Opens files dropped on the window on a worker, a tab each; folders are skipped with a notice.
   *
   * @param paths the dropped paths, not yet validated
   */
  public void openDropped(List<Path> paths) {
    if (!shuttingDown) {
      opener.openDropped(paths, set.services());
    }
  }

  /**
   * Checks on a worker whether every path dragged over the window is a folder, for a drop target
   * that shows no-drop over a drag it would not open.
   *
   * @param paths the dragged paths
   * @param result receives true when every path is a folder, on the UI thread
   */
  public void checkDragged(List<Path> paths, final Consumer<Boolean> result) {
    final List<Path> dragged = List.copyOf(paths);
    workers.tryStart(
        Workers.Kind.INDEX,
        new Runnable() {
          @Override
          public void run() {
            boolean folders = !dragged.isEmpty();
            for (Path path : dragged) {
              folders &= Files.isDirectory(path);
            }
            final boolean foldersOnly = folders;
            ui.asyncExec(
                new Runnable() {
                  @Override
                  public void run() {
                    result.accept(foldersOnly);
                  }
                });
          }
        });
  }

  /**
   * Returns the text a tab shows: the name set by Rename Tab, else the document's name.
   *
   * @param document an open document's controller
   * @return the name
   */
  public String tabTitle(DocumentController document) {
    String renamed = tabs.name(document);
    return renamed == null ? document.state().title() : renamed;
  }

  /**
   * Asks for a tab's name; an empty name resets it.
   *
   * @param document an open document's controller
   */
  public void renameTab(final DocumentController document) {
    if (document.document().inMemory()) {
      view.showNotice(UiText.NOTICE_NO_FILE.text());
      return;
    }
    view.askTabName(
        tabTitle(document),
        new MainView.NameListener() {
          @Override
          public void nameChosen(String name) {
            setTabName(document, name);
          }
        });
  }

  /**
   * Sets a tab's name for the session, kept per path across reloads and reopening.
   *
   * @param document an open document's controller
   * @param name the name; blank resets it to the file name
   */
  public void setTabName(DocumentController document, String name) {
    if (document.document().path() == null || !documents.contains(document)) {
      return;
    }
    tabs.setName(document, name);
    for (ApplicationListener listener : new ArrayList<ApplicationListener>(listeners)) {
      listener.tabRenamed(document);
    }
    remembered.scheduleSave();
  }

  /**
   * Resets a tab's name to the file name.
   *
   * @param document an open document's controller
   */
  public void resetTabName(DocumentController document) {
    setTabName(document, "");
  }

  /**
   * Closes every tab except one.
   *
   * @param kept the tab left open
   */
  public void closeOthers(DocumentController kept) {
    List<DocumentController> others = new ArrayList<DocumentController>(documents);
    others.remove(kept);
    if (removeDocuments(others, kept)) {
      closeWindowAfterLastTab();
    }
  }

  /**
   * Closes the tabs on one side of a tab.
   *
   * @param from the tab
   * @param left true closes the tabs before it, false the tabs after it
   */
  public void closeSide(DocumentController from, boolean left) {
    if (documents.contains(from) && removeDocuments(tabs.side(from, left), from)) {
      closeWindowAfterLastTab();
    }
  }

  /** Returns the file tab showing a path, or null. */
  DocumentController find(Path path) {
    return tabs.find(path);
  }

  private DocumentController create(LogDocument document) {
    return create(document, null);
  }

  /** Creates a file tab's controller, or a filter tab's over its root's document. */
  private DocumentController create(LogDocument document, Derivation derivation) {
    TabHost host = new TabHost(this, view);
    DocumentController created =
        new DocumentController(
            document,
            workers,
            ui,
            host,
            host,
            host,
            set.services().budget(),
            set.services().search(),
            host,
            derivation);
    features.configure(created);
    time.configure(created);
    columns.configure(created);
    UiState state = preferences.get().state();
    created.setLineNumbers(state.lineNumbers());
    created.filtered().setLineNumbers(state.filteredLineNumbers());
    return created;
  }

  /** Starts indexing and the watch. */
  private void start(DocumentController document) {
    tabData.started(document);
    document.start();
    document.document().startWatching(monitor);
  }

  private void closeOnWorker(LogDocument document) {
    if (!workers.tryStart(Workers.Kind.LIFECYCLE, document::close)) {
      LOG.warn("Cannot close {}: workers are closed", LogText.oneLine(document.path()));
    }
  }

  /**
   * Shows a tab.
   *
   * @param document an open document's controller
   */
  public void activate(DocumentController document) {
    if (document == active || !documents.contains(document)) {
      return;
    }
    quickFind.cancelRunning();
    active = document;
    focused = document;
    if (document != restoreShown) {
      // The restore sets it again after a tab it shows itself.
      restoreShown = null;
    }
    tabs.use().shown(document);
    title.show(document);
    for (ApplicationListener listener : new ArrayList<ApplicationListener>(listeners)) {
      listener.activeDocumentChanged(document);
    }
    remembered.scheduleSave();
  }

  /**
   * Moves a tab, as dragging it does.
   *
   * @param document an open document's controller
   * @param index its new position, 0 first; clamped to the tabs
   */
  public void moveDocument(DocumentController document, int index) {
    if (tabs.move(document, index)) {
      remembered.scheduleSave();
    }
  }

  // Tab move between windows.

  /**
   * Moves a tab to a new window; see {@link WindowSet#moveDocument}.
   *
   * @param document an open document's controller
   * @param x the new window's left edge in display coordinates, or null
   * @param y the new window's top edge in display coordinates, or null
   */
  public void moveToNewWindow(DocumentController document, Integer x, Integer y) {
    set.moveDocument(this, document, null, new WindowSet.Placement(0, x, y));
  }

  /**
   * Moves a tab to another window at a tab position; see {@link WindowSet#moveDocument}.
   *
   * @param document an open document's controller
   * @param target the other window's controller
   * @param index the tab position there, 0 first; clamped to its tabs
   */
  public void moveToWindow(DocumentController document, ApplicationController target, int index) {
    set.moveDocument(this, document, target, new WindowSet.Placement(index, null, null));
  }

  /** Reports whether a tab's reload or reopen is running, which a move waits out. */
  boolean isReopening(DocumentController document) {
    for (Adoption running : adoptions) {
      if (find(running.document.path()) == document) {
        return true;
      }
    }
    return reopening.contains(document);
  }

  /**
   * Removes a tab whose document moves to another window, without detaching or closing it, and
   * shows a neighbor as a close does.
   *
   * @return the tab's Rename Tab name, or null
   */
  String detachMoved(DocumentController document) {
    String name = tabs.takeName(document);
    int index = tabs.remove(document);
    quickFind.cancelRunning(document);
    features.documentClosed(document);
    if (focused == document || focused == document.filtered()) {
      focused = null;
    }
    for (ApplicationListener listener : new ArrayList<ApplicationListener>(listeners)) {
      listener.documentMovedOut(document);
    }
    showAfterRemoval(document, index);
    return name;
  }

  /**
   * Adds a tab moved from another window and shows it; its controllers report to this window from
   * now on.
   *
   * @param name its Rename Tab name, or null
   * @param index its tab position, clamped to the tabs
   * @param open the open windows
   */
  void attachMoved(
      DocumentController document, String name, int index, List<ApplicationController> open) {
    if (document.host() instanceof TabHost host) {
      host.moveTo(this, view, open);
    }
    if (name != null) {
      tabs.setName(document, name);
    }
    tabs.moveIn(document, index);
    activate(document);
  }

  /** Shows a user action's notice in this window's status bar at once. */
  void showNotice(String message) {
    view.showNotice(message);
  }

  /** Shows a notice no user action asked for in this window's status bar, in turn. */
  void queueNotice(String message) {
    view.queueNotice(message);
  }

  private void showNeighbor(int step) {
    DocumentController next = tabs.neighbor(active, step);
    if (next != null) {
      activate(next);
    }
  }

  /** Closes the shown tab, if any. */
  public void closeDocument() {
    if (active != null) {
      closeDocument(active);
    }
  }

  /**
   * Closes a tab: its controllers detach, and its document closes on a worker once every operation
   * on it ended. When it was the shown one, the tab after it, else the one before, is shown, or
   * with {@code tabs.closeShowsLastUsed} on the most recently shown tab. With {@code
   * tabs.closeWindowWithLastTab} on, closing the last tab closes the window.
   *
   * @param document an open document's controller
   */
  public void closeDocument(DocumentController document) {
    if (removeDocument(document)) {
      closeWindowAfterLastTab();
    }
  }

  // Last tab.

  /** Applies the last-tab rule to this window after a move took its last tab. */
  void lastTabMovedOut() {
    closeWindowAfterLastTab();
  }

  /**
   * Closes the window once its last tab closed, when the setting asks for it and no file of the
   * restored session is still to open in it.
   */
  private void closeWindowAfterLastTab() {
    if (documents.isEmpty()
        && !shuttingDown
        && preferences().options().closeWindowWithLastTab()
        && !set.unrestoredTabs().waiting(this)) {
      closeWindow();
    }
  }

  /** Closes a tab as {@link #closeDocument} does, leaving the window open; false when not open. */
  private boolean removeDocument(DocumentController document) {
    int index = documents.indexOf(document);
    if (index < 0) {
      return false;
    }
    // Filter tabs.
    set.derivedTabs().closing(document);
    index = tabs.remove(document);
    reopening.remove(document);
    quickFind.cancelRunning(document);
    features.documentClosed(document);
    remembered.rememberPosition(document);
    // Recently Closed.
    if (!shuttingDown && document.ownsDocument()) {
      recent.closed(document.document());
    }
    remembered.scheduleSave();
    document.close();
    for (ApplicationListener listener : new ArrayList<ApplicationListener>(listeners)) {
      listener.documentClosed(document);
    }
    showAfterRemoval(document, index);
    return true;
  }

  /** Shows the tab {@link TabUse#successor} picks when the removed tab was the shown one. */
  private void showAfterRemoval(DocumentController document, int index) {
    tabs.use().removed(document);
    if (active != document) {
      return;
    }
    active = null;
    focused = null;
    if (documents.isEmpty()) {
      title.show(null);
      for (ApplicationListener listener : new ArrayList<ApplicationListener>(listeners)) {
        listener.activeDocumentChanged(null);
      }
    } else {
      activate(
          tabs.use().successor(documents, index, preferences().options().closeShowsLastUsed()));
    }
  }

  /**
   * Closes every tab; with {@code tabs.closeWindowWithLastTab} on and a tab open, then the window.
   */
  public void closeAll() {
    if (removeDocuments(new ArrayList<DocumentController>(documents), null)) {
      closeWindowAfterLastTab();
    }
  }

  /**
   * Removes tabs as {@link #removeDocument} does, the shown one last, so no other tab is shown on
   * the way: showing one builds its views on the UI thread. When the shown one closes, {@code kept}
   * is shown first, whatever {@code tabs.closeShowsLastUsed} would pick.
   *
   * @param kept the tab the command keeps open, or null
   * @return true when any was open
   */
  private boolean removeDocuments(List<DocumentController> closing, DocumentController kept) {
    DocumentController shown = active;
    boolean last = closing.remove(shown);
    boolean closed = false;
    for (DocumentController document : closing) {
      closed |= removeDocument(document);
    }
    if (last) {
      if (kept != null) {
        activate(kept);
      }
      closed |= removeDocument(shown);
    }
    return closed;
  }

  /**
   * Reopens a tab's file on a worker and indexes it from the start; the caret keeps its line.
   *
   * @param document an open document's controller
   */
  public void reload(DocumentController document) {
    DocumentController root = set.derivedTabs().root(document);
    ApplicationController holder = set.derivedTabs().holder(root);
    if (holder != null) {
      holder.reopen(root, null);
    }
  }

  @Override
  public void reopenChanged(DocumentController document, FileChange change) {
    reopen(document, change);
  }

  /**
   * Reopens a tab's file as its rotated set, or a set as its newest file alone (File > Include
   * Rotated Files); marks, comments and the caret move to the same text.
   *
   * @param document an open document's controller
   */
  public void toggleRotated(DocumentController document) {
    DocumentController root = set.derivedTabs().root(document);
    ApplicationController holder = set.derivedTabs().holder(root);
    if (holder != null) {
      holder.reopen(root, null, root.document().files() == null);
    }
  }

  private void reopen(DocumentController old, FileChange change) {
    reopen(old, change, old.document().files() != null);
  }

  /** Reopens on a worker; {@code change} is null for a reload. */
  private void reopen(
      final DocumentController old, final FileChange change, final boolean rotated) {
    if (shuttingDown || old.isClosed() || reopening.contains(old) || !documents.contains(old)) {
      return;
    }
    if (old.document().inMemory()) {
      reopenNotice(change, UiText.NOTICE_NO_FILE.text());
      return;
    }
    reopening.add(old);
    if (!opener.reopen(old, change, rotated, set.services())) {
      reopening.remove(old);
    }
  }

  private void reopenFailed(DocumentController old, FileChange change, String message) {
    reopening.remove(old);
    if (!old.isClosed() && (old.reopenFailed() || change == null)) {
      reopenNotice(change, UiText.NOTICE_RELOAD_FAILED.format(old.state().title(), message));
    }
  }

  /** Shows a reload's notice at once and queues a file change's. */
  private void reopenNotice(FileChange change, String message) {
    if (change == null) {
      view.showNotice(message);
    } else {
      view.queueNotice(message);
    }
  }

  private void reopened(
      DocumentController old, LogDocument document, FileChange change, LineCarry.Carried carried) {
    reopening.remove(old);
    int index = documents.indexOf(old);
    if (index < 0) {
      closeOnWorker(document);
      return;
    }
    DocumentController replacement = create(document);
    SearchViewState ran = old.search().state();
    boolean rerun = rerun(old, change);
    boolean follow = old.following();
    long timeOffset = old.time().offset();
    // A roll-over keeps what a reload keeps, moved through the set's line map.
    boolean kept = change == null || change == FileChange.ROLLED;
    long caret =
        LineCarry.line(carried.map(), Math.max(0, old.sourceLine(old.selection().caret().line())));
    LabelState labels = old.labels();
    long lostMarks = kept ? carried.droppedMarks() : old.marks().size();
    takeTab(old, replacement);
    replacement.mapHistory(carried.map());
    replacement.replaces(old);
    if (kept) {
      replacement.restore(labels, document.marks().size() > 0);
      if (!carried.marksComplete()) {
        reopenNotice(change, UiText.NOTICE_MARKS_NOT_KEPT.text());
      }
    }
    start(replacement);
    if (rerun) {
      rerunSearch(replacement, ran);
    }
    // Filter tabs.
    set.derivedTabs().replaced(old, replacement, change);
    replacement.time().setOffset(timeOffset);
    if (follow) {
      replacement.setFollowing(true);
    }
    if (kept && old.openingAtEnd()) {
      replacement.openAtEnd();
    } else if (kept) {
      replacement.keepLine(caret + 1);
    }
    if (change == FileChange.ROLLED) {
      view.queueNotice(
          RotatedTabs.rolledNotice(
              replacement.document().name(), carried.map(), carried.droppedMarks()));
    } else if (change == null && lostMarks > 0) {
      view.showNotice(
          UiText.NOTICE_SET_ALONE.format(replacement.document().name())
              + StatusText.GAP
              + UiText.NOTICE_SET_MARKS_DROPPED.format(lostMarks));
    } else if (rerun) {
      view.queueNotice(
          withLostMarks(
              UiText.NOTICE_FILE_SEARCH_RERUN.format(replacement.state().title()), lostMarks));
    } else if (change != null) {
      UiText notice =
          switch (change) {
            case TRUNCATED -> UiText.NOTICE_FILE_TRUNCATED;
            case MODIFIED -> UiText.NOTICE_FILE_MODIFIED;
            default -> UiText.NOTICE_FILE_REPLACED;
          };
      view.queueNotice(withLostMarks(notice.format(replacement.state().title()), lostMarks));
    }
  }

  private static String withLostMarks(String notice, long marks) {
    return marks == 0
        ? notice
        : notice + StatusText.GAP + UiText.NOTICE_FILE_MARKS_DROPPED.format(marks);
  }

  /**
   * Reports whether a replaced tab's search runs again: after a change on disk, with auto-refresh
   * on, when it had run and was not canceled.
   */
  private static boolean rerun(DocumentController old, FileChange change) {
    SearchViewState ran = old.search().state();
    return change != null
        && old.search().options().autoRefresh()
        && ran.phase() != SearchViewState.Phase.IDLE
        && ran.phase() != SearchViewState.Phase.CANCELED;
  }

  /** Runs the search that ran again; the field and toggles stay as the user left them. */
  private static void rerunSearch(DocumentController replacement, SearchViewState ran) {
    SearchController search = replacement.search();
    String field = search.fieldText();
    SearchOptions toggles = search.options();
    search.run(ran.text(), ran.options());
    search.setText(field, toggles);
  }

  /**
   * Puts a replacement in an old tab's place with its line numbers, search text and navigation
   * history, then closes the old tab.
   */
  private void takeTab(DocumentController old, DocumentController replacement) {
    replacement.setLineNumbers(old.lineNumbers());
    replacement.filtered().setLineNumbers(old.filtered().lineNumbers());
    replacement.search().setText(old.search().fieldText(), old.search().options());
    // Navigation history.
    replacement.takeHistory(old);
    tabs.replace(old, replacement);
    quickFind.cancelRunning(old);
    features.documentClosed(old);
    set.timeSync().replace(old, replacement);
    old.close();
    if (restoreShown == old) {
      restoreShown = replacement;
    }
    if (active == old) {
      active = replacement;
      focused = replacement;
      title.show(replacement);
    }
    for (ApplicationListener listener : new ArrayList<ApplicationListener>(listeners)) {
      listener.documentReplaced(old, replacement);
    }
  }

  // Filter tabs.

  /**
   * Opens a filter tab of the shown result set of a tab's search; see {@link DerivedTabs#create}.
   *
   * @param source an open tab
   */
  public void filterToTab(DocumentController source) {
    set.derivedTabs().create(this, source);
  }

  /**
   * Shows a filter tab's caret line in its parent tab; see {@link DerivedTabs#locate}.
   *
   * @param tab an open tab
   * @return false for a file tab
   */
  public boolean locateSource(DocumentController tab) {
    return set.derivedTabs().locate(this, tab, tab.sourceLine(tab.selection().caret().line()));
  }

  /**
   * Adds a filter tab, with its parent's color labels and highlighter set.
   *
   * @param show true shows it
   * @return its controller
   */
  DocumentController openDerived(Derivation derivation, LogDocument document, boolean show) {
    DocumentController parent = derivation.parent();
    DocumentController created = create(document, derivation);
    set.derivedTabs().register(derivation);
    created.restore(parent.labels(), false);
    created.setAutoHighlightSet(parent.autoHighlightSet());
    tabs.open(created, set.derivedTabs());
    start(created);
    if (show) {
      activate(created);
      restoreShown = created;
    }
    return created;
  }

  /**
   * Replaces a filter tab with one derived again, as the root's replacement does.
   *
   * @return the replacement
   */
  DocumentController replaceDerived(
      DocumentController old, Derivation derivation, FileChange change) {
    DocumentController replacement = create(derivation.parent().document(), derivation);
    set.derivedTabs().register(derivation);
    SearchViewState ran = old.search().state();
    boolean rerun = rerun(old, change);
    boolean follow = old.following();
    replacement.restore(old.labels(), false);
    takeTab(old, replacement);
    start(replacement);
    if (rerun) {
      rerunSearch(replacement, ran);
    }
    if (follow) {
      replacement.setFollowing(true);
    }
    return replacement;
  }

  /**
   * Runs a command from a menu or a key. View commands go to the focused view. A command of {@link
   * CommandStates#OFF_IN_COLUMNS} does nothing while the shown tab shows columns.
   *
   * @param command the command
   */
  public void execute(CommandId command) {
    if (command == CommandId.STOP && !shuttingDown && !busy()) {
      giveUpWaiting();
    }
    if (shuttingDown
        || CommandStates.OFF_IN_COLUMNS.contains(command)
            && active != null
            && active.columns().shown()) {
      return;
    }
    switch (command) {
      case OPEN -> chooseAndOpen();
      case OPEN_CLIPBOARD -> openClipboard();
      case SWITCH_FILE -> {
        if (!documents.isEmpty()) {
          view.showOpenedFiles();
        }
      }
      case CLOSE -> closeDocument();
      case CLOSE_ALL -> closeAll();
      case COPY_PATH, COPY_FILE_NAME, OPEN_FOLDER, OPEN_IN_EDITOR -> {
        if (active != null) {
          paths.run(command, active);
        }
      }
      case OPEN_PATH_AT_CARET -> openPath.open();
      case RELOAD -> {
        if (active != null) {
          reload(active);
        }
      }
      case INCLUDE_ROTATED -> {
        if (active != null) {
          toggleRotated(active);
        }
      }
      case NEXT_TAB -> showNeighbor(1);
      case PREVIOUS_TAB -> showNeighbor(-1);
      case FOLLOW_ON_LOAD -> {
        FollowSettings follow = preferences.get().follow();
        setFollowSettings(
            new FollowSettings(!follow.onLoad(), follow.onOverscroll(), follow.keepClosed()));
      }
      case FOLLOW_ON_OVERSCROLL -> {
        FollowSettings follow = preferences.get().follow();
        setFollowSettings(
            new FollowSettings(follow.onLoad(), !follow.onOverscroll(), follow.keepClosed()));
      }
      case QUIT -> shutdown();
      case GO_TO_LINE -> askLine();
      case FOCUS_SEARCH -> view.focusSearch();
      case FOCUS_NEXT_REGION -> view.cycleFocus(true);
      case FOCUS_PREVIOUS_REGION -> view.cycleFocus(false);
      case RELEASE_FOCUS -> view.focusView(focusedView() == active);
      case THEME_LIGHT -> setTheme(ThemeMode.LIGHT);
      case THEME_DARK -> setTheme(ThemeMode.DARK);
      case THEME_SYSTEM -> setTheme(ThemeMode.SYSTEM);
      case TOGGLE_OVERVIEW -> setOverview(!preferences.get().overview());
      case TOGGLE_MATCH_HIGHLIGHT ->
          setHighlightSettings(
              highlightSettings()
                  .withMatch(
                      highlightSettings()
                          .match()
                          .withEnabled(!highlightSettings().match().enabled())));
      case EDIT_HIGHLIGHTERS -> view.showHighlightersDialog();
      case NO_HIGHLIGHTERS -> {
        clearAutoHighlightSet();
        setHighlightSettings(highlightSettings().withActive(List.of()));
      }
      case FIND, QUICK_FIND_FORWARD -> openQuickFind(true);
      case QUICK_FIND_BACKWARD -> openQuickFind(false);
      case FIND_SELECTION_FORWARD -> quickFind.findSelection(true);
      case FIND_SELECTION_BACKWARD -> quickFind.findSelection(false);
      case FIND_NEXT -> findNext(true);
      case FIND_PREVIOUS -> findNext(false);
      case GROW_MAIN_VIEW -> view.resizeMainView(SPLIT_STEP);
      case SHRINK_MAIN_VIEW -> view.resizeMainView(-SPLIT_STEP);
      case SAVE_SPLIT -> saveSplit();
      case RUN_SEARCH_ON_ADD ->
          setPreferences(preferences.get().withRunSearchOnAdd(!runSearchOnAdd()));
      case EDIT_HISTORY -> view.showHistoryDialog();
      case CLEAR_HISTORY -> clearHistory();
      case PREDEFINED_FILTERS -> view.showFiltersDialog();
      case KEYBOARD_SHORTCUTS -> view.showKeyboardShortcuts();
      case COMMAND_LINE_OPTIONS ->
          view.showText(CommandId.COMMAND_LINE_OPTIONS.title(), CommandLineParser.usage());
      case ABOUT -> showAbout();
      case USER_GUIDE -> help.showGuide();
      // Preferences dialog, recent files, favorites, encoding and zoom.
      case PREFERENCES -> view.showPreferences();
      case CLEAN_RECENT -> cleanRecent();
      case ADD_FAVORITE -> addFavorite();
      case REMOVE_FAVORITE -> removeFavorite();
      case ENCODING_AUTO -> {
        if (active != null) {
          setEncoding(active, null);
        }
      }
      case ZOOM_IN -> zoomFont(1);
      case ZOOM_OUT -> zoomFont(-1);
      case ZOOM_RESET -> setFont(preferences.get().options().font().withoutZoom());
      // Multiple windows, logging and support items.
      case NEW_WINDOW -> set.newWindow();
      // Tab move between windows.
      case MOVE_TO_NEW_WINDOW -> {
        if (active != null) {
          moveToNewWindow(active, null, null);
        }
      }
      case SHOW_LOG -> help.showLog();
      case DEBUG_LOG_FILE -> setDebugLogFile(!set.logFiles().attached());
      case OPEN_LOG_FOLDER -> help.openFolder(set.logFiles().directory());
      case OPEN_SETTINGS_FOLDER -> help.openFolder(config.location().directory());
      case REPORT_ISSUE -> help.reportIssue();
      case CHECK_FOR_UPDATES -> help.openReleasesPage();
      // Mark comments and marks list.
      case MARKS_LIST -> view.showMarks();
      case EDIT_MARK_COMMENT -> editMarkComment();
      // Open All, Recently Closed and the command palette.
      case OPEN_ALL_RECENT ->
          recent.openAll(preferences.get().state().recentFiles(), List.<String>of());
      case OPEN_ALL_CLOSED ->
          recent.openAll(
              preferences.get().state().closedFiles(), preferences.get().state().closedSets());
      case CLEAR_CLOSED -> recent.clearClosed();
      case FORGET_UNREACHABLE -> forgetUnreachable();
      // Clear Recent Files.
      case CLEAR_RECENT -> recent.clearRecent();
      case COMMAND_PALETTE -> view.showCommandPalette();
      // Reopen Closed Tab.
      case REOPEN_CLOSED -> recent.reopenClosed();
      // Always on Top.
      case ALWAYS_ON_TOP -> alwaysOnTop.toggle();
      case FULL_SCREEN -> view.setFullScreen(!view.fullScreen());
      case MINIMIZE -> view.minimize();
      case ZOOM_WINDOW -> view.zoom();
      // Close Multiple Tabs.
      case CLOSE_OTHERS -> {
        if (active != null) {
          closeOthers(active);
        }
      }
      case CLOSE_LEFT, CLOSE_RIGHT -> {
        if (active != null) {
          closeSide(active, command == CommandId.CLOSE_LEFT);
        }
      }
      default -> {
        if (!features.execute(command) && !time.execute(command) && !columns.execute(command)) {
          documentCommand(command);
        }
      }
    }
  }

  // Timestamps.

  /**
   * Lists the formats View > Timestamps > Format offers: the built-ins, then the user formats.
   *
   * @return the formats
   */
  public List<TimestampFormat> timeFormats() {
    return time.formats();
  }

  /**
   * Applies a timestamp format to a document and records it for its file.
   *
   * @param document an open document
   * @param format the format, or null for none
   */
  public void setTimeFormat(DocumentController document, TimestampFormat format) {
    if (documents.contains(document)) {
      time.setFormat(document, format);
    }
  }

  // Columns.

  /**
   * Makes a CSV or TSV document's first line its header, or a record, and records it for its file.
   *
   * @param document an open document
   * @param header true for a header line
   */
  public void setColumnHeader(DocumentController document, boolean header) {
    if (documents.contains(document)) {
      columns.setHeader(document, header);
    }
  }

  // Mark comments and marks list.

  /**
   * Asks for the comment of the focused view's caret line and sets it; the line's mark is created
   * when it has none.
   */
  private void editMarkComment() {
    LineViewController target = focusedView();
    if (target == null) {
      return;
    }
    final DocumentController document = target.owner();
    final long line = target.sourceLine(target.selection().caret().line());
    if (line < 0 || line >= document.document().index().lineCount()) {
      return;
    }
    String current = document.markComment(line);
    view.askMarkComment(
        line,
        current == null ? "" : current,
        new MainView.NameListener() {
          @Override
          public void nameChosen(String text) {
            document.setMarkComment(line, text);
          }
        });
  }

  /**
   * Removes a listener added earlier.
   *
   * @param listener the listener
   */
  public void removeListener(ApplicationListener listener) {
    listeners.remove(listener);
  }

  // Wrap, folding, block selection, save, scratchpad, search across files, selectors.

  /**
   * Returns the search across open files.
   *
   * @return the controller
   */
  public MultiSearchController multiSearch() {
    return features.multiSearch();
  }

  // Search in a folder.

  /**
   * Returns the search in a folder.
   *
   * @return the controller
   */
  public FolderSearchController folderSearch() {
    return features.folderSearch();
  }

  /**
   * Reports whether a plain drag in a log view selects a block of columns.
   *
   * @return true with Edit > Block Selection on
   */
  public boolean blockMode() {
    return features.blockMode();
  }

  /**
   * Replaces the view settings and saves them: selectors apply to files opened later, fold rules at
   * once.
   *
   * @param options the settings
   */
  public void setViewOptions(ViewOptions options) {
    features.setView(options);
  }

  /** Drops the shown document's automatic highlighter set, as a manual choice of sets does. */
  private void clearAutoHighlightSet() {
    if (active != null && active.autoHighlightSet() != null) {
      active.setAutoHighlightSet(null);
    }
  }

  /** Runs a command of the shown document's search, filtered view or focused view. */
  private void documentCommand(CommandId command) {
    final DocumentController document = active;
    if (document == null) {
      return;
    }
    final SearchController search = document.search();
    LineViewController target = focusedView();
    switch (command) {
      case TOGGLE_CASE,
          TOGGLE_REGEX,
          TOGGLE_INVERSE,
          TOGGLE_COMBINING,
          TOGGLE_AUTO_REFRESH,
          TOGGLE_KEEP_RESULTS,
          TOGGLE_RANGE -> {
        search.toggle(command);
        remembered.rememberSearchOptions(search.options());
      }
      case SELECT_RANGE -> search.selectRange();
      // Clear Results.
      case CLEAR_RESULTS -> search.clear();
      case SHOW_MARKS_AND_MATCHES ->
          document.filtered().setVisibility(Visibility.MARKS_AND_MATCHES);
      case SHOW_MARKS -> document.filtered().setVisibility(Visibility.MARKS);
      case SHOW_MATCHES -> document.filtered().setVisibility(Visibility.MATCHES);
      case NEXT_VISIBILITY ->
          document.filtered().setVisibility(document.filtered().visibility().next());
      case PREVIOUS_VISIBILITY ->
          document.filtered().setVisibility(document.filtered().visibility().previous());
      case TOGGLE_FILTERED_LINE_NUMBERS -> {
        document.filtered().toggleLineNumbers();
        remembered.rememberLineNumbers(document);
      }
      case TOGGLE_LINE_NUMBERS -> {
        document.toggleLineNumbers();
        remembered.rememberLineNumbers(document);
      }
      // Navigation history: Go Back and Go Forward.
      case NEXT_MARK, PREVIOUS_MARK, FOLLOW, STOP, GO_BACK, GO_FORWARD -> document.execute(command);
      case ADD_TO_SEARCH -> editSearch(target, search, SearchController.Edit.ADD);
      case EXCLUDE_FROM_SEARCH -> editSearch(target, search, SearchController.Edit.EXCLUDE);
      case REPLACE_SEARCH -> editSearch(target, search, SearchController.Edit.REPLACE);
      case SET_SEARCH_START -> search.setSearchStart(caretLine(target));
      case SET_SEARCH_END -> search.setSearchEnd(caretLine(target));
      case CLEAR_SEARCH_LIMITS -> search.clearSearchLimits();
      case SAVE_AS_FILTER ->
          askFilterName(
              document.columns().filterPattern(search.fieldText(), search.options()),
              search.options().mode());
      // Filter tabs.
      case FILTER_TO_TAB -> filterToTab(document);
      case LOCATE_SOURCE ->
          set.derivedTabs()
              .locate(this, document, target.sourceLine(target.selection().caret().line()));
      case NEXT_COLOR_LABEL ->
          target.selectedText(
              new TextListener() {
                @Override
                public void textRead(String text) {
                  document.nextLabel(text);
                }
              });
      case CLEAR_COLOR_LABELS -> document.clearLabels();
      case COLOR_LABEL_1,
          COLOR_LABEL_2,
          COLOR_LABEL_3,
          COLOR_LABEL_4,
          COLOR_LABEL_5,
          COLOR_LABEL_6,
          COLOR_LABEL_7,
          COLOR_LABEL_8,
          COLOR_LABEL_9 ->
          applyColorLabel(command.ordinal() - CommandId.COLOR_LABEL_1.ordinal());
      default -> target.execute(command);
    }
  }

  private static long caretLine(LineViewController target) {
    return Math.max(0, target.sourceLine(target.selection().caret().line()));
  }

  private void editSearch(
      LineViewController target, final SearchController search, final SearchController.Edit edit) {
    target.selectedText(
        new TextListener() {
          @Override
          public void textRead(String text) {
            search.edit(edit, text);
          }
        });
  }

  private void findNext(boolean forward) {
    if (quickFind.isOpen()) {
      if (forward) {
        quickFind.next();
      } else {
        quickFind.previous();
      }
    } else if (active != null) {
      if (forward) {
        active.search().findNext();
      } else {
        active.search().findPrevious();
      }
    }
  }

  private void openQuickFind(boolean forward) {
    quickFind.open(forward);
    view.focusQuickFind();
  }

  @Override
  public void quickFindOpened() {
    view.focusQuickFind();
  }

  private void saveSplit() {
    int percent =
        Math.max(Preferences.MIN_SPLIT, Math.min(Preferences.MAX_SPLIT, view.splitPercent()));
    setPreferences(preferences.get().withSplitPercent(percent));
    view.showNotice(UiText.NOTICE_SPLIT_SAVED.format(percent));
  }

  /** Shows or hides the overview bar and saves the choice. */
  private void setOverview(boolean shown) {
    setPreferences(preferences.get().withOverview(shown));
    view.showOverview(shown);
  }

  /** Asks for a filter name, prefilled with the pattern cut at {@link #FILTER_NAME_CHARS}. */
  private void askFilterName(final String text, final MatchMode mode) {
    if (text.isEmpty()) {
      return;
    }
    String suggested =
        text.length() > FILTER_NAME_CHARS ? text.substring(0, FILTER_NAME_CHARS) : text;
    view.askFilterName(
        suggested,
        new MainView.NameListener() {
          @Override
          public void nameChosen(String name) {
            saveAsFilter(name, text, mode);
          }
        });
  }

  /**
   * Adds the search text as a predefined filter; an equal filter is not added twice.
   *
   * @param name the filter's name; blank names it after the pattern
   * @param text the search text
   * @param mode the search mode
   */
  public void saveAsFilter(String name, String text, MatchMode mode) {
    if (text.isEmpty()) {
      return;
    }
    List<PredefinedFilter> filters = new ArrayList<PredefinedFilter>(preferences.get().filters());
    String label = name.strip();
    if (label.isEmpty()) {
      label = text;
    }
    if (label.length() > FILTER_NAME_CHARS) {
      label = label.substring(0, FILTER_NAME_CHARS);
    }
    PredefinedFilter filter = new PredefinedFilter(label, text, mode);
    for (PredefinedFilter existing : filters) {
      if (existing.pattern().equals(text) && existing.mode() == mode) {
        view.showNotice(UiText.NOTICE_FILTER_EXISTS.text());
        return;
      }
    }
    if (filters.size() >= FilterFile.MAX_FILTERS) {
      view.showNotice(UiText.FILTER_FILE_TOO_MANY.format(FilterFile.MAX_FILTERS));
      return;
    }
    filters.add(filter);
    setFilters(filters);
    view.showNotice(UiText.NOTICE_FILTER_SAVED.format(label));
  }

  private void chooseAndOpen() {
    withStartFolder(
        StartFolders.Kind.OPEN,
        shownFolder(),
        view::showNotice,
        new Consumer<Path>() {
          @Override
          public void accept(Path folder) {
            openChosen(view.chooseFilesToOpen(folder));
          }
        });
  }

  /**
   * Implements {@link StartFolders#ask}, through {@link StartFolder}.
   *
   * @param kind what the dialog asks for
   * @param folder the folder the dialog starts in, or null for none
   * @param notice shows a line in the window that asks
   * @param open opens the dialog
   */
  public void withStartFolder(
      final StartFolders.Kind kind,
      Path folder,
      final Consumer<String> notice,
      final Consumer<Path> open) {
    final int dialogs = view.openDialogs();
    boolean again = asking == kind;
    boolean asked =
        startFolder.ask(
            folder,
            new Consumer<Path>() {
              @Override
              public void accept(Path start) {
                asking = null;
                // The user went on when another dialog opened since.
                if (shuttingDown || view.openDialogs() > dialogs) {
                  tellDropped(kind, notice);
                } else {
                  open.accept(start);
                }
              }
            },
            new Consumer<Path>() {
              @Override
              public void accept(Path silent) {
                if (!shuttingDown && view.openDialogs() <= dialogs) {
                  notice.accept(
                      UiText.NOTICE_FOLDER_SILENT.format(BidiControls.visible(silent.toString())));
                }
              }
            });
    if (asked) {
      asking = kind;
    } else if (!again) {
      tellDropped(kind, notice);
    }
  }

  /** Says that a dialog did not open; not when the one asked for twice still comes. */
  private void tellDropped(StartFolders.Kind kind, Consumer<String> notice) {
    if (!shuttingDown) {
      UiText text =
          switch (kind) {
            case OPEN -> UiText.NOTICE_OPEN_DIALOG_DROPPED;
            case SAVE -> UiText.NOTICE_SAVE_DIALOG_DROPPED;
            case FOLDER -> UiText.NOTICE_FOLDER_DIALOG_DROPPED;
          };
      notice.accept(text.text());
    }
  }

  /** Returns the shown file's folder, else the one File > Open chose from last, or null. */
  private Path shownFolder() {
    if (active != null && !active.document().inMemory()) {
      return active.document().path().getParent();
    }
    return remembered.rememberedDirectory();
  }

  /**
   * Opens a dialog as {@link #withStartFolder} does, in the folder of the last such dialog, else in
   * the shown file's.
   *
   * @param kind what the dialog asks for
   * @param notice shows a line in the window that asks
   * @param open opens the dialog
   */
  public void withLastFolder(StartFolders.Kind kind, Consumer<String> notice, Consumer<Path> open) {
    Path last = remembered.saveDirectory();
    withStartFolder(kind, last == null ? shownFolder() : last, notice, open);
  }

  /**
   * Records where a dialog ended, for {@link #withLastFolder}.
   *
   * @param chosen the file chosen
   */
  public void dialogChose(Path chosen) {
    remembered.rememberSaveDirectory(chosen.getParent());
  }

  private void openChosen(List<Path> chosen) {
    List<FileRequest> requests = new ArrayList<FileRequest>();
    for (Path path : chosen) {
      requests.add(new FileRequest(path, 0));
    }
    Path parent = chosen.isEmpty() ? null : chosen.get(0).getParent();
    if (parent != null) {
      remembered.rememberOpenDirectory(parent);
    }
    open(requests, false);
  }

  private void askLine() {
    final DocumentController document = active;
    if (document == null) {
      return;
    }
    view.askLineNumber(
        document.viewport().lineCount(),
        new MainView.LineNumberListener() {
          @Override
          public void lineChosen(long line) {
            if (active == document) {
              document.jumpToLine(line);
            }
          }
        });
  }

  // Command palette.

  /**
   * Returns the command palette over this window's commands.
   *
   * @return the palette, created on first use
   */
  public CommandPalette commandPalette() {
    if (palette == null) {
      palette = new CommandPalette(this);
    }
    return palette;
  }

  /** Collects the About facts on a worker, then shows the dialog. */
  public void showAbout() {
    help.showAbout();
  }

  /** Reads the license notices from the jar on a worker, then shows them. */
  public void showLicenses() {
    help.showLicenses();
  }

  /** Opens the project page in the OS browser; a failure shows a notice. */
  public void openProjectPage() {
    help.openProjectPage();
  }

  /**
   * Reports whether shutdown has begun.
   *
   * @return true after {@link #shutdown}
   */
  public boolean isShuttingDown() {
    return shuttingDown;
  }

  /** Quits: closes every window of the set. A second call does nothing. Call on the UI thread. */
  public void shutdown() {
    set.quit();
  }

  /** Closes this window; the last open window quits. Call on the UI thread. */
  public void closeWindow() {
    set.close(this);
  }

  /** Records that the user activated this window, so handed files go to it. */
  public void windowActivated() {
    set.activated(this);
  }

  /** Brings the window to the front for files handed to it. */
  void toFront() {
    view.toFront();
  }

  /**
   * Stops accepting operations, remembers each tab's position, detaches every tab and hides the
   * window; the caller closes the returned documents on a worker.
   *
   * @return the documents of the tabs
   */
  List<LogDocument> detachAll() {
    shuttingDown = true;
    opener.close();
    quickFind.cancelRunning();
    features.folderSearch().clear();
    for (DocumentController document : documents) {
      remembered.rememberPosition(document);
    }
    // Filter tabs leave their chains; a window close then closes other windows' filter tabs of
    // this window's file tabs.
    for (DocumentController document : documents) {
      if (!document.ownsDocument()) {
        set.derivedTabs().closing(document);
      }
    }
    for (DocumentController document : new ArrayList<DocumentController>(documents)) {
      if (document.ownsDocument() && !set.isQuitting()) {
        set.derivedTabs().closing(document);
      }
    }
    final List<DocumentController> closing = new ArrayList<DocumentController>(documents);
    tabs.clear();
    reopening.clear();
    active = null;
    focused = null;
    for (DocumentController document : closing) {
      document.detach();
    }
    view.hide();
    List<LogDocument> files = new ArrayList<LogDocument>();
    for (DocumentController document : closing) {
      if (document.ownsDocument()) {
        files.add(document.document());
      }
    }
    return files;
  }

  /**
   * Closes documents an open finished but this window never claimed; runs on a worker after {@link
   * #detachAll}.
   */
  @WorkerThread
  void closeUnclaimed() {
    opener.closeUnclaimed();
  }

  /** Disposes the window. */
  void disposeView() {
    view.dispose();
  }

  // Remembered state, sessions and options.

  /** Delay between the last change of the settings or the session and the save. */
  public static final int SAVE_DELAY_MILLIS = 1000;

  /**
   * Restores a session's tabs on a worker, each with its name, follow state and marks, and shows
   * its active tab; files named at the launch open after it ({@link #openAtLaunch}). This instance
   * then saves the tab list. Mark comments the last save left out show one notice once the tabs are
   * restored, and a save follows, which clears their count.
   *
   * @param session the session
   */
  public void restoreSession(final Session session) {
    set.setSessionOwner(true);
    // Filter tabs.
    set.derivedTabs().sessions().restoring(this, session);
    droppedComments = session.droppedComments();
    // Always on Top.
    alwaysOnTop.restore(session.onTop());
    if (session.tabs().isEmpty()) {
      noticeDroppedComments();
    } else if (!shuttingDown) {
      restoring = true;
      opener.restore(session, set.services());
    }
  }

  /** Reports whether the shown tab is still the one the session restore showed, or none is. */
  boolean showsRestored() {
    return active == null || active == restoreShown;
  }

  /** Reports whether {@link #restoreSession} still opens tabs. */
  boolean restoring() {
    return restoring;
  }

  private void noticeDroppedComments() {
    if (droppedComments > 0 && !shuttingDown) {
      view.queueNotice(
          UiText.NOTICE_COMMENTS_DROPPED.format(droppedComments, SessionStore.MAX_COMMENTS));
      remembered.scheduleSave();
    }
    droppedComments = 0;
  }

  /**
   * Sets whether this instance saves its tab list as the session; {@link #restoreSession} sets it.
   *
   * @param owner true to save the tabs
   */
  public void setSessionOwner(boolean owner) {
    set.setSessionOwner(owner);
  }

  /**
   * Shows the notice that the last run closed after an internal error.
   *
   * @param tabsSkipped true when this launch did not restore the session's tabs
   * @param crashFile the last run's crash file, or null for none
   */
  public void noticeErrorExit(boolean tabsSkipped, Path crashFile) {
    if (crashFile == null) {
      view.queueNotice(
          (tabsSkipped ? UiText.NOTICE_ERROR_EXIT : UiText.NOTICE_ERROR_EXIT_LOG).text());
    } else {
      view.queueNotice(
          (tabsSkipped ? UiText.NOTICE_ERROR_EXIT_FILE : UiText.NOTICE_ERROR_EXIT_LOG_FILE)
              .format(crashFile));
    }
  }

  /**
   * Shows where the session that this launch did not restore is kept.
   *
   * @param copy the copy of the session file
   */
  public void noticeSessionKept(Path copy) {
    view.queueNotice(UiText.NOTICE_SESSION_KEPT.format(copy));
  }

  /**
   * Shows that the session this launch did not restore could not be copied, so it stays as it is.
   */
  public void noticeSessionNotKept() {
    view.queueNotice(UiText.NOTICE_SESSION_NOT_KEPT.text());
  }

  /**
   * Shows what the start script said, such as a skipped options file; the script has already
   * printed it.
   *
   * @param text the sentence, which can hold any path
   */
  public void noticeStartScript(String text) {
    view.queueNotice(BidiControls.visible(LogText.oneLine(text)));
  }

  /**
   * Shows the notice about command-line names the launch did not open and logs it at WARN, so Show
   * Log keeps the full text.
   *
   * @param message the message
   */
  public void noticeUnopenedNames(String message) {
    if (LOG.isWarnEnabled()) {
      LOG.warn("{}", LogText.oneLine(message));
    }
    view.queueNotice(message);
  }

  @Override
  public void documentStateChanged() {
    remembered.scheduleSave();
  }

  // Keyword triggers.

  /** The shown document shows a notice; a background tab takes {@code FOLLOW_STOPPED}. */
  @Override
  public void followStoppedByTrigger(DocumentController document, String rule, long line) {
    if (document == active) {
      view.queueNotice(UiText.NOTICE_TRIGGER_FOLLOW_STOPPED.format(rule, line + 1));
    } else {
      tabData.followStopped(document);
    }
  }

  @Override
  public void showText(String title, String text) {
    view.showText(title, text);
  }

  @Override
  public void focusSearch() {
    view.focusSearch();
  }

  @Override
  public ColumnSettings columnSettings() {
    return preferences.get().view().columns();
  }

  @Override
  public void setColumnSettings(ColumnSettings settings) {
    Preferences current = preferences.get();
    if (!settings.equals(current.view().columns())) {
      setPreferences(current.withView(current.view().withColumns(settings)));
    }
  }

  // Always on Top.

  /**
   * Returns the window's Always on Top state.
   *
   * @return the state
   */
  public AlwaysOnTop alwaysOnTop() {
    return alwaysOnTop;
  }

  /**
   * Reports whether Window &gt; Minimize takes effect.
   *
   * @return {@link MainView#minimizeSupported}
   */
  public boolean minimizeSupported() {
    return view.minimizeSupported();
  }

  /**
   * Reports whether View > Full Screen shows checked.
   *
   * @return true while the window fills the screen or a request to fill it waits
   */
  public boolean fullScreen() {
    return view.fullScreen();
  }

  /**
   * Returns this window's tab path commands.
   *
   * @return the commands
   */
  public PathCommands pathCommands() {
    return paths;
  }

  /**
   * Returns this window's remembered state.
   *
   * @return the state
   */
  public RememberedState rememberedState() {
    return remembered;
  }

  /** A tab joined or left a time sync group; the views show its membership again. */
  void timeSyncChanged() {
    for (ApplicationListener listener : new ArrayList<ApplicationListener>(listeners)) {
      listener.timeSyncChanged();
    }
  }

  /** Remembers each tab's position for the next save. */
  void rememberPositions() {
    for (DocumentController document : documents) {
      remembered.rememberPosition(document);
    }
  }

  /**
   * Captures this window's tabs for the session; pasted documents and their filter tabs are left
   * out.
   */
  WindowSet.WindowDraft draft() {
    List<WindowSet.DraftTab> drafts = new ArrayList<WindowSet.DraftTab>();
    int shown = -1;
    for (DocumentController document : documents) {
      Path path = document.document().path();
      if (document.document().inMemory()) {
        continue;
      }
      if (document == active) {
        shown = drafts.size();
      }
      String name = tabs.name(document);
      drafts.add(
          new WindowSet.DraftTab(
              path.toString(),
              name == null ? "" : name,
              document.following(),
              document.time().offset(),
              set.timeSync().sessionNumber(document),
              document.document(),
              document,
              null,
              null));
    }
    return new WindowSet.WindowDraft(drafts, shown, alwaysOnTop.saved(), windowState());
  }

  /** Records this window's placement and split for the next start and the next new window. */
  void rememberWindow() {
    remembered.rememberWindow(windowState(), view.splitPercent());
  }

  /** Returns this window's bounds and maximized state. */
  WindowState windowState() {
    WindowGeometry.Request bounds = view.windowBounds();
    return new WindowState(
        bounds.x(), bounds.y(), bounds.width(), bounds.height(), view.windowMaximized());
  }

  /**
   * Opens a path from the recent list or the favorites on a worker.
   *
   * @param text the path
   */
  public void openListed(String text) {
    openListed(text, false);
  }

  /**
   * Opens a path from Recently Closed on a worker, as a rotated set when it closed as one.
   *
   * @param text the path
   */
  public void openClosed(String text) {
    openListed(text, preferences.get().state().closedSets().contains(text));
  }

  @Override
  public void openListed(String text, boolean rotated) {
    try {
      open(List.of(new FileRequest(Path.of(text), 0, rotated)), false);
    } catch (InvalidPathException e) {
      view.showError(
          UiText.OPEN_FAILED_TITLE.text(), UiText.OPEN_INVALID_PATH.format(e.getReason()));
    }
  }

  /** Drops recent files that are not regular files any more; the check runs on a worker. */
  private void cleanRecent() {
    final List<String> listed = preferences.get().state().recentFiles();
    boolean started =
        workers.tryStart(
            Workers.Kind.LIFECYCLE,
            new Runnable() {
              @Override
              public void run() {
                final List<String> missing = new ArrayList<String>();
                for (String text : listed) {
                  boolean present;
                  try {
                    present = Files.isRegularFile(Path.of(text));
                  } catch (InvalidPathException e) {
                    present = false;
                  }
                  if (!present) {
                    missing.add(text);
                  }
                }
                ui.asyncExec(
                    new Runnable() {
                      @Override
                      public void run() {
                        if (shuttingDown) {
                          return;
                        }
                        UiState state = preferences.get().state();
                        List<String> kept = new ArrayList<String>(state.recentFiles());
                        kept.removeAll(missing);
                        setPreferences(preferences.get().withState(state.withRecentFiles(kept)));
                        view.showNotice(UiText.NOTICE_RECENT_CLEANED.format(missing.size()));
                      }
                    });
              }
            });
    if (!started) {
      LOG.debug("Recent files not checked: workers are closed");
    }
  }

  /**
   * Reports whether a tab's file is a favorite.
   *
   * @param document an open document's controller, or null
   * @return true when its path is in the favorites
   */
  public boolean isFavorite(DocumentController document) {
    return document != null
        && !document.document().inMemory()
        && preferences.get().options().favorites().contains(document.document().path().toString());
  }

  private void addFavorite() {
    if (active == null || active.document().inMemory()) {
      view.showNotice(UiText.NOTICE_NO_FILE.text());
      return;
    }
    Options options = preferences.get().options();
    if (options.favorites().size() >= Options.MAX_FAVORITES) {
      view.showNotice(UiText.NOTICE_FAVORITES_FULL.format(Options.MAX_FAVORITES));
      return;
    }
    setPreferences(
        preferences.get().withOptions(options.addFavorite(active.document().path().toString())));
    view.showNotice(UiText.NOTICE_FAVORITE_ADDED.format(active.state().title()));
  }

  private void removeFavorite() {
    if (active == null || active.document().inMemory()) {
      view.showNotice(UiText.NOTICE_NO_FILE.text());
      return;
    }
    removeFavorite(active.document().path().toString());
    view.showNotice(UiText.NOTICE_FAVORITE_REMOVED.format(active.state().title()));
  }

  /**
   * Removes a path from the favorites.
   *
   * @param text the path
   */
  public void removeFavorite(String text) {
    Options options = preferences.get().options();
    setPreferences(preferences.get().withOptions(options.removeFavorite(text)));
  }

  /**
   * Forces a tab's encoding, or returns it to detection, remembers the choice for the file and
   * reopens it on a worker, which indexes it again. A charset that is not {@link Options#supported}
   * shows a notice; nothing is stored or reopened.
   *
   * @param document an open document's controller
   * @param charset the charset, or null for detection
   */
  public void setEncoding(DocumentController document, Charset charset) {
    if (document.document().inMemory()) {
      view.showNotice(UiText.NOTICE_NO_FILE.text());
      return;
    }
    if (charset != null && !Options.supported(charset)) {
      view.showNotice(UiText.NOTICE_ENCODING_UNSUPPORTED.format(charset.name()));
      return;
    }
    config.positions().setEncoding(document.document().path(), charset);
    remembered.scheduleSave();
    view.showNotice(
        UiText.NOTICE_ENCODING.format(
            document.state().title(),
            charset == null ? UiText.ENCODING_AUTO_NAME.text() : charset.name()));
    reload(document);
  }

  /**
   * Changes the font size by points from the size drawn now, clamped to {@link
   * FontSettings#MIN_SIZE} and {@link FontSettings#MAX_SIZE}, and saves it as the zoom.
   *
   * @param steps points to add; negative makes it smaller
   */
  public void zoomFont(int steps) {
    FontSettings font = preferences.get().options().font();
    setFont(font.withZoom(font.effectiveSize(view.platformFontSize()) + steps));
  }

  private void setFont(FontSettings font) {
    Options options = preferences.get().options();
    if (font.equals(options.font())) {
      return;
    }
    setPreferences(preferences.get().withOptions(options.withFont(font)));
    view.showNotice(UiText.NOTICE_FONT_SIZE.format(font.effectiveSize(view.platformFontSize())));
    set.fireOptionsChanged(false, true, false);
  }

  /**
   * Replaces the options from the Preferences dialog and applies them: key bindings, font, file
   * monitoring, the default encoding for files opened afterwards and the recent-files count.
   *
   * @param next the options
   */
  public void setOptions(Options next) {
    Preferences current = preferences.get();
    Options old = current.options();
    UiState state = current.state();
    if (state.recentFiles().size() > next.recentCount()) {
      state = state.withRecentFiles(state.recentFiles().subList(0, next.recentCount()));
    }
    setPreferences(current.withOptions(next).withState(state));
    if (!next.shortcuts().equals(old.shortcuts())) {
      set.setKeymap(Keymap.defaults().withOverrides(next.shortcuts()));
    }
    if (!next.monitor().equals(old.monitor())) {
      monitor.setSettings(next.monitor());
    }
    if (!next.defaultEncoding().equals(old.defaultEncoding())) {
      set.setServices(set.services().withFallbackCharset(next.defaultCharset()));
    }
    boolean keymap = !next.shortcuts().equals(old.shortcuts());
    boolean font = !next.font().equals(old.font());
    boolean other = !next.withShortcuts(old.shortcuts()).withFont(old.font()).equals(old);
    set.fireOptionsChanged(keymap, font, other);
  }

  /**
   * Tells this window's listeners which options changed.
   *
   * @param keymap the key bindings changed
   * @param font the font changed
   * @param other another option changed
   */
  void fireOptionsChanged(boolean keymap, boolean font, boolean other) {
    for (ApplicationListener listener : new ArrayList<ApplicationListener>(listeners)) {
      if (keymap) {
        listener.keymapChanged();
      }
      if (font) {
        listener.fontChanged();
      }
      if (other) {
        listener.optionsChanged();
      }
    }
  }

  /**
   * Returns the key bindings in effect: the defaults with the user's overrides.
   *
   * @return the keymap
   */
  public Keymap keymap() {
    return set.keymap();
  }

  // Multiple windows, logging and support items.

  /**
   * Shows or hides this window's warning marker.
   *
   * @param shown true when a warning arrived after Show Log was last opened
   */
  void showWarningMarker(boolean shown) {
    if (!shuttingDown) {
      view.showWarningMarker(shown);
    }
  }

  /**
   * Reports whether the status bar shows the warning marker.
   *
   * @return true when a warning arrived after Show Log was last opened
   */
  public boolean newWarnings() {
    return set.newWarnings();
  }

  /**
   * Reports whether log lines go to the debug log file.
   *
   * @return true while the file is open
   */
  public boolean debugLogFile() {
    return set.logFiles().attached();
  }

  /**
   * Opens or closes the debug log file on a worker and saves the choice; the check mark follows the
   * file, so it stays clear when the file does not open.
   *
   * @param on true to open it
   */
  public void setDebugLogFile(boolean on) {
    help.setDebugLogFile(on);
  }

  // User guide.

  /**
   * Opens the user guide's copy in the application the system opens HTML with, else names the file
   * in a notice. The view calls it on the UI thread when its guide window fails after {@link
   * MainView#showGuide} returned true.
   *
   * @param guide the guide's copy
   */
  public void showGuideElsewhere(Path guide) {
    help.showGuideElsewhere(guide);
  }

  // Handed files already open.

  /**
   * Opens files another launch handed over; a file a window shows already is shown in its tab, and
   * that window comes to the front.
   *
   * @param files the files
   * @param follow true to follow each one
   */
  void openHanded(List<FileRequest> files, boolean follow) {
    open(files, follow, DocumentOpener.Source.HANDOFF);
  }

  /**
   * Reports whether a tab shows a file.
   *
   * @param path the opened document's path
   * @return true when a tab of this window shows it
   */
  boolean shows(Path path) {
    return find(path) != null;
  }

  /** Shows the tab of a handed file at its line, following when asked, and raises the window. */
  private void showHanded(Path path, long line, boolean follow, boolean show) {
    DocumentController shown = find(path);
    if (shuttingDown || shown == null) {
      return;
    }
    present(shown, line, follow, show, false);
    if (show) {
      view.toFront();
    }
  }

  // Scratchpad transforms.

  /** Inputs longer than this many chars transform on a CPU worker. */
  public static final int INLINE_TRANSFORM_CHARS = 1 << 16;

  /**
   * Applies a scratchpad transform and reports the outcome on the UI thread: at once for an input
   * of at most {@link #INLINE_TRANSFORM_CHARS} chars, else from a CPU worker through the
   * dispatcher. Every call reports exactly once.
   *
   * @param kind the transform
   * @param input the input
   * @param listener receives the output or the notice naming the failure
   */
  public void transform(
      final Transforms.Kind kind, final String input, final TransformListener listener) {
    if (input.length() <= INLINE_TRANSFORM_CHARS) {
      transformed(transformNow(kind, input), listener);
      return;
    }
    try {
      workers.executeCpu(
          new Runnable() {
            @Override
            public void run() {
              final String[] outcome = transformNow(kind, input);
              ui.asyncExec(
                  new Runnable() {
                    @Override
                    public void run() {
                      transformed(outcome, listener);
                    }
                  });
            }
          });
    } catch (RejectedExecutionException e) {
      listener.failed(UiText.SCRATCHPAD_FAILED.format(LogText.message(e)));
    }
  }

  /** Returns the output and a null notice, or a null output and the notice. */
  private static String[] transformNow(Transforms.Kind kind, String input) {
    try {
      return new String[] {Transforms.apply(kind, input), null};
    } catch (Transforms.TooLongException e) {
      return new String[] {null, e.getMessage()};
    } catch (IllegalArgumentException e) {
      return new String[] {null, UiText.SCRATCHPAD_FAILED.format(LogText.message(e))};
    }
  }

  private static void transformed(String[] outcome, TransformListener listener) {
    if (outcome[0] != null) {
      listener.transformed(outcome[0]);
    } else {
      listener.failed(outcome[1]);
    }
  }

  // Encoding menu lists.

  /**
   * Gives the Encoding menu's lists to a listener on the UI thread: at once when computed, else
   * from a {@code qlogg-lifecycle-} worker that computes them. Nothing arrives after shutdown
   * starts.
   *
   * @param listener receives the choices
   */
  public void loadEncodingChoices(final EncodingChoices.Listener listener) {
    EncodingChoices done = EncodingChoices.loaded();
    if (done != null) {
      listener.loaded(done);
      return;
    }
    boolean started =
        workers.tryStart(
            Workers.Kind.LIFECYCLE,
            new Runnable() {
              @Override
              public void run() {
                final EncodingChoices choices = EncodingChoices.available();
                ui.asyncExec(
                    new Runnable() {
                      @Override
                      public void run() {
                        if (!shuttingDown) {
                          listener.loaded(choices);
                        }
                      }
                    });
              }
            });
    if (!started) {
      LOG.debug("Encoding list not loaded: workers are closed");
    }
  }
}
