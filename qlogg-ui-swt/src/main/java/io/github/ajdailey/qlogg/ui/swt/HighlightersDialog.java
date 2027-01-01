package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.SettingsFileListener;
import io.github.ajdailey.qlogg.app.highlight.ColorLabel;
import io.github.ajdailey.qlogg.app.highlight.HighlightSetsEditor;
import io.github.ajdailey.qlogg.app.highlight.HighlightSettings;
import io.github.ajdailey.qlogg.app.highlight.MatchHighlight;
import io.github.ajdailey.qlogg.app.i18n.Mnemonics;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.app.view.StartFolders;
import io.github.ajdailey.qlogg.core.model.HighlightRule;
import io.github.ajdailey.qlogg.core.model.HighlightSet;
import io.github.ajdailey.qlogg.core.model.RuleTrigger;
import io.github.ajdailey.qlogg.core.search.MatchMode;
import io.github.ajdailey.qlogg.ui.swt.platform.DialogTabs;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Spinner;
import org.eclipse.swt.widgets.Text;

/**
 * Highlighters > Configure Highlighters: three tabs. Highlighter Sets lists the sets (add, remove,
 * move, rename, import, export) and the selected set's highlighters (add, remove, move) with an
 * editor for the selected one; the higher highlighter wins. Color Labels edits each label's name,
 * colors and cycle membership. Match Highlight edits the search match coloring. The sets are edited
 * in a {@link HighlightSetsEditor}; OK applies and saves the result. Import and export run on a
 * worker through the application controller.
 */
final class HighlightersDialog {
  private final Shell shell;
  private final ApplicationController application;
  private final HighlightSetsEditor editor;
  private final org.eclipse.swt.widgets.List setList;
  private final org.eclipse.swt.widgets.List ruleList;
  private final Text setName;
  private final Text pattern;
  private final Button regex;
  private final Button ignoreCase;
  private final Button wholeLine;
  private final RuleColumnField column;
  private final Button enabled;
  private final ColorField foreground;
  private final ColorField background;
  private final Spinner alpha;
  private final Spinner variance;
  // Keyword triggers.
  private final Button stopFollow;
  private final Button setMark;
  private final Text commentTemplate;
  private final Button quiet;
  private final Label status;
  private final List<Text> labelNames = new ArrayList<Text>();
  private final List<ColorField> labelForegrounds = new ArrayList<ColorField>();
  private final List<ColorField> labelBackgrounds = new ArrayList<ColorField>();
  private final List<Button> labelCycles = new ArrayList<Button>();
  private final Button matchEnabled;
  private final ColorField matchColor;
  private final Spinner matchVariance;
  private boolean syncing;

