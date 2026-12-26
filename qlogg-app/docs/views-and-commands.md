# Views and commands

The command line (`app.cli`), the view contracts (`app.view`), key bindings
(`app.command`) and UI text (`app.i18n`) of [qlogg-app](../README.md).

## Command line

`CommandLineParser` is hand-written. It accepts `--opt value`, `--opt=value`,
`-o value`, compacted flags (`-mf`, `-md2`) and `--` ending the options.
Options added beyond the base set are long-only, so no short flag changes
meaning. The option table is in the user guide's
[Command line](../../docs/user-guide.md#command-line).

- `+line:N` (N >= 1) applies to the next positional file only. `+line:` with a
  bad number, with no file after it, or followed by another `+line:` is an
  error.
- After `--`, an argument starting `+line:` is a file name. Any other argument
  starting `+` is a file name anywhere.
- `-s` with `-n` is an error.
- Paths are resolved against the working directory without touching the file
  system; the caller validates them with `SafePaths`.
- A file argument holding `?` or `*` that the file system refuses as a path
  (Windows) goes to `CommandLine.unpassed`, with its `+line:N` dropped, instead
  of failing the parse. A Windows launcher delivers a name outside the ANSI
  code page with `?`.
- `WildcardExpansion.patterns` detects the Windows Java launcher's expansion
  of such an argument by comparing the arguments with `sun.java.command`;
  `qlogg-launcher` then opens no command-line file of that launch.
- A parse error is a `CommandLineException` with a one-line message.

The result is a `CommandLine`: an `Action` (`RUN`, `HELP`, `VERSION`), a
`StartupRequest`, the `-d` level (`WARN` when absent), the `-l` flag and the
unpassed names. In `StartupRequest`, a null width, height, x or y means not
given.

`Version.get()` reads `Implementation-Version` from this module's jar manifest,
which Maven writes from the project version. Outside a jar it returns
`unknown`.

`LaunchTerminal` reports whether a launch came from a terminal (the
`qlogg.terminal` property when set, else `System.console()`) or runs under CI
(a non-empty `CI` variable); the launcher shows a start failure in a message
box only when neither holds.

## View contracts

`UiDispatcher` is the only route onto the UI thread. An implementation drops a
submission once the UI is disposed. There is no synchronous variant, so a
worker never waits on the UI thread.

`MainView` is the main window as controllers see it. Every method is called on
the UI thread and returns without waiting for the user, except
`chooseFilesToOpen`, `chooseSaveFile` and `chooseColumnSaveFile`, which run the
platform chooser, and the `ActivityIndicator` methods, which are callable from
any thread. It extends `FileDialogService`, `ClipboardService`,
`NotificationService` (a one-line status bar notice,
[notices](#notices)) and `ActivityIndicator`.

### Notices

Each window's `NoticeQueue` shows one status bar notice at a time for 8 s
(`SHOW_MILLIS`) through the dispatcher's timer. The queue holds the text; the
view's `Line` only shows it.

| Call | Use for | Shows |
|---|---|---|
| `NotificationService.showNotice` (`NoticeQueue.showNow`) | The result of the user's own command, prompt answer or click in the window, including a worker's result for it | At once. A queued notice it replaces goes back to the front of the waiting ones and later shows for a full 8 s; a `showNotice` notice it replaces is dropped |
| `NotificationService.endNotice` (`NoticeQueue.end`) | A notice whose subject ended: Stop Loading's notice once a reloaded tab's load completes | Removes it from the line, or from the waiting ones |
| `NotificationService.queueNotice` (`NoticeQueue.add`) | Notices no user action asked for: startup (error exit, unopened names, dropped comments), a launch, handoff or session file that does not open, session marks and filter tabs not restored, a rotated set's left-out files, file changes and the reopen after one, follow stopped by a trigger, trigger, record and filter tab growth limits, a Search in Folder set dropped | After the notices before it, in arrival order |

- A notice equal to the one showing or one waiting is not added again. When it
  repeats the one showing and none waits, that one's time restarts.
- At most 8 wait (`MAX_WAITING`). A queued notice past the bound drops the
  oldest waiting one; a notice put back past it drops the newest.
- Progress notices (Go to Time, mark toggles, records) use `showNotice`: each
  replaces the one before, where a queued one would wait 8 s with a stale
  percentage.
- A closing window's notices are dropped. A theme rebuild moves the queue to
  the new window
  ([theme.md](../../qlogg-ui-swt/docs/theme.md#window-rebuild)).

### Activity indicator

`ActivityIndicator.setActive` and `setIdle` are callable from any thread. Every
operation that calls `setActive` must call `setIdle` once when it ends,
including on cancel and failure. `BusyCounter` posts each call through
`UiDispatcher` and counts on the UI thread: the indicator turns on with the
first active operation and off with the last. An idle call with nothing active
is ignored.

`BusyWork` pairs the calls for a user-started operation whose result applies in
one UI task: `start` raises the indicator and runs `work` on a worker,
`finished` runs on the UI thread, and the idle call follows `finished` on every
outcome, including a throwing `work` or `finished`. Copy and save, Copy Cell,
Show Record, quick find, mark toggles, mark steps over many marks, Go to Time,
Select Range, column fit, Filter to Tab and Open Path at Caret use it.
Indexing, the search and Search in Folder pair the calls by hand, because their
tasks start in `qlogg-core`.

Mark each anonymous `work` override `@WorkerThread`; the annotation on
`BusyWork.work` does not carry to the override, and the worker rules
([README](../README.md#controller-threading)) check only `run` of anonymous
`Runnable`s. The launcher's `BusyCoverageTest` lists every `Workers` call in
`qlogg-app` with what the user sees while it runs.

### Listeners and state

| Listener | Events | State carried |
|---|---|---|
| `DocumentViewListener` | `stateChanged(DocumentViewState)`, `contentChanged()`, `timeChanged()`, `navigationChanged()` | Title, path, encoding and whether it was forced, line and row counts, indexing progress, sparse index, following, file size and time, missing file, stopped loading, reopen waiting, error, tooltip details, status-bar note |
| `SearchViewListener` | `stateChanged(SearchViewState)`, `resultsChanged()`, `optionsChanged(text, options)` | Text, `SearchOptions`, phase (`IDLE`, `RUNNING`, `DONE`, `CANCELED`, `FAILED`), percent, match count, limit, skipped lines, error |
| `QuickFindListener` | `stateChanged(QuickFindState)` | Open, text, ignore case, regex, incremental, running, last notice |

- `contentChanged` asks the view to repaint from the controller's snapshot.
- `timeChanged` reports a change of the `TimeStatus` (the view's caret, first
  and last line times as read, before the offset), the offset or the format.
- `navigationChanged` reports that Go Back or Go Forward gained or lost an
  entry.
- `optionsChanged` fires when a key or an add-to-search edit changes the
  toggles or the field text outside the search bar.
- `DocumentViewState.hasFile()` is false for pasted text.
- `SearchOptions` holds the matching toggles plus In selection, auto-refresh,
  keep results, range and its end, the context counts and the search bar
  column; each `with...` method returns a copy with one value changed.
- `SearchViewState.statusText()` is the search bar's line; it names the lines
  too long to search.

### Text formatters

| Class | Formats |
|---|---|
| `StatusText` | The top row's size and encoding, the size's tooltip (`Last modified` and the time), the status bar's notes |
| `PositionText` | The top row's position field: `Ln 12/200  Col 5`, the selection size and its time difference |
| `TimeText` | The caret time, a selection's time difference and the time offset; parses an offset and a Go to Time target |

`PositionText` appends `Sel 6 chars` for a selection within one line or
`Sel 4 lines` for one over several lines, from the focused view's selection; a
multi-line selection also appends its time difference. The char count comes
from `SelectedChars`, which reads the line on a `qlogg-read-` worker and counts
`LineReader.chars`, so a tab or a boxed control char is one char. `Sel` is left
out until the read returns.

`TimeText` formats:

- the caret time as `yyyy-MM-dd HH:mm:ss` with at least 3 fraction digits, more
  when the line has them;
- a difference as `+00:01:23.456` or `+2d 03:00:00.000`, negative when the last
  line is earlier;
- an offset as `[+-][d.]HH:mm:ss[.fff]`.

It parses an offset in the same form and a Go to Time target as
`yyyy-MM-dd HH:mm:ss[.f]`, or `HH:mm:ss[.f]` on a given date. A refused text
parses as `INVALID`.

### Update coalescing

`UiUpdateQueue` coalesces notices from worker threads into flushes on the UI
thread. `post()` from any thread schedules at most one flush per interval (50
ms in `DocumentController` and `SearchController`), and the flush reads the
latest published state. `close()` stops later flushes.

### Window placement

`WindowGeometry.place` sizes and positions the main window before it opens. Per
dimension the command line wins over the remembered geometry, which wins over
1024 x 768. The size is the client area plus the trim. The monitor is the one
containing the requested or remembered top-left corner, else the primary; the
size is clamped to its work area, then the location so the whole window lies
inside it. Without a position, the window system places the window, and where
it ignores a position (Wayland) only the size applies.

`WindowGeometry.fit` clamps a window's size to a work area, then moves it
inside; dialogs, tool windows and the win32 placement before the main window
opens use it ([Dialog model](../../qlogg-ui-swt/docs/dialogs.md#dialog-model)).

### Test dispatcher

`ManualUiDispatcher` (test sources, published in the test jar) is the
controller tests' dispatcher; its contract is in
[TESTING.md](../TESTING.md#test-harness).

## Key bindings

`Keymap` is the one table of bindings. The menu bar, the log view's key handler
and Help > Keyboard Shortcuts all read it. `PRIMARY` is Ctrl, or Command on
macOS. `CONTROL` is the macOS Control key. Outside macOS the `Keymap`
constructor folds `CONTROL` into `PRIMARY` (`KeyStroke.forPlatform`), so a
macOS binding read from `qlogg.conf` becomes the `Ctrl` binding. The
constructor drops every binding that repeats an earlier one, so keys
`Control+S` and `Ctrl+S` list `Ctrl+S` once.

`Keymap.defaults()` passes `OsTraits.current()` to `defaults(os)`. Platform
choices in the defaults, with the conflict each avoids:

| Command | Keys | Reason |
|---|---|---|
| Go Back, Go Forward | `Alt+Left` and `Alt+Right`; `Control+Command+Left` and `Right` on macOS | macOS `Option`+arrow moves by word in a text field |
| Find Next, Find Previous | On macOS `Cmd+G` and `Cmd+Shift+G` as window bindings; elsewhere `Ctrl+G` and `Ctrl+Shift+G` as log view bindings | A Mac keyboard sends `F3` as a media key |
| Full Screen | `F11`; `Control+Command+F` on macOS | - |
| Minimize | `Cmd+M` on macOS, none elsewhere | - |
| Clear Color Labels | `Ctrl+Shift+D`, plus `Ctrl+Shift+0` except on Windows (`OsTraits.takesCtrlShiftZero`) | The Windows input-language hotkey can take `Ctrl+Shift+0` |

### Commands and menus

`CommandId` lists every command in menu order with its menu (`CommandGroup`),
label, section break and cascade (`submenu()`, such as Search > Search
Options). A `CommandId` with `check()` shows as a check item, or as a radio
item when it is in `MenuTable.RADIO`. The menus are File, Edit, Search, Go,
View, Highlighters, Encoding, Tools, Window and Help. `LOG_VIEW` commands have
no menu-bar item; some of them are in the log view's context menu.

`MenuTable.commands(group, system)` lists a menu's commands, leaving out the
ones the system supplies. On macOS About, Preferences and Exit sit in the
application menu (`MenuTable.APP_MENU_COMMANDS`, there as About, Preferences
and Quit) and are left out of Help, Tools and File. Outside macOS the title bar
supplies Minimize (`MINIMIZE`) and Zoom (`ZOOM_WINDOW`), which
`MenuTable.TITLE_BAR_COMMANDS` leaves out of Window, so they lead the Window
menu on macOS only. The command palette and the Preferences Shortcuts tab list
both on every platform. `MINIMIZE` runs
`MainView.minimize` and is enabled while `MainView.minimizeSupported()` holds,
which is false only on macOS while the window calls it needs are unavailable.
`ZOOM_WINDOW` runs `MainView.zoom`, is always enabled and has no key.

`MenuTable` also names:

- the cascades filled from state: `cascadeBefore` (View > Timestamps > Format)
  and `cascadeAfter` (Window > Opened Files, Highlighters > Color Label);
- the Time Spread cascade inside Timestamps (`nestedCascade`);
- the radio items (`RADIO`: Theme, the filtered view modes, Encoding > Auto,
  Time Spread, the Columns formats);
- the context menus: `LOG_VIEW_MENU` with `logViewCascade` and
  `LOG_VIEW_CASCADES`, `TAB_MENU`, `RESULT_TAB_MENU`, `PATH_MENU` and
  `SEARCH_FIELD_MENU`; null is a separator. `RESULT_TAB_MENU` holds a results
  tab's close items; the view adds Keep Results as a check item after a
  separator, then Filter to Tab.

Every item of a menu, cascade or context menu has a mnemonic no other item
there shares (`MenuTableTest` for the menu bar and context menu tables,
`LogViewTest` for every built menu). Listed entries, Wrap Line and the Columns
cascade have none; every letter of the Columns label marks another item in
View and in the log view menu. The log view's context menu shows
`CommandId.label()`, so a command in both menus takes a letter free in both.

File > Close Multiple Tabs runs `CLOSE_OTHERS`, `CLOSE_LEFT` and `CLOSE_RIGHT`
on the active tab, enabled from `CommandStates.tabItems`; the tab menu runs
the same controller calls on the clicked tab.

### Keystrokes and scopes

`KeyStroke` is toolkit-free. A printable key is the char it types: a letter in
lower case plus `SHIFT`, and `$` and `^` without `SHIFT`. Other keys are
constants; `Space` is `SPACE`, not a printable char. `KeyStroke.parse` reads
`KeyStroke.text(false)` back. `text(true)` writes `CONTROL` as `Ctrl+` and
`PRIMARY` as `Cmd+`; `text(false)` writes them as `Control+` and `Ctrl+`.
`SwtKeys` maps `CONTROL` to `SWT.MOD4`, which is Control on macOS and 0
elsewhere.

| Scope | Applies | Dispatched by |
|---|---|---|
| `WINDOW` | Anywhere in the main window; single strokes only; not while a sequence is pending | The menu item's accelerator; other window strokes of a command (`Ctrl`+keypad `+`) through `Keymap.windowCommand`, from the window's key filter |
| `LOG_VIEW` | While the log view has focus | `KeySequencer`, called by the view |

Single keys (`M`, `1` to `9`, `V`, `'`, `*`, `+`, `Space`) are `LOG_VIEW`
bindings, so typing in a text field never runs them, and a text field never
sees `J` or `Ctrl+C`.

`KeySequencer` holds the pending prefix of a two-stroke sequence (`Ctrl+E
Ctrl+T`) on the UI thread. The next stroke completes it; `Esc` or any unbound
stroke cancels it. The SWT side of a pending sequence (timeout, focus loss,
cleared accelerators) is in
[qlogg-ui-swt Log view](../../qlogg-ui-swt/docs/log-view.md#mouse-and-keys).

`KeymapTest` rejects a stroke bound twice, a single stroke that is also a
sequence prefix, an accelerator on a command with no menu, and a log view
command with no key, on both platforms' defaults.

### User overrides

`ShortcutOverrides` holds the bindings the user set in place of a command's
defaults, in `qlogg.conf`: `shortcut.<COMMAND>.count` and
`shortcut.<COMMAND>.<n>` = `window` or `view`, a space, then the keys as
`Binding.text` writes them. Count 0 unbinds.

- `Keymap.withOverrides` puts a command's new bindings where its first default
  stood.
- `Keymap.conflicts` lists the bindings with the same keys in any scope (a
  window stroke also reaches the log view) and a single stroke that is also
  the first stroke of a sequence.
- `ShortcutAdd.of` is the Preferences Shortcuts tab's Add. It appends the
  captured keys, or returns the message for no selected command, no captured
  keys, a conflict (naming its command), keys the command has, or a command at
  `MAX_PER_COMMAND` (8) bindings.
- `ShortcutOverrides.scopeFor` gives `LOG_VIEW` to a sequence, a log view
  command or a plain key; the default binding's scope to a stroke the command
  has by default; and `WINDOW` to any other `Ctrl`, `Command`, `Control` or
  `Alt` stroke or function key.

## Command palette

View > Command Palette (`Ctrl+Shift+P`) calls `MainView.showCommandPalette`
over `commandPalette()`. `CommandPalette.filter` lists every menu command but
itself, with its menu path (`Search > Search Options`) and
`CommandStates.enabled`; Minimize and Zoom are listed on every platform. A
query matches when its non-blank chars appear in order in the title, ignoring
case, else in the menu path and title; a char scores 1, 3 more right after the
previous match, 5 more at a word start. Rows sort by score, then enabled before
disabled, then menu order. `run` passes an enabled command to `execute` and
ignores a disabled one.

## UI text

`UiText` names every string the UI shows. Its constant name is the key in
`messages.properties` beside it, the only bundle shipped. `text()` returns the
value and `format(args)` applies it as a `String.format` pattern in
`Locale.ROOT`. Command and menu labels come from it through `CommandId` and
`CommandGroup`. The usage text and key names (`Ctrl+`, `PgUp`) stay in code.
A window or dialog title made from a label uses `title()` (`UiText.title`,
`CommandId.title`), which `WindowTitles.plain` strips of mnemonic markers and a
trailing ellipsis. Text from data (a path, file name, user-chosen name or
message) set on a menu item, label, button, tab or tab tooltip goes through
`Mnemonics.literal`, which doubles each `&`; SWT otherwise drops a single `&`
and takes the next character as the mnemonic. It also writes each bidirectional
control as `<U+XXXX>` (`BidiControls.visible`), so a name cannot reorder the
text after it; a path set on any other widget (window title, table cell, text
field) goes through `BidiControls.visible` directly. `Mnemonics.plain` reverses
the doubling, for text read back from such a widget, such as an accessible
name.

Text composed from a value and keys or menu names goes through a pattern
(`TOOL_TIP_KEYS`, `MENU_PATH`, `SHORTCUTS_KEYS_SCOPE`,
`STATUS_POSITION_PART`), never concatenation, so a translation can reorder it.

`UiTextTest` checks that constants and bundle keys match, and
`ArchitectureTest` that every constant is read outside `UiText`. A test-only
pseudo locale checks that the windows show only bundle text; see
[TESTING.md](../TESTING.md#pseudo-locale).
