# Dialogs and tool windows

The dialogs (`Dialogs`, `LineNumberDialog`, `ErrorDialog`, `AboutDialog`,
`TextWindow`, `ShortcutsWindow`, `HistoryDialog`, `FiltersDialog`,
`NameDialog`, `SwitchFileDialog`, `HighlightersDialog`, `PreferencesDialog`,
`SelectorsDialog`, `CommandPaletteWindow`, the timestamp dialogs and
`GuideWindow`) and the tool windows (`ScratchpadWindow`, `MultiSearchWindow`,
`FolderSearchWindow`, `MarksWindow`). Module overview:
[../README.md](../README.md).

## Dialog model

Dialogs open without a nested event loop: `open` returns at once and buttons
act through listeners. The platform `FileDialog`, `DirectoryDialog` and
`ColorDialog`, and the `MessageBox` of `ErrorExitBox` (the launcher's exit
message box), are the exceptions. Modal dialogs use `APPLICATION_MODAL`; Enter
presses the default button and Escape closes. Dialogs that remember their size
are listed in [main-window.md](main-window.md#windows-and-placement).

Every dialog and tool window shell comes from `Dialogs.shell` (or
`Dialogs.sizedShell`, which adds `SWT.RESIZE` to a modal dialog that remembers
its size: Highlighters, Predefined Filters, Edit History). It gives the shell
the owning window's icons (`Dialogs.inheritIcons`) and the platform's dialog
colors (`DialogColors.apply`). A shell built another way must call both, or the
window manager shows its generic icon and the shell stays light under a dark
Windows start ([win32-dark.md](win32-dark.md#dialog-colors));
`ArchitectureTest.ownedShellsInheritIcons` and `ownedShellsTakeDialogColors`
fail an owned `Shell` created without either. A modeless `Dialogs.shell` takes
its main window's menus on macOS ([menus.md](menus.md#tool-window-menus)).
`Dialogs.combo` and `Dialogs.list` create dialog combos and lists.

A title taken from a menu, command or button label goes through
`CommandId.title` or `UiText.title` (`WindowTitles.plain`), which removes the
mnemonic marker and a trailing ellipsis: Rename Tab reads "Rename Tab", not
"Rena&me Tab...". This covers the `FileDialog` titles of Import and Export
too.

`Dialogs.open` packs a dialog and centers it over its owner, and
`Dialogs.center` places a given size the same way. Both clamp the size to the
work area of the owner's monitor and move the window inside it
(`WindowGeometry.fit`).

Keyboard Shortcuts, without a remembered size, and Command Palette open wide
enough for every packed column, within the monitor's client area
(`TableFit.dialogWidth`). A cell still cut off shows its full text as the
table's tool tip while the pointer is over it (`TableFit.cellTips`).

### Table columns

- Every table creates column 0 `SWT.LEFT`: win32 draws column 0's cells left
  whatever the column's style, and a header colored under the dark theme
  follows the style ([win32-dark.md](win32-dark.md#dialog-colors)).
- Each table calls `TableFit.headerMinima` after setting or packing its
  columns: a column narrower than its header text plus
  `TableFit.HEADER_PADDING` (16 points, for the 6 pixels each side SWT's win32
  custom-drawn header pads, which clips without an ellipsis) takes that width.
  A dark header narrowed by hand shows its text shortened with `...` and the
  whole text as the column's tool tip (`Win32HeaderText`).
- `TableFit.spread` keeps columns 1 and up spread over a table's width at each
  resize, each at least its header minimum while the width holds them all. It
  sets narrowing columns before widening ones (`TableFit.order`): a total past
  the client area for a moment leaves win32's scroll bars shown. Marks List
  uses it; the other tables keep their set or packed widths, and Switch to File
  sizes its one headerless column to the table's width.

## Modal shells

GTK gives input only to the newest modal shell, and the compositor can stack a
window over a modal it is not owned by. A modal out of reach then blocks every
QLogg window. `ModalShells` checks the Display's visible modal shells and the
native choosers `NativeDialogs` counts:

| Platform | Modal shell | Window opened while it shows |
|---|---|---|
| GTK 3 and 4, X11 and Wayland | Input goes only to the newest modal shell | The compositor can stack it over the modal (measured in QCaret on GNOME Wayland) |
| win32 | Disables every other shell | Stacks above its owner, and can cover a modal another window owns |
| cocoa | Blocks input to every other shell | Child windows stack above their owner; native choosers are sheets or modal panels |

The win32 and cocoa rows follow the `SWT.APPLICATION_MODAL` contract and are not
measured. `ModalShells` reads only public SWT state, so one class serves every
platform. The minimized check reads `Shell.getMinimized`, which GTK on Wayland
does not report: xdg-shell has no minimized state.

| Call | Used by | Waits while |
|---|---|---|
| `owner(window)` | The owner of `showText`, `showError`, `showInfo`, About and Timestamp Formats: the innermost visible modal the window owns, or the window | Never |
| `whenReachable` | `MainWindowSlot`'s `showError`, `showInfo`, `showAbout` and `showTimestampFormats`: results of a user action, some from a worker | A native chooser runs, a modal another window owns shows, or the window is minimized |
| `whenClear` | `MainWindowSlot`'s `showScratchpad` and `showGuide`; with the Display, the slot's `toFront`, a grouped handoff request (`Gui`, through `WindowSet.setHandoffHold`) and the macOS application menu's About and Preferences (`AppMenu`) | Any modal shell or native chooser shows; with a window, also while it is minimized |

A wait rechecks every 250 ms and runs its call on the window current when it
ends, so a call that waits through a theme rebuild opens in the new window. A
guide that waits makes `showGuide` return true; a window with no browser then
sends it to `ApplicationController.showGuideElsewhere`. Information with no user
action behind it is a status bar notice, not a dialog: a file a session
restore, the command line or a handoff names that does not open, and the
command line's unopened names. `WindowViews` holds a theme rebuild while
`ModalShells.shown` is true ([theme.md](theme.md)). `ModalStackingCheck`, a
test extension, fails a test in which a shell shows over a visible modal that
does not own it.

## Dialogs

| Window | Contents |
|---|---|
| Go to Line | 1-based line, prompt `Line (1 to N):`; OK is enabled only for a positive number |
| Edit Search History | One entry per line and the count kept; OK saves both, dropping blank lines |
| Predefined Filters | See [Predefined Filters](#predefined-filters) |
| Save as Filter, Rename Tab, Edit Mark Comment | `NameDialog`: the filter's name, prefilled with the pattern cut at `ApplicationController.FILTER_NAME_CHARS` (64); the tab's name, empty to reset it; or the comment |
| Switch to File | `SwitchFileDialog`: the open files by path in a one-column `SWT.FULL_SELECTION` table and a filter field matching any part of the path, ignoring case; Up and Down in the field move the selection |
| Command Palette | `CommandPaletteWindow`, resizable and modal: a filter field over a table of command, group (the menu path) and keys from `CommandPalette.filter`, refilled on each change with the first row selected. Enter or a double click closes it and runs the command on the next UI turn; a disabled command's row is gray and does not run |
| Keyboard Shortcuts | `ShortcutsWindow`: modeless table (group, command, keys) from `Keymap`, filter field, Copy as plain text; a keymap change refills it in place |
| Command-Line Options, Licenses | `TextWindow`: read-only monospace text with Copy; modeless, or modal and owned by the innermost visible modal dialog when one shows (`ModalShells.owner`; Licenses from About) |
| About QLogg | The logo variant for the window background's luminance at `AboutDialog.LOGO_SIZE` (48 logical px); the link calls `ApplicationController.openProjectPage` |
| Automatic Highlighters | `SelectorsDialog`: a table of match kind, pattern and set over an editor row; OK saves the ordered selectors |

In column view the save chooser offers the form as its file types
(`SaveForms`): Columns (`*.tsv`) first, then Original lines (`*.txt`).

### Predefined Filters

`FiltersDialog` shows a table of Name, Pattern and Regex. A click on a selected
row's name or pattern edits it in place; a click on Regex or Space toggles the
selected row's box. The Regex boxes come from `PlatformTraits.cellImages`
(on win32 each box's outline starts `Win32CellImages.INSET`, 3 points, into its
cell) and the grid lines from `Dialogs.gridLines`. Import appends the filters
of a chosen file not in the list yet and Export writes the list, both on a
worker with the result reported in the dialog. OK saves and closes, Apply
saves. The table has focus at open, so no tool item starts highlighted.

## Configure Highlighters

`HighlightersDialog` holds the widgets; the list edits and the pattern check
run in `HighlightSetsEditor` (`qlogg-app`). OK saves. Import adds the sets of a
chosen file whose ids are new.

| Tab | Contents |
|---|---|
| Highlighter Sets | The sets and the selected set's highlighters with the editor: pattern, flags, the Column field (`RuleColumnField`: an editable combo of the shown tab's column names, empty for the whole row), colors through `ColorField`, opacity, variance and the trigger actions. A pattern or template regex that does not compile is reported below |
| Color Labels | Name, colors and cycle membership per label |
| Match Highlight | On or off, theme color or a chosen one, variance |

## Preferences

`PreferencesDialog` (Tools > Preferences) is modeless with General, View, File,
Shortcuts, Advanced and Folding tabs. OK and Apply call `setOptions`,
`setSearchHistory`, `setQuickFindOptions`, `setFollowSettings`,
`setPreferences` and `setViewOptions`, writing only the settings whose box
changed since the dialog opened or last applied, onto the settings as they
stand. A zoom, a quick find bar toggle, a menu toggle or another window's
Preferences made while the dialog is open survive Apply.

The dialog opens 640 px wide, or as wide as its widest page. A wrapping note
asks for 560 px and wraps there, so the other controls set the width.
`Dialogs.fitWidestPage` gives the folder its widest page's width as its hint,
because a GTK 4 `TabFolder` measures a wrapping label on one line.

| Tab | Behavior |
|---|---|
| View | The family list is `Display.getFontList`. Changing the size or family clears the zoom |
| File | The default encoding box (`EncodingCombo`) lists the common charsets and the current one at once, then every `EncodingChoices` charset when `loadEncodingChoices` delivers them, keeping the selection |
| Shortcuts | Every command with its keys, an override marked `(changed)`. The key field records one or two strokes and takes every key stroke while focused (`KeyCapture`): every item of the display's menu bars and of `MenuBehavior.applicationMenuItems` holds no accelerator from focus in to focus out, and a traversal key other than Tab and Shift+Tab arrives as a key. Otherwise the macOS menu bar takes a key equivalent such as Cmd+S first. `applicationMenuItems` are the macOS application menu's Preferences, Hide, Hide Others and Quit, whose keys SWT sets natively (`getAccelerator` reads 0); `CocoaMenuBehavior` sets them through SWT first. Add appends the strokes through `ShortcutAdd`, and an Add that changes nothing shows why below the editor |
| Folding | OK and Apply check the patterns first (`FoldRulesText`); a refused pattern applies nothing, selects the tab and shows the reason under the patterns |

## Timestamp dialogs

Each is modal with OK disabled until its input parses.

| Dialog | Input |
|---|---|
| `GoToTimeDialog` | A target (`TimeText.parseTarget`) |
| `TimeOffsetDialog` | An offset field and a caret-time field; editing one rewrites the other. An offset that moves the caret line's time out of the `long` range is refused |
| `TimeZoneDialog` | An editable list of Default and the runtime's zone ids |
| `TimestampFormatsDialog` | The user formats with name, locating regex and pattern. OK refuses a format that does not compile or a repeated name. The preview parses the caret line with the selected format on the UI thread, bounded as every user format is |

## User guide window

`GuideWindow` is an SWT `Browser` with JavaScript off on the guide's copy, and
Close. A `LocationListener` refuses every location but that file (with or
without an anchor) and `about:blank`. The page's content security policy
(`UserGuide.POLICY`) blocks every subresource but inline styles and `data:`
images.

The window closes and calls `ApplicationController.showGuideElsewhere` (the OS
browser, else a notice naming the copy) when:

- a browser call throws `SWTException` or `SWTError`;
- the page has not loaded `GuideWindow.LOAD_BOUND_MILLIS` (15 s) after the
  load request. The bound is a `UiDispatcher.timerExec`, so the UI thread does
  not wait;
- the launcher's `UiFailures` takes a browser failure from the event loop and
  calls `MainWindow.failGuide`. This covers WebView2, which throws its
  initialization failure from a callback outside every browser call.

Each path takes the fallback once. When the launcher could not prepare the
WebView2 data folder, the controller takes the fallback at once and creates no
`GuideWindow` (`WindowSet.setEmbeddedGuide`).

A failure during `create` returns null instead, and the controller takes the
same fallback. A bound that expires during one of `GuideWindow`'s own browser
or shell calls closes the window after that call returns: on cocoa an SWT
timer runs inside any nested run loop a native call spins. A second User Guide
reloads the page, restarts the bound and activates the window.

### Browser lifetime

A closed guide window's `Browser` is disposed after its first `completed`
event or a bound. When the `GuideWindow` shell is disposed before that event
(Close, any fallback path above, its main window closing or rebuilding), the
shell's `Dispose` listener, which runs before its children are released, hands
the browser to `BrowserRetirement`:

- The browser moves to a hidden shell from `MainWindow.iconShell`, one per
  Display, that is never opened, so the window closes at once.
- It is disposed after its first `completed` event, or 60 s after the move
  without one (`BrowserRetirement.BOUND_MILLIS`). The hidden shell is disposed
  with its last browser.
- Quit calls `MainWindow.awaitClosedBrowsers` before disposing the Display: it
  dispatches events until no browser is held, so quit waits at most the bound
  after the last window closes.
- A window closed by the Display's own dispose, as after a quit that threw,
  disposes its browser at once.

SWT's Edge creates the WebView2 controller after the `Browser` constructor
returns and adds the listener that closes it once the controller exists. A
dispose before then reaches `DestroyWindow` on the window WebView2 is still
building on, which held the UI thread past 120 s on a Windows CI runner. The
rule applies on every platform; elsewhere it costs a hidden browser until its
first page loads.

Under GTK 4 no `Browser` is created; see [../README.md](../README.md#gtk-4).

## Tool windows

All four are modeless.

### Scratchpad

`ScratchpadWindow` (Tools > Scratchpad) holds editable text tabs. The Transform
menu applies a `Transforms` kind to the selection, or to the whole tab without
one. The line under the tabs shows a failure's reason, otherwise the
selection's derived values. Text sent from a log view appends to or replaces
the shown tab.

Transforms, values and sent text take at most `Transforms.MAX_CHARS` (1 Mi)
chars. `ApplicationController.transform` runs an input over
`INLINE_TRANSFORM_CHARS` (64 Ki) on a CPU worker. Until the result arrives the
tab is read-only and the line shows Transforming; text sent meanwhile goes to
a new tab, and a result for a closed tab is dropped.

### Search All Open Files

`MultiSearchWindow` (Search > Search All Open Files) lists one row per file
group with its match count and state under a summary line. Choosing a row
shows that tab with its search's results. Stop cancels every search of the
group. A tab closed during the search drops its row; the selected row stays on
its file.

### Search in Folder

`FolderSearchWindow` (Search > Search in Folder) holds the search fields, a
summary, a progress bar, the kept sets (a read-only `Combo` with Pin, Clear and
Clear All) and two virtual tables: the shown set's files with their match
count and status, and the selected file's matching lines. A native table draws
no control char, so a line's cell shows each one as `<1B>`
(`ControlChars.visible`). `FolderSearchController` (`qlogg-app`) runs the
search on workers, keeps the sets and calls the window's listener on the UI
thread. A `Display` key filter limited to the window's shell runs the
single-stroke keys of Next and Previous Folder Match (`F4`, `Shift+F4`), and
the window selects the rows of the line stepped to. Closing the window calls
`FolderSearchController.cancel`; the sets stay until Clear, Clear All or the
main window closes.

### Marks List

`MarksWindow` (Go > Marks List) shows a `MarksListController`'s rows in a
virtual table of line, comment and text under a summary line, following the
shown tab. The line column keeps its width; comment and text share the rest
through `TableFit.spread`. `F2` opens a `TableEditor` field over the row's
comment; `Enter` or leaving the field saves it, `Esc` drops the edit.
