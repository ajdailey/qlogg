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
  system. The caller validates them with `SafePaths`. A file argument holding
  `?` or `*` that the file system refuses as a path (Windows) goes to
  `CommandLine.unpassed`, with its `+line:N` dropped, instead of failing the
  parse: a Windows launcher delivers a name outside the ANSI code page with
  `?`.
- `WildcardExpansion.patterns` recognizes the Windows Java launcher's
  expansion of such an argument from `sun.java.command`; the launcher module
  then opens no file of that launch.
- A parse error is a `CommandLineException` with a one-line message.

The result is a `CommandLine`: an `Action` (`RUN`, `HELP`, `VERSION`), a
`StartupRequest`, the `-d` level, the `-l` flag and the unpassed names. In `StartupRequest`, a null
width, height, x or y means not given.

`Version.get()` reads `Implementation-Version` from this module's jar manifest,
which Maven writes from the project version. Outside a jar it returns
`unknown`.

## View contracts

`UiDispatcher` is the only route onto the UI thread. An implementation drops a
submission once the UI is disposed. There is no synchronous variant, so a
worker never waits on the UI thread.

`MainView` is the main window as controllers see it. Every method is called on
the UI thread and returns without waiting for the user, except
`chooseFilesToOpen` and `chooseSaveFile`, which run the platform chooser. It
extends
`FileDialogService`, `ClipboardService`, `NotificationService` (a one-line
status-bar notice through `showNotice`) and `ActivityIndicator`.

### Activity indicator

`ActivityIndicator.setActive` and `setIdle` are callable from any thread. Every
operation that calls `setActive` must call `setIdle` once when it ends,
including on cancel and failure. `BusyCounter` posts each call through
`UiDispatcher` and counts on the UI thread: the indicator turns on with the
first active operation and off with the last. An idle call with nothing active
is ignored.

`BusyWork` pairs the calls for an operation whose result applies in one UI task:
`start` raises the indicator and starts `work` on a worker, `finished` runs on
the UI thread, and the idle call follows `finished` on every outcome, including
a throwing `work` or `finished`. Copy and save, quick find, mark toggles, mark
steps over many marks, go to time and Select Range run on it. Indexing, the
search and Search in Folder pair the calls by hand, because their tasks start
in `qlogg-core`. Mark each anonymous `work` override `@WorkerThread`: the worker rules read `run` of anonymous `Runnable`s only. The
launcher's `BusyCoverageTest` lists every `Workers` call in `qlogg-app` with
what the user sees while it runs.

### Listeners and state

