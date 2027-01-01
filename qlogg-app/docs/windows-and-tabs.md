# Windows and tabs

The window and tab controllers in `app.controller` of
[qlogg-app](../README.md): `ApplicationController`, `WindowSet`,
`DocumentOpener`, `HandoffGroups`, `RememberedState`, `PathCommands`,
`CommandStates` and `EncodingChoices`.

## Windows

`ApplicationController` is one main window. It runs window commands and owns
the tabs: one `DocumentController` per open file in tab order (`documents()`)
and the shown one (`activeDocument()`). Each window holds a `DocumentOpener`
and a `HelpController` ([Help, logs and scratchpad](help-and-logs.md)).

`QuickFindController`, `ViewFeatures`, `TimeFeatures`, `RecentFiles` and
`FolderSearchController` each take a host interface with only the calls they
make (`QuickFindHost`, `ViewFeaturesHost`, `TimeFeaturesHost`,
`RecentFilesHost`, `FolderSearchHost`), which `ApplicationController`
implements. A helper does not call `ApplicationController.windowSet()`
(ArchUnit); it reads every window's tabs through `allDocuments()` and the
shared services through `services()`.

`WindowSet` holds the windows and what they share: the settings and their
saves, the theme, the key bindings, the file monitor, the document services,
the recent log lines and the debug log file.

New Window (`WindowSet.newWindow`) opens an empty window through the set's
`Factory`. `windowActivated` records the window the user activated last.

### Handed launches

`WindowSet.receiveHandoff` takes each handed launch and each file macOS opens
in a running instance (`AppMenu`). `HandoffGroups` collects them until
`QUIET_MILLIS` (200 ms) pass with no new one and opens them as one request,
their files in arrival order, so the request selects only the last arrival's
last file.

- A launch whose `-f` or target window (`WindowSet.target` at arrival) differs
  from the group's closes the group; each group opens in the window that is the
  target when it opens.
