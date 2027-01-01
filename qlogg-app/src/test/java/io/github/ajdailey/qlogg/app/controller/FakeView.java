package io.github.ajdailey.qlogg.app.controller;

import io.github.ajdailey.qlogg.app.about.AboutInfo;
import io.github.ajdailey.qlogg.app.config.WindowState;
import io.github.ajdailey.qlogg.app.view.MainView;
import io.github.ajdailey.qlogg.app.view.SaveTarget;
import io.github.ajdailey.qlogg.app.view.UiThreadCheck;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.core.time.TimeContext;
import io.github.ajdailey.qlogg.core.time.UserFormat;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Records what the controllers do to the window. Used on the test thread, the UI thread here,
 * except the activity count, which workers change. A call from another thread, or any call after
 * {@link #dispose} other than the activity count, is recorded and thrown by {@link
 * #assertConfined}.
 */
final class FakeView implements MainView {
  private final UiThreadCheck ui = new UiThreadCheck();
  private final AtomicReference<AssertionError> afterDispose =
      new AtomicReference<AssertionError>();
  String title = "QLogg";

  /** Every title given to {@code setTitle}, in order. */
  final List<String> titles = new ArrayList<String>();

  boolean hidden;
  boolean disposed;
  String clipboard;
  final List<String> errors = new ArrayList<String>();
  final List<String> infos = new ArrayList<String>();
  final List<String> texts = new ArrayList<String>();

  /** Every notice, shown or queued, in order. */
  final List<String> notices = new ArrayList<String>();

  /** The notices given to {@code queueNotice}, in order. */
  final List<String> queued = new ArrayList<String>();

  /** The notices given to {@code endNotice}, in order. */
  final List<String> ended = new ArrayList<String>();

  int quickFindFocused;
  int split = 70;
  int historyDialogs;
  int filterDialogs;
  final AtomicInteger active = new AtomicInteger();
  final AtomicInteger activations = new AtomicInteger();
  AboutInfo about;
  boolean shortcuts;
  int searchFocused;

  /** Each {@code cycleFocus} direction, {@code next} or {@code previous}. */
  final List<String> focusCycles = new ArrayList<String>();

  List<Path> chosen = List.of();
  long askedLineCount = -1;
  LineNumberListener lineListener;
  String focusedView;
  boolean overview = true;
  int highlighterDialogs;
  String suggestedName;
  NameListener nameListener;
  int openedFilesShown;
  final List<Path> launched = new ArrayList<Path>();
  boolean launchResult = true;
  int preferencesShown;
  WindowState window = new WindowState(10, 20, 800, 600, false);

  @Override
  public void setTitle(String title) {
    check("setTitle");
    this.title = title;
    titles.add(title);
  }

  @Override
  public void hide() {
    check("hide");
    hidden = true;
  }

  @Override
  public void dispose() {
    check("dispose");
    disposed = true;
  }

  @Override
  public void setActive() {
    active.incrementAndGet();
    activations.incrementAndGet();
  }

  @Override
  public void setIdle() {
    active.decrementAndGet();
  }

  @Override
  public void askLineNumber(long lineCount, LineNumberListener listener) {
    check("askLineNumber");
    askedLineCount = lineCount;
    lineListener = listener;
  }

  @Override
  public void focusSearch() {
    check("focusSearch");
    searchFocused++;
  }

  @Override
  public void focusQuickFind() {
    check("focusQuickFind");
    quickFindFocused++;
  }

  @Override
  public void resizeMainView(int deltaPercent) {
    check("resizeMainView");
    split += deltaPercent;
  }

  @Override
  public int splitPercent() {
    check("splitPercent");
    return split;
  }

  @Override
  public void showHistoryDialog() {
    check("showHistoryDialog");
    historyDialogs++;
  }

  @Override
  public void showFiltersDialog() {
    check("showFiltersDialog");
    filterDialogs++;
  }

  @Override
  public void showNotice(String message) {
    check("showNotice");
    notices.add(message);
  }

  /** The last question's text; {@code confirm} accepts it. */
  String question;

  @Override
  public void confirm(String title, String message, String action, Runnable accepted) {
    check("confirm");
    question = message;
    accepted.run();
  }

  int dialogs;

  @Override
  public int openDialogs() {
    check("openDialogs");
    return dialogs;
  }

  /** The text last given to {@code restingNotice}. */
  String resting = "";

  @Override
  public void restingNotice(String message) {
    check("restingNotice");
    resting = message;
  }

  @Override
  public void queueNotice(String message) {
    check("queueNotice");
    notices.add(message);
    queued.add(message);
  }

  @Override
  public void endNotice(String message) {
    check("endNotice");
    ended.add(message);
  }

  /** Throws the first {@code MainView} call made off the UI thread or after {@link #dispose}. */
  void assertConfined() {
    ui.assertConfined();
    AssertionError error = afterDispose.get();
    if (error != null) {
      throw error;
    }
  }

  private void check(String call) {
    ui.check(call);
    if (disposed) {
      afterDispose.compareAndSet(null, new AssertionError(call + " ran after dispose"));
    }
  }

  /** Returns the last notice, or null. */
  String lastNotice() {
    return notices.isEmpty() ? null : notices.get(notices.size() - 1);
  }

  @Override
  public void cycleFocus(boolean forward) {
    check("cycleFocus");
    focusCycles.add(forward ? "next" : "previous");
  }

  @Override
  public void focusView(boolean filtered) {
    check("focusView");
    focusedView = filtered ? "filtered" : "main";
  }

  @Override
  public void showOverview(boolean shown) {
    check("showOverview");
    overview = shown;
  }

  @Override
  public void showHighlightersDialog() {
    check("showHighlightersDialog");
    highlighterDialogs++;
  }

  @Override
  public void askFilterName(String suggested, NameListener listener) {
    check("askFilterName");
    suggestedName = suggested;
    nameListener = listener;
  }

  @Override
  public void showKeyboardShortcuts() {
    check("showKeyboardShortcuts");
    shortcuts = true;
  }

  @Override
  public void showText(String title, String text) {
    check("showText");
    texts.add(title + ": " + text);
  }

  @Override
  public void showAbout(AboutInfo info) {
    check("showAbout");
    about = info;
  }

  @Override
  public String toolkitDescription() {
    check("toolkitDescription");
    return "Fake toolkit";
  }

  @Override
  public List<Path> chooseFilesToOpen(Path initialDirectory) {
    check("chooseFilesToOpen");
    return chosen;
  }

  @Override
  public void setText(String text) {
    check("setText");
    clipboard = text;
  }

  @Override
  public String clipboardText() {
    check("clipboardText");
    return clipboard;
  }

  @Override
  public void showError(String title, String message) {
    check("showError");
    errors.add(title + ": " + message);
  }

  @Override
  public void showInfo(String title, String message) {
    check("showInfo");
    infos.add(title + ": " + message);
  }

  @Override
  public void showOpenedFiles() {
    check("showOpenedFiles");
    openedFilesShown++;
  }

  // Mark comments and marks list.
  long commentLine = -1;
  int marksShown;

  @Override
  public void askMarkComment(long line, String current, NameListener listener) {
    check("askMarkComment");
    commentLine = line;
    suggestedName = current;
    nameListener = listener;
  }

  @Override
  public void showMarks() {
    check("showMarks");
    marksShown++;
  }

  @Override
  public void askTabName(String current, NameListener listener) {
    check("askTabName");
    suggestedName = current;
    nameListener = listener;
  }

  @Override
  public boolean launch(Path target) {
    check("launch");
    launched.add(target);
    return launchResult;
  }

  // The host, as MainWindow answers: Files.isExecutable is true for a .log file on Windows.
  OsTraits system = OsTraits.current();
  // No plain-text application unless a test sets one, so Open in Editor reaches launch.
  MainView.TextLaunch textLaunch = MainView.TextLaunch.NO_PROGRAM;
  final List<Path> launchedAsText = new ArrayList<Path>();

  @Override
  public MainView.TextLaunch launchAsText(Path file) {
    check("launchAsText");
    if (textLaunch != MainView.TextLaunch.NO_PROGRAM) {
      launchedAsText.add(file);
    }
    return textLaunch;
  }

  @Override
  public OsTraits system() {
    check("system");
    return system;
  }

  // Save, scratchpad, search across open files and automatic highlighter sets.
  Path saveTarget;
  Path saveStart;
  Runnable duringSave;
  final List<String> scratchpad = new ArrayList<String>();
  int multiSearchShown;

  @Override
  public Path chooseSaveFile(Path start, String suggestedName) {
    check("chooseSaveFile");
    saveStart = start;
    if (duringSave != null) {
      duringSave.run();
    }
    return saveTarget;
  }

  boolean saveOriginal;
  String columnSaveName;

  @Override
  public SaveTarget chooseColumnSaveFile(Path start, String suggestedName) {
    check("chooseColumnSaveFile");
    columnSaveName = suggestedName;
    return saveTarget == null ? null : new SaveTarget(saveTarget, saveOriginal);
  }

  @Override
  public void showScratchpad(String text, boolean replace) {
    check("showScratchpad");
    if (text != null) {
      if (replace) {
        scratchpad.clear();
      }
      scratchpad.add(text);
    }
  }

  @Override
  public void showMultiSearch() {
    check("showMultiSearch");
    multiSearchShown++;
  }

  // Search in a folder.

  int folderSearchShown;

  @Override
  public void showFolderSearch() {
    check("showFolderSearch");
    folderSearchShown++;
  }

  @Override
  public void showSelectorsDialog() {
    check("showSelectorsDialog");
  }

  @Override
  public void showPreferences() {
    check("showPreferences");
    preferencesShown++;
  }

  @Override
  public int platformFontSize() {
    check("platformFontSize");
    return 10;
  }

  @Override
  public WindowGeometry.Request windowBounds() {
    check("windowBounds");
    return new WindowGeometry.Request(window.x(), window.y(), window.width(), window.height());
  }

  @Override
  public boolean windowMaximized() {
    check("windowMaximized");
    return window.maximized();
  }

  // Multiple windows, logging and support items.
  int raised;
  Boolean warningMarker;
  final List<String> logs = new ArrayList<String>();
  final List<String> urls = new ArrayList<String>();

  @Override
  public void toFront() {
    check("toFront");
    raised++;
  }

  @Override
  public void showWarningMarker(boolean shown) {
    check("showWarningMarker");
    warningMarker = shown;
  }

  @Override
  public void showLog(String text) {
    check("showLog");
    logs.add(text);
  }

  @Override
  public boolean launchUrl(String url) {
    check("launchUrl");
    urls.add(url);
    return launchResult;
  }

  // User guide.
  final List<Path> guides = new ArrayList<Path>();
  boolean browser;

  @Override
  public boolean showGuide(Path file) {
    check("showGuide");
    guides.add(file);
    return browser;
  }

  // Timestamps.
  String timeInitial;
  ZoneId timeZone;
  LocalDate caretDate;
  TimeListener timeListener;
  long askedOffset;
  long askedCaret;
  String zoneCurrent;
  List<UserFormat> formatsShown;
  String formatSample;
  FormatsListener formatsListener;

  @Override
  public void askGoToTime(String initial, ZoneId zone, LocalDate date, TimeListener listener) {
    check("askGoToTime");
    timeInitial = initial;
    timeZone = zone;
    caretDate = date;
    timeListener = listener;
  }

  @Override
  public void askTimeOffset(
      long offset, long caret, int caretDigits, ZoneId zone, TimeListener listener) {
    check("askTimeOffset");
    askedOffset = offset;
    askedCaret = caret;
    timeZone = zone;
    timeListener = listener;
  }

  @Override
  public void askTimeZone(String current, ZoneId defaultZone, NameListener listener) {
    check("askTimeZone");
    zoneCurrent = current;
    nameListener = listener;
  }

  @Override
  public void showTimestampFormats(
      List<UserFormat> formats,
      String caretLine,
      TimeContext context,
      ZoneId zone,
      FormatsListener listener) {
    check("showTimestampFormats");
    formatsShown = formats;
    formatSample = caretLine;
    formatsListener = listener;
  }

  // Command palette.

  int paletteShown;

  @Override
  public void showCommandPalette() {
    check("showCommandPalette");
    paletteShown++;
  }

  // Always on Top.

  /** What {@link #onTopSupported} reports. */
  boolean onTopSupported = true;

  /** Each {@link #setOnTop} argument, in order. */
  final List<Boolean> onTopCalls = new ArrayList<Boolean>();

  @Override
  public boolean onTopSupported() {
    check("onTopSupported");
    return onTopSupported;
  }

  @Override
  public void setOnTop(boolean onTop) {
    check("setOnTop");
    onTopCalls.add(onTop);
  }

  // Minimize.

  /** What {@link #minimizeSupported} reports. */
  boolean minimizeSupported = true;

  /** The number of {@link #minimize} calls. */
  int minimizeCalls;

  @Override
  public boolean minimizeSupported() {
    check("minimizeSupported");
    return minimizeSupported;
  }

  @Override
  public void minimize() {
    check("minimize");
    minimizeCalls++;
  }

  /** The number of {@link #zoom} calls. */
  int zoomCalls;

  @Override
  public void zoom() {
    check("zoom");
    zoomCalls++;
  }

  // Full Screen.

  /** What {@link #fullScreen} reports; {@link #setFullScreen} sets it. */
  boolean fullScreen;

  @Override
  public boolean fullScreen() {
    check("fullScreen");
    return fullScreen;
  }

  @Override
  public void setFullScreen(boolean on) {
    check("setFullScreen");
    fullScreen = on;
  }
}
