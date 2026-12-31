# qlogg-app tests

Tests run without a display. Controller tests run over `FakeView` and
`ManualUiDispatcher` with real workers, files and file monitor.

## Test harness

- `ManualUiDispatcher` queues UI submissions until the test drains them on its
  own thread. `runUntil` drains to a condition within a bound and rechecks the
  condition at least every 10 ms, so a condition a worker sets ends the wait
  without a UI task; no test sleeps. `runPending` also runs what workers queue
  while it drains; `runQueued` runs only the tasks queued at the call.
  `holdTimers` holds `timerExec` waits of one delay, or of every delay
  (`EVERY_DELAY`), until the test releases them; `cancelTimer` removes a held
  or queued timer task. `timerExec` off the test
  thread throws, as SWT does, and fails the next drain; draining from another
  thread throws. `confined(type, listener)` records a listener call made off
  the UI thread and the next drain throws it.
- `FakeView` records any `MainView` call other than `setActive` and `setIdle`
  made off the test thread or after its `dispose`, and the teardown throws it,
  so a worker path that touches the view, or a result that reaches a closed
  window, fails the test. Its `notices` lists every notice and `queued` those
  given to `queueNotice`.
- `GatedCharset` holds an open inside `LogDocument.open`, so a test can close a
  window or tab while the open runs.
- `GatedDecodeCharset` (ISO-8859-1 under another name, the test services'
  fallback) holds each decode of a line starting `G` until the test passes it,
  so a copy, save or linear time scan stops at a known row.
- `ControllerFixture` builds an application over `FakeView` and
  `ManualUiDispatcher`.
- `UiThreadCheck` records calls made off the UI thread; `assertConfined` throws
  the first.
- Logging is off (`quiet-logging.properties`). A test that checks a log
  statement attaches a JUL `Handler` to that logger and sets its level.

## Lifecycle tests

| Class | Guards |
|---|---|
| `ShutdownLifecycleTest` | 12 shutdowns at random points during search, quick find, indexing and the watches: no thread survives `Workers.close()`, every file, reservation and activity is returned, each within the document close bound. It polls `Workers.liveThreads()`, since threads end without posting a UI task |
| `CloseLifecycleTest` | 40 rounds of random operations over several windows, drained at random points, then quit: every file closed, no thread left, every reservation and activity counter 0. One case per long operation started right before a tab, window or last-tab close. The seed is named in the failure; `-Dqlogg.closeLifecycle.seed=N` replays it |
| `DocumentOpenerTest` | Open order and `Opening` values, open failures with their reason (regression: an unreadable file or folder showed the path with no reason), each `Source` reporting a failure as requested or not, `openEnded` after a failed last file with the open's `Source` (null path when none opened), Windows device names, and a close during an open, reload or restore leaving nothing delivered or reserved |
| `PathFormTextTest` | The Windows device-name reason for `CON` and `logs\nul.txt` on any host, the wording of each `PathFormException` reason, and a failure without a message |
| `CommandDispatchTest` | Every `CommandId` with no document, on a document and in its filtered view: no exception, no activity left running |
| `BusyWorkTest` | The activity indicator over `BusyWork`: idle after `finished`, a throwing `work` or `finished`, closed workers, a second start |
| `CopyReleaseTest` | Copy, save and selection reads returning the `COPY` charge and the activity on failure and tab close |

## Windows and tabs