  HighlightersDialog(Shell parent, final ApplicationController application) {
    this.application = application;
    HighlightSettings settings = application.highlightSettings();
    this.editor = new HighlightSetsEditor(settings);
    shell = Dialogs.sizedShell(parent, CommandId.EDIT_HIGHLIGHTERS.title());
    DialogTabs tabs = Dialogs.tabs(shell);
    Runnable edited =
        new Runnable() {
          @Override
          public void run() {
            ruleEdited();
          }
        };

    Composite setsTab = tab(tabs, UiText.HIGHLIGHTERS_TAB_SETS, 3);
    Composite left = column(setsTab, UiText.HIGHLIGHTERS_SETS);
    setList = list(left);
    buttons(
        left,
        new UiText[] {
          UiText.BUTTON_ADD,
          UiText.BUTTON_REMOVE,
          UiText.BUTTON_MOVE_UP,
          UiText.BUTTON_MOVE_DOWN,
          UiText.BUTTON_IMPORT,
          UiText.BUTTON_EXPORT
        },
        new Runnable[] {
          this::addSet,
          this::removeSet,
          this::setUp,
          this::setDown,
          this::importFile,
          this::exportFile
        });
    Dialogs.label(left, UiText.FILTER_NAME.text());
    setName = new Text(left, SWT.SINGLE | SWT.BORDER);
    setName.setTextLimit(HighlightSet.MAX_NAME_CHARS);
    setName.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    Composite middle = column(setsTab, UiText.HIGHLIGHTERS_RULES);
    ruleList = list(middle);
    buttons(
        middle,
        new UiText[] {
          UiText.BUTTON_ADD, UiText.BUTTON_REMOVE, UiText.BUTTON_MOVE_UP, UiText.BUTTON_MOVE_DOWN
        },
        new Runnable[] {this::addRule, this::removeRule, this::ruleUp, this::ruleDown});
    Composite fields = new Composite(setsTab, SWT.NONE);
    fields.setLayout(new GridLayout(1, false));
    fields.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
    Dialogs.label(fields, UiText.FILTER_PATTERN.text());
    pattern = new Text(fields, SWT.SINGLE | SWT.BORDER);
    pattern.setTextLimit(HighlightRule.MAX_PATTERN_CHARS);
    GridData patternData = new GridData(SWT.FILL, SWT.CENTER, true, false);
    patternData.widthHint = 240;
    pattern.setLayoutData(patternData);
    regex = check(fields, UiText.SEARCH_REGEX, edited);
    ignoreCase = check(fields, UiText.RULE_IGNORE_CASE, edited);
    wholeLine = check(fields, UiText.RULE_WHOLE_LINE, edited);
    column = new RuleColumnField(fields, application.activeDocument(), edited);
    enabled = check(fields, UiText.RULE_ENABLED, edited);
    foreground = new ColorField(fields, UiText.RULE_FOREGROUND.text(), false, edited);
    background = new ColorField(fields, UiText.RULE_BACKGROUND.text(), false, edited);
    alpha = spinner(fields, UiText.RULE_ALPHA, 255, edited);
    variance = spinner(fields, UiText.RULE_VARIANCE, HighlightRule.MAX_VARIANCE, edited);
    // Keyword triggers.
    Dialogs.label(fields, UiText.RULE_TRIGGERS.text());
    stopFollow = check(fields, UiText.RULE_STOP_FOLLOW, edited);
    setMark = check(fields, UiText.RULE_SET_MARK, edited);
    commentTemplate = new Text(fields, SWT.SINGLE | SWT.BORDER);
    commentTemplate.setTextLimit(RuleTrigger.MAX_TEMPLATE_CHARS);
    commentTemplate.setToolTipText(UiText.RULE_COMMENT_TEMPLATE_HINT.format());
    commentTemplate.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    quiet = check(fields, UiText.RULE_QUIET, edited);

    Composite labelsTab = tab(tabs, UiText.HIGHLIGHTERS_TAB_LABELS, 4);
    for (int i = 0; i < ColorLabel.COUNT; i++) {
      ColorLabel label = settings.labels().get(i);
      Text name = new Text(labelsTab, SWT.SINGLE | SWT.BORDER);
      name.setTextLimit(ColorLabel.MAX_NAME_CHARS);
      name.setText(label.name());
      GridData nameData = new GridData(SWT.FILL, SWT.CENTER, true, false);
      nameData.widthHint = 140;
      name.setLayoutData(nameData);
      labelNames.add(name);
      ColorField fore = new ColorField(labelsTab, UiText.RULE_FOREGROUND.text(), false, nothing());
      fore.set(label.foreground());
      labelForegrounds.add(fore);
      ColorField back = new ColorField(labelsTab, UiText.RULE_BACKGROUND.text(), false, nothing());
      back.set(label.background());
      back.required();
      labelBackgrounds.add(back);
      Button cycle = new Button(labelsTab, SWT.CHECK);
      cycle.setText(UiText.LABEL_CYCLE.text());
      cycle.setSelection(label.cycle());
      labelCycles.add(cycle);
    }

    Composite matchTab = tab(tabs, UiText.HIGHLIGHTERS_TAB_MATCH, 1);
    MatchHighlight match = settings.match();
    matchEnabled = new Button(matchTab, SWT.CHECK);
    matchEnabled.setText(UiText.MATCH_ENABLED.text());
    matchEnabled.setSelection(match.enabled());
    matchColor = new ColorField(matchTab, UiText.MATCH_THEME_COLOR.text(), true, nothing());
    matchColor.set(match.color());
    matchVariance = spinner(matchTab, UiText.RULE_VARIANCE, HighlightRule.MAX_VARIANCE, nothing());
    matchVariance.setSelection(match.variance());

    status = Dialogs.label(shell, "");
    status.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    Composite row = Dialogs.buttonRow(shell, 1);
    shell.setDefaultButton(
        Dialogs.button(
            row,
            UiText.BUTTON_OK.text(),
            new Runnable() {
              @Override
              public void run() {
                HighlightSettings result = result();
                shell.dispose();
                application.setHighlightSettings(result);
              }
            }));
    Dialogs.button(row, UiText.BUTTON_CANCEL.text(), Dialogs.closer(shell));
    listen();
    refillSets(editor.sets().isEmpty() ? -1 : 0);
  }

