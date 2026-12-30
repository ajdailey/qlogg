# Main window

`MainWindow` implements `MainView` and `ApplicationListener`. It holds the top
row, the tab row, the log views, the search row, the filtered view and the
status bar. Module overview: [../README.md](../README.md); the menu bar is in
[menus.md](menus.md) and the log view in [log-view.md](log-view.md).

## Windows and placement

Each main window is one `MainWindow`; the launcher creates more for New Window
and a restored session.

- `place` applies `WindowGeometry.place` over every monitor's bounds and work
  area, with the trim the platform's `WindowPlacement` supplies: the
  `computeTrim` trim, and on win32 a second pass with the trim measured from
  the sized shell, then a fit into the monitor's work area, so a window with no
  saved position or a maximized start's restore bounds stays above the taskbar.
  Under the GDK backend `wayland` (`org.eclipse.swt.internal.gdk.backend`, a
  system property that fails safe when absent) it sets no position.
- `open` reads `getMaximized` and `getSize`, shows the shell, maximized when
  `setMaximized(true)` came last, and passes both to
  `WindowPlacement.afterOpen`. Callers must place the shell before
  `setMaximized(true)`: on win32 a `setBounds` or `setSize` on the hidden
  maximized shell cancels the maximize.
  - GTK 4, and GTK 3 under an X11 GNOME Shell, drop a maximize requested
    before the shell maps, so `Gtk4WindowPlacement` and `GtkWindowPlacement`
    maximize the shell again.
  - GTK 3 under Wayland unmaximizes a shell maximized before it mapped 52 px
    larger each way (the client-side shadow under Yaru), so
    `GtkWindowPlacement` sets the size read before `open` at the first
    unmaximize (`UnmaximizedSize`). Without it each session grows the saved
    window.
  - win32 and cocoa do nothing.