- `+line:N` and `--rotated` stay with their file.
- While a modal dialog shows, a closed request waits in the hold `Gui` sets
  ([`ModalShells.whenClear`](../../qlogg-ui-swt/docs/dialogs.md#modal-shells)),
  and the requests then open one at a time in arrival order.
- A quit drops the launches still grouping or held with one WARN each, though
  each client got `OK`.

`WindowSet.openHandoff` opens a request in the target window and raises it
(`MainView.toFront`). A handed file that a tab in any window already shows,
compared by the opened document's path, is closed again and that tab is shown
instead, at its `+line:N` and following with `-f`; its window is raised
(`WindowSet.holderOf`). File > Open and the command line check their own window
only.

## Opening files

`DocumentOpener` runs the open, paste, reload and session restore workers and
delivers each opened document to its window on the UI thread. After the window
closes (`detachAll`), a document whose open ends later is closed by its worker
or by `closeUnclaimed`, never delivered.

`open(files, follow)` runs `LogDocument.open` for each file in the order given,
one after another ([files that do not answer](#files-that-do-not-answer)). Each file opens a tab after the
others, and the last one ends shown, at its `+line:N`. A delivered tab is shown
only when the window shows none or it is the last file of the request, so a
burst of opens builds the views at most twice; when the last file fails, the
last one delivered is shown. File > Open and `openDropped` (files dropped on
the window) use the same path; `openDropped` skips folders on the worker and
then shows the notice "Folders are not opened".

- A file already open shows its tab.
- `LogDocument.path()` is the path as given, with symbolic links kept. It keys
  the tab title, the open-file check, the handoff, the recent list, favorites,
  the session and the `PositionStore`, so a retargeted link reopens under its
  own name.
- Where names ignore case (`ConfigStore.pathCase()`, Windows and macOS), every
  open, reload and restore first passes the path through `PathCase.onDisk`:
  each name takes its directory entry's spelling, so `APP.LOG` opens as
  `app.log` and finds the tab of `app.log`.
- Stored paths match apart from case there (`PathCase.same`): the
  `PositionStore`, Recent Files, Recently Closed, a session's filter tabs and
  Search in Folder results.
- Indexing and the `FileMonitor` watch start with the tab. `follow` (`-f`) or
  `follow.onLoad` start it following. Otherwise, without `+line:N`, the
  `PositionStore` entry restores the caret and the top line once indexing
  reaches them.
- The worker opens the file with the entry's forced charset, if any. A
  remembered charset name this runtime does not support logs a WARN naming it,
  and the encoding is detected.
- Each file goes first in the recent list.
- A failure is logged at WARN as the shown text followed by the full path, and
  shown as `Cannot open <name>: <reason>` (`OpenFailure`): in an error dialog
  for a command in the window (File > Open, a recent file, a drop, Open Path at
  Caret, Search in Folder), in a status bar notice for the command line, a
  handoff and a session restore (`DocumentOpener.Source`).
- `SafePaths` rejects a path by its text with `PathFormException`, before any
  check on disk, since a Windows device name also reads as missing.
  `PathFormText` maps its reason (empty, NUL character, Windows device, not
  valid) to the wording that open, Open Path at Caret, folder search, save, and
  filter and highlighter import and export show. A denied, missing or folder
  path gets a fixed reason too, because `AccessDeniedException` and
  `NoSuchFileException` carry only the path.

### Files that do not answer

A file on a network share that hangs blocks its system call, which Java cannot
end. Core `OpenTurns` gives each file of an open or a restore a `qlogg-index-` worker
of its own and waits for it before it starts the next:

- The first file without an answer is waited for 5 s, each later one 250 ms.
  Then the next file opens. The status bar names the files still waited for
  whenever no notice shows (`NoticeQueue.rest`).
- A file the user opened is saved with the session while it is waited for.
- Every file dialog waits up to 1 s for its start folder and for the folder the
  system remembers (`StartFolder`), because it reads both on the UI thread. A
  start folder without an answer gives way to the home folder, with a notice in
  the window that asks. A remembered one is forgotten before the dialog opens
  (core `DialogMemory`; macOS goes there whatever folder a dialog is given).
  Save, import and export dialogs start in the last such dialog's folder
  (`save.directory`), else the shown file's. A folder that is gone gives the home
  folder. On Windows the folder dialog of Search in Folder can still go to the
  one Windows remembers.
- A file dialog that another dialog keeps away meanwhile does not open, and a
  notice says so (`ApplicationController.tellDropped`).
- A late file takes its place in the order of its open (`OpenOrder`). It is shown
  in a window without a tab, or when it is the only file of an open and the tab
  shown at the start of that open still is. A late file of a session, its filter
  tabs and one that another window shows never take the focus.
- When the user opens a file of the session again meanwhile, the session's
  document takes over that tab when the entry holds marks, a time offset or a
  sync group (`DocumentOpener.adopt`): marks and comments of both are kept, and
  the entry stays saved until then. Line, follow and focus stay the user's.
- Stop (`Esc`) gives up the files the notice named when no operation runs in the
  shown tab (`DocumentOpener.giveUpWaiting`): a late answer is closed, and a
  session entry leaves the session. In a window without a tab, `MainWindow`
  passes the key on.
- An unchecked exception reports the file as not opened and goes on to the
  worker's handler.
- Past 128 unanswered files over all windows, a session's further files are not
  started and keep their entries where nothing has answered (`SilentFolders`).
- At most 200 opens run at once (`OpenSlots`). Past that a file waits for a
  place, and fails or keeps its entry when 200 files do not answer. The JDK
  backs blocked virtual threads with at most 256 platform threads, and with all
  of them blocked the program stops.
- `Workers` owns these threads. The quit waits for them within its bound.

No code before the first window, on the UI thread or in a save may read a stored
file path from the disk, its real path included.

### Clipboard text

`openClipboard` (File > Open from Clipboard, `Ctrl+V` in a log view) reads the
clipboard's text on the UI thread. `LogDocument.ofText` then encodes it as
UTF-8 on a `qlogg-index-` worker, charged to the `PASTED` share and capped at
`MAX_PASTED_BYTES` (16 MiB); an empty clipboard or a refusal shows a notice.
The tab is named `Clipboard N`. A pasted document has no path: it is never
watched, followed or reloaded, and the path commands show a notice instead.

### Session restore

`restoreSession` opens a `Session`'s tabs in order with their names, follow
state, marks and mark comments, then shows its active tab, unless the user chose
another one meanwhile, and makes this instance the session's owner.
`openAtLaunch` during a restore holds the command-line files until
`restoreFinished`, then opens them, so the
last one that opens is the active tab and a restored file keeps its tab and
session marks. Marks and comments are added before indexing starts, as a reload
adds them.

Only the owner writes the tab list. The launcher then sets the owner
(`setSessionOwner`): an instance without `-m` that restores the session. A
start that skips the restore after an internal error is the owner too, unless
it could not copy the session it skipped.

`WindowTitle` writes the window title for the shown tab, and again when that
tab's own title changes: a set that takes in a rotation without a reopen counts
one more file. While `openAtLaunch` holds files, and until their open ends, it
skips the writes, so the title names no tab before the launch's final one. Only
the `LAUNCH` open (`DocumentOpener.Source`) ends the hold, whether its last file
opens or fails; a File > Open, drop, paste or handoff that ends first does not.

A save writes each entry whose file has not opened yet as it was, in its place
among the open tabs (`UnrestoredTabs`), with the filter tabs that wait for it. A
quit or an error exit during the restore, or with a file that never answers,
therefore loses no tab and no mark. A window with such an entry does not close
with its last tab. An entry leaves the session when its folder answers and holds
other files but not this one; an empty folder can be a drive that is not mounted. One that fails to open for another reason stays, with a message
at each start. When the user opens the file, the open carries the entry
(`OpenListener.keptEntry`, `Opening.entry`) and the tab takes everything in it. File > Forget Unreachable Files
removes the others after a question. The end of the restore schedules a save.

Each window's normal bounds and maximized state are saved per window with its
tabs. The launcher opens the first window at its session bounds, else at the
`qlogg.conf` geometry, with `--window-*` options winning, and each further
session window through `WindowSet.openWindow(WindowState)`, which hands the
bounds to the `Factory`. Window > New Window and a tab moved to a new window
take the `qlogg.conf` size. A tab dragged out places its window at the drop
point; otherwise the window system chooses the position.

`AlwaysOnTop` holds a window's View > Always on Top flag; `restoreSession`
restores it and the session saves it per window. Where
`MainView.onTopSupported` is false the item is disabled. A new window,
including one a tab moves to, starts with it off.

View > Full Screen runs `MainView.setFullScreen(!fullScreen())` on the window's
view. Nothing saves it, and `windowBounds` and `windowMaximized` keep the state
before full screen, so `window.*` and `window.W.*` save the normal bounds.

## Tabs

`activate`, `moveDocument`, `closeDocument(document)` and `closeAll` change the
tabs. `WindowTabs` holds the order, the place of a new tab and the Rename Tab
names. Listeners get `documentOpened` (with the tab's index), `documentClosed`,
`activeDocumentChanged`, `documentReplaced` and `tabRenamed`.

- A file tab opens after the last tab. A filter tab opens right of its parent,
  after the parent's filter tabs at every depth in that window, or last when
  the parent is in another window.
- Closing the shown tab shows the one after it, else the one before. With
  `tabs.closeShowsLastUsed` on, `TabUse` shows the open tab shown most recently
  instead.
- `closeAll`, `closeOthers` and `closeSide` close the shown tab last, so no
  other tab is shown, and its views built, on the way.
- Closing the last tab, Close All, or moving the last tab out leaves an empty
  window. With `tabs.closeWindowWithLastTab` on, the window closes through
  `closeWindow`, so the last window quits.
- Closing a file tab closes its filter tabs; closing a filter tab moves its
  children under its parent
  ([Filter tabs](filter-tabs.md#chains-and-closing)).
- `Ctrl+PageDown` and `Ctrl+PageUp` show the next and previous tab.
- The tab context menu calls `closeOthers`, `closeSide`, `renameTab`,
  `resetTabName` and, through `pathCommands()`, the path commands. A file tab's
  name is kept per path for the session and saved with it; a filter tab's name
  is kept per tab, moves to the tab derived again, and is saved with it. File >
  Close Multiple Tabs calls `closeOthers` and `closeSide` on the active tab.
- Window > Switch to File (`Ctrl+Shift+O`) calls `MainView.showOpenedFiles`.

Closing a tab detaches its controllers on the UI thread, which cancels the
search, quick find, mark toggle, overview, copy and save. A file tab's
`LogDocument.close` then runs on a `qlogg-lifecycle-` worker; it waits for
every operation holding a document entry, reads included, before it closes the
file.

### Path commands

`PathCommands` runs `copyPath`, `copyFileName` (Edit menu),
`openContainingFolder` and `openInEditor` (File menu) on the file's path; the
tab menu has all but `openInEditor`. The folder opens through
`MainView.launch`, which runs no shell. `openInEditor` opens the file through
`MainView.launchAsText` in the application associated with `.txt`, which takes
the file as an argument, so no runnable check applies; a failed launch shows
the launch-failed notice. When no application is associated with `.txt`,
`OsTraits.runsInsteadOfOpening` for `MainView.system()` runs on a
`qlogg-lifecycle-` worker, and the file is either refused with a notice or
opened through `MainView.launch`. The
[runnable types](../../qlogg-core/README.md#runnable-types) are a denylist: a
program installed later can register another type to run.

### Open Path at Caret

`OpenPathAtCaret` (File menu, log view context menu, no default key) reads the
focused view's caret line, at most `REACH` (4,096) chars each side of the
caret, on a `qlogg-read-` worker under the busy cursor. `PathAtCaret` finds the
path and its `:line`
([rules](../../qlogg-core/docs/files-and-text.md#path-at-the-caret)). A
relative path resolves against the folder of the tab's file; a tab without a
file (clipboard text) takes absolute paths only. `SafePaths.logPath` checks the
result, which must be a regular file. The file opens through
`ApplicationController.openFile`, so an open file shows its tab, and the tab
goes to the line. A `:column` is dropped, because the caret's column is a
display column and the path gives a char column.

No path, a URL, a relative path without a folder, a missing or non-regular
file, or a file `SafePaths` rejects shows a notice; a URL is never opened. A
newer run drops an older result. In column view the text is the current cell's
full value instead, and the path its first run holding `/` or `\`, else its
first run.

### Moving a tab between windows

`WindowSet.moveDocument` moves a tab to another window at a tab position, or to
a new window through the `Factory` (Window > Move to New Window, the tab menu,
a tab dragged out of the strip). The `DocumentController` and its `LogDocument`
move as they are; nothing is reopened.

- Each controller reports to its window through a `TabHost` (`DocumentHost`,
  clipboard, notices, activity), which the move points at the target. An
  activity reported before the move ends in the window it started in.
- The source detaches the tab without closing it
  (`ApplicationListener.documentMovedOut`), cancels its quick find, dropping a
  result already posted, and drops it from the search across files. The target
  inserts it (`documentMovedIn`) with its Rename Tab name and shows it.
- A source left with no tab follows the last-tab rule as a close of that tab
  (`EmptiedWindow`): open and empty, or closed with
  `tabs.closeWindowWithLastTab` on.
- Move to New Window, which has no drop point, opens the new window at the
  source's bounds and maximized state when the move closes the source; with
  tabs left in the source, the window system places it.
- The settings and session save once, without the debounce.
- Nothing moves while quitting, during the tab's reload or reopen, or into a
  window that shows the same file (a notice says so).

## Reload and reopen

`reload` (`F5`), a `TRUNCATED`, `REPLACED`, `MODIFIED` or `ROLLED` file
(`reopenChanged`) and Include Rotated Files (`toggleRotated`) reopen the path on
a `qlogg-index-` worker. The new controller takes the tab, the follow state and
the search text; results start empty. The tab's filter tabs are derived again
over the new document.

| Trigger | Marks, comments, labels | Search |
|---|---|---|
| `F5` | Kept | Not rerun |
| Change on disk | Emptied | Rerun with `autoRefresh` |
| `ROLLED` (a rotated set renumbered) | Kept, moved through the document's `LineMap` | Rerun with `autoRefresh` |
| Include Rotated Files | Kept, moved through a map `LineCarry.toggled` builds | Not rerun |

Where marks are kept, the worker copies them into the new document, and its
first completed indexing drops marks and comments past the last line. The
caret's line is kept (`keepLine`). After `ROLLED`, the caret and the navigation
history move through the `LineMap` too, marks on a dropped member go, and one
notice names the dropped members and counts the marks.

A rerun runs the search that ran, with its text and toggles, unless it was
canceled or never ran; the search field and toggles stay as the user left them.
A change on disk shows a notice, which counts the marks it dropped.

### Rotated sets

A tab shows a rotated set when its `FileRequest` is `rotated` (`--rotated`, the
handoff's `ROTATED 1`, a Recently Closed or session entry closed as a set) or
after Include Rotated Files. `DocumentOpener` then calls
`LogDocument.openRotated` with the case rule and the base file's
`PositionStore` entry.

- A set's `path()` is its base path, so `find` matches a plain open of the
  active file to the set's tab.
- A rotated open that finds the file shown alone turns that tab into the set.
- A reopen of a set opens `SetFiles.given`, the path the set was opened by.

`LineCarry` moves marks and comments into the reopened document on the worker:

- `ROLLED`: through `LogDocument.lineMap()`, which core computed when the
  roll-over fired.
- Turned on: the old file lands at its member's first line, from
  `LogDocument.memberBases`, which counts the lines of the members before the
  last.
- Turned off: the tab reopens the set's newest file alone; the lines of that
  member keep their member line numbers. The other members' marks go, and a
  notice counts them.

`RotatedTabs` builds the tab title (`app.log +2`), the tooltip's member list,
the status note of compressed files, the notices for files left out (over the
`RotatedSet.MAX_MEMBERS` cap of 100, another encoding, compressed) and the
status bar member text (`DocumentController.caretMember`).
`DocumentController.startsGroup` returns true at each member's first line after
the first, where the log view draws its group rule.

- `FolderSearchController.open` shows a listed line of a set's member in the
  set's tab at the member's first line plus the line. While indexing has not
  reached that line, `SetJump` waits on the tab's state changes and goes there
  once the index holds it; it never applies a member line as a set line.
- A set records no position and opens at its end, following. A set a session
  restore opens follows only when its entry says so; otherwise
  `DocumentController.openAtEnd` keeps the view at the end until indexing ends
  or the user moves.
- The session keeps a set's marks per member
  ([settings](settings.md#position-and-session-stores)).

### Failed reopen

A reopen that fails keeps the tab and its content and calls
`DocumentController.reopenFailed`, which resumes the document's checks. The
next check that reports a change reopens again, so retries run at the check
interval and following resumes when the file opens.

- While no file is at the path, the check reports `MISSING` once and no reopen
  runs.
- A run of failures shows one notice; each failed `F5` shows its own notice.
  The status note reads Waiting to reopen in place of Following until the run
  ends.
- A failed reopen that a check started logs at DEBUG. A failed `F5`, or a
  reopen whose tab closed or whose window is closing, logs at WARN: no retry
  follows it.
- `Esc` leaves the retries running.
- Closing the tab ends them: the watch stops, and `reopened` or `reopenFailed`
  drops the result of a worker still running.

### Encoding menu

The Encoding menu calls `setEncoding(document, charset)`. The choice goes into
the file's `PositionStore` entry (null for Auto) and the tab reopens as a
reload does, indexed again with the forced charset.

`EncodingChoices.available()` computes the menu's lists once: the supported
entries of `COMMON_NAMES` in order, then every other charset of
`Charsets.available()` that can encode (`Options.supported`). Listing every
charset loads each provider, so call it on a worker;
`ApplicationController.loadEncodingChoices` does, and delivers the lists on the
UI thread. `COMMON_NAMES` matches QCaret's Encoding menu, and the distribution
`SmokeTest` checks the runtime carries each. `forced(document)` is the charset
the menu checks: the forced one of a document with a file, else empty for Auto.

The index and search encode, so a decode-only charset (`x-JISAutoDetect`,
`ISO-2022-CN`) is not listed, and `Options.charset` reads its name as
unsupported, for a remembered override and `encoding.default` alike.
`setEncoding` refuses such a charset with a notice and stores nothing.

## Command dispatch

`execute(command)` runs File, Help, Go to Line, the search field, quick find,
the split and the history and filter dialogs itself. Search toggles, filtered
view modes, edits with selection and search limits go to the shown document's
`SearchController` and `FilteredController`. Every other command goes to the
focused view. A canvas reports focus through `setFocusedView` on focus, click
and key; without one, the main view is focused. A command in
`CommandStates.OFF_IN_COLUMNS` does nothing while the shown tab shows columns.

- `FIND_NEXT` and `FIND_PREVIOUS` (`F3`, `N`, `Ctrl+G` and the shifted keys;
  on macOS `Cmd+G` is a window binding and the menu's key) walk quick find
  while its bar is open, otherwise the search's matches.
- `Space` (`RELEASE_FOCUS`) moves focus from the main view to the filtered view
  and back (`MainView.focusView`).
- `FOCUS_NEXT_REGION` and `FOCUS_PREVIOUS_REGION` (`F6`, `Shift+F6`) call
  `MainView.cycleFocus`; the window chooses the regions and their order.
- Go Back and Go Forward move the shown document's main view whichever view has
  focus.

### Menu state

`CommandStates` maps each `CommandId` to its menu item's checked and enabled
state, read from an `ApplicationController` on every call, on the UI thread. A
disabled item's accelerator does not fire.

| Commands | Checked from | Enabled when |
|---|---|---|
| `APPLICATION_CHECKS` | Settings, theme, block mode, debug log file, Always on Top, full screen | Always; Always on Top only while `MainView.onTopSupported` |
| Other checks | The shown document | A document shows |
| `FILE_COMMANDS` (Reload, the path commands, Encoding > Auto) | Encoding > Auto: the shown file has no forced charset | The shown document has a file (not clipboard text) |
| `OFF_IN_COLUMNS` (wrap, block selection, folding, whitespace) | As in the rows above | The shown tab does not show columns; Wrap Line also needs text wrap off |
| Include Rotated Files | The shown document is a rotated set | The shown tab is a file tab with a file |
| Move to New Window | - | A document shows |
| Close Others, Close to the Left, Close to the Right | - | The active tab has a tab on that side (`tabItems`) |
| Add to Favorites, Remove from Favorites | - | The file is not a favorite, or is one |
| Go Back, Go Forward | - | The shown document's history has an entry in that direction |
| Go to Time, Scroll All Tabs to This Time, Time Offset, Time Zone | - | The shown document has a timestamp format |
| Recent Files and Recently Closed: Open All, Clear | - | The list is not empty |
| Reopen Closed Tab | - | Recently Closed is not empty |
| Minimize | - | `MainView.minimizeSupported` |
| Clear Results | - | The shown document's search is not `IDLE` |
| Filter to Tab | - | The shown set's search ran to its end (`shownRan`) |
| Locate Source Line | - | The shown tab is a filter tab |
| Toggle Fold, Fold All, Unfold All | - | The shown tab is a file tab |
| Toggle Columns | The shown tab shows columns | The shown document has a column schema |
| Copy Raw Lines, Copy Cell, Show Record | - | The shown tab shows columns |

`FormatCommands` gives the state of the timestamp format commands.
`CommandStates` also lists the highlighter sets (`highlightSets`), the open
files (`openedFiles`) and a tab menu's enabled items (`tabItems`). An ArchUnit
rule keeps the views from reading the getters only this mapping needs.

## Options and remembered state

`setOptions` (Tools > Preferences) applies:

| Option | Applied through |
|---|---|
| Key bindings | Listeners get `keymapChanged`; `keymap()` is the defaults with the overrides |
| Font | `fontChanged` |
| Monitor settings | `FileMonitor.setSettings` |
| Default encoding | Files opened afterwards |
| Recent-files count | `optionsChanged`, as for any option but the key bindings and the font |

`zoomFont` and View > Zoom In, Zoom Out (`Ctrl`+wheel in a view) step the drawn
size by one point within 4 to 72, save it as `font.zoom`, show the size in a
notice and fire `fontChanged`. Reset Zoom clears it, back to the Preferences
size.

Favorites add and remove the shown file's path. `openListed` opens a recent or
favorite path. File > Recent Files > Clean Up checks the paths on a
`qlogg-lifecycle-` worker and drops those that are not regular files; Clear
Recent Files (`RecentFiles.clearRecent`) empties the list on the UI thread.

`RecentFiles` keeps File > Recently Closed in `UiState.closedFiles`, at most
20, newest first, and the entries closed as rotated sets in
`UiState.closedSets`, which Reopen Closed Tab, Open All and the list's items
open as sets.

- Closing a tab lists its file; closing a window or quitting does not. Opening
  the file in any tab drops it.
- A reopened file opens through the normal path, at its remembered position
  unless Follow New Files is on.
- Open All on either list checks the paths on a `qlogg-lifecycle-` worker,
  opens the regular, readable ones in list order (a file open already shows its
  tab) and names the others in one notice.
- File > Reopen Closed Tab (`Ctrl+Shift+T`) takes the newest entry off the
  list, then opens it through `openListed`, so a missing file leaves the list
  too.

`RememberedState` writes each window's remembered state: tab positions to the
`PositionStore`, and to `UiState` the recent files, search toggles, line number
toggles, the Open dialog's directory and dialog sizes (`rememberDialogSize`).

- When a window closes, and at quit for the window activated last,
  `rememberWindow` records the normal bounds, maximized state and split.
- `PlacementMemory` skips it for every window of a `-m` process or one without
  the session lock (`WindowSet.rememberNoWindow`) and for the first window when
  `--window-*` placed it (`WindowSet.keepPlacement`); the session then saves
  the bounds that window started from, so command-line placement is never saved
  back.

### Settings saves

`setPreferences` replaces the settings. Every change of the settings, the tabs,
a tab's follow state or marks (`DocumentHost.documentStateChanged`) restarts a
`SAVE_DELAY_MILLIS` (1 s) timer. When it fires, `flushSettings`:

1. records every window's tab positions in the `PositionStore`;
2. captures the settings and each window's tab list on the UI thread;
3. on a `qlogg-lifecycle-` worker, writes the changed keys of `qlogg.conf`,
   `positions.conf` (when changed) and, when this instance owns the session,
   `qlogg_session.conf` (`window.N` per window), reading each tab's marks and
   mark comments inside `LogDocument.enter`.

Each capture takes a sequence number, and a writer skips a part a later capture
has written. When the `qlogg.conf` or `qlogg_session.conf` write fails, the
worker posts a retry: on the UI thread it marks failed settings changed again
and arms the save timer at a delay that starts at 1 s and doubles per failed
save up to 60 s (`SaveBackoff`). Quit arms none. A write that returns
`SaveResult.REFUSED` (a read-only settings directory, or content over the size
cap) arms no retry.

## Closing a window and quitting

`closeWindow()` (the window's close button) remembers the window's placement,
detaches its tabs, hides it, saves the session without it, closes its documents
on a `qlogg-lifecycle-` worker and posts its disposal. The last open window
quits instead. An open, paste, reload or session restore still running for the
window stops before its next file.

`shutdown()` (File > Exit) runs `WindowSet.quit`. A second call does nothing.

1. On the UI thread: record the placement of the window activated last, capture
   a save, detach every window's tabs and hide the windows.
2. On a `qlogg-lifecycle-` worker: write the save, then run the quit listeners
   (`Gui` releases the session lock, and the handoff listener closes and
   releases the instance lock).
3. Close every document at once (`LogDocument.closeAll`, one worker each), then
   `Workers`, naming survivors in a WARN. Both share 5 s; a file that does not
   answer can add up to 1.5 s.
4. Close any document an open finished after quit began.
5. Run the finish listeners (the shutdown hook waits on one) and post the
   windows' disposal, which ends the event loop.
