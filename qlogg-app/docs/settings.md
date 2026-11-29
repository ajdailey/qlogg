# Settings

The settings directory, `qlogg.conf`, the color scheme files and the position
and session stores in `app.config` of [qlogg-app](../README.md). The directory
modes and files are in the user guide's
[Settings directory](../../docs/user-guide.md#settings-directory); the
settings saves are in [Windows and tabs](windows-and-tabs.md#settings-saves).

## Settings directory

`SettingsLocation.resolve` picks the settings directory:

| Mode | When |
|---|---|
| `EXPLICIT` | `--settings` is given |
| `PORTABLE` | `<qlogg.home>` holds `portable.txt` (`SettingsLocation.PORTABLE_MARKER`) or `qlogg.conf` (`SETTINGS_FILE`) as a regular file; else, on Linux, `<qlogg.home>/bin` (beside the `bin/qlogg` script, `OsTraits.launcherDirectory`) holds either, and the directory is `<qlogg.home>/bin` |
| `PER_USER` | Otherwise; the directory is `OsTraits.userSettings` |

An environment value that is not an absolute path is ignored.

## Saved paths

`ConfigStore`, `SessionStore` and `PositionStore` pass every file and folder
path through `InstallPaths`. Its base is the installation directory,
`qlogg.home`, also when the settings directory is `<qlogg.home>/bin`; a run
without `qlogg.home` (tests, an IDE) uses the settings directory.

| Mode | Write | Read |
|---|---|---|
| Explicit, portable | A path whose real path is the base or under it: relative to the base's real path, `/`-separated, `.` for the base. Any other path: as given | A value without a root resolves against the base's real path, never the working directory; an absolute value is normalized (`C:/logs/a.log` reads as `C:\logs\a.log` on Windows); a value with a root but no drive (`\mock`) stays as stored |
| Per-user | As given | As above |

Real paths make a path reached through a link into the installation relative
and keep `..` from leaving the base; a missing file compares through its
nearest existing parent. The keys are `recent.N`, `closed.N`, `favorite.N`,
`open.directory` and `folderSearch.folder` in `qlogg.conf`,
`window.W.tab.N.path` in `qlogg_session.conf` and `pos.N.path` in
`positions.conf`. `Preferences`, `Session` and `PositionStore` hold resolved
absolute paths, so a relative and an absolute entry for one file match.

In explicit and portable mode a load that finds a path key written differently
from what `InstallPaths.write` gives (an absolute path under the base, from an
earlier version) marks the store changed: `ConfigStore.pathsStale` makes
`WindowSet` save `qlogg.conf` and that save rewrites the stale keys in the
file; `PositionStore` marks itself changed, so its first save rewrites the
file. The session needs no mark: its owner writes it
at every save. Per-user mode and a read-only directory rewrite nothing.

## Settings file

`ConfigStore` loads and saves `Preferences`, an immutable record, in
`qlogg.conf`. Both operations block and take a lock, so callers run them off
the UI thread; the launcher loads before the Display exists.

| Case | Result |
|---|---|
| File missing, or empty | Defaults, no warning |
| No `version` key | Read as version 1 |
| Unreadable, over 1 MiB, unparsable, or another `version` | Malformed: defaults, one WARN; the first save copies the file to `qlogg.conf.invalid`, then replaces it |
| A leading UTF-8 BOM, UTF-8 or ISO-8859-1 text | Read through `PropertiesFiles`: the BOM dropped, UTF-8 unless a sequence is malformed, then ISO-8859-1 |
| A value that does not parse (`ui.theme=purple`) | That setting's default, one WARN; the file is not malformed |
| Directory read-only at load or at a failed save | Saving disabled, one WARN |
| A save fails in a writable directory (Windows refuses a move over a file open elsewhere) | `write` returns `FAILED`; one WARN per run of failures, naming the file and the exception, then DEBUG. For `qlogg.conf` and `qlogg_session.conf`, `WindowSet` retries the save at a doubling delay up to 60 s ([settings saves](windows-and-tabs.md#settings-saves)) |
| `qlogg.conf` is a symbolic link | The file it names is replaced; the link stays |
| `PER_USER` directory missing at save | Created owner-only through `SafePaths.settingsDirectory` |

`save(before, after)` re-reads the file and writes only the keys that differ
between the two settings; a key whose value goes is removed. Another process's
newer values (a `-m` window, the primary) and keys this version does not know
stay. A missing or malformed file gets every key. `WindowSet` passes the
settings it wrote last, or loaded, as `before`. Two processes saving within the
same read and write can still lose one write: no file lock is held.

Saves write sorted keys with no date comment through `AtomicFiles`. Logs name
the file and key, never a value, because the settings hold search history.

Lists use indexed keys read from 0 until the first gap. A history entry over
4,096 chars, or a filter without a name or pattern, is dropped. A value out of
range falls back to its default.

### Log text in settings files

Two settings can hold text taken from a log:

| Key | File | Source | Removed by |
|---|---|---|---|
| `search.history.N` | `qlogg.conf` | Every search that runs records its text; after Search > Add Selection to Search, Exclude Selection from Search or Replace Search with Selection, that text holds the selected log text | Search > Clear Search History, Search > Edit Search History |
| `window.W.tab.N.comment.K` | `qlogg_session.conf` | A keyword trigger's comment template with `{regex}{replacement}` expands the appended line's text (`CommentTemplate`, up to 1,024 chars); `MarkComments` keeps the first 200 | Unmarking the line or closing its tab |

### Preferences parts

| Part | Keys | Read and written by |
|---|---|---|
| `Preferences` fields | `ui.theme` (`ThemeMode`), search history and size, `search.maxResults`, `search.runOnAdd`, quick find options, `view.splitPercent`, `view.overview`, `follow.*`, predefined filters | `ConfigStore` |
| `HighlightSettings` | `highlight.*`, `label.*`, `matchHighlight.*` | `HighlightFile` |
| `ViewOptions` | Wrap on open, whitespace markers, hidden ANSI colors, fold rules, highlighter selectors, `view.timeSpread`, `view.colors`, `view.columns.auto`, `columns.*` (`ColumnSettings`) | `ViewFile`, `ColumnFile` for `columns.*` |
| `TimeSettings` | `time.zone`, `time.displayZone`, at most 32 `time.format.N.name`, `.locate` and `.pattern`. An unknown zone reads as the system zone; a format that does not compile, or repeats a name, is dropped | `TimeFile` |
| `Options` | Font, `recent.count`, `monitor.*`, `encoding.default`, `session.loadLast`, `shortcut.*`, `favorite.N`, `log.file`, `tabs.closeWindowWithLastTab`, `tabs.closeShowsLastUsed` | `OptionsFile` |
| `UiState` | `window.*`, `searchOption.*`, `view.lineNumbers`, `view.filteredLineNumbers`, `open.directory`, `recent.N`, `closed.N`, `closed.N.rotated`, `dialog.*`, `folderSearch.*` | `OptionsFile` |

### Column layouts

`ColumnSettings` holds, per column format id (`csv`, `tsv`, `clf`, `clef`,
`log4j-xml`, `time`), the stored width and visibility of each column by name
and the frozen cell count; files of one format share it, so CSV files with the
same header names share widths ([layout](document-views.md#layout)).

- `n` counts from 0 for the most recently shown name. A format keeps at most
  256 names (`ColumnSettings.MAX_NAMES`); a new name pushes out the least
  recently shown, and a tab that shows a format moves its names first.
- `.width` is 3 to 4096 grid columns, the gap included; absent, the column fits
  the first rows read. `.hidden` is `true` or `false`; absent, the format's
  default. A name with neither is not written.
- A load reads names from `n = 0` to the first missing one and skips a name
  over 256 chars or seen before; an invalid width, `.hidden` or `.frozen`
  reads as absent with one WARN naming the key.

`FoldRulesText.parse` checks the Preferences Folding tab's text. Blank lines are
dropped and other lines kept as typed. Every pattern must compile; at most 64
continuation patterns and at least one pattern in all are allowed.

### Keys

| Key | Values | Default | Set from |
|---|---|---|---|
| `ui.theme` | `light`, `dark`, `system` | `light` | View > Theme |
| `search.historySize` | 1 to 1000 | 50 | Search > Edit Search History; Tools > Preferences |
| `search.history.N` | Search text, most recent first | none | Each search; Search > Clear Search History |
| `search.maxResults` | 0 (no limit) or the match count that stops a search; read at startup | 0 | Tools > Preferences, Advanced |
| `search.runOnAdd` | `true`, `false` | `true` | Search > Search Options > Search After Add, Exclude or Replace; Tools > Preferences, General |
| `filter.N.name`, `filter.N.pattern`, `filter.N.regex` | A predefined filter | none | Tools > Predefined Filters, Save as Filter |
| `quickFind.incremental`, `quickFind.regex` | `true`, `false` | `true`, `false` | The quick find bar; Tools > Preferences, General |
| `view.splitPercent` | 10 to 90: the main view's share of the split | 70 | View > Filtered View > Save Splitter Position |
| `view.overview` | `true`, `false` | `true` | View > Overview Bar |
| `view.timeSpread` | `off`, `activity`, `pauses` | `off` | View > Timestamps > Time Spread |
| `view.colors` | `follow`, `light`, `dark`, a bundled scheme id (`sandstone`, `nightwater`, `garden-light`, `garden-dark`, `legal-pad`, `paper`, `midnight`, `phosphor`, `graphite`), or a user scheme id: the colors of the log views, gutter, overview bar and tab strips. `light` and `dark` pin `Palette.LIGHT` and `Palette.DARK`. An id that names no scheme follows the theme and stays saved | `follow` | Tools > Preferences, View |
| `follow.onLoad` | `true`, `false`: every file opens following | `false` | View > Follow New Files; Tools > Preferences, General |
| `follow.onOverscroll` | `true`, `false`: scrolling down past the last line engages follow | `true` | View > Follow on Overscroll; Tools > Preferences, General |
| `follow.keepClosed` | `true`, `false`: files opened or reloaded afterwards stay open only for each read | `true` on Windows, `false` elsewhere | Tools > Preferences, Advanced |
| `highlight.set.N.*`, `highlight.active.N` | Highlighter sets and the active set ids | none | Highlighters menu and Configure Highlighters |
| `label.N.name`, `.fore`, `.back`, `.cycle` | Color label N, 0 to 8 | 9 labels, all in the cycle | Configure Highlighters, Color Labels tab |
| `matchHighlight.enabled`, `.color`, `.variance` | Match highlight; an empty color is the theme's | `true`, theme, 0 | Highlighters > Highlight Search Matches; Configure Highlighters |
| `view.wrapOnOpen` | `true`, `false`: files open with text wrap on | `false` | View > Wrap New Files |
| `view.showWhitespace` | `true`, `false` | `false` | View > Show Whitespace |
| `view.hideAnsi` | `true`, `false`: ANSI color sequences are removed for display, copy and search | `false` | View > Hide ANSI Colors |
| `view.syntaxColors` | `true`, `false`: log structure is colored in both views of every file ([syntax colors](highlighting.md#syntax-colors-and-highlighters)) | `true` | View > Syntax Colors |
| `view.columns.auto` | `true`, `false`: a file whose column format is detected opens in column view ([columns](document-views.md#columns)) | `true` | Tools > Preferences, View |
| `columns.<id>.<n>.name`, `.width`, `.hidden`; `columns.<id>.frozen` | Column-view layout per column format id ([column layouts](#column-layouts)) | none | The column header: drag, double-click, its context menu |
| `fold.entryStart`, `fold.continuation.N` | Regexes: an entry's first line, or continuation lines when `fold.entryStart` is empty | empty; `^\s`, `^at `, `^Caused by:`, `^\.\.\. \d+ more` | Tools > Preferences, Folding |
| `highlight.selector.N.glob`, `.firstLine`, `.set` | A rule picking a highlighter set for a file as it opens | none | Highlighters > Automatic Highlighters |
| `font.family`, `font.size` | The log views' font; empty and 0 are the platform's monospace font and size | empty, 0 | Tools > Preferences, View |
| `font.zoom` | 4 to 72: the size zooming chose; 0 is not zoomed | 0 | `Ctrl`+wheel, View > Zoom In, Zoom Out, Reset Zoom |
| `font.bold`, `font.antialias` | `true`, `false` | `false` | Tools > Preferences, View |
| `recent.count` | 1 to 50: files File > Recent Files keeps | 20 | Tools > Preferences, General |
| `recent.N` | Recent file paths, most recent first ([saved paths](#saved-paths)) | none | Each opened file; File > Recent Files > Clean Up, Clear Recent Files |
| `closed.N` | Closed file paths, most recent first, at most 20 ([saved paths](#saved-paths)) | none | Each closed tab; File > Recently Closed > Clear Recently Closed |
| `closed.N.rotated` | `1`: `closed.N` closed as a rotated set and reopens as one | none | Each closed set tab |
| `favorite.N` | Favorite file paths, at most 100 ([saved paths](#saved-paths)) | none | File > Favorites |
| `monitor.pollMillis`, `monitor.watchService` | 100 to 60000 ms between checks of a file; also check on directory change events | 1000; `false` on macOS, `true` elsewhere | Tools > Preferences, File |
| `encoding.default` | The charset detection falls back to; one that can encode | `windows-1252` | Tools > Preferences, File |
| `session.loadLast` | `true`, `false`: a start without files restores the session | `true` | Tools > Preferences, General |
| `tabs.closeWindowWithLastTab` | `true`, `false`: closing the last tab, or Close All, closes the window; the last window quits | `false` | Tools > Preferences, General |
| `tabs.closeShowsLastUsed` | `true`, `false`: closing the shown tab shows the open tab shown most recently, not the one after it; with none shown, the one after it | `false` | Tools > Preferences, General |
| `shortcut.<COMMAND>.count`, `.N` | Key bindings that replace a command's defaults: `window` or `view`, then the keys | none | Tools > Preferences, Shortcuts |
| `window.x`, `.y`, `.width`, `.height`, `.maximized`, `.split` | The normal position and client size, maximized state and split of the window used last at the last exit, the bounds before View > Full Screen when it is on: the bounds of Window > New Window, and of the first window when the session holds none; `--window-*` options win for that run. A window placed by `--window-*` and every window of a `-m` process write none | none | Exit |
| `log.file` | `true`, `false`: the log also goes to `logs/qlogg.log` (`logs/qlogg-<pid>.log` in a process that is not the running instance; the running instance deletes those older than 7 days when it starts with the log on) | `false` | Help > Debug Log File |
| `searchOption.*` | The search toggles, range end and context counts a new tab starts with | regex, match case | The search toggles |
| `view.lineNumbers`, `view.filteredLineNumbers` | Line numbers in a new tab's views | `true` | View > Line Numbers, Line Numbers in Filtered View |
| `open.directory` | Where File > Open starts with no file shown ([saved paths](#saved-paths)) | none | File > Open |
| `dialog.<name>.width`, `.height` | A dialog's or tool window's last size, clamped to the monitor's work area when it opens | none | Closing the dialog |
| `folderSearch.folder`, `.names`, `.recursive`, `.exclude` | Search in Folder's folder ([saved paths](#saved-paths)), file name globs, Include subfolders and exclude globs (text at most 4,096 chars each) | none, `*.log*`, `false`, none | Each folder search |
| `time.zone` | Zone id of local times in files without a zone chosen | system zone | `qlogg.conf` |
| `time.displayZone` | Zone id times show in | system zone | `qlogg.conf` |
| `time.format.N.name`, `.locate`, `.pattern` | A user timestamp format: a name, a regex whose group `ts` holds the time, a `DateTimeFormatter` pattern; at most 32 | none | View > Timestamps > Edit Formats |

## Color scheme files

`SchemeStore.load` reads `<id>.properties` files in the `colors` folder of the
settings directory; the launcher calls it before the Display exists. The
schemes follow Light, Dark and the bundled ones in `ColorSchemes.all()`, in
file name order.

| Key | Value |
|---|---|
| `dark` | `true` or `false`: the palette's side, which picks the default color label variants |
| `name` | The name in Tools > Preferences; blank, or holding a control character, shows the id; cut at 64 chars |
| Each `Palette.COLOR_NAMES` entry | `#rrggbb` |
| `token.<kind>`, optional | `#rrggbb`: a `TokenKind`'s color, the kind in lowercase (`token.comment`, `token.keyword`, `token.number`, `token.invalid`, `token.escape`, `token.type`, `token.keyword2`, `token.delimiter`, `token.link`, `token.function`, `token.attribute`, `token.string`). A missing or invalid key takes `Palette.LIGHT`'s or `Palette.DARK`'s color by `dark`; an invalid one logs one WARN naming the key |

Other keys are ignored. A file is skipped with one WARN naming it when its id is
not 1 to 64 letters, digits, `-` and `_`, or is `follow`, `light`, `dark` or a
bundled id; when it is not a regular file (links are not followed), is over 64
KiB or does not parse; or when `dark` or a `Palette.COLOR_NAMES` color is
missing or invalid. At most
64 files are read. Values are never logged.

## Position and session stores

`ConfigStore` also holds two stores in the same directory. Both read and write
through `SettingsFile`, which applies the settings-file cases above to their
own file: `<name>.invalid`, atomic owner-only writes, read-only directory. A
save whose content is over the file's limit is refused with one WARN and the
last saved file stays, so a load never finds a file over its cap.

| Store | File | Contents | Limits |
|---|---|---|---|
| `PositionStore` | `positions.conf` | Per canonical path ([saved paths](#saved-paths)): top line, caret line and column, forced charset, the timestamp format and zone the user chose, and the column choices (`.columns`: a format id or `none`; `.header`: `1` or `0`), each written only once chosen (`pos.N.*`) | 500 entries, least recently used dropped; 1 MiB |
| `SessionStore` | `qlogg_session.conf` | Per window W from 0: `window.W.active`, `window.W.onTop` (View > Always on Top, when on), `window.W.x`, `.y`, `.width`, `.height` (normal position and client size, each when known, kept from before View > Full Screen; malformed reads as unknown), `.maximized` (when on, or on before full screen); per tab `window.W.tab.N.path` ([saved paths](#saved-paths)), `.name`, `.follow`, `.marks` (`3-7,9`, 0-based), `.comment.K` (0-based line, a space, the text; K from 0 without gaps), `.timeOffset` (nanoseconds, when not 0), `.syncGroup` (from 1, when in a group), `.rotated` (`1` for a rotated set), `.rmarks.K` and `.rcomment.K` (a set's marks and comments per member, below), `.derived.*` (a filter tab, below); `droppedComments`, the comments the save left out at the cap, when not 0 | 32 windows, 256 tabs over all windows, 100,000 mark ranges and 1,000 comments over all tabs; 4 MiB |

`PositionStore.get`, `put` and the setters touch memory under a lock held for
no I/O, so the UI thread calls them; `load` and `save` block.

`ErrorExitMarker` is the file `qlogg_error.flag` in the same directory,
written empty and atomically (`AtomicFiles`) on the UI thread when `UiFailures`
quits, and rewritten as the line `noticeShown` once a launch shows the notice.
Other content reads as not shown. `SettingsFile` does not handle it, so it is
written even after a session or position store disabled saving.

A rotated set's tab keeps no `.marks` or `.comment.K`: `SetSessions` splits its
marks by member, keyed by the CRC32C of the member's first 4 KiB in hex, since
a rotation between sessions renames every member. `.rmarks.K` holds the digest,
a space and the member's ranges in member lines; `.rcomment.K` the digest, the
member line and the text. A restore counts the members' lines before indexing
and adds each key's marks at its member's first line; a key no member has is
dropped, and one notice counts its marks. Both caps count these entries.
`PositionStore` keeps no position for a set, whose line numbers move at every
roll-over; the forced charset and timestamp format stay in the base file's
entry.

A filter tab's entry has its root's `.path`, its `.name` and `.follow`, no
marks, and its definition under `.derived.`: `parent` (`W.N` of the parent's
entry), `text`, the toggles under the `searchOption.*` names, `scope` (first
and end root line, when the search had one) and `column`, the search bar
column it ran with (when set; restored into its `SearchOptions.column`). A malformed `parent` or `scope`, or an empty `text`, leaves
the entry a tab of the root's file, which the root's own entry opens already
([filter tab sessions](document-views.md#filter-tab-sessions)).

A session's marks go into `MutableLineSet`s charged to the `RESULTS` share. A
refusal keeps the earlier marks and shows a notice.