| Class | Guards |
|---|---|
| `ApplicationControllerTest` | Opening files into tabs, a burst of opens showing only its last tab (regression: a reload delivered after the burst left its tabs unshown), a launch or handed file that does not open and the unopened names and the error exit queued as notices (regression: a modal dialog with no user action behind it), a command's notice shown at once, Help commands, settings saves on a worker, shutdown order |
| `WindowSetTest` | Several windows over one set: saves refused over a file open in another window, handed files, quit order (the session written before the quit listeners release the instance lock) and per-window session entries, window bounds, `tabs.closeWindowWithLastTab` after a close and a move, closing a window during opens, a theme switch, each Help menu item, and a debug log file failure without a message |
| `HandoffGroupsTest` | `HandoffGroups` over a recorded timer: one request per quiet time, a different `-f` or target window closing the group, `+line:N` and `--rotated` kept per file, the hold one request at a time, a quit during the wait dropping each handoff with a WARN |
| `HandoffGroupingTest` | Handoffs through `WindowSet.receiveHandoff`: six opening in arrival order and selecting once, on the last; a handoff after the quiet time; a target window change splitting the group, both opening in the new target; a quit during the wait opening nothing, with a WARN per handoff |
| `FileNameCaseTest` | A file opened or handed in another case showing its tab with the on-disk path, through the Mac `OsTraits` stub and, on a case-insensitive file system, the host's rule |
| `SaveRetryTest` | A failed session or settings save retrying at 1 s, 2 s and 4 s and landing once the blocking folder goes; no retry timer after quit |
| `SaveBackoffTest` | The retry delay doubling from 1 s to the 60 s cap |
| `AlwaysOnTopTest` | View > Always on Top toggling, saved and restored per window, and disabled on a view that does not support it |
| `TabMoveTest` | A moved tab keeping its document and view state, its time offset and sync; drop placement; refusal into a window showing the file or during a reload; the moved document closing once; a quick find result posted before the move dropped |
| `EmptiedWindowTest` | A move that takes a window's last tab, with `tabs.closeWindowWithLastTab` off and on: the rule in each window a tab left, run after the move returns, skipped when a tab moved back or the move was refused; Move to New Window on the only tab at the source's bounds; the session saved with one window |
| `TabHostTest` | An activity reported before a move ending in its first window |
| `OpenPathAtCaretTest` | Open Path at Caret: relative, absolute and `:line:column` paths, Java frames, the clipboard, each notice, and a newer run dropping an older result |
| `TabCommandsTest` | The tab menu, Close Multiple Tabs, the path commands and Open in Editor (no fallback for a runnable type), dropped files and folders, open from clipboard |
| `TabCloseTest` | The tab shown after a close, positional and with `tabs.closeShowsLastUsed`; multi-tab closes showing no tab on the way |
| `TabDataModelTest` | Background tab states: `NEW_LINES` on growth, reload and truncation; matching growth over new lines; nothing for indexing or a closed tab |
| `TabTipsTest` | Tab tooltips for each state, a sync group and a rotated set |
| `ResultTabsTest` | Result tab text and accessible names: counts, the empty label, the 32-char cut, `&` doubled |
| `FolderSearchTextTest` | The Search in Folder summary, set lines and file statuses in each phase, a failure without a reason included |
| `MultiSearchTextTest` | A Search All Open Files row in each phase, with failure, limit and skipped-line text |
| `HelpControllerTest` | A late Help result dropped after window close; notices for a folder that cannot be created and a failed launch; the busy cursor |
| `LaunchCursorTest` | The busy cursor held until its timer for a taken launch, and not raised for a refused one |
| `CommandStatesTest` | Checked and enabled state of every check, file, format and column command with no document, a document and its filtered view (the same table as the menu bar's GUI test); Minimize and Zoom; item lists; encoding lists delivered on the UI thread |
| `EncodingChoicesTest` | The common-first encoding lists; a decode-only charset left out and read as unsupported |
| `NavigationHistoryTest` | Go Back and Go Forward history: recording, the limit, `clamp`, `takeOver` |
| `NavigationTest` | Which moves are recorded in the history, through the filtered view, a reload and a truncation; command enablement; Reopen Closed Tab |
| `CommandPaletteTest` | Command palette listing, ranking, menu-path matching and disabled commands (regression: with no document, `o` listed the disabled Open in Editor above Open Path at Caret) |
| `MenuTableTest` | Menu tables: the macOS application menu and Window menu, cascades, radio items, a unique mnemonic on every item that takes one |

## Search

| Class | Guards |
|---|---|
| `SearchControllerTest` | Search runs: counts, find next and previous, In selection, generations, syntax errors, cancel of a catastrophic regex, close ending the search and its reservation, focus commands |
| `QuickFindControllerTest` | Quick find while typing, its options, the filtered view, Find taking the selection, agreement with search on U+0085 and a lone CR (regression: quick find compiled without `UNIX_LINES`) |
| `SearchFeaturesTest` | Kept result sets and their charge, option keys, history, add/exclude/replace with the selection, search limits, filter files, Clear Results |
| `RangeAndContextTest` | Context rows and range searches: counts, kept sets, growth, auto-refresh, options remembered, Select Range Around Line |
| `FilteredControllerTest` | Filtered view rows, range mark toggles on a worker with Stop, row-to-line mapping and copy, line numbers, whole-line selection |
| `RangeContextOptionsTest` | The range and context `searchOption.*` keys round-tripping, with malformed values read as defaults |
| `SearchHistoryTest` | History `add`, `trim` and completions |
| `SearchEditsTest` | Replace escaping and add/exclude composition per search mode |
| `FilterPatternsTest` | Predefined filters composed as a regex alternative or quoted terms, and parsed back |
| `SearchViewStateTest` | A finished search's status naming too-long lines and the result limit |
| `SearchErrorsTest` | A failed search's reason: the message on one line, the bundle text for a worker failure or no message (regression: the log message `A search worker failed` showed) |

## Document views

| Class | Guards |
|---|---|
| `DocumentControllerTest` | Navigation, scrolling and go to line before the index flush; copy capped by the `COPY` share; the activity held by indexing and copy; view listeners |
| `LineViewControllerTest` | A scroll during a read ending on the new top; a block the `HIGHLIGHT` share refuses shown without spans |
| `ExportCancelTest` | Tab close and `Esc` canceling a copy or save: reservations returned, no file left; a second copy refused while one runs |
| `WordSelectionTest` | `selectWordAt` |
| `MarkStepperTest` | Next and previous mark in a filter tab, on the UI thread and on a worker, against an oracle; replacement, cancel, and marks added behind a running step |
| `FilterTabTest` | Filter tabs: rows in root lines, growth over two levels, close and truncation of a chain, Locate Source Line, placement, titles and tooltips, marks among rows, command enablement, session save and restore |
| `ControlBoxSelectionTest` | Selection, copy and char counts across a control box and a tab |

## Follow, reload and remembered state

| Class | Guards |
|---|---|
| `FollowControllerTest` | Follow and its release, overscroll engaging follow while lines arrive between scrolls and an upward scroll resetting the count, `-f`, a growing file painting its last rows until the new ones are read, auto-refresh, `follow.keepClosed`, and reopening the tab after truncation, rotation, a retargeted link (POSIX) or delete-then-recreate |
| `ReopenRetryTest` | A failing reopen retrying until the file opens, with one queued notice, a failed reload's notice shown at once, `F5`, `Esc` and tab close during the wait. Regressions: one failed reopen ended following while the status read Following; a rotation gap's first failure logged WARN instead of DEBUG |
| `ReloadTest` | `F5` keeping marks, comments and labels inside the file; a change on disk clearing them |
| `StopLoadingTest` | Stop Loading during a pass showing its notice only after the pass ends, with the count the position field shows, and a completed reload ending it. The stop waits until the growth pass has queued its block on the held CPU pool: a pass stopped earlier ends without the pool and shows the notice at once. Regressions: the notice showed a count up to one publish interval below the final index; it stayed after a reload finished |
| `RotatedSetTest` | `--rotated` sets over real files: tab and window title, notices, Include Rotated Files, roll-over renumbering, files in another case, session marks, a restored set following only when it did, Search in Folder, CSV sets, a reopen opening the file the user opened. Rotations every 400 ms during reload (regression: on Windows the set dropped the active file when every new file started with the same line) |
| `RememberedStateTest` | Two runs over one settings directory: what the session and `qlogg.conf` bring back, `+line:N` over the remembered position, encoding overrides (regression: a decode-only charset was stored and then ignored), Recent Files and Recently Closed, the comment cap notice, relative paths, a file named at a launch that restores the session ending as the active tab whether the session has it or not, the window title naming no restored tab before it (also when it is the restored front tab or does not open) and, for two named files with either or both missing, naming only the final tab. Regressions: a missing first file wrote the restored front tab's title; a File > Open or handoff delivered before the launch's file ended the hold and wrote its own title |
| `StateStoresTest` | Session and position keys round-tripping (time offset, sync group, columns, rotated and filter tabs, Search in Folder fields, window bounds), malformed values as defaults, the 4 MiB session load cap, file-name case rules; mark ranges cut at the line limit (regression: a range to the last long walked every line until the budget refused) |
| `ErrorExitMarkerTest` | The error-exit marker's write, `markShown`, `clear`, and a write that fails; the crash file name a pending marker holds; a marker link into a folder others can write neither read nor written through, and the user's own link read and written through and kept |
| `ColumnFileTest` | `columns.*` keys round-tripping, 256 names per format with the least recently shown dropped, invalid entries skipped on load |
| `ConfigStoreTest` | `qlogg.conf` per-OS defaults (`follow.keepClosed`, `monitor.watchService`, `windows-1252`), view and timestamp settings round-tripping, invalid values falling back, a refused save leaving saving on, a save over 1 MiB refused with the file kept; the user's own link read and saved through and kept; a link into a folder others can write neither read nor saved through, with no `.invalid` copy (regression: the save overwrote the linked file and the copy took it into the folder); a FIFO as `qlogg.conf` refused by the load and the `.invalid` copy within 30 s, the save failing and the FIFO left in place |
| `SettingsLocationTest` | Settings directory choice: `--settings`, the portable markers, the per-user directory per OS, `qlogg.home` |
| `InstallPathsTest` | Paths written relative under a portable or explicit installation and absolute otherwise, through links and `..`; `stale` |
| `SavedPathsTest` | Every path key read back after a portable installation moves; absolute keys from an earlier version rewritten once |
| `WindowGeometryTest` | Window size and position from the command line and settings, clamped to the work area and monitor; no position on Wayland; `fit` |
| `StoreFaultsTest` | A malformed, oversized or unknown-version session loading empty and kept as `.invalid`; an unsupported remembered encoding; a refused save |
| `FailedWritesTest` | One WARN per run of failed session or settings writes, none naming the settings path |

## Marks, highlighting and triggers

| Class | Guards |
|---|---|
| `MarkCommentsTest` | Edit Mark Comment and the marks list following edits and the shown tab, its charge released on close |
| `HighlightControllerTest` | Highlighter file round trip, read and write failures, an import dropped by shutdown |
| `HighlightSelectorTest` | A file-name glob matching; a malformed glob and a first-line selector not matching; a backtracking glob returning within 30 s (regression: the platform matcher froze the UI thread) |
| `HighlightFileTest` | Triggers and rule columns round-tripping through export and `qlogg.conf`; a malformed action; a UTF-8 BOM |
| `FilterFileTest` | Filter imports with a UTF-8 BOM and with a non-ASCII letter in UTF-8 or ISO-8859-1 |
| `TextExporterTest` | Copy and save text and charges, save file modes (POSIX), and a file cut below its snapshot failing the save with no file written |
| `HighlightCompositionTest` | The rules a document composes: set order, the match rule and when it is left out, automatic sets, case folding as the search folded (regression: U+212A showed the match color for `k` without being a result) |
| `HighlightComposerTest` | The same cases on `HighlightComposer` with no document, plus labels |
| `HighlightSetsEditorTest` | The Configure Highlighters model: limits, ordering, invalid rules, import |
| `LabelStateTest` | Color labels: numbering, Next Color Label cycle, `MAX_TEXTS`, the cost formula |
| `ColorSchemesTest` | Contrast floors over every listed scheme ([Highlighting](docs/highlighting.md#color-schemes)), printed under `-Dqlogg.qc.contrast=true`; ids, order and reserved ids |
| `CellRuleTest` | The column-view cell rule at least 3:1 on every scheme's backgrounds |
| `ThemeControllerTest` | `ui.theme`, the system setting and `view.colors` resolving to a palette and `preferDark`; `themeChanged` once per change |
| `SchemeStoreTest` | User scheme files: loading, each bad file skipped with one WARN, the `view.colors` round trip, token key fallback |
| `ColorLabelTest` | Default label colors per scheme; user colors kept |
| `TriggerControllerTest` | Trigger actions on appended lines only, notices, background tab states, batch scanning, and a scan that cannot read |

## View features

| Class | Guards |
|---|---|
| `ViewFeaturesTest` | Search across files, folds and their `FOLDS` charge, copy variants, wrap, save of a selection or the filtered view, first-line selectors with a bounded catastrophic regex, hidden ANSI colors, View > Syntax Colors, the scratchpad |
| `SaveNamesTest` | The save chooser's proposed name (regression: `orders.csv` proposed `orders.csv.tsv`) |
| `LineWrapTest` | Wrap Line: one wrapped line per view, unwrap on a new search, text wrap, `wrapFitted`, reload |
| `FolderSearchControllerTest` | Search in Folder without a window: saved fields, results, early failures, Stop, `RESULTS` bytes returned, kept and pinned sets, step order, the activity indicator, access-denied files (POSIX) |
| `FolderSearchOpenTest` | Search in Folder through a window: opening listed lines in tabs and stepping into a file still opening |
| `OverviewFoldsTest` | Overview bins and clicks against collapsed entries |
| `FoldRulesTextTest` | The Preferences fold rules text round trip and refusal |
| `TransformsTest` | Each scratchpad transform, its error notices and the `MAX_CHARS` cap (regression: 330,000 nested XML tags asked for about 1e11 chars of indentation) |

## Columns

| Class | Guards |
|---|---|
| `ColumnControllerTest` | Column view detection and Toggle Columns, `view.columns.auto`, CLEF and log4j XML records, column searches, auto-refresh, a `RESULTS` refusal |
| `FormatChoiceTest` | View > Columns format items, First Line Is Header (regression: off at the top left the new row 0 above the view), filter tabs and rotated sets |
| `ColumnSizingTest` | Stored layouts: widths, hidden and frozen columns, reset, the 256-name order |
| `CellViewTest` | Record rows and cells: copy commands, Show Record, quick find in a cell, `End` and `Home` to the last and first cell, filter tabs over continuation lines, the top row during a scan |
| `ColumnSearchBarTest` | The search bar's column limit, Save as Filter with a column prefix, column filter tabs across a restore, save names |

## Timestamps

| Class | Guards |
|---|---|
| `TimeControllerTest` | Detection, caret times, offsets, Go to Time (binary and linear search, cancel, filter tabs, progress), remembered formats, the time dialogs' results, close during a read |
| `TimeSpreadTest` | Time spread: mode, sampling triggers and the 2 s growth timer, share refusal, charges returned |
| `TimeSyncGroupsTest` | Time sync: propagation through offsets, waiting for indexing, debounce, cancel, follow, join rules, session restore, Scroll All |
| `TimeTextTest` | Time and difference formatting, offsets, Go to Time targets |

## Command line, keys, text and helpers

| Class | Guards |
|---|---|
| `CommandLineParserTest` | Every option and its conflicts, `+line:N`, `--rotated`, the usage text, unexpanded wildcards on Windows |
| `LaunchTerminalTest` | The `qlogg.terminal` property deciding when set, else the console; a non-empty `CI` variable marking CI |
| `WildcardExpansionTest` | Detecting arguments the Windows launcher expanded, against the measured `-jar` and log-monitor launch script command lines |
| `KeymapTest` | Default keymaps on every platform: no collisions or prefix conflicts, every command labeled and bound, platform-specific keys, the `CONTROL` fold off macOS dropping every repeat, the shortcuts reference, `KeySequencer` |
| `ShortcutOverridesTest` | Binding text round trips, window bindings, overrides and conflicts |
| `ShortcutAddTest` | The Preferences Shortcuts tab's Add and its messages |
| `UiTextTest` | `UiText` constants and bundle entries matching one to one; each pattern formatting |
| `MnemonicsTest` | `Mnemonics.literal` doubling every `&` and writing out bidirectional controls, round-tripping through `Mnemonics.plain` and `WindowTitles.plain` |
| `WindowTitlesTest` | `WindowTitles.plain` and every `CommandId.title` |
| `PseudoBundleTest` | The `en-XA` bundle: every value bracketed, at least 30% longer, format specifiers, mnemonic and ellipsis kept; outside the main classes |
| `AboutInfoTest` | The About OS line |
| `UserGuidePageTest` | The rendered guide: in-page anchors, the policy meta, `data:` images, the embedded guide on Linux only in per-user mode, and on no system without the browser's data folder |
| `RecentLogTest` | The recent-log buffer's capacity and line cut; `linesSince` after the buffer drops lines |
| `EventLoopWatchdogTest` | A stall reported with the UI thread's stack, then the recovery; a stall before `windowOpened` reported as a startup stall and one after it not; `LOGGING` writing a startup stall and a native dialog's own at INFO, and a later one at WARN, a QLogg task blocking inside a dialog included |
| `BusyCounterTest` | Overlapping operations holding the indicator; calls from a worker applied on the UI thread |
| `UiUpdateQueueTest` | Coalesced posts, the flush timer, `close` |
| `NoticeQueueTest` | Order, 8 s each, repeats, the bound, `showNow` and the notice it puts back, `end`, `clear`, a move to another line |
| `ManualUiDispatcherTest` | The harness dispatcher itself |
| `PositionTextTest` | Caret, selection and time-difference status text |
| `StatusTextTest` | Status bar size, tip, encoding and notes |

## Pseudo locale

The test class path carries a pseudo locale, `en-XA` (XA is a private-use ISO
3166 region code), that no jar ships. `messages_en_XA` translates each value of
`messages.properties` through `PseudoLocale.translate` as it is read: ASCII
letters accented, `java.util.Formatter` specifiers and `&` plus its character
copied unchanged, 40% padding, the whole in brackets, a trailing ellipsis after
the closing bracket. The ui-swt `PseudoLocaleSurfaceTest` reads the windows in
it. To look at it by hand on Linux, from the repository root:

```sh
./mvnw test-compile dependency:build-classpath -pl qlogg-launcher -am -Dmdep.outputFile=target/classpath.txt
java -Duser.language=en -Duser.country=XA \
  -cp "qlogg-launcher/target/classes:$(cat qlogg-launcher/target/classpath.txt):qlogg-app/target/test-classes" \
  io.github.ajdailey.qlogg.launcher.Main
```

## Single instance

| Class | Guards |
|---|---|
| `HandoffTest` | Client and server in one JVM over loopback: what a handoff carries, token checks, stale and missing endpoints (the 2 s wait) and the endpoint `HandoffFailedException` names, concurrent launches up to `MAX_CONNECTIONS`, held launches, one retry of an exchange dropped before `END` taken once and none after `END`, close, the `rw-------` endpoint, a killed child JVM (`ClaimMain`) releasing the lock |
| `EndpointFileTest` | Endpoint file checks: owner-only permissions, links, directories, other owners, a missing endpoint, a FIFO swapped in before the open refused within 30 s (regression: a plain open blocked until a writer came); Windows ACL entries (skipped where group names are localized) |
| `HandoffLimitsTest` | A raw `Socket` peer breaking each server limit (`MAX_LINE`, non-ASCII, `MAX_REQUEST`, `MAX_OPEN`, a malformed `FOLLOW`), then a launch served; a peer that has not proved the token taking no slot; with every unproven place taken, a launch taking the oldest unproven peer's place, while an authenticated peer waiting for a slot keeps its own and is taken when a slot comes free; a request without `END` not taken. The closed connection is the refusal, not the 20 s deadline. A peer stalled 6 s after `PROOF` is still taken (regression: a paged-out launch broke the exchange at a 5 s bound) |
| `RefusalLogTest` | One WARN a minute for failed proofs and closed connections, the next one counting each kind between |
| `ConnectionLimitsTest` | A new connection taking the place of the oldest unproven one once its grace has passed, never of a proven one; the closed one freeing nothing; the wait while every place is proven; a freed place, `stop` or an interrupt ending a wait |
| `HandoffBurstTest` | 100 launches started before the server all taken; an interrupt ending a read at once, its flag kept |
| `AcceptRetryTest` | A handoff taken after three failed accepts (regression: one failure ended the listener); `close`, `stop` and an interrupt ending the pause |
| `InstanceServerInterruptTest` | An interrupt ending the accept loop and refusing a held handoff, with the flag still set |
| `HeldLockTest` | Closing one of two `InstanceServer`s leaving the other's lock file rejected by `SafePaths.logPath` |
| `SessionLockTest` | `SessionLock` held by a child JVM (`SessionLockMain`) refused here until the child ends, and refused to a child while held here; a second acquire in the JVM null until close, a second close harmless; the lock file rejected by `SafePaths.logPath`; a missing per-user directory created, a missing explicit one failing |