  private static Runnable nothing() {
    return new Runnable() {
      @Override
      public void run() {
        // Read when OK is pressed.
      }
    };
  }

  private static Composite tab(DialogTabs tabs, UiText title, int columns) {
    Composite body = tabs.add(title.text());
    body.setLayout(new GridLayout(columns, false));
    return body;
  }

  private static Composite column(Composite parent, UiText caption) {
    Composite column = new Composite(parent, SWT.NONE);
    GridLayout layout = new GridLayout(1, false);
    layout.marginWidth = 0;
    column.setLayout(layout);
    column.setLayoutData(new GridData(SWT.FILL, SWT.FILL, false, true));
    Dialogs.label(column, caption.text());
    return column;
  }

  private static org.eclipse.swt.widgets.List list(Composite parent) {
    org.eclipse.swt.widgets.List list = Dialogs.list(parent);
    GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
    data.widthHint = 180;
    data.heightHint = 220;
    list.setLayoutData(data);
    return list;
  }

  private static void buttons(Composite parent, UiText[] labels, Runnable[] actions) {
    Composite row = new Composite(parent, SWT.NONE);
    GridLayout layout = new GridLayout(2, true);
    layout.marginWidth = 0;
    row.setLayout(layout);
    for (int i = 0; i < labels.length; i++) {
      Button button = Dialogs.button(row, labels[i].text(), actions[i]);
      button.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
    }
  }

