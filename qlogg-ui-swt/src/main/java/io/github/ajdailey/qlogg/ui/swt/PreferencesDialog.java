package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.command.Binding;
import io.github.ajdailey.qlogg.app.command.CommandGroup;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.command.KeyStroke;
import io.github.ajdailey.qlogg.app.command.Keymap;
import io.github.ajdailey.qlogg.app.command.ShortcutAdd;
import io.github.ajdailey.qlogg.app.command.ShortcutOverrides;
import io.github.ajdailey.qlogg.app.config.FoldRulesText;
import io.github.ajdailey.qlogg.app.config.FollowSettings;
import io.github.ajdailey.qlogg.app.config.FontSettings;
import io.github.ajdailey.qlogg.app.config.Options;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.ViewOptions;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.CommandPalette;
import io.github.ajdailey.qlogg.app.controller.EncodingChoices;
import io.github.ajdailey.qlogg.app.i18n.Mnemonics;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.search.SearchHistory;
import io.github.ajdailey.qlogg.app.theme.ColorScheme;
import io.github.ajdailey.qlogg.app.theme.ColorSchemes;
import io.github.ajdailey.qlogg.core.model.FoldRules;
import io.github.ajdailey.qlogg.ui.swt.platform.ComboListSelection;
import io.github.ajdailey.qlogg.ui.swt.platform.DialogTabs;
import io.github.ajdailey.qlogg.ui.swt.platform.WindowPlacement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Spinner;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;

/**
 * Tools > Preferences: General, View, File, Shortcuts and Advanced tabs over the settings. OK and
 * Apply hand the settings changed in the dialog to the controller, which saves them and applies
 * them at once, except the result limit, read at the next start. The Shortcuts tab edits overrides
 * on top of the default keymap: a key field records one or two strokes, Add refuses keys another
 * command holds, Default Keys returns the selected command to its defaults and Restore All Defaults
 * drops every override. Modeless; it returns at once.
 */
final class PreferencesDialog {
  /**
   * Preferred width of a wrapping label, inside the 640 px minimum, so a long note wraps instead of
   * widening the dialog; the other controls set the width.
   */
  private static final int WRAP_WIDTH = 560;

  private final Shell shell;
  private final ApplicationController controller;
  private final Keymap defaults = Keymap.defaults();
  private final List<CommandId> rows = new ArrayList<CommandId>();
  private final List<KeyStroke> captured = new ArrayList<KeyStroke>();
  private final FontSettings initialFont;
  private final int platformSize;
  private final MainWindow.EncodingSource encodings;
  private ShortcutOverrides overrides;
  // The boxes' values when opened or last applied.
  private Boxes applied;
  private Button loadSession;
  private Spinner recentCount;
  private Spinner historySize;
  private Button runOnAdd;
  private Button quickIncremental;
  private Button quickRegex;
  private Button followOnLoad;
  private Button followOnOverscroll;
  private Combo fontFamily;
  private Spinner fontSize;
  private Button bold;
  private Button antialias;
  private Combo encoding;
  private Button watch;
  private Spinner poll;
  private Spinner maxResults;
  // Keep file closed.
  private Button keepClosed;
  private Text filter;
  private Table commands;
  private org.eclipse.swt.widgets.List keys;
  private Text capture;
  private Label message;
  private final DialogTabs folder;
  // Folding tab.
  private Text foldStart;
  private Text foldContinuation;
  private Label foldError;
  // View colors.
  private Combo viewColors;
  private final List<String> colorIds = new ArrayList<String>();
  // Column view.
  private Button columnsAuto;
  // Last tab.
  private Button closeWindowWithLastTab;
  // Last used tab.
  private Button closeShowsLastUsed;

  PreferencesDialog(final Shell parent, final ApplicationController controller) {
    this(
        parent,
        controller,
        new MainWindow.EncodingSource() {
          @Override
          public void load(EncodingChoices.Listener listener) {
            controller.loadEncodingChoices(listener);
          }
        });
  }