- `windowBounds` and `windowMaximized` report the normal bounds from the last
  unmaximized move or resize, and the maximized state; both keep the state
  before [Full Screen](#full-screen). On GTK 4, SWT 3.136 reads the surface
  state with GTK 3's bit values: a maximized shell reads `getMinimized()` true,
  fires `SWT.Iconify` and reads `getMaximized()` false. Tracking skips it as
  minimized, so the normal bounds stay right, but `windowMaximized` reports
  false and the next session opens unmaximized (SWT issue
  eclipse-platform/eclipse.platform.swt#4001).
- `SWT.Activate` reports the window to `ApplicationController.windowActivated`.
  `toFront` unminimizes the shell and raises it through `WindowRaise`
  ([Raise](#raise)).
- A close request from the window system is vetoed and passed to the
  `onCloseRequest` handler. The controller disposes the window when shutdown
  ends.
- The palette listener leaves the shared theme when the shell is disposed.
- Preferences, Keyboard Shortcuts, the highlighter, filter and history dialogs,
  text windows, Show Log, the user guide and the tool windows open at their
  remembered size and report it when they close (`dialog.<name>` in
  `qlogg.conf`).

### Raise

`MainWindow.toFront` (handed files, a tab moved to another window, a jump to a
derived tab's parent in another window) runs once no modal dialog or native
chooser shows in any window (`MainWindowSlot.toFront`, through
[`ModalShells.whenClear`](dialogs.md#modal-shells)), then calls
`WindowRaise.PLATFORM.raise`, which `PlatformTraits.windowRaise` chooses on
first use. `NativeRaise` calls `Shell.forceActive`. On GTK 3 under X11 SWT's
`forceActive` sends `gdk_window_focus` with the time of QLogg's own last input,
and a window manager with focus-stealing prevention (Marco, Metacity) refuses a
request older than the user's last input elsewhere: a launch from a terminal
handed its files over and left the window behind the terminal. `GtkX11Raise`
focuses with a current X server time instead, read from the `PropertyNotify` of
a title rewrite: `Shell.setText` with a space added and then with the title,
since GTK 3.24.50 and later skip an unchanged title, under `XSynchronize`, taken
with `XCheckIfEvent`. A member that does not resolve or a call that fails
logs one WARN, and later raises use `forceActive`. `GtkX11RaiseTest` fails when
an SWT upgrade removes a reflected member.

After the raise, `toFront` calls `ViewFocus.raised`, so the raised window's
view takes the focus at once without waiting for its `SWT.Activate`, which a
window manager may send late or not at all ([Focus regions](#focus-regions)).

## Top row

Left to right: a `ToolBar` with Open, Reload and Follow, a read-only path
field, a `ToolBar` with Stop, then the file's size, encoding, position and
caret time, each after a separator.

- Tool items carry `ToolIcons` images and a tooltip naming the command and its
  keys. Follow is a check item set from the shown document's follow state.
  Reload and Follow are disabled without a file, Stop without a tab.
- The position field (`PositionText`) is at least `POSITION_WIDTH` (100 px)
  wide and grows for a longer text; the path field gives up the difference
  down to `MIN_PATH_WIDTH` (160 px), then the time field is cut. It describes
  the filtered view's selection while that view has focus and a selection over
  more than one row, else the main view's. A rotated set adds the caret line's
  member and line (`DocumentController.caretMember`), such as
  `app.log.1:1,204`.
- The time field (`TimeText`) shows the main view's caret time in the display
  zone with the offset; its tooltip names the format, zone and offset, and a
  click runs Go to Time. Position and time update on the views' `timeChanged`.
- The path field shows the file's full path or a clipboard document's tab
  name, and is empty and disabled with no file. Its context menu holds the
  Edit and File menus' path commands, disabled for clipboard text, then Copy
  and Select All.

## Tab row

`TabStrip`, which `MainWindow` drives from its `ApplicationListener` calls, is
a `CTabFolder` with one closable tab per open file: text `tabTitle`, tooltip
the path and a set's member list, data its `DocumentController`. It shows while
a file is open and is excluded from the layout with none. Its height hint is 1
px, because the folder adds its tab row as trim around the hint.

The items have no controls. `activeDocumentChanged` disposes the views below
and creates them over the other document's controllers, which hold the
viewport, selection and rows. `documentReplaced` points the tab at the
reopened document's controller.

| Input | Effect |
|---|---|
| Select a tab | `activate` |
| Close button, middle click | `closeDocument`, the last tab included |
| Mouse wheel over the tab row | Previous or next tab; see [Tab strip buttons](#tab-strip-buttons) |
| Drag onto another tab of the strip | Recreates the item at that position (a `CTabItem` cannot move) and calls `moveDocument` |
| Release off every tab of the strip | `dropTab`; see [Tab drag between windows](#tab-drag-between-windows) |
| Right click | `showTabMenu` |
| Shift+F10, Menu key | `showTabMenu` for the selected tab, below it ([Keyboard context menus](#keyboard-context-menus)) |
| F6, Shift+F6 | Focus on the row ([Focus regions](#focus-regions)) |
| Left, Right on the focused row | Selects the neighbor (`CTabFolder`); `showViews` leaves the focus on the row |
| Click on another tab | `activate`, then `TabClick` focuses the main view ([Focus regions](#focus-regions)) |
| Click on the selected tab | Focus on the row (`CTabFolder`) |

Disposing the selected item makes `CTabFolder` select a neighbor and send
`SWT.Selection`. The tab listener ignores it during a move, so the dragged
document stays shown, and during `removeTab`, so the controller picks the tab
shown after a close.

Closing the last tab, or moving it to another window, leaves an empty window.
With `tabs.closeWindowWithLastTab` on, the controller then closes the window,
and on the last window quits, through `WindowSet.close`.

The tab menu is one menu refilled on each call: Close, Close Others, Close to
the Left, Close to the Right, Close All; Copy Full Path, Copy File Name, Open
Containing Folder; Rename Tab, Reset Tab Name; the Time Sync cascade
([menus.md](menus.md#time-sync-menus)), Move to New Window. The side items are
disabled at the ends, the path and name items for clipboard text.

### Tab strip buttons

`TabStripButtons` is the folder's top-right control: Open, the tab list, and
Close (the current tab). Each is a `Canvas` painting a `ToolIcons` image on the
palette's `gutter`, the strip's color, in the ink that color calls for. Tool
tips and accessible names come from the command titles with their keys and
from `UiText.TAB_LIST`; the buttons take no focus.

- The list button shows the count of hidden tabs (`CTabItem.isShowing`), read
  on each strip `Paint` and capped at `99+`.
- `TabList.show` refills one pop-up menu per show: every tab in strip order as
  a radio item with its text and dot image, the selected one checked, a
  separator on each side of the shown run, and a repeated name followed by its
  folder. Choosing an item calls `TabList.choose`, which selects the tab and
  sends `SWT.Selection` as a click does. GTK 4 SWT shows no image on a radio
  menu item.
- `CTabFolder` has no public way to hide its chevron. A `CTabFolderRenderer`
  subclass draws nothing for `PART_CHEVRON_BUTTON` and the chevron's `ToolBar`
  is held at zero width; the strip still reserves its width. A chevron request
  (`CTabFolder2Listener.showList`) opens `TabList`.
- A `SWT.MouseVerticalWheel` Display filter takes and cancels a wheel event
  over the tab row in the folder's shell, whatever control receives it, so
  hover alone works where the platform delivers the wheel to the focus
  control. `TabWheel` sums the counts: each `UNITS` (3) selects the next or
  previous tab through `TabList.choose`, a reversal restarts the sum, and a
  step past either end clears it without wrapping. A win32 or GTK notch sends
  about 3; a cocoa trackpad sends many counts of 1 or 2.
- `TabList.showSelection` works around an SWT 3.136 defect: a selected new
  last tab that fits beside the shown run keeps no width and stays hidden.
  Turning MRU mode on and off rebuilds the show order.

The results strip (`ResultsPane`) carries the list button alone. Its context
menu (`ResultTabMenu`) holds Close, Close Others and Close All over the tabs
with a close button, each through `ResultsPane.closeTab` (kept sets by
identity first, then the current search's tab), Keep Results
(`TOGGLE_KEEP_RESULTS`), checked as the toggle is, and Filter to Tab, which
shows the tab's set and runs `ApplicationController.filterToTab`. A keyboard
request opens it below the selected tab.

### Tab strip height

`TabStripHeight` lays the parent out again when a strip's height differs from
`computeSize` at its width and height hint. `CTabFolder` measures its top-right
control on a later UI turn (`updateFolder`, through `asyncExec`); until then a
control at least as tall as the tab height counts as a wrapped row under the
tabs. A strip filled and laid out in one turn (a rebuilt window, a results
strip created with its document) takes that row as trim, and once the folder
measures the control the row shows as an empty band under the tabs until the
parent lays out again.

### Ampersands in tab text

Every tab text and tab tooltip, document and result tabs alike, doubles each
`&`: `CTabItem` draws text with mnemonics, and SWT drops a single `&` from a
tooltip. `tabTitle` stays unescaped; each consumer escapes through
`Mnemonics.literal`. `ResultTabs` (`qlogg-app`) supplies result tab texts and
tips already escaped.

### Tab drag between windows

A tab drag released off the strip's tabs goes to `dropTab` with the display
point and the control under the pointer (`Display.getCursorControl`, through a
replaceable `PointerProbe`). The press grabs the pointer, so the folder also
gets a release outside the window. No `DragSource` is used.

| Release point | Effect |
|---|---|
| Over another main window (found through its shell's data) | `moveToWindow`: before the tab under the point, else last |
| No QLogg control under the pointer, outside this shell's bounds | `moveToNewWindow` opens a window with its corner at the point; GTK 4 and Wayland ignore the position |
| Anything else | Nothing |

`documentMovedOut` removes the tab and views as a close does;
`documentMovedIn` inserts the tab at its index.

### Tab dots

A tab whose `TabDataModel` state is not `NONE` shows a `TabDots` image: a dot
in the palette's `newLinesDot`, `newMatchesDot` or `followStoppedDot` color
with a darker rim. Its tooltip (`TabTips`) adds the state's line under the
path, then the time sync group for a member; `timeSyncChanged` rebuilds every
tab's. A rotated set's title and tooltip follow its state as members join
(`TabStrip.showSet`).

`TabDots` renders each image per zoom through an `ImageDataProvider`. A palette
change creates the next palette's dots, sets them on every tab, then disposes
the old ones. The folder shows images on unselected tabs
(`setUnselectedImageVisible`).

## Window body

The body is a vertical `SashForm`: the main log view, with the `OverviewBar`
between its text and its vertical scroll bar, over the bottom pane, split by
`view.splitPercent`. The sash is `SASH_WIDTH` (7 px) and paints a dotted grip.
`+` and `-` move the split by 5 points within `Preferences.MIN_SPLIT` (10%) and
`MAX_SPLIT` (90%).

`MainWindow.fitSplit` gives the filtered view at least `MIN_FILTERED_ROWS` (3)
rows while the main view keeps one, on open, on resize, after a sash drag and
after a split change. A window too short for that gives the main view one row
and the filtered view the rest. The minimum is computed from the search row,
the result strip and each view's line height and scroll bar trim, and is
applied as pixel weights. `splitPercent` returns the split as set (by
preference, the saved split, `+`, `-` or a drag), not the applied one, so a
saved split applies again once the window has room.

The bottom pane holds the `SearchBar`, then the `ResultsPane`. Showing a tab
binds the `SearchBar` to its document.

### Search row

`SearchBar` is one full-width row: the visibility combo; icon toggles for Match
case, Regex, Whole word, Inverse, Combine, In selection, Auto-refresh and
Range; the Predefined filters button; the Column drop-down (`ColumnChooser`,
shown only while the bound tab shows columns); the pattern field (a `Combo`
over the search history, at least `MIN_PATTERN_WIDTH`, 160 px); the range end
field, shown only while Range is on; the context line fields (0 to
`SearchToggles.MAX_CONTEXT`, 1,000); Clear, Search, the Keep results toggle and
Stop; and the search status. With no document the row is disabled.

- Tooltips name the option and its key from the controller's keymap
  (`SearchBar.setKeymap`).
- Enter searches and Escape stops. Clear empties and focuses the field; the
  results stay until the next search or Clear Results.
- Typing completes inline with the most recent history entry that extends the
  text, compared under the Match case rule. Backspace and Delete do not
  complete.
- Predefined filters is a push item whose icon carries the down arrow in the
  toolbar ink, because win32 draws an `SWT.DROP_DOWN` item's arrow `#010101`
  whatever the toolbar's colors. A click opens a menu of the filters, each
  checked when its pattern stands in the field; toggling one rewrites the field
  from the checked filters, switches to regex and searches.
- The field's context menu holds Save as Filter, Edit Search History and Clear
  Search History.
- The toggles follow `SearchController.options()`.
- The Column drop-down lists All Columns, then the bound tab's column names,
  refilled when its format or view changes; a name the new format also has
  stays chosen. Its choice is `SearchOptions.column`, empty while hidden, so a
  text-view search tests whole lines. Turning a column filter on turns Combine
  on (`FilterPatterns.needsCombining`).

### Filtered view

`ResultsPane` is a full-width `CTabFolder` strip, aligned with the search row's
left edge, over a `LogCanvas` on the `FilteredController`. The strip holds the
current search and one closable tab per kept set, each labeled with its text
and its set's count (`ResultTabs.current`, `ResultTabs.kept`). Selecting a tab
shows that set. The search row's status reports the search that row ran
(`SearchViewState.statusText`), so selecting a kept tab leaves it unchanged.
The current search's tab shows a close button while it holds a search; closing
it runs `SearchController.clear` and the tab stays.

### Quick find bar

`QuickFindBar` is the row above the status bar while quick find is open: the
field, Match case (the inverse of `QuickFindState.ignoreCase`), Search while
typing and Regex (the `quickFind.*` preferences), Previous, Next, the last
notice and Close. Enter finds in the direction the bar was opened for,
Shift+Enter finds backward, and Escape in any of the bar's controls closes it.

### Status bar

The status bar shows the document notes from `StatusText.notes`, the window's
`NoticeQueue` notices, each for 8 s with `&` shown as itself
([notices](../../qlogg-app/docs/views-and-commands.md#notices)), and the pending
key prefix (`Ctrl+E -`).

The warning marker is an SWT `Link`, hidden until `showWarningMarker(true)`;
clicking it runs Show Log. `showLog` opens one `TextWindow` per main window at
the first line with Close focused; a second call replaces its text and
activates it.

## Input and commands

- A Display key filter runs a window binding that is not a menu accelerator
  (`Keymap.windowCommand`), such as `Ctrl`+keypad `+`, while the event is for
  this window and no key sequence is pending.
- While a log view's two-stroke sequence is pending (the prefix listener has
  text), `AcceleratorHold` sets every accelerator of the menu bar and of
  `MenuBehavior.applicationMenuItems` to 0 and keeps each value; empty prefix
  text restores them, skipping disposed items. The menu takes a key before the
  focused control, so without the hold `Ctrl+E Ctrl+,` opens Preferences on
  GTK 3 and `Cmd+E Cmd+M` minimizes the window on macOS. Every accelerator is
  cleared, not only the default collisions, because a shortcut override can
  give any key to a command and any stroke after the prefix belongs to the
  sequence. A menu bar built or given a new keymap while held is cleared too
  (`menuBarChanged`), and its new accelerators are the ones restored.
- `keymapChanged` rebuilds from a later UI task, because the event that changed
  the bindings may come from a menu item or a view the rebuild disposes: it
  applies the keymap to the menu bar in place (`MainMenuBar.apply`), rebuilds
  the tooltips and the shown views, keeps the focused log view focused, and
  refills an open Keyboard Shortcuts window in place
  (`ShortcutsWindow.setKeymap`).
- `fontChanged` calls `LogCanvas.setFont` on both views, which remeasures and
  refits in place, so a zoom keeps the menu bar, the views and the focus.
  `SWT.ZoomChanged` (a DPI change) takes the same path in `LogCanvas`.
- `MainWindow.acceptDroppedFiles` registers `ElevatedDrop` and, when that
  returns false, makes the shell a `DropTarget` for `FileTransfer`; each dropped
  path opens a tab through `ApplicationController.openDropped`, on a worker.
  `dragEnter`, `dragOver` and `dragOperationChanged` all set Copy, so a modifier
  pressed during the drag never returns Move, after which a file manager deletes
  the source. Where `FileTransfer.nativeToJava` returns the paths during the
  drag (win32 and cocoa, where SWT reads the drag data on demand), `dragEnter`
  starts `ApplicationController.checkDragged` on a worker and a drag of folders
  only gets no-drop. SWT GTK receives the data only at the drop, so there a
  folder drag shows Copy and the drop shows the notice.
- UIPI blocks an OLE drop from unelevated Explorer into an elevated QLogg.
  `ElevatedDrop.register` gives each main window the classic drop in place of
  the `DropTarget`: on win32, when the process token is elevated,
  `Win32ElevatedDrop` subclasses the shell's window, lets `WM_DROPFILES`,
  `WM_COPYDATA` and `WM_COPYGLOBALDATA` through the message filter, calls
  `DragAcceptFiles`, passes the names of a `WM_DROPFILES` to
  `MainWindow.dropped`, the path an OLE drop takes, logs one INFO line naming
  the window's handle, and returns true. The shell must then have no
  `DropTarget`: ole32 delivers a drop to a registered OLE target, which UIPI
  blocks, and posts `WM_DROPFILES` only to a window with none. An elevated
  window has no drag feedback, so a folder drag shows Copy and the drop shows
  the notice, as on GTK. An unelevated window gets none of this. A failure logs
  one WARN, restores SWT's window procedure and returns false, and the shell
  gets its `DropTarget`. On the elevated Windows CI runners `TabsTest` checks
  the shell has no `DropTarget` and posts a `WM_DROPFILES`; a drop from Explorer
  is unverified in QLogg.

### Keyboard context menus

Shift+F10 and the Menu key send `MenuDetect` with `SWT.MENU_KEYBOARD`. Each
listener sets `event.x` and `event.y` through `KeyboardMenu.place` to the point
the menu's top left belongs at:

| Site | Opens | GTK 3 without it |
|---|---|---|
| `LogCanvas` | `belowCaret`: the text's left edge on the bottom edge of the caret's row; the caret stays | at the pointer |
| `TabStrip`, `ResultTabMenu` | below the selected tab, for that tab | inside the selected tab (`CTabFolder`) |

GTK 4 SWT sends no keyboard `MenuDetect` and delivers no key for the Menu key,
so each site calls `KeyBehavior.hookMenuKey`, which on GTK 4 turns Shift+F10
into that event and shows the control's menu. `ColumnHeader` takes no focus,
so its menu opens from the pointer only.

cocoa has no menu key; VoiceOver's show-menu action (`AXShowMenu`,
VO+Shift+M) sends a keyboard `MenuDetect`. `AccessibleLabels.openMenuOnAction`
gives the log views' canvases an accessible action answering `AXShowMenu`,
described as "show menu", that opens the menu through `KeyboardMenu.open`: a
keyboard `MenuDetect`, then the control's menu at the event's point. On macOS
27 SWT's own action opens the log views' menu only on some calls with the
pointer off the window. On a canvas SWT adds its own `AXShowMenu` after
QLogg's, so the action list names it twice.

`AccessibleLabels.openTabMenuOnAction` gives the `TabStrip` and `ResultTabMenu`
folders that action, and each tab an action of its own: on an unselected tab
it focuses the folder and selects the tab with the `Selection` event a click
sends, so neither row's `Selection` listener moves the focus to a view, then
opens the tab's menu below it.
Without it VoiceOver names a tab's only action, an undescribed `AXPress`,
"action 1" (macOS 27). SWT's `AccessibleActionEvent` carries no child id, so a
listener on the folder cannot tell which tab element VoiceOver acted on. On
cocoa `CocoaTabElements` puts one lightweight `Accessible` per tab in the
folder's `AXChildren` and hit test, answering what `CTabFolder` answers for the
tab's child id: role, name, tool tip, bounds, state and selection. `AXTabs` and
the focused element stay SWT's child-id elements, whose action is the folder's
and opens the selected tab's menu: SWT 3.136 `Accessible` answers a lightweight
`Accessible` in `AXTabs` and as the focused element with its control's view,
the folder.

`KeyboardMenu.below(Table)` and `below(Tree, TreeItem)` have no site in QLogg.
Each reads the row after `MenuBehavior.showMenuRow`, which on cocoa and win32
scrolls a partly hidden row whole into view within the call. GTK applies that
scroll over later frames and not always to the nearest place, so there the row
stays and the point is the bottom of its visible part. The point is clamped to
the visible rows, since a cocoa table reports rows in document coordinates.

`KeyboardMenu.place` requests `MenuBehavior.popupLocation` of the point,
because AppKit shows a pop-up menu's top 6 pt above the requested point,
measured from the menu's window frame on the macOS 15 runners and on macOS
27.3. `CocoaMenuBehavior` moves the point down by `POPUP_RISE`, 6 pt on every
macOS version; the other platforms return the point unchanged.

### Focus regions

Window > Focus Next Region (`F6`) and Focus Previous Region (`Shift+F6`) call
`MainView.cycleFocus`, because Tab and Shift+Tab stay in a log view and no
other key reaches a tab row. `MainWindow.cycleFocus` builds a
`WindowFocusCycle` (interface `FocusCycle`) from what the window shows, in this
order: main view, filtered view, file tab row, results tab row, search field.
`move` goes to the region after or before the one holding focus and wraps; from
outside every region it goes to the first or the last.

- A region is skipped while its control is disposed, hidden, disabled, or of
  zero size itself or in a parent (the bottom pane behind
  `SashForm.setMaximizedControl`), and a tab row while it has no tab.
- A tab row takes focus through `forceFocus`, since `CTabFolder.setFocus`
  passes it to a child such as the chevron's tool bar. The focused folder marks
  its selected tab, so Shift+F10 opens that tab's menu.
- A click that selects another tab focuses that row's log view from any
  region: the main view for the file tab row, the filtered view for the results
  tab row (`TabClick.afterSelect`). `CTabFolder` selects inside its own
  `SWT.MouseDown` listener, before any listener added later, so `TabClick`
  records the selection in a Display filter and compares it in a folder
  listener.
- `showViews` focuses the main view through `ViewFocus`: at once in the active
  window and in a window raised since its last activation change
  ([Raise](#raise)), otherwise at the window's next `SWT.Activate` or raise,
  the newest request only, and not while the file tab row has focus;
  `focusView`, `focusSearch`, `focusQuickFind`, `cycleFocus` and a tab click's
  focus drop a waiting request. SWT
  GTK activates the window of a control that takes focus, so a file that
  finishes opening in another window would pull that window to the front and
  make it the handoff target.
- Each window keeps one `PendingFocus` across cycles: the areas that moves
  focused and whose FocusIn has not arrived. The next move counts from the
  newest of them, so two F6 presses handled before the first FocusIn move
  focus two regions. A FocusIn inside a pending area drops it and the older
  ones; a FocusIn anywhere else in the window, such as a click or Tab, drops
  them all. Where pending areas nest, a FocusIn counts as arriving in the
  innermost area that holds it.
- The search field region is the whole search row; a move into it focuses the
  pattern field.
- `move` does nothing while focus is in another shell: on macOS a tool window
  in front keeps the main window's menu bar and its `F6`.

## Always on Top

`MainWindow.onTopSupported` and `setOnTop` pass to `WindowStacking.PLATFORM`,
the `PlatformTraits.stacking` implementation chosen on first use, after the
Display exists (GTK reads the backend the Display records). SWT has no public
call, so each implementation reaches SWT internals by reflection and the
product compiles against every platform's SWT jar.
`ArchitectureTest.reflectionOnlyInExceptionClasses` allows reflection only in
these three classes, `Gtk4ToolItemSizing`, `Win32ListBox` (window themes,
frames and bounds), `Win32FieldTheme` (field, combo and button themes),
`Gtk3NativeNames` ([tool item names](#tool-item-names)), `GtkX11Raise`
([Raise](#raise)), `Win32ElevatedDrop` ([input and
commands](#input-and-commands)), and the foreign-function callers
`Win32MenuThemes` and `WindowsForegroundRights` (`qlogg-core`);
`noSwtInternals` still rejects a compile-time dependency.

| Platform | Class | Call | Test |
|---|---|---|---|
| win32 | `Win32Stacking` | `OS.SetWindowPos` on `Control.handle` with `HWND_TOPMOST` or `HWND_NOTOPMOST`, no move, size or activation | CI: `WS_EX_TOPMOST` each way |
| cocoa | `CocoaStacking` | `NSWindow.setLevel` on `Shell.window`, floating (3) or normal (0), also on the window's dialogs; child window calls for [Minimize](#minimize) | CI: the window's and a dialog's level each way; a tool window minimized without its owner |
| GTK 3 on X11 | `GtkX11Stacking` | `GTK3.gtk_window_set_keep_above` on `Shell.shellHandle` | Xvfb: `_NET_WM_STATE_ABOVE` set and cleared as the window maps |
| GTK 3 on Wayland, GTK 4 | `WindowManagerStacking` | None | Item disabled |

- A member that does not resolve, or a call that fails, logs one WARN and
  leaves the stacking unsupported (`PlatformStacking`); nothing throws to the
  caller, the item is disabled at the next menu sync, and on cocoa Window >
  Minimize too. `WindowStackingTest` fails on its platform when an SWT upgrade
  removes a reflected member.
- On a mapped GTK window the toggle is a request to the window manager. Xvfb
  has none, so a live toggle is unverified.
- Dialogs stay above the window. On GTK a `Dialogs.shell` dialog is transient
  for the window (`WM_TRANSIENT_FOR`) and the search history list is an
  override-redirect popup. Windows keeps a topmost window's owned windows above
  it. On cocoa a Display `SWT.Show` filter in `CocoaStacking` raises each shell
  opened under a floating window, at any depth, to the floating level and
  returns it to normal with the window; an `SWT.ON_TOP` shell keeps its level.
  Native file and message dialogs are sheets or modal panels, which AppKit
  stacks itself.
- When the item is disabled at menu creation, `MainMenuBar` calls
  `WindowStacking.explainUnsupported`: on GTK (`WindowManagerStacking`, and a
  `GtkX11Stacking` whose members did not resolve) the item's tool tip names the
  window manager's window menu; win32 and cocoa do nothing. SWT keeps no menu
  item tool tip on GTK 4.

### Minimize

`CommandId.MINIMIZE` is a Window menu item on cocoa only
([qlogg-app](../../qlogg-app/docs/views-and-commands.md#commands-and-menus)).
`MainWindow.minimize` calls `WindowStacking.minimize` on the active shell when
the window owns it at any depth (`ActiveWindow.ownedBy`), else on the window;
outside cocoa that is `Shell.setMinimized(true)`. Menu sync enables it from
`WindowStacking.minimizeSupported`, false only on cocoa while the stacking is
unsupported.

SWT makes a shell with a parent an AppKit child window of it
(`Shell.updateParent`), and AppKit takes the parent off screen while a child
window is miniaturized. `CocoaStacking.minimize` therefore removes a tool window
from its owner's children (`NSWindow.removeChildWindow`) before it
miniaturizes, and adds it back above the owner (`addChildWindow`) on
`SWT.Deiconify` unless the owner is hidden or minimized. The title bar's button
bypasses `WindowStacking`: a Display `SWT.Iconify` filter in `CocoaStacking`
removes such a tool window from the children and brings the owner back
(`NSWindow.orderFront`); it rejoins on restore the same way. While the
stacking is unsupported the filter does nothing and AppKit takes the owner off
screen with the tool window. `isVisible` stays true for the hidden owner;
`occlusionState` shows it.

## Full Screen

View > Full Screen calls `MainView.setFullScreen` with the opposite of
`fullScreen`; `MainWindow` passes both to its `FullScreen`, one per window. The
state is not saved. While full screen the bounds tracking skips every event, so
`windowBounds` and `windowMaximized` report the window before full screen,
which `qlogg.conf` `window.*` and the session's `window.W.*` save.

| | win32, GTK (`NativeFullScreen`) | cocoa (`CocoaFullScreen`) |
|---|---|---|
| State | The last request: set before `Shell.setFullScreen(true)` and cleared after `setFullScreen(false)`, so the size events win32 sends inside the call count as full screen | `Shell.getFullScreen`, which the title bar button also changes |
| Change | During the call on win32; a window manager request on GTK | An AppKit animation after the call returns; see below |
| Menu bar | Stays in the window | The system menu bar, shown when the pointer reaches the top edge |

AppKit ignores a change requested during the animation, so `CocoaFullScreen`
holds a request made within `SETTLE_MS` (1 s) of the previous change, then
repeats it while the shell does not show it, at most `RETRIES` (5) times,
through the UI dispatcher's timer. The check item shows the held request.

SWT's `Shell.setBounds` and `setSize` leave full screen on cocoa and GTK, so
QLogg calls neither on a main shell after it opens: `place`, the command-line
size, a session window's saved bounds and the maximized state apply before
`open`, and Move to New Window places a new shell.

## Accessible names

`AccessibleName` sets the name a screen reader reads for a control
(`UiText.ACCESSIBLE_*`), and passes a description listener to
`AccessibleLabels.describe`. On cocoa (`CocoaAccessibleLabels`) the name is
also the accessible description, and the control reports `ACC.ROLE_GROUP`:
VoiceOver reads a `Canvas` without a role as `SWTComposite` with a blank
description and does not read its name. A screen reader reads the name on
request; no name-change event is sent.

| Control | Name | Role on cocoa |
|---|---|---|
| Main view `LogCanvas` | Log | group |
| Filtered view `LogCanvas` (`ResultsPane`) | Filtered results; once a search has run, with the shown set's match count, such as `Filtered results, 1,234 matches` (`ResultTabs.accessibleName`) | group |
| `OverviewBar` | Overview | group |
| `ColumnHeader` | Columns; each header cell is a child named `<name> column`, in the column header role ([column view](log-view.md#column-view)) | group |
| `TabStripButtons` open, tab list, close | The tool tip, with the keys | push button |
| File and results tabs (`CTabFolder`) | The tab's text, and on cocoa "selected" on the selected tab; the folder itself, the selected tab's text. No "n of m" position: `AXTabs` keeps SWT's child-id elements, because SWT 3.136 maps a lightweight `Accessible` there to the folder's view | tab |
| Icon tool items of the top row and the search row | The title without keys: the command title, or the search row's label, such as `Match case` | - |

### Tab names

`CTabFolder` answers the folder's name with the selected tab's text, a tab's
name with its text and a tab's help with its tool tip, all mnemonic-escaped, so
a screen reader reads `x&&y.csv` on every platform. `TabTexts`, added to
the `TabStrip` and `ResultTabMenu` folders after `CTabFolder`'s own listener,
answers the same texts through `Mnemonics.plain`; `CocoaTabElements` does the
same for its per-tab elements. AT-SPI reads the names; GTK asks no listener
for help, and the tab description is empty. win32 MSAA (and UIA through it)
reads the name and help as `accName` and `accHelp`; VoiceOver as `AXTitle` and
`AXHelp`.

### Tool item names

`ToolBarNames.name` gives each icon tool item its name as the item is built,
and `ToolBarNames.attach` adds the toolbar's listener that answers it by item
index (win32). Cocoa reads an item's tool tip. SWT on GTK 3 asks no Java
listener for a native tool item, so `ToolBarNames.name` also calls
`NativeNames.PLATFORM.name`: `Gtk3NativeNames` sets `accessible-name` on the
ATK object of the item's inner GtkButton, the object AT-SPI reads, through
`Widget.handle`, `GTK3.gtk_bin_get_child`, `GTK3.gtk_widget_get_accessible` and
`OS.g_object_set` by reflection. A member that does not resolve logs one WARN
and leaves the items unnamed. `NoNativeNames` does nothing on GTK 4, win32 and
cocoa; SWT 3.136.0 binds no GTK 4 accessible call.

## Platform traits

`PlatformTraits` holds the view layer's platform differences, answered by
`Win32Traits`, `CocoaTraits`, `Gtk3Traits` and `Gtk4Traits`; the GTK pair share
`GtkTraits`. A trait is either a value a caller passes on as data, or the
factory of a seam: an interface with one class per platform, which callers call
on every platform without checking the platform first. Everything lives in
package `ui.swt.platform`; the traits classes and the per-platform classes are
package-private.

`LoadedToolkit` chooses `PlatformTraits.PLATFORM` when the interface is first
used, from `SWT.getPlatform()` and, on GTK, the major version of the GTK that
SWT loaded: it initializes the `Display` class, which loads SWT's GTK library,
then reads `org.eclipse.swt.internal.gtk.version`. SWT loads GTK 3 when
`SWT_GTK4=1` is set and GTK 4 fails to load; QLogg then uses the GTK 3 traits
and logs one WARN. Without `SWT_GTK4`, SWT loads GTK 4 when GTK 3 fails to
load, and QLogg uses the GTK 4 traits with no WARN. When neither loads,
`LoadedToolkit` logs the failure at DEBUG and chooses the GTK 3 traits, and
`Gui` exits 3 (`Launcher.EXIT_SWT`).

`AccessibleLabels`, `ElevatedDrop`, `KeyBehavior`, `LaunchDocuments`,
`MenuBehavior`, `NativeNames`, `ToolItemSizing`, `WindowPlacement` and
`WindowStacking` hold the running platform's instance as `PLATFORM`.

`PlatformTraits.of` builds any platform's traits, so `PlatformTraitsTest`
checks every value and seam class on Linux; `PlatformSeamsTest` and
`WindowPlacementTest` construct each platform's seam classes directly.
`ArchitectureTest` enforces the confinement:

| Rule | Fails on |
|---|---|
| `platformOnlyInTraits` | A `SWT.getPlatform()` call or an `SWT_GTK4` string outside `ui.swt.platform`, or a `System.getenv` call in `ui.swt` or the launcher outside it |
| `swtInternalNamesOnlyInPlatformClasses` | A string starting `org.eclipse.swt.internal.`, such as a GTK property name, in a class outside that package and the reflection classes |
| `behaviorOnlyThroughSeams` | A call outside `ui.swt.platform` and `core.util.os` of a boolean `PlatformTraits` or `OsTraits` method other than the value traits `macKeys`, `macKeymap`, `takesCtrlShiftZero`, `runsInsteadOfOpening`, `keepFileClosedByDefault`, `watchServiceByDefault` and `fileNamesIgnoreCase` |
| `platformQueriesOnlyInThePlatformPackage` | A call outside `ui.swt.platform` of `Display.getSystemMenu`, `getSystemTray`, `getSystemTaskBar`, `isSystemDarkTheme` or `Program.findProgram` |
| `programOnlyInSystemPrograms` | A use of `Program` outside `SwtSystemPrograms` and `NativePrograms` |
| `valueTraitsOnlyInReviewedCallers` | A caller of a value trait not listed in `VALUE_TRAIT_CALLERS` (`SwtKeys`, `Keymap`, `PathCommands`, `FollowSettings`, `MonitorSettings`, `PathCase`) |
| `osNameOnlyInTheOsSeam` | An `os.name` read outside `core.util.os`; `Target` (bootstrap) reads it before the launcher loads |

`SwtThemeService` reads the system setting through `NativeTheme.systemDark`,
and `SwtSystemPrograms.launchAsText` finds the text program through
`NativePrograms.text`. ArchUnit sees a value trait's call, not the condition
around it, so a new caller is reviewed before it is added to
`VALUE_TRAIT_CALLERS`: one that passes the value on stays, and one that would
choose platform code calls a seam instead.

### Values

| Method | win32 | cocoa | GTK 3 | GTK 4 | Caller |
|---|---|---|---|---|---|
| `name` | `win32` | `cocoa` | `gtk` | `gtk` | `MainWindow.toolkitDescription` |
| `toolkitVersion` | empty | empty | `GTK` and `org.eclipse.swt.internal.gtk.version` | as GTK 3 | `MainWindow.toolkitDescription` |
| `monospaceFamily`, `monospaceSize` | Consolas 10 | Menlo 12 | Monospace 10 | Monospace 10 | `Dialogs.monospaceName`, `monospaceSize` |
| `macKeys` | - | yes | - | - | `SwtKeys.mac`: key names and the keymap's platform |
| `busyCursor` | `CURSOR_APPSTARTING` | `CURSOR_WAIT` | `CURSOR_APPSTARTING` | `CURSOR_APPSTARTING` | `WindowBusyCursor` |
| `shownBackground` | `getBackground` | `getBackground` | a drawn pixel of a visible control | as GTK 3 | `ToolIcons.reink` |

### Seams

| Interface (factory) | win32 | cocoa | GTK 3 | GTK 4 | Caller |
|---|---|---|---|---|---|
| `ThemeFollow` (`themeFollow`) | `Win32ThemeFollow`: sets the native theme at startup; polls the setting; at a change recolors open dialogs and rebuilds the windows | `CocoaThemeFollow`: pins the theme at startup; polls; at a change `CocoaChrome` recolors shells | `GtkThemeFollow`: sets the theme for Light and Dark; raises links to 4.5:1 | as GTK 3 | `SwtThemeService` ([theme.md](theme.md#native-widget-theme), [live switch](theme.md#live-switch)) |
| `FullScreen` (`fullScreen`) | `NativeFullScreen` | `CocoaFullScreen` | `NativeFullScreen` | `NativeFullScreen` | `MainWindow` ([Full Screen](#full-screen)) |
| `MenuBehavior` (`menuBehavior`) | `Win32MenuBehavior`: icons, fixed ink of the start side | `CocoaMenuBehavior`: no icons; the application menu; the owner's menus on tool windows | `Gtk3MenuBehavior`: icons, blank images, live ink, faded disabled copy | `Gtk4MenuBehavior`: no icons | `MenuIcons`, `ToolIcons`, `MainMenuBar`, `AppMenu`, `Dialogs.shell` ([menus.md](menus.md)) |
| `KeyBehavior` (`keyBehavior`) | `Win32KeyBehavior`: nothing | `CocoaKeyBehavior`: nothing | `Gtk3KeyBehavior`: nothing | `Gtk4KeyBehavior`: Shift+F10 to a keyboard `MenuDetect` | `LogCanvas`, `TabStrip`, `ResultTabMenu` ([Keyboard context menus](#keyboard-context-menus)) |
| `LaunchDocuments` (`launchDocuments`) | `NativeLaunchDocuments`: no wait | `CocoaLaunchDocuments`: the `OpenDocument` wait | no wait | no wait | `OpenDocuments.await` |
| `ElevatedDrop` (`elevatedDrop`) | `Win32ElevatedDrop`: the classic `WM_DROPFILES` drop when elevated | `NativeElevatedDrop` | `NativeElevatedDrop` | `NativeElevatedDrop` | `MainWindow` ([Input and commands](#input-and-commands)) |
| `AccessibleLabels` (`accessibleLabels`) | `NativeAccessibleLabels`: nothing | `CocoaAccessibleLabels`: description, group role, show-menu action; `CocoaTabElements` per tab | nothing | nothing | `AccessibleName.attach`; `LogCanvas`, `TabStrip`, `ResultTabMenu` |
| `WindowPlacement` (`windowPlacement`) | `Win32WindowPlacement`: see below | `NativeWindowPlacement` | `GtkWindowPlacement`: no position under Wayland; `afterOpen` maximizes again and sets the placed size at the first unmaximize | `Gtk4WindowPlacement`: the GTK 3 `place`; `afterOpen` maximizes again | `MainWindow`, `RebuildState`, `PreferencesDialog`, `WindowDialogs` |
| `GuideDisplay` (`guideDisplay`) | `BrowserGuideDisplay` | `BrowserGuideDisplay` | `BrowserGuideDisplay` | `NoticeGuideDisplay`: names the guide's file | `MainWindow.showGuide` |
| `DialogColors` (`dialogColors`) | `Win32DialogColors`: dark dialogs under the dark native setting; recolors open dialogs at a live switch | `NativeDialogColors` | `NativeDialogColors` | `NativeDialogColors` | `Dialogs` ([win32-dark.md](win32-dark.md#dialog-colors)) |
| `DialogTabs` (`dialogTabs`) | `Win32DialogTabs` (a `CTabFolder` in the dialog colors) after a dark start, else `NativeDialogTabs` | `CocoaDialogTabs`: keeps keyboard focus on a control across a tab change | `NativeDialogTabs` | `NativeDialogTabs` | `Dialogs.tabs` |
| `CellImages` (`cellImages`) | `Win32CellImages`: draws the image in `SWT.PaintItem` | `NativeCellImages`: `TableItem.setImage` | `NativeCellImages` | `NativeCellImages` | `FiltersDialog`: the Regex check boxes |
| `ChromeColors` (`chromeColors`) | `Win32ChromeColors` | `NativeChromeColors` | `NativeChromeColors` | `NativeChromeColors` | `MainWindow` ([win32-dark.md](win32-dark.md#chrome-colors)) |
| `WindowStacking` (`stacking`) | `Win32Stacking` | `CocoaStacking` | `GtkX11Stacking` on X11, else `WindowManagerStacking` | `WindowManagerStacking` | `MainWindow`, `MainMenuBar` ([Always on Top](#always-on-top)) |
| `WindowRaise` (`windowRaise`) | `NativeRaise`: `forceActive` | `NativeRaise` | `GtkX11Raise` on X11: focus with the X server time; else `NativeRaise` | `NativeRaise` | `MainWindow.toFront` ([Raise](#raise)) |
| `ToolItemSizing` (`toolItemSizing`) | `NativeToolItemSizing` | `NativeToolItemSizing` | `NativeToolItemSizing` | `Gtk4ToolItemSizing` | `ToolIcons` |
| `NativeNames` (`nativeNames`) | `NoNativeNames` | `NoNativeNames` | `Gtk3NativeNames` | `NoNativeNames` | `ToolBarNames.name` ([tool item names](#tool-item-names)) |

`Win32WindowPlacement` places again with the measured trim, then fits the
shell into its monitor's work area (`WindowGeometry.fit`), since a placement
without a location keeps the position Windows chose. For a rebuild it
implements `restore` to the source shell's pixels, `openInPlace` (an inactive
replacement shown above the shell it replaces), `restack` through `moveAbove`,
and `redrawFrame` through `SWP_FRAMECHANGED`.

`Win32CellImages` draws the image instead of setting it, because on win32 an
item image gives column 0 an empty image slot in every row. Its first opaque
column sits `INSET` (3 pt) into the cell, centered in the pixel rows above the
rule or grid line, on a whole-pixel row pitch that is the same with and without
grid lines. GTK keeps `TableItem.setImage`: owner drawing would draw the cell
text in the list color GTK reported at startup.

`GuideDisplay` on GTK 4 shows a notice and creates no `Browser`, because
WebKitGTK 6.0 aborts the JVM when the browser starts.

## Platform services

`MainWindow` starts desktop programs through the `SystemPrograms` it is built
with. The launcher builds each window and `WindowViews` over
`SystemPrograms.DESKTOP` (`SwtSystemPrograms`, over SWT's `Program`);
`WindowViews` hands it to each `MainWindowSlot` for the windows a rebuild
creates.

| Method | Implementation |
|---|---|
| `clipboardText` | Reads the text of the `TextTransfer` clipboard, created on first use and disposed with the shell |
| `setText` | Writes the text to that clipboard; an `SWTError` from `setContents` gets one retry, and a second shows the Copy failed notice and logs one WARN |
| `launch` | `SystemPrograms.launch`: `Program.launch` on a folder or file: the desktop's file association, no shell |
| `launchAsText` | `SystemPrograms.launchAsText`: `NativePrograms.text` (`Program.findProgram("txt")`), then `Program.execute` on the file, no shell; `NO_PROGRAM` when `.txt` has no association |
| `system` | `OsTraits.current()` |
| `launchUrl` | `SystemPrograms.launch`: `Program.launch` on the fixed issue or project page |
| `setActive`, `setIdle` | A `BusyCounter` driving `WindowBusyCursor`; see [Busy cursor](#busy-cursor) |

## Busy cursor

`setActive` and `setIdle` count overlapping operations in a `BusyCounter`. In
the launcher the count lives in the window's `MainWindowSlot`, so it survives a
[window rebuild](theme.md#window-rebuild) and the new window takes the cursor.
While any is active, `WindowBusyCursor` sets `PlatformTraits.busyCursor` on the
main shell and on every shell it owns at any depth (`Shell.getShells`): the
dialogs and tool windows from `Dialogs.shell`. The busy cursor keeps the window
clickable; cocoa uses `CURSOR_WAIT` because SWT maps `CURSOR_APPSTARTING` to a
plain arrow there. While busy, a Display `SWT.Show` filter sets the cursor on
an owned shell that opens; idle removes the filter and clears each shell's
cursor. A control with a cursor of its own keeps it (the time field's hand).
Disposed shells are skipped, and the system cursor is not disposed. A running
Search in Folder holds a count, so the busy cursor shows on the main window and
the Search in Folder window until the search ends, is stopped or the window
closes.