| Listener | Events | State carried |
|---|---|---|
| `DocumentViewListener` | `stateChanged(DocumentViewState)`, `contentChanged()` (repaint from the controller's snapshot), `timeChanged` | Name, path, encoding and whether it was forced, line count, index percent, sparse index, following, file size and modification time, missing file, stopped loading, error. `hasFile()` is false for pasted text |
| `SearchViewListener` | `stateChanged(SearchViewState)`, `resultsChanged()`, `optionsChanged(text, options)` (no-op by default) | Text, `SearchOptions`, phase (`IDLE`, `RUNNING`, `DONE`, `CANCELED`, `FAILED`), percent, match count, limit, skipped lines, error |
| `QuickFindListener` | `QuickFindState` | Open, text, ignore case, regex, incremental, running, last notice |

`optionsChanged` fires when a key or an edit with selection changes the toggles
or the field. `SearchOptions` adds `autoRefresh` and `keepResults` to the
matching toggles; its `with...` methods copy it with one toggle changed.
`SearchViewState.statusText()` is the search bar's line and names the lines too
long to search. `timeChanged` reports a change of the `TimeStatus` (the view's
caret, first and last line times as read, before the offset), the offset or the
format.

### Text formatters

| Class | Formats |
|---|---|
| `StatusText` | The top row's size and encoding, the size's tooltip (`Last modified` and the time), the status bar's notes |
| `PositionText` | `Ln 12/200  Col 5`, plus `Sel 6 chars` within one line or `Sel 4 lines`. The size comes from another selection, with its time difference appended. The char count is `LineViewController.selectedChars`: `SelectedChars` reads the line on a `qlogg-read-` worker and counts `LineReader.chars`, a tab or a boxed control char being one char; `Sel` is left out until the read returns |
| `TimeText` | Caret time (`yyyy-MM-dd HH:mm:ss`, at least 3 fraction digits, more when the line has them); a selection's difference (`+00:01:23.456`, `+2d 03:00:00.000`, negative when the last line is earlier, with the larger fraction-digit count of the two lines); the offset (`[+-][d.]HH:mm:ss[.fff]`). Parses an offset and a Go to Time target (`yyyy-MM-dd HH:mm:ss[.f]`, or `HH:mm:ss[.f]` on a given date); a refused text parses as `INVALID` |

### Update coalescing

`UiUpdateQueue` coalesces notices from worker threads into flushes on the UI
thread. `post()` from any thread schedules at most one flush per interval (50
ms in both controllers), and the flush reads the latest published state.
`close()` stops later flushes.

### Window geometry

`WindowGeometry.place` sizes and positions the window. Per dimension the
command line wins over persisted geometry, which wins over 1024 x 768. The size
is the client area plus the trim.

- The monitor is the one containing the requested or persisted top-left
  corner, else the primary.
- Size is clamped to the monitor's work area, then the location is clamped so
  the window lies inside it.
- Without a position, or where position is unsupported (Wayland), the window
  system places the window.
- `fit(bounds, workArea)` clamps a window's size to a work area, then moves the
  window inside it. Dialogs and tool windows use it when they open, and the
  Windows placement after the main window opens.

### Test dispatcher

`ManualUiDispatcher` (test sources, published in the test jar) is the
controller tests' dispatcher; its contract is in
[TESTING.md](../TESTING.md#test-harness).

## Key bindings

`Keymap` is the one table of bindings. The menu bar, the log view's key handler
and Help > Keyboard Shortcuts all read it. `PRIMARY` is Ctrl, or Command on
macOS. `CONTROL` is the macOS Control key: outside macOS the `Keymap`
constructor folds it into `PRIMARY` (`KeyStroke.forPlatform`) and drops a
binding the fold repeats, so a macOS binding read from `qlogg.conf` becomes the
`Ctrl` binding.

`Keymap.defaults()` takes `OsTraits.current()`. `defaults(os)` differs for:

- Go Back and Go Forward: `Alt+Left` and `Alt+Right`, or `Control+Command+Left`
  and `Right` on macOS, where `Option`+arrow moves by word in a text field.
- Find Next and Find Previous: on macOS `Cmd+G` and `Cmd+Shift+G` are window
  bindings, since a Mac keyboard sends `F3` as a media key; elsewhere `Ctrl+G`
  and `Ctrl+Shift+G` are log view bindings.
- Full Screen: `F11`, or `Control+Command+F` on macOS, since `Control+F` folds
  into Find's `Ctrl+F` elsewhere.
- Minimize: `Cmd+M` on macOS, none elsewhere.
- Clear Color Labels: `Ctrl+Shift+D`, then `Ctrl+Shift+0` except on Windows
  (`takesCtrlShiftZero`), where the input-language hotkey can take that key.

### Commands and menus

`CommandId` lists every command in menu order with its menu (`CommandGroup`),
label, section break and cascade (`submenu()`, Search > Search Options). A
`CommandId` with `check()` shows as a check item, or as a radio item when it is
in `MenuTable.RADIO`. The menus are File, Edit,
Search, Go, View, Highlighters, Encoding, Tools, Window and Help. `LOG_VIEW`
commands have no menu-bar item; some of them are in the log view's context
menu.

`MenuTable.commands(group, system)` lists a menu's commands, leaving out the
commands the system's own menu supplies: on macOS `APP_MENU_COMMANDS`, About,
Preferences and Exit, which the application menu holds as About, Preferences and
Quit; elsewhere `TITLE_BAR_COMMANDS`, Minimize and Zoom, which the title bar
supplies. So Window > Minimize (`MINIMIZE`) and Zoom (`ZOOM_WINDOW`) lead the
Window menu on macOS only; the command palette and the shortcut editor read the
whole table and list both on every platform. `MINIMIZE` runs
`MainView.minimize` and is enabled while `MainView.minimizeSupported` holds,
false only on macOS while the window calls it needs are unavailable;
`ZOOM_WINDOW` runs `MainView.zoom`, always enabled, and has no key. `MenuTable` also names the cascades
filled from state (`cascadeBefore`, `cascadeAfter`), the Time Spread cascade
(`nestedCascade`) and the radio items (`RADIO`: Theme, the filtered view
modes, Encoding > Auto, Time Spread, the Columns formats).

Every item of a menu, cascade or context menu has a mnemonic no other item
there shares (`MenuTableTest` for the menu bar and the context menu tables,
`LogViewTest` for every built menu); listed entries, Wrap Line and the
Columns cascade (View and the log view menu, where every letter of the label
marks another item) have none. `MenuTable` holds
the context menus' layout: `LOG_VIEW_MENU` with `logViewCascade` and
`LOG_VIEW_CASCADES`, `TAB_MENU`, `RESULT_TAB_MENU` (a results tab's close
items; the view adds Keep Results as a check item after a separator, then Filter to Tab), `PATH_MENU`
and `SEARCH_FIELD_MENU`; null is a separator. The log view's
context menu shows `CommandId.label()`, so a command in both takes a letter
free in both.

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
| `WINDOW` | Anywhere in the main window; single strokes only; neither path while a sequence is pending | The menu item's accelerator; a command's other window strokes (`Ctrl`+keypad `+`) through `windowCommand`, which the window runs from a key filter |
| `LOG_VIEW` | While the log view has focus | `KeySequencer`, called by the view |

Single keys (`M`, `1` to `9`, `V`, `'`, `*`, `+`, `Space`) are `LOG_VIEW`
bindings, so typing in a text field never runs them, and a text field never
sees `J` or `Ctrl+C`.

`KeySequencer` holds the pending prefix of a two-stroke sequence (`Ctrl+E
Ctrl+T`) on the UI thread. The next stroke completes it; `Esc` or any unbound
stroke cancels it. The SWT view also cancels it after 5 s and when focus leaves
the log view, and the main window clears its menu accelerators while it is
pending, so a second stroke that is also a window key (`Ctrl+,`) reaches the
sequence (`qlogg-ui-swt/docs/log-view.md`).

`KeymapTest` rejects a stroke bound twice, a single stroke that is also a
sequence prefix, an accelerator on a command with no menu, and a log view
command with no key, and checks both platforms' Go Back, Go Forward and Reopen
Closed Tab keys.

### User overrides

`ShortcutOverrides` holds the bindings the user set in place of a command's
defaults: `shortcut.<COMMAND>.count` and `shortcut.<COMMAND>.<n>` = `window` or
`view`, then the keys as `Binding.text` writes them. Count 0 unbinds.

- `Keymap.withOverrides` puts a command's new bindings where its first default
  stood.
- `Keymap.conflicts` lists the bindings with the same keys in any scope (a
  window stroke also reaches the log view) and a single stroke that starts a
  sequence.
- `ShortcutAdd.of` is the shortcut editor's Add. It appends the captured keys,
  or returns the message for no selected command, an empty key field, a
  conflict (naming its command), keys the command has, or a command at
  `MAX_PER_COMMAND` (8) bindings.
- `scopeFor` gives `LOG_VIEW` to a sequence, a log view command or a plain key;
  the default binding's scope to a stroke the command has by default; and
  `WINDOW` to other `Ctrl`, `Command`, `Control`, `Alt` or function keys.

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
and takes the next character as the mnemonic.

Text composed from a value and keys or menu names goes through a pattern
(`TOOL_TIP_KEYS`, `MENU_PATH`, `SHORTCUTS_KEYS_SCOPE`,
`STATUS_POSITION_PART`), never concatenation, so
a translation can reorder it.

`UiTextTest` checks that constants and bundle keys match, and
`ArchitectureTest` that every constant is read outside `UiText`. A test-only
pseudo locale checks that the windows show only bundle text; see
[TESTING.md](../TESTING.md#pseudo-locale).