  PreferencesDialog(
      Shell parent, ApplicationController controller, MainWindow.EncodingSource encodings) {
    this.controller = controller;
    this.encodings = encodings;
    Preferences preferences = controller.preferences();
    this.overrides = preferences.options().shortcuts();
    this.initialFont = preferences.options().font();
    this.platformSize = Dialogs.monospaceSize();
    shell = Dialogs.shell(parent, CommandId.PREFERENCES.title(), false);
    // Closing it drops edits not yet applied.
    WindowViews.holdWhile(
        shell,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return true;
          }
        });
    folder = Dialogs.tabs(shell);
    general(tab(folder, UiText.PREFERENCES_TAB_GENERAL), preferences);
    view(tab(folder, UiText.PREFERENCES_TAB_VIEW));
    file(tab(folder, UiText.PREFERENCES_TAB_FILE), preferences.options());
    shortcuts(tab(folder, UiText.PREFERENCES_TAB_SHORTCUTS));
    advanced(tab(folder, UiText.PREFERENCES_TAB_ADVANCED), preferences);
    folding(tab(folder, UiText.PREFERENCES_TAB_FOLDING), preferences.view().folds());
    Composite buttons = Dialogs.buttonRow(shell, 1);
    Button ok =
        Dialogs.button(
            buttons,
            UiText.BUTTON_OK.text(),
            new Runnable() {
              @Override
              public void run() {
                if (apply()) {
                  shell.dispose();
                }
              }
            });
    Dialogs.button(buttons, UiText.BUTTON_CANCEL.text(), Dialogs.closer(shell));
    Dialogs.button(
        buttons,
        UiText.BUTTON_APPLY.text(),
        new Runnable() {
          @Override
          public void run() {
            apply();
          }
        });
    shell.setDefaultButton(ok);
    FoldRules shown = FoldRulesText.parse(foldStart.getText(), foldContinuation.getText()).rules();
    applied = boxes(shown == null ? preferences.view().folds() : shown);
  }

  private static Composite tab(DialogTabs folder, UiText title) {
    Composite page = folder.add(title.text());
    GridLayout layout = new GridLayout(2, false);
    layout.marginWidth = 10;
    layout.marginHeight = 10;
    page.setLayout(layout);
    return page;
  }

  private static Button check(Composite page, UiText label, boolean value) {
    Button button = new Button(page, SWT.CHECK);
    button.setText(label.text());
    button.setSelection(value);
    button.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
    return button;
  }

  private static Spinner spinner(Composite page, UiText label, int min, int max, int value) {
    new Label(page, SWT.NONE).setText(label.text());
    Spinner spinner = new Spinner(page, SWT.BORDER);
    spinner.setValues(Math.max(min, Math.min(max, value)), min, max, 0, 1, 10);
    spinner.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false));
    return spinner;
  }

  private static void note(Composite page, UiText text) {
    wrapping(page, 2).setText(text.text());
  }

  /** A label that wraps at the page width and asks for no more than {@link #WRAP_WIDTH}. */
  private static Label wrapping(Composite page, int span) {
    Label label = new Label(page, SWT.WRAP);
    GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false, span, 1);
    data.widthHint = WRAP_WIDTH;
    label.setLayoutData(data);
    return label;
  }

  private void general(Composite page, Preferences preferences) {
    loadSession =
        check(page, UiText.PREFERENCES_LOAD_SESSION, preferences.options().loadLastSession());
    recentCount =
        spinner(
            page,
            UiText.PREFERENCES_RECENT_COUNT,
            1,
            Options.MAX_RECENT,
            preferences.options().recentCount());
    historySize =
        spinner(
            page,
            UiText.PREFERENCES_HISTORY_SIZE,
            1,
            SearchHistory.MAX_SIZE,
            preferences.historySize());
    runOnAdd = check(page, UiText.PREFERENCES_RUN_ON_ADD, preferences.runSearchOnAdd());
    quickIncremental =
        check(page, UiText.PREFERENCES_QUICK_INCREMENTAL, preferences.quickFindIncremental());
    quickRegex = check(page, UiText.PREFERENCES_QUICK_REGEX, preferences.quickFindRegex());
    followOnLoad = check(page, UiText.PREFERENCES_FOLLOW_ON_LOAD, preferences.follow().onLoad());
    followOnOverscroll =
        check(page, UiText.PREFERENCES_FOLLOW_ON_OVERSCROLL, preferences.follow().onOverscroll());
    // Last tab.
    closeWindowWithLastTab =
        check(
            page,
            UiText.PREFERENCES_CLOSE_WINDOW_WITH_LAST_TAB,
            preferences.options().closeWindowWithLastTab());
    // Last used tab.
    closeShowsLastUsed =
        check(
            page,
            UiText.PREFERENCES_CLOSE_SHOWS_LAST_USED,
            preferences.options().closeShowsLastUsed());
  }

  private void view(Composite page) {
    new Label(page, SWT.NONE).setText(UiText.PREFERENCES_FONT_FAMILY.text());
    fontFamily = new Combo(page, SWT.DROP_DOWN);
    ComboListSelection.PLATFORM.draw(fontFamily);
    fontFamily.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    fontFamily.setTextLimit(FontSettings.MAX_FAMILY_CHARS);
    fontFamily.add(UiText.PREFERENCES_FONT_DEFAULT.text());
    SortedSet<String> families = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
    for (FontData data : shell.getDisplay().getFontList(null, true)) {
      families.add(data.getName());
    }
    for (String family : families) {
      fontFamily.add(family);
    }
    if (initialFont.family().isEmpty()) {
      fontFamily.select(0);
    } else {
      fontFamily.setText(initialFont.family());
    }
    fontSize =
        spinner(
            page,
            UiText.PREFERENCES_FONT_SIZE,
            FontSettings.MIN_SIZE,
            FontSettings.MAX_SIZE,
            initialFont.effectiveSize(platformSize));
    bold = check(page, UiText.PREFERENCES_FONT_BOLD, initialFont.bold());
    antialias = check(page, UiText.PREFERENCES_FONT_ANTIALIAS, initialFont.antialias());
    // View colors.
    viewColors(page);
    // Column view.
    columnsAuto =
        check(page, UiText.PREFERENCES_COLUMNS_AUTO, controller.preferences().view().columnsAuto());
  }

  private void file(Composite page, Options options) {
    new Label(page, SWT.NONE).setText(UiText.PREFERENCES_ENCODING.text());
    encoding = new EncodingCombo(page, options.defaultEncoding(), encodings).combo();
    encoding.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    watch = check(page, UiText.PREFERENCES_WATCH, options.useWatchService());
    poll =
        spinner(
            page,
            UiText.PREFERENCES_POLL,
            Options.MIN_POLL_MILLIS,
            Options.MAX_POLL_MILLIS,
            options.pollMillis());
  }

  private void advanced(Composite page, Preferences preferences) {
    maxResults =
        spinner(
            page,
            UiText.PREFERENCES_MAX_RESULTS,
            0,
            Integer.MAX_VALUE,
            (int) Math.min(Integer.MAX_VALUE, preferences.maxResults()));
    note(page, UiText.PREFERENCES_NEXT_START);
    // Keep file closed.
    keepClosed = check(page, UiText.PREFERENCES_KEEP_CLOSED, preferences.follow().keepClosed());
    note(page, UiText.PREFERENCES_KEEP_CLOSED_NOTE);
  }

  private void shortcuts(Composite page) {
    page.setLayout(new GridLayout(1, false));
    filter = new Text(page, SWT.SEARCH | SWT.ICON_CANCEL | SWT.BORDER);
    filter.setMessage(UiText.SHORTCUTS_FILTER.text());
    filter.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    commands = new Table(page, SWT.BORDER | SWT.FULL_SELECTION | SWT.V_SCROLL | SWT.SINGLE);
    commands.setHeaderVisible(true);
    Dialogs.gridLines(commands);
    GridData tableData = new GridData(SWT.FILL, SWT.FILL, true, true);
    tableData.heightHint = 220;
    commands.setLayoutData(tableData);
    for (UiText title :
        new UiText[] {UiText.SHORTCUTS_GROUP, UiText.SHORTCUTS_COMMAND, UiText.SHORTCUTS_KEYS}) {
      new TableColumn(commands, SWT.LEFT).setText(title.text());
    }
    Composite editor = new Composite(page, SWT.NONE);
    editor.setLayout(new GridLayout(4, false));
    editor.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    keys = Dialogs.list(editor);
    GridData keysData = new GridData(SWT.FILL, SWT.FILL, true, false, 1, 3);
    keysData.heightHint = 72;
    keys.setLayoutData(keysData);
    capture = new Text(editor, SWT.BORDER | SWT.READ_ONLY);
    capture.setMessage(UiText.SHORTCUTS_CAPTURE.text());
    GridData captureData = new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1);
    captureData.widthHint = 160;
    capture.setLayoutData(captureData);
    Button clear =
        Dialogs.button(
            editor,
            UiText.BUTTON_CLEAR.text(),
            new Runnable() {
              @Override
              public void run() {
                clearCaptured();
              }
            });
    clear.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, false, false));
    Dialogs.button(
            editor,
            UiText.SHORTCUTS_ADD.text(),
            new Runnable() {
              @Override
              public void run() {
                addCaptured();
              }
            })
        .setLayoutData(new GridData(SWT.FILL, SWT.CENTER, false, false));
    Dialogs.button(
            editor,
            UiText.BUTTON_REMOVE.text(),
            new Runnable() {
              @Override
              public void run() {
                removeSelected();
              }
            })
        .setLayoutData(new GridData(SWT.FILL, SWT.CENTER, false, false));
    Dialogs.button(
            editor,
            UiText.SHORTCUTS_RESET.text(),
            new Runnable() {
              @Override
              public void run() {
                CommandId command = selected();
                if (command != null) {
                  setOverrides(overrides.without(command));
                }
              }
            })
        .setLayoutData(new GridData(SWT.FILL, SWT.CENTER, false, false));
    Dialogs.button(
            editor,
            UiText.SHORTCUTS_RESET_ALL.text(),
            new Runnable() {
              @Override
              public void run() {
                setOverrides(ShortcutOverrides.NONE);
              }
            })
        .setLayoutData(new GridData(SWT.FILL, SWT.CENTER, false, false, 3, 1));
    message = wrapping(page, 1);
    capture.addListener(
        SWT.KeyDown,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            KeyStroke stroke = SwtKeys.stroke(event.stateMask, event.keyCode, event.character);
            if (stroke == null) {
              return;
            }
            event.doit = false;
            record(stroke);
          }
        });
    capture.addListener(
        SWT.Traverse,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (event.detail == SWT.TRAVERSE_ESCAPE || event.detail == SWT.TRAVERSE_RETURN) {
              event.doit = false;
            }
          }
        });
    filter.addListener(
        SWT.Modify,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            fill();
          }
        });
    commands.addListener(
        SWT.Selection,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            showKeys();
          }
        });
    fill();
    for (TableColumn column : commands.getColumns()) {
      column.pack();
    }
    TableFit.headerMinima(commands);
  }

  /** Empties the key field. */
  void clearCaptured() {
    captured.clear();
    capture.setText("");
  }

  /** Records a stroke: up to two make a sequence, and a third starts over. */
  void record(KeyStroke stroke) {
    if (captured.size() == 2) {
      captured.clear();
    }
    captured.add(stroke);
    StringBuilder text = new StringBuilder();
    for (KeyStroke one : captured) {
      if (text.length() > 0) {
        text.append(' ');
      }
      text.append(one.text(SwtKeys.mac()));
    }
    capture.setText(text.toString());
  }

  private Keymap working() {
    return defaults.withOverrides(overrides);
  }

  private void setOverrides(ShortcutOverrides next) {
    overrides = next;
    message.setText("");
    fill();
  }

  /** Adds the captured keys to the selected command, or shows why nothing changes. */
  void addCaptured() {
    CommandId command = selected();
    ShortcutAdd add = ShortcutAdd.of(command, captured, working(), defaults, SwtKeys.mac());
    if (add.bindings() == null) {
      message.setText(Mnemonics.literal(add.message()));
      message.getParent().layout(true);
      return;
    }
    clearCaptured();
    setOverrides(overrides.with(command, add.bindings()));
  }

  /** Removes the selected key binding from the selected command. */
  void removeSelected() {
    CommandId command = selected();
    int index = keys.getSelectionIndex();
    if (command == null || index < 0) {
      return;
    }
    List<Binding> list = new ArrayList<Binding>(working().bindingsFor(command));
    if (index < list.size()) {
      list.remove(index);
      setOverrides(overrides.with(command, list));
    }
  }

  private CommandId selected() {
    int index = commands.getSelectionIndex();
    return index < 0 || index >= rows.size() ? null : rows.get(index);
  }

  /** Lists every command matching the filter with its keys; an overridden one is marked. */
  private void fill() {
    CommandId keep = selected();
    commands.removeAll();
    rows.clear();
    Keymap current = working();
    boolean mac = SwtKeys.mac();
    String needle = filter.getText().toLowerCase(Locale.ROOT);
    for (CommandGroup group : CommandGroup.values()) {
      for (CommandId command : CommandId.values()) {
        if (command.group() != group) {
          continue;
        }
        String title =
            overrides.bindings(command) == null
                ? command.title()
                : UiText.SHORTCUTS_OVERRIDDEN.format(command.title());
        String[] row = {CommandPalette.menuPath(command), title, current.keysText(command, mac)};
        if (!String.join(" ", row).toLowerCase(Locale.ROOT).contains(needle)) {
          continue;
        }
        new TableItem(commands, SWT.NONE).setText(row);
        rows.add(command);
        if (command == keep) {
          commands.setSelection(rows.size() - 1);
        }
      }
    }
    showKeys();
  }

  private void showKeys() {
    keys.removeAll();
    CommandId command = selected();
    if (command == null) {
      return;
    }
    boolean mac = SwtKeys.mac();
    for (Binding binding : working().bindingsFor(command)) {
      String where =
          binding.scope() == Binding.Scope.WINDOW
              ? UiText.SHORTCUTS_WINDOW.text()
              : UiText.SHORTCUTS_VIEW.text();
      keys.add(UiText.SHORTCUTS_KEYS_SCOPE.format(binding.text(mac), where));
    }
  }

  // Folding tab.

  private void folding(Composite page, FoldRules rules) {
    note(page, UiText.PREFERENCES_FOLD_NOTE);
    new Label(page, SWT.NONE).setText(UiText.PREFERENCES_FOLD_START.text());
    foldStart = new Text(page, SWT.SINGLE | SWT.BORDER);
    foldStart.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    wrapping(page, 2).setText(UiText.PREFERENCES_FOLD_CONTINUATION.text());
    foldContinuation = new Text(page, SWT.MULTI | SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL);
    foldContinuation.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true, 2, 1));
    foldError = wrapping(page, 2);
    Composite row = Dialogs.buttonRow(page, 2);
    Dialogs.button(
        row,
        UiText.PREFERENCES_FOLD_DEFAULTS.text(),
        new Runnable() {
          @Override
          public void run() {
            showFoldRules(FoldRules.DEFAULTS);
          }
        });
    showFoldRules(rules);
  }

  private void showFoldRules(FoldRules rules) {
    foldStart.setText(rules.entryStart());
    foldContinuation.setText(FoldRulesText.continuationText(rules));
    foldError.setText("");
  }

  /**
   * Hands the settings changed in the dialog to the controller, unless a fold pattern is refused:
   * then nothing is applied, and the Folding tab shows the reason. A box still holding the value it
   * opened with, or last applied, leaves the setting as it stands, so a zoom, a quick find bar
   * toggle, a menu toggle or another window's Preferences made while this dialog is open survive.
   *
   * @return false when a fold pattern was refused
   */
  boolean apply() {
    FoldRulesText folds = FoldRulesText.parse(foldStart.getText(), foldContinuation.getText());
    if (folds.rules() == null) {
      foldError.setText(Mnemonics.literal(folds.error()));
      folder.select(folder.count() - 1);
      foldError.getParent().layout(true);
      return false;
    }
    foldError.setText("");
    Boxes now = boxes(folds.rules());
    write(applied, now);
    applied = now;
    return true;
  }

  /**
   * The values the boxes hold: {@code family} is empty for the default font, and {@code fontSize}
   * is the size the views draw with, zoom included.
   */
  private record Boxes(
      String family,
      int fontSize,
      boolean bold,
      boolean antialias,
      int recentCount,
      int poll,
      boolean watch,
      String encoding,
      boolean loadSession,
      ShortcutOverrides shortcuts,
      boolean closeWindowWithLastTab,
      boolean closeShowsLastUsed,
      int historySize,
      boolean quickIncremental,
      boolean quickRegex,
      boolean followOnLoad,
      boolean followOnOverscroll,
      boolean keepClosed,
      boolean runOnAdd,
      long maxResults,
      String colors,
      boolean columnsAuto,
      FoldRules folds) {}

  private Boxes boxes(FoldRules folds) {
    String family = fontFamily.getSelectionIndex() == 0 ? "" : fontFamily.getText().strip();
    if (family.equals(UiText.PREFERENCES_FONT_DEFAULT.text())) {
      family = "";
    }
    int color = viewColors.getSelectionIndex();
    return new Boxes(
        family,
        fontSize.getSelection(),
        bold.getSelection(),
        antialias.getSelection(),
        recentCount.getSelection(),
        poll.getSelection(),
        watch.getSelection(),
        encoding.getText(),
        loadSession.getSelection(),
        overrides,
        closeWindowWithLastTab.getSelection(),
        closeShowsLastUsed.getSelection(),
        historySize.getSelection(),
        quickIncremental.getSelection(),
        quickRegex.getSelection(),
        followOnLoad.getSelection(),
        followOnOverscroll.getSelection(),
        keepClosed.getSelection(),
        runOnAdd.getSelection(),
        maxResults.getSelection(),
        color < 0 ? null : colorIds.get(color),
        columnsAuto.getSelection(),
        folds);
  }

  /**
   * Returns a box's value when the dialog changed it, else the setting as it stands.
   *
   * @param current the setting now
   * @param before the box's value when opened or last applied
   * @param box the box's value
   */
  private static <T> T changed(T current, T before, T box) {
    return Objects.equals(box, before) ? current : box;
  }

  /** Writes each setting whose box differs between {@code before} and {@code now}. */
  private void write(Boxes before, Boxes now) {
    Preferences current = controller.preferences();
    Options old = current.options();
    FontSettings font = old.font();
    boolean family = !now.family().equals(before.family());
    boolean size = now.fontSize() != before.fontSize();
    // A new family or size drops the zoom; the size box shows the zoomed size.
    font =
        new FontSettings(
            changed(font.family(), before.family(), now.family()),
            size ? now.fontSize() : font.size(),
            family || size ? 0 : font.zoom(),
            changed(font.bold(), before.bold(), now.bold()),
            changed(font.antialias(), before.antialias(), now.antialias()));
    String chosenEncoding = changed(old.defaultEncoding(), before.encoding(), now.encoding());
    if (Options.charset(chosenEncoding) == null) {
      chosenEncoding = old.defaultEncoding();
    }
    controller.setOptions(
        new Options(
            font,
            changed(old.recentCount(), before.recentCount(), now.recentCount()),
            changed(old.pollMillis(), before.poll(), now.poll()),
            changed(old.useWatchService(), before.watch(), now.watch()),
            chosenEncoding,
            changed(old.loadLastSession(), before.loadSession(), now.loadSession()),
            changed(old.shortcuts(), before.shortcuts(), now.shortcuts()),
            old.favorites(),
            old.debugLogFile(),
            changed(
                old.closeWindowWithLastTab(),
                before.closeWindowWithLastTab(),
                now.closeWindowWithLastTab()),
            changed(
                old.closeShowsLastUsed(), before.closeShowsLastUsed(), now.closeShowsLastUsed())));
    controller.setSearchHistory(
        current.searchHistory(),
        changed(current.historySize(), before.historySize(), now.historySize()));
    controller.setQuickFindOptions(
        changed(current.quickFindIncremental(), before.quickIncremental(), now.quickIncremental()),
        changed(current.quickFindRegex(), before.quickRegex(), now.quickRegex()));
    FollowSettings follow = current.follow();
    controller.setFollowSettings(
        new FollowSettings(
            changed(follow.onLoad(), before.followOnLoad(), now.followOnLoad()),
            changed(follow.onOverscroll(), before.followOnOverscroll(), now.followOnOverscroll()),
            changed(follow.keepClosed(), before.keepClosed(), now.keepClosed())));
    controller.setPreferences(
        controller
            .preferences()
            .withRunSearchOnAdd(
                changed(current.runSearchOnAdd(), before.runOnAdd(), now.runOnAdd()))
            .withMaxResults(changed(current.maxResults(), before.maxResults(), now.maxResults())));
    ViewOptions view = controller.preferences().view();
    ViewOptions next =
        view.withColors(changed(view.colors(), before.colors(), now.colors()))
            .withFolds(changed(view.folds(), before.folds(), now.folds()))
            .withColumnsAuto(changed(view.columnsAuto(), before.columnsAuto(), now.columnsAuto()));
    if (!next.equals(view)) {
      controller.setViewOptions(next);
    }
  }

  // View colors.

  /** Lists Follow theme, then every scheme; an id naming no scheme stays listed by its id. */
  private void viewColors(Composite page) {
    new Label(page, SWT.NONE).setText(UiText.PREFERENCES_VIEW_COLORS.text());
    viewColors = new Combo(page, SWT.READ_ONLY | SWT.DROP_DOWN);
    ComboListSelection.PLATFORM.draw(viewColors);
    viewColors.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    String current = controller.preferences().view().colors();
    colorIds.add(ColorSchemes.FOLLOW_THEME);
    viewColors.add(UiText.VIEW_COLORS_THEME.text());
    for (ColorScheme scheme : controller.theme().schemes().all()) {
      colorIds.add(scheme.id());
      viewColors.add(scheme.name());
    }
    if (!colorIds.contains(current)) {
      colorIds.add(current);
      viewColors.add(current);
    }
    viewColors.select(colorIds.indexOf(current));
    note(page, UiText.PREFERENCES_VIEW_COLORS_NOTE);
  }

  Combo viewColors() {
    return viewColors;
  }

  Button columnsAuto() {
    return columnsAuto;
  }

  /** Opens the dialog 640 wide, or wider where a page's controls need it. */
  void open() {
    Dialogs.fitWidestPage(folder);
    Dialogs.open(shell, Math.max(640, shell.computeSize(SWT.DEFAULT, SWT.DEFAULT).x), 520);
  }

  /**
   * Opens the dialog at another one's bounds and stacking place ({@link
   * WindowPlacement#openInPlace}) with its boxes, applied or not, shortcut overrides, Shortcuts
   * filter, selected tab and messages, to replace it; the caller disposes the other one.
   *
   * @param old the open dialog this one replaces
   */
  void openOver(PreferencesDialog old) {
    Button[] checks = checks();
    Button[] oldChecks = old.checks();
    for (int i = 0; i < checks.length; i++) {
      checks[i].setSelection(oldChecks[i].getSelection());
    }
    Spinner[] spinners = spinners();
    Spinner[] oldSpinners = old.spinners();
    for (int i = 0; i < spinners.length; i++) {
      spinners[i].setSelection(oldSpinners[i].getSelection());
    }
    fontFamily.setText(old.fontFamily.getText());
    encoding.setItems(old.encoding.getItems());
    encoding.select(old.encoding.getSelectionIndex());
    colorIds.clear();
    colorIds.addAll(old.colorIds);
    viewColors.setItems(old.viewColors.getItems());
    viewColors.select(old.viewColors.getSelectionIndex());
    foldStart.setText(old.foldStart.getText());
    foldContinuation.setText(old.foldContinuation.getText());
    foldError.setText(old.foldError.getText());
    applied = old.applied;
    overrides = old.overrides;
    filter.setText(old.filter.getText());
    fill();
    message.setText(old.message.getText());
    folder.select(old.folder.selection());
    WindowPlacement.PLATFORM.restore(shell, old.shell);
    shell.layout(true, true);
    WindowPlacement.PLATFORM.openInPlace(shell, old.shell);
  }

  private Button[] checks() {
    return new Button[] {
      loadSession,
      runOnAdd,
      quickIncremental,
      quickRegex,
      followOnLoad,
      followOnOverscroll,
      closeWindowWithLastTab,
      closeShowsLastUsed,
      bold,
      antialias,
      columnsAuto,
      watch,
      keepClosed
    };
  }

  private Spinner[] spinners() {
    return new Spinner[] {recentCount, historySize, fontSize, poll, maxResults};
  }

  Shell shell() {
    return shell;
  }

  DialogTabs folder() {
    return folder;
  }

  Button keepClosed() {
    return keepClosed;
  }

  Button watch() {
    return watch;
  }

  Combo encoding() {
    return encoding;
  }

  Table commands() {
    return commands;
  }

  Text capture() {
    return capture;
  }

  Label message() {
    return message;
  }

  Spinner fontSize() {
    return fontSize;
  }

  Button loadSession() {
    return loadSession;
  }

  Text foldStart() {
    return foldStart;
  }

  Text foldContinuation() {
    return foldContinuation;
  }

  Label foldError() {
    return foldError;
  }

  // Last tab.
  Button closeWindowWithLastTab() {
    return closeWindowWithLastTab;
  }

  // Last used tab.
  Button closeShowsLastUsed() {
    return closeShowsLastUsed;
  }
}
