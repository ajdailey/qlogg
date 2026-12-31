# Settings

The settings directory, `qlogg.conf`, the color scheme files and the position
and session stores in `app.config` of [qlogg-app](../README.md). The directory
modes and files are in the user guide's
[Settings folder](../../docs/user-guide.md#settings-folder); the
settings saves are in [Windows and tabs](windows-and-tabs.md#settings-saves).

## Settings directory

`SettingsLocation.resolve` picks the settings directory:

| Mode | When | Directory |
|---|---|---|
| `EXPLICIT` | `--settings` is given | Its value |
| `PORTABLE` | `<qlogg.home>` holds `portable.txt` (`PORTABLE_MARKER`) or `qlogg.conf` (`SETTINGS_FILE`) as a regular file | `<qlogg.home>` |
| `PORTABLE` | Linux only: neither, but `OsTraits.launcherDirectory` (`<qlogg.home>/bin`, beside the `bin/qlogg` script) holds either | `<qlogg.home>/bin` |
| `PER_USER` | Otherwise | `OsTraits.userSettings` |

A `qlogg.home`, `XDG_CONFIG_HOME` or `APPDATA` value that is not an absolute
path is ignored (`EnvPaths.absolute`). The SWT natives are never in the settings
directory ([Natives](../../qlogg-bootstrap/README.md#natives)).

## Saved paths

`ConfigStore`, `SessionStore` and `PositionStore` pass every file and folder
path through `InstallPaths`. Its base is the installation directory,
`qlogg.home`, also when the settings directory is `<qlogg.home>/bin`; a run
without `qlogg.home` (tests, an IDE) uses the settings directory.

| Mode | Write |
|---|---|
| Explicit, portable | A path that is the base or under it, by its name as given or its real path: relative to it, `/`-separated, `.` for the base. Any other path: as given |
| Per-user | As given |

`read` resolves a value without a root against the base's real path, never the
working directory.

Only the base is read from the disk, once. `write` compares the text of a stored
path and must not resolve it: every stored path passes before the first window
and at each save, and a path on a network share that hangs would stop both. A
file opened through a link from outside into the installation stays absolute.
The keys are `recent.N`, `closed.N`,
`favorite.N`, `open.directory`, `save.directory` and `folderSearch.folder` in
`qlogg.conf`,
`window.W.tab.N.path` in `qlogg_session.conf` and `pos.N.path` in
`positions.conf`. `Preferences`, `Session` and `PositionStore` hold resolved
absolute paths, so a relative and an absolute entry for one file match.

In explicit and portable mode, a load that finds a path key written differently
from what `InstallPaths.write` gives (an absolute path under the base) marks
the store changed. `ConfigStore.pathsStale` makes the first save of `WindowSet`
write `qlogg.conf`, which rewrites the stale keys; `PositionStore` marks
itself changed, so its first save rewrites the file. Per-user mode and a
read-only directory rewrite nothing.

## Settings file

`ConfigStore` loads and saves `Preferences`, an immutable record, in
`qlogg.conf`. Both operations block and take a lock, so callers run them off
the UI thread; the launcher loads before the Display exists.

| Case | Result |
|---|---|
| File missing, or empty | Defaults, no warning |
| Unreadable, not a regular file (a FIFO is refused without blocking), over 1 MiB, unparsable, or another `version` | Malformed: defaults, one WARN; the first save copies the file to `qlogg.conf.invalid`, read through `SettingsLinks.open`, then replaces it |
| Encoding | Read through `PropertiesFiles`: a leading UTF-8 BOM dropped, UTF-8 unless a sequence is malformed, then ISO-8859-1 |
| A value that does not parse (`ui.theme=purple`) | That setting's default, one WARN; the file is not malformed |
| Directory read-only at load or at a failed save | Saving disabled, one WARN |
| A save whose content is over 1 MiB | Refused: `write` returns `REFUSED`, one WARN; the file stays |
| A save fails in a writable directory | `write` returns `FAILED`; one WARN per run of failures, then DEBUG. `WindowSet` retries `qlogg.conf` and `qlogg_session.conf` ([settings saves](windows-and-tabs.md#settings-saves)) |
| `qlogg.conf` is a symbolic link, or another account can change the settings folder | [Links and folder access](#links-and-folder-access) |
| `PER_USER` directory missing at save | Created owner-only through `SafePaths.settingsDirectory` |

### Links and folder access

When `qlogg.conf` is a symbolic link:

- `SettingsLinks.resolve` follows it when the user owns each link and no other
  account owns or can write the folder holding each link or the final file
  (`FolderTrust`). The file it names is then read (`SettingsLinks.open`, which
  refuses a link swapped in at the resolved path) and replaced
  (`AtomicFiles.writeReplacingLink`), and the link stays.
- Otherwise the read is malformed and the save returns `FAILED`, with nothing
  written.
- A secret (`instance.endpoint`) replaces the link instead.

The launcher's `SettingsFolderCheck` checks the folder:

| Another account | Mode | Result |
|---|---|---|
| Owns or can write the settings folder | Per-user | Exit 1 with `qlogg: <reason>`, and the reason in a message box when not started from a terminal, unless `CI` is set (`LaunchTerminal`) |
| Owns or can write the settings folder | Portable, `--settings` | One WARN, then `SafePaths.acceptUntrusted` |
| Can rename or replace a folder or link above it | Every mode, per-user included | One WARN naming the first refused parent from the root, then `SafePaths.acceptUntrusted`; a missing per-user folder is created ([parent folders](../../qlogg-core/docs/files-and-text.md#settings-parent-folders)) |

- `acceptUntrusted` exempts that folder and every folder under it, which
  inherit its access (a Windows ACL in particular). Outside that tree, every
  subfolder QLogg writes into (`cache/`, `logs/`) is checked as
  `settingsDirectory` creates or opens it.
- `SettingsLinks` does not consult the exemption, so a link in the tree is
  still refused.
- A folder group-writable by a group named like the user passes both checks.
- On Windows the accounts core `AclTrust` trusts, `SYSTEM` and `Administrators`
  on a default profile, do not count as another account for a folder or a link.
- When the user name or, on Windows, `USERPROFILE` does not resolve, one WARN
  shows at launch (`FolderTrust.userLookupFailure`); the checks then skip the
  owner and keep the write check.

### Saving and lists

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
| `search.history.N` | `qlogg.conf` | Every search records its text, which is selected log text after Add Selection to Search, Exclude Selection from Search or Replace Search with Selection | Search > Clear Search History, Edit Search History |
| `window.W.tab.N.comment.K` | `qlogg_session.conf` | A keyword trigger's comment template with `{regex}{replacement}` expands the appended line's text (up to 1,024 chars); `MarkComments` keeps the first 200 | Unmarking the line or closing its tab |

### Preferences parts

| Part | Keys | Read and written by |
|---|---|---|
| `Preferences` fields | `ui.theme`, `search.*`, `quickFind.*`, `view.splitPercent`, `view.overview`, `follow.*`, `filter.*` | `ConfigStore`, `FilterFile` for `filter.*` |
| `HighlightSettings` | `highlight.*`, `label.*`, `matchHighlight.*` | `HighlightFile` |
| `ViewOptions` | `view.wrapOnOpen`, `view.showWhitespace`, `view.hideAnsi`, `view.syntaxColors`, `fold.*`, `highlight.selector.*`, `view.timeSpread`, `view.colors`, `view.columns.auto`, `columns.*` (`ColumnSettings`) | `ViewFile`, `ColumnFile` for `columns.*` |
| `TimeSettings` | `time.*`. An unknown zone reads as the system zone; a format that does not compile, or repeats a name, is dropped | `TimeFile` |
| `Options` | `font.*`, `recent.count`, `monitor.*`, `encoding.default`, `session.loadLast`, `shortcut.*`, `favorite.N`, `log.file`, `tabs.*` | `OptionsFile` |
| `UiState` | `window.*`, `searchOption.*`, `view.lineNumbers`, `view.filteredLineNumbers`, `open.directory`, `save.directory`, `recent.N`, `closed.N`, `closed.N.rotated`, `dialog.*`, `folderSearch.*` | `OptionsFile` |

### Column layouts

`ColumnSettings` holds, per column format id (`csv`, `tsv`, `clf`, `clef`,
`log4j-xml`, `time`), the stored width and visibility of each column by name
and the frozen cell count; files of one format share it, so CSV files with the
same header names share widths ([layout](column-view.md#layout)).

- `n` counts from 0 for the most recently shown name. A format keeps at most
  256 names (`ColumnSettings.MAX_NAMES`); a new name pushes out the least
  recently shown, and a tab that shows a format moves its names first.
- `.width` is 3 to 4096 grid columns, the gap included; absent, the column fits
  the first rows read. `.hidden` is `true` or `false`; absent, the format's
  default.
- An invalid width, `.hidden` or `.frozen` reads as absent with one WARN naming
  the key.

`FoldRulesText.parse` checks the Preferences Folding tab's text. Blank lines are
dropped and other lines kept as typed. Every pattern must compile; at most 64
continuation patterns and at least one pattern in all are allowed.

### Keys

| Key | Values | Default | Set from |
|---|---|---|---|
| `ui.theme` | `light`, `dark`, `system` | `light` | View > Theme |
| `search.historySize` | 1 to 1000 | 50 | Search > Edit Search History; Tools > Preferences, General |
| `search.history.N` | Search text, most recent first | none | Each search; Search > Clear Search History, which also cleans `qlogg.conf.invalid` (`ConfigStore.forgetHistory`) and shows a notice when a search may be left |
| `search.maxResults` | 0 (no limit) or the match count that stops a search; read at startup | 0 | Tools > Preferences, Advanced |
| `search.runOnAdd` | `true`, `false` | `true` | Search > Search Options > Search After Add, Exclude or Replace; Tools > Preferences, General |
| `filter.N.name`, `filter.N.pattern`, `filter.N.regex` | A predefined filter | none | Tools > Predefined Filters, Save as Filter |
| `quickFind.incremental`, `quickFind.regex` | `true`, `false` | `true`, `false` | The quick find bar; Tools > Preferences, General |
| `view.splitPercent` | 10 to 90: the main view's share of the split | 70 | View > Filtered View > Save Splitter Position |
| `view.overview` | `true`, `false` | `true` | View > Overview Bar |
| `view.timeSpread` | `off`, `activity`, `pauses` | `off` | View > Timestamps > Time Spread |
| `view.colors` | `follow`, `light`, `dark`, a bundled or user scheme id ([palette and theme](highlighting.md#palette-and-theme)); an id that names no scheme follows the theme and stays saved | `follow` | Tools > Preferences, View |
| `follow.onLoad` | `true`, `false`: every file opens following | `false` | View > Follow New Files; Tools > Preferences, General |
| `follow.onOverscroll` | `true`, `false`: scrolling down past the last line engages follow | `true` | View > Follow on Overscroll; Tools > Preferences, General |
| `follow.keepClosed` | `true`, `false`: files opened or reloaded afterwards stay open only for each read | `true` on Windows, `false` elsewhere | Tools > Preferences, Advanced |
| `highlight.set.N.*`, `highlight.active.N` | Highlighter sets and the active set ids | none | Highlighters menu and Configure Highlighters |
| `label.N.name`, `.fore`, `.back`, `.cycle` | Color label N, 0 to 8 | 9 labels, all in the cycle | Configure Highlighters, Color Labels tab |
| `matchHighlight.enabled`, `.color`, `.variance` | Match highlight; an empty color is the palette's | `true`, palette, 0 | Highlighters > Highlight Search Matches; Configure Highlighters |
| `view.wrapOnOpen` | `true`, `false`: files open with text wrap on | `false` | View > Wrap New Files |
| `view.showWhitespace` | `true`, `false` | `false` | View > Show Whitespace |
| `view.hideAnsi` | `true`, `false`: ANSI color sequences are removed for display, copy and search | `false` | View > Hide ANSI Colors |
| `view.syntaxColors` | `true`, `false`: log structure is colored in both views of every file ([syntax colors](highlighting.md#syntax-colors-and-highlighters)) | `true` | View > Syntax Colors |
| `view.columns.auto` | `true`, `false`: a file whose column format is detected opens in column view ([columns](column-view.md)) | `true` | Tools > Preferences, View |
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
| `tabs.closeWindowWithLastTab` | `true`, `false`: closing the last tab, Close All, or moving the last tab to another window closes the window; the last window quits | `false` | Tools > Preferences, General |
| `tabs.closeShowsLastUsed` | `true`, `false`: closing the shown tab shows the most recently shown open tab, else the one after it | `false` | Tools > Preferences, General |
| `shortcut.<COMMAND>.count`, `.N` | Key bindings that replace a command's defaults: `window` or `view`, then the keys | none | Tools > Preferences, Shortcuts |
| `window.x`, `.y`, `.width`, `.height`, `.maximized`, `.split` | Normal bounds, maximized state and split of the window used last (see below) | none | Window close and quit |
| `log.file` | `true`, `false`: the log also goes to a file in `logs/` ([recent log lines](help-and-logs.md#recent-log-lines)) | `false` | Help > Debug Log File |
| `searchOption.*` | The search toggles, range end and context counts a new tab starts with | regex, match case | The search toggles |
| `view.lineNumbers`, `view.filteredLineNumbers` | Line numbers in a new tab's views | `true` | View > Line Numbers, Line Numbers in Filtered View |
| `open.directory` | Where File > Open starts with no file shown ([saved paths](#saved-paths)) | none | File > Open |
| `save.directory` | Where save, import and export dialogs start ([saved paths](#saved-paths)); without it, the shown file's folder | none | Choosing a file in one |
| `dialog.<name>.width`, `.height` | A dialog's or tool window's last size, clamped to the monitor's work area when it opens | none | Closing the dialog |
| `folderSearch.folder`, `.names`, `.recursive`, `.exclude` | Search in Folder's folder ([saved paths](#saved-paths)), name globs, Include subfolders, exclude globs; each text at most 4,096 chars | none, `*.log*`, `false`, none | Each folder search |
| `time.zone` | Zone id of local times in files without a zone chosen | system zone | `qlogg.conf` |
| `time.displayZone` | Zone id times show in | system zone | `qlogg.conf` |
| `time.format.N.name`, `.locate`, `.pattern` | A user timestamp format: a name, a regex whose group `ts` holds the time, a `DateTimeFormatter` pattern; at most 32 | none | View > Timestamps > Edit Formats |

`window.*` holds the bounds before View > Full Screen when it is on. They size
Window > New Window, and the first window when the session holds none;
`--window-*` options win for that run. A window placed by `--window-*`, and
every window of a `-m` process or one without the session lock, writes none
(`PlacementMemory`).

`log.file` writes `logs/qlogg.log`, or `logs/qlogg-<pid>.log` in a process
that is not the running instance; the running instance deletes those older
than 7 days when it starts with the log on (`FileLog` in `qlogg-launcher`).

## Color scheme files

`SchemeStore.load` reads `<id>.properties` files in the `colors` folder of the
settings directory; the launcher calls it before the Display exists. A folder
that `SafePaths.settingsDirectory` refuses, or a symbolic link named `colors`,
is not read, with one WARN. The schemes
follow Light, Dark and the bundled ones in `ColorSchemes.all()`, in file name
order.

| Key | Value |
|---|---|
| `dark` | `true` or `false`: the palette's side, which picks the default color label variants |
| `name` | The name in Tools > Preferences; blank, or holding a control character, shows the id; cut at 64 chars |
| Each `Palette.COLOR_NAMES` entry | `#rrggbb` |
| `token.<kind>`, optional | `#rrggbb`: a `TokenKind`'s color, the kind in lowercase (`TokenColors.key`). A missing or invalid key takes `Palette.LIGHT`'s or `Palette.DARK`'s color by `dark`; an invalid one logs one WARN naming the key |

Other keys are ignored. `load` skips a file with one WARN naming it when:

- its id is not 1 to 64 letters, digits, `-` and `_`, or is reserved
  (`follow`, `light`, `dark` or a bundled id);
- it is not a regular file (links are not followed), is over 64 KiB or does not
  parse;
- `dark` or a `Palette.COLOR_NAMES` color is missing or invalid.

At most 64 files are read, in name order. Values are never logged.

## Position and session stores

`ConfigStore` also holds two stores in the same directory. Both read and write
through `SettingsFile`, which applies the settings-file cases above to their
own file: `<name>.invalid`, atomic owner-only writes, read-only directory. A
save whose content is over the file's limit is refused with one WARN and the
last saved file stays.

| Store | File | Limits |
|---|---|---|
| `PositionStore` | `positions.conf` | 500 entries, least recently used dropped; 1 MiB |
| `SessionStore` | `qlogg_session.conf` | 32 windows, 256 tabs over all windows, 100,000 mark ranges and 1,000 comments over all tabs; 4 MiB |

`SessionLock` decides which instance restores and writes `qlogg_session.conf`
([session lock](single-instance.md#session-lock)).

`PositionStore` keeps, per canonical path ([saved paths](#saved-paths)), the
top line, caret line and column, forced charset, the timestamp format and zone
the user chose, and the column choices (`.columns`: a format id or `none`;
`.header`: `1` or `0`), each written only once chosen (`pos.N.*`). Where file
names ignore case, a path with no entry in its own spelling uses the most
recently used entry in another case. `get`, `put` and the setters touch memory
under a lock held for no I/O, so the UI thread calls them; `load` and `save`
block.

`SessionStore` writes, per window W from 0:

| Key | Value |
|---|---|
| `window.W.active` | The shown tab |
| `window.W.onTop` | View > Always on Top, when on |
| `window.W.x`, `.y`, `.width`, `.height` | Normal position and client size, each when known, kept from before View > Full Screen |
| `window.W.maximized` | When on, or on before full screen |
| `window.W.tab.N.path` | The file ([saved paths](#saved-paths)) |
| `window.W.tab.N.name`, `.follow` | Tab name and follow state |
| `window.W.tab.N.marks` | Mark ranges, `3-7,9`, 0-based |
| `window.W.tab.N.comment.K` | 0-based line, a space, the text; K from 0 without gaps |
| `window.W.tab.N.timeOffset` | Nanoseconds, when not 0 |
| `window.W.tab.N.syncGroup` | Time sync group from 1, when in one |
| `window.W.tab.N.rotated` | `1` for a rotated set |
| `window.W.tab.N.rmarks.K`, `.rcomment.K` | A rotated set's marks and comments per member (below) |
| `window.W.tab.N.derived.*` | A filter tab's definition (below) |
| `droppedComments` | Comments the save left out at the cap, when not 0 |

A session's marks go into `MutableLineSet`s charged to the `RESULTS` share. A
refusal keeps the earlier marks and shows a notice.

A rotated set's tab keeps no `.marks` or `.comment.K`: `SetSessions` splits its
marks by member, keyed by the CRC32C of the member's first 4 KiB in hex,
because a rotation between sessions renames every member. `.rmarks.K` holds the
digest, a space and the member's ranges in member lines; `.rcomment.K` the
digest, the member line and the text. A restore counts the members' lines
before indexing and adds each key's marks at its member's first line; a key no
member has is dropped, and one notice counts its marks. `PositionStore` keeps
no position for a set, whose line numbers move at every roll-over; the forced
charset and timestamp format stay in the base file's entry.

A filter tab's entry has its root's `.path`, its `.name` and `.follow`, no
marks, and its definition under `.derived.`: `parent` (`W.N` of the parent's
entry), `text`, the toggles under the `searchOption.*` names, `scope` (first
and end root line, when the search had one) and `column`, the search bar column
it ran with (when set). Restore is in [Filter tab
sessions](filter-tabs.md#filter-tab-sessions).

`ErrorExitMarker` is the file `qlogg_error.flag` in the same directory, written
through `AtomicFiles` on the UI thread when `UiFailures` quits, holding the
name of the crash file it wrote in `logs/` (`crashFile`), or empty when that
write failed, and rewritten as the line `noticeShown` once a launch shows the
notice. The launcher takes the content as a crash file only when it has a crash
file's name. `SettingsFile` does not handle it, so it is written even after a
session or position store disabled saving.