  private static Button check(Composite parent, UiText label, final Runnable edited) {
    Button button = new Button(parent, SWT.CHECK);
    button.setText(label.text());
    button.addListener(
        SWT.Selection,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            edited.run();
          }
        });
    return button;
  }

  private static Spinner spinner(Composite parent, UiText label, int max, final Runnable edited) {
    Composite row = new Composite(parent, SWT.NONE);
    GridLayout layout = new GridLayout(2, false);
    layout.marginWidth = 0;
    row.setLayout(layout);
    new Label(row, SWT.NONE).setText(label.text());
    Spinner spinner = new Spinner(row, SWT.BORDER);
    spinner.setValues(0, 0, max, 0, 1, 10);
    spinner.addListener(
        SWT.Modify,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            edited.run();
          }
        });
    return spinner;
  }

  private void listen() {
    setList.addListener(
        SWT.Selection,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            refillRules(0);
          }
        });
    ruleList.addListener(
        SWT.Selection,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            showRule();
          }
        });
    pattern.addListener(
        SWT.Modify,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            ruleEdited();
          }
        });
    commentTemplate.addListener(
        SWT.Modify,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            ruleEdited();
          }
        });
    setName.addListener(
        SWT.Modify,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            int index = setList.getSelectionIndex();
            if (!syncing && index >= 0) {
              editor.renameSet(index, setName.getText());
              setList.setItem(index, editor.sets().get(index).name());
            }
          }
        });
  }

  /**
   * Returns the Column field.
   *
   * @return the field
   */
  RuleColumnField columnField() {
    return column;
  }

  /** Writes the fields into the selected rule; a pattern that does not compile is reported. */
  private void ruleEdited() {
    int s = setList.getSelectionIndex();
    int r = ruleList.getSelectionIndex();
    if (syncing || s < 0 || r < 0) {
      return;
    }
    HighlightRule rule =
        new HighlightRule(
            pattern.getText(),
            regex.getSelection() ? MatchMode.REGEX : MatchMode.LITERAL,
            !ignoreCase.getSelection(),
            wholeLine.getSelection(),
            foreground.get(),
            background.get(),
            alpha.getSelection(),
            variance.getSelection(),
            enabled.getSelection(),
            new RuleTrigger(
                stopFollow.getSelection(),
                setMark.getSelection(),
                commentTemplate.getText(),
                quiet.getSelection()),
            column.get());
    commentTemplate.setEnabled(setMark.getSelection());
    String invalid = editor.setRule(s, r, rule);
    ruleList.setItem(r, label(rule));
    status.setText(invalid == null ? "" : Mnemonics.literal(invalid));
  }

  private static String label(HighlightRule rule) {
    return rule.pattern().isEmpty() ? " " : rule.pattern();
  }

  void addSet() {
    int index = editor.addSet();
    if (index >= 0) {
      refillSets(index);
      setName.setFocus();
      setName.selectAll();
    }
  }

  void removeSet() {
    int index = setList.getSelectionIndex();
    if (index >= 0) {
      refillSets(editor.removeSet(index));
    }
  }

  void setUp() {
    moveSet(-1);
  }

  void setDown() {
    moveSet(1);
  }

  private void moveSet(int delta) {
    int index = setList.getSelectionIndex();
    int to = editor.moveSet(index, delta);
    if (to != index) {
      refillSets(to);
    }
  }

  void addRule() {
    int index = editor.addRule(setList.getSelectionIndex());
    if (index >= 0) {
      refillRules(index);
      pattern.setFocus();
      pattern.selectAll();
    }
  }

  void removeRule() {
    int s = setList.getSelectionIndex();
    int r = ruleList.getSelectionIndex();
    if (s >= 0 && r >= 0) {
      refillRules(editor.removeRule(s, r));
    }
  }

  void ruleUp() {
    moveRule(-1);
  }

  void ruleDown() {
    moveRule(1);
  }

  private void moveRule(int delta) {
    int r = ruleList.getSelectionIndex();
    int to = editor.moveRule(setList.getSelectionIndex(), r, delta);
    if (to != r) {
      refillRules(to);
    }
  }

  private void importFile() {
    withDialog(
        StartFolders.Kind.OPEN,
        new Consumer<Path>() {
          @Override
          public void accept(Path start) {
            Path path = choose(SWT.OPEN, start);
            if (path != null) {
              importFrom(path);
            }
          }
        });
  }

  private void exportFile() {
    withDialog(
        StartFolders.Kind.SAVE,
        new Consumer<Path>() {
          @Override
          public void accept(Path start) {
            Path path = choose(SWT.SAVE, start);
            if (path != null) {
              exportTo(path);
            }
          }
        });
  }

  /**
   * Imports sets from a file, adding those whose ids are new.
   *
   * @param path the file
   */
  void importFrom(Path path) {
    status.setText(UiText.FILTERS_WORKING.text());
    application.importHighlights(
        path,
        new SettingsFileListener<HighlightSet>() {
          @Override
          public void done(List<HighlightSet> read) {
            if (shell.isDisposed()) {
              return;
            }
            int added = editor.importSets(read);
            refillSets(editor.sets().size() - 1);
            status.setText(UiText.HIGHLIGHTERS_IMPORTED.format(added));
          }

          @Override
          public void failed(String message) {
            showFailure(message);
          }
        });
  }

  /**
   * Exports the sets to a file.
   *
   * @param path the file
   */
  void exportTo(Path path) {
    status.setText(UiText.FILTERS_WORKING.text());
    application.exportHighlights(
        path,
        editor.sets(),
        new SettingsFileListener<HighlightSet>() {
          @Override
          public void done(List<HighlightSet> written) {
            if (!shell.isDisposed()) {
              status.setText(UiText.HIGHLIGHTERS_EXPORTED.format(written.size()));
            }
          }

          @Override
          public void failed(String message) {
            showFailure(message);
          }
        });
  }

  private void showLine(String text) {
    if (!shell.isDisposed()) {
      status.setText(Mnemonics.literal(text));
    }
  }

  private void showFailure(String message) {
    if (!shell.isDisposed()) {
      status.setText(Mnemonics.literal(UiText.FILTERS_FILE_FAILED.format(message)));
    }
  }

  /** Opens a file dialog over this one once the folder the system remembers answered. */
  private void withDialog(StartFolders.Kind kind, final Consumer<Path> open) {
    application.withLastFolder(
        kind,
        this::showLine,
        new Consumer<Path>() {
          @Override
          public void accept(Path start) {
            if (!shell.isDisposed()) {
              open.accept(start);
            }
          }
        });
  }

  private Path choose(int style, Path start) {
    FileDialog dialog = new FileDialog(shell, style);
    if (start != null) {
      dialog.setFilterPath(start.toString());
    }
    dialog.setText(style == SWT.SAVE ? UiText.BUTTON_EXPORT.title() : UiText.BUTTON_IMPORT.title());
    dialog.setOverwrite(true);
    String chosen = NativeDialogs.open(dialog);
    if (chosen == null) {
      return null;
    }
    try {
      Path path = Path.of(chosen);
      application.dialogChose(path);
      return path;
    } catch (InvalidPathException e) {
      showFailure(UiText.OPEN_INVALID_PATH.format(e.getReason()));
      return null;
    }
  }

  private void refillSets(int selected) {
    setList.removeAll();
    for (HighlightSet set : editor.sets()) {
      setList.add(set.name().isEmpty() ? " " : set.name());
    }
    if (selected >= 0) {
      setList.select(selected);
    }
    syncing = true;
    try {
      setName.setText(selected >= 0 ? editor.sets().get(selected).name() : "");
      setName.setEnabled(selected >= 0);
    } finally {
      syncing = false;
    }
    refillRules(0);
  }

  private void refillRules(int selected) {
    ruleList.removeAll();
    int s = setList.getSelectionIndex();
    if (s >= 0) {
      syncing = true;
      try {
        setName.setText(editor.sets().get(s).name());
      } finally {
        syncing = false;
      }
      for (HighlightRule rule : editor.rules(s)) {
        ruleList.add(label(rule));
      }
      if (selected >= 0 && selected < ruleList.getItemCount()) {
        ruleList.select(selected);
      }
    }
    showRule();
  }

  private void showRule() {
    int s = setList.getSelectionIndex();
    int r = ruleList.getSelectionIndex();
    boolean any = s >= 0 && r >= 0;
    syncing = true;
    try {
      HighlightRule rule = any ? editor.rules(s).get(r) : null;
      pattern.setText(any ? rule.pattern() : "");
      regex.setSelection(!any || rule.mode() == MatchMode.REGEX);
      ignoreCase.setSelection(any && !rule.caseSensitive());
      wholeLine.setSelection(any && rule.wholeLine());
      column.set(any ? rule.column() : "");
      enabled.setSelection(!any || rule.enabled());
      foreground.set(any ? rule.foreground() : null);
      background.set(any ? rule.background() : null);
      alpha.setSelection(any ? rule.alpha() : 255);
      variance.setSelection(any ? rule.variance() : 0);
      RuleTrigger trigger = any ? rule.trigger() : RuleTrigger.NONE;
      stopFollow.setSelection(trigger.stopFollow());
      setMark.setSelection(trigger.setMark());
      commentTemplate.setText(trigger.commentTemplate());
      quiet.setSelection(trigger.quiet());
      stopFollow.setEnabled(any);
      setMark.setEnabled(any);
      commentTemplate.setEnabled(any && trigger.setMark());
      quiet.setEnabled(any);
      pattern.setEnabled(any);
      regex.setEnabled(any);
      ignoreCase.setEnabled(any);
      wholeLine.setEnabled(any);
      column.setEnabled(any);
      enabled.setEnabled(any);
      foreground.setEnabled(any);
      background.setEnabled(any);
      alpha.setEnabled(any);
      variance.setEnabled(any);
    } finally {
      syncing = false;
    }
  }

  /** The edited settings; a blank label name keeps the old one. */
  HighlightSettings result() {
    HighlightSettings current = application.highlightSettings();
    List<ColorLabel> labels = new ArrayList<ColorLabel>();
    for (int i = 0; i < ColorLabel.COUNT; i++) {
      String name = labelNames.get(i).getText().strip();
      labels.add(
          new ColorLabel(
              name.isEmpty() ? current.labels().get(i).name() : name,
              labelForegrounds.get(i).get(),
              labelBackgrounds.get(i).get(),
              labelCycles.get(i).getSelection()));
    }
    MatchHighlight match =
        new MatchHighlight(
            matchEnabled.getSelection(), matchColor.get(), matchVariance.getSelection());
    return editor.result(labels, match);
  }

  void open() {
    Dialogs.open(shell, SWT.DEFAULT, SWT.DEFAULT);
  }

  Shell shell() {
    return shell;
  }

  List<HighlightSet> sets() {
    return editor.sets();
  }

  Text pattern() {
    return pattern;
  }

  // Keyword triggers.

  Button stopFollow() {
    return stopFollow;
  }

  Button setMark() {
    return setMark;
  }

  Text commentTemplate() {
    return commentTemplate;
  }

  Button quiet() {
    return quiet;
  }

  /** Selects a set and a rule as a click would. */
  void selectRule(int set, int rule) {
    setList.select(set);
    refillRules(rule);
  }

  String statusText() {
    return status.getText();
  }
}
