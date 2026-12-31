# qlogg-ui-swt tests

Test classes tagged `swt` drive real SWT widgets over real documents and need
a display; the untagged classes run without one. Module overview:
[README.md](README.md).

## Running

- Each host runs or skips the `swt` tests as in
  [GUI tests](../docs/building.md#gui-tests); on Linux run them under
  `xvfb-run -a`. A build with `-Dqlogg.target=<target>` compiles against that
  target's fragment and skips them.
- The module POM runs `TableFitSurfaceTest` and `CellImagePlacementTest` a
  second time in the `autoscale-150` execution with `-Dswt.autoScale=150
  -Dswt.autoScale.updateOnRuntime=false`, which exercises point-to-pixel
  rounding on win32 at any monitor scale. win32 rejects a numeric
  `swt.autoScale` without the second property.
- `PseudoLocaleSurfaceTest` runs in the `pseudo-locale` execution with
  `-Duser.language=en -Duser.country=XA`, because `UiText` reads the default
  locale's bundle once; it skips in any other execution.
  `-Dqlogg.pseudo.shots=<dir>` saves each window it reads as a PNG.
- Both executions keep `@{qlogg.test.agent}` in their `argLine`, so
  `-Pcoverage` measures them ([Coverage](../docs/building.md#coverage)).
- The `test-gtk4` CI job runs the tests with `SWT_GTK4=1`. A test that hits a
  known GTK 4 failure skips itself there through the test class `Gtk4`.
- On GTK 3 the user guide tests need WebKitGTK 4.1 (`libwebkit2gtk-4.1-0`);
  without it `GuidePolicyTest` skips and `HelpItemsTest` and `LiveThemeGuiTest`
  pass without opening a guide window. The Linux `test` CI jobs and the build
  image install it.
- The root POM sets `XDG_CONFIG_DIRS` to the test classes' `gtk-config`, whose
  `settings.ini` names Adwaita for GTK 3 and GTK 4. With a missing theme native
  controls stay light under the dark setting, so dark tests pass without testing
  dark. A `settings.ini` in `~/.config/gtk-3.0` or `gtk-4.0` overrides the pin.
  Do not use `XDG_CONFIG_HOME` (it hides `~/.config/ibus`, and a posted Alt
  accelerator then does not fire under Xvfb) or `GTK_THEME=Adwaita` (it keeps
  native controls light under the dark setting).
- The root POM sets `GTK_IM_MODULE` from `qlogg.test.im`, by default
  `gtk-im-context-simple`. Under ibus a slow daemon delays posted keys past a
  test's bound. `tools/screenshots.sh` sets `-Dqlogg.test.im=ibus` for the one
  test that posts an Alt accelerator.

## Writing a test

### Windows and the Display

- Build windows and `WindowViews` over `RecordingPrograms`, which records each
  launch, starts no program and reports failure, so the failure notices run. A
  test that reached `SystemPrograms.DESKTOP` would start the desktop's default
  browser, which keeps the fork's output open and holds the build after the
  tests end.
- A test that may close a guide window before its first page loads must call
  `MainWindow.awaitClosedBrowsers` before disposing the Display, as quit does.
- GTK's dark-theme preference is process-wide and outlives a `Display`. A test
  that sets it must set it back to false before disposing its `Display`.
  `DarkPreferenceReset` also turns it off after each `swt`-tagged class.
- win32 and cocoa show a popup menu in a modal loop at the next event dispatch,
  which blocks the test thread until the watchdog halts the fork. A test that
  opens one checks `Menu.getVisible` and calls `setVisible(false)` before it
  dispatches.

### Waiting

- `EventLoop.runUntil` dispatches events until a condition holds, bounded by
  `EventLoop.BOUND` (30 s), with no fixed sleep. Do not use an empty queue as
  the condition: the wake timer queues an event after every sleep. Drain pending
  events with `EventLoop.drain`; wait for a control's paint, as before a screen
  read, with `EventLoop.awaitPaint`.
- A `runUntil` condition that waits on a worker result and prints a control must
  space its prints with `PrintPacing`: win32 `readAndDispatch` runs `asyncExec`
  runnables only on an empty message queue, and a print on every check keeps the
  queue from emptying. A retry loop that stops at the first good print needs no
  pacing.
- To show that nothing happened, wait for a later marker and assert that only
  the marker arrived.

### Posted input

- `PostedInput` does not wait for a key's handling. A test that posts several
  keys waits for each key's effect before posting the next, except a test of
  keys posted back to back.
- Park the pointer off the window (`ScreenProbe.parkPointer`) before posting
  keys: GTK 3 `Display.post` sends a key to the first focused top-level window,
  which can be a tool tip under the pointer.
- Post pointer events with `notifyListeners`. A test that dispatches during a
  posted drag posts through `PostedPointer`, which drops pointer events it did
  not post: a real motion under Xvfb otherwise moves the drag to the real
  pointer.

### Reading pixels

- Read the screen through `Pixels.screen` and a control through
  `ControlPrint.of`, screenshot PNGs included. Both sample one device pixel per
  logical pixel at the monitor's zoom, so coordinates stay logical and colors
  exact at 200 %; the no-argument `getImageData()` blends or misses pixels on a
  Retina display. `ScreenPixels` reads device pixels, for drawing placed to the
  pixel.
- `ScreenProbe.assumeShows` must pass before a screen read: a probe child of a
  known color reads back through `GC.copyArea`, or the test aborts with the
  platform in the reason. A covering window and GTK 4 fail the read.
- `ControlPrint.of` retries a failed or all-black print while dispatching
  events: GTK 4 fails while a redraw is queued, and win32 can return black for a
  new shell's first print. When no print succeeds, a pixel check fails, or on
  GTK 4 skips (`Gtk4.assertPrinted`), and a screenshot fails.
- Under a covering window a win32 print can return an earlier frame. A check
  that needs a new state prints again until it shows (`ControlPrint.until`).
- On GTK, `Control.print` draws a tab strip the screen does not show.
- On cocoa `ControlPrint` prints a shell's children one at a time, since
  `Shell.print` draws each later child shifted, and a table or tree with a
  visible header through `CocoaObjc.printFrame`, since `Control.print` draws no
  header. The image is the shell's client area.
- Windows 11 shows a new shell scaled and blended while its opening animation
  runs, and draws the active window's shadow below it. A screen read of a new
  shell must repeat until it shows the expected state, and an area read from the
  screen must lie outside the active window's shadow.

### Window size

SWT GTK caches window trim in `~/.swt/trims.prefs` (under surefire,
`target/test-home`, or `target/test-home-gtk4` with `SWT_GTK4=1`), so a trim one
test records shrinks every later shell's client area. `TrimCacheRestore`
restores the file before and after each test. A test that needs a canvas width
grows the shell until the canvas reaches it; one that narrows a view resizes
relative to the shell's size.

## Test extensions

All are registered through `META-INF/services` and `junit-platform.properties`.

| Extension | Effect |
|---|---|
| `HangWatchdog` | Prints every thread's stack when a test, its `@BeforeEach` and `@AfterEach` included, goes `-Dqlogg.test.hangSeconds` (120 by default) without entering `EventLoop.runUntil` or `drain`, then halts the test JVM, so a test blocked in a native call ends the build with its stack in the log. The bound restarts at each entry, so a long test is not halted for its total time |
| `TrimCacheRestore` | Restores the trim cache before and after each test |
| `DarkPreferenceReset` | Turns GTK's dark theme preference off after each `swt`-tagged class |
| `ModalStackingCheck` | Fails a `swt`-tagged test when a shell shows while a visible modal shell does not own it. Covers the Display current after `@BeforeEach`, not one created in the test method; skips a test marked `@ModalStackingCheck.Stacks`. Must not touch `Display` for an untagged test: under `-Dqlogg.target=<target>` the fragment is another platform's, and SWT exits the test JVM |

## Screenshots

Some tests write PNGs when a property names a directory. `GuideScreenshotsTest`
and `ColumnShotsProbe` run only with one; the others run either way.

| Property | Class | Files |
|---|---|---|
| `-Dqlogg.guide.shots=<dir>` | `GuideScreenshotsTest` (`tools/screenshots.sh`) | The user guide's images except column view |
| `-Dqlogg.shots=<dir>` | `TabMoveGuiTest` | `tabmove-source.png`, `tabmove-target.png` |
| `-Dqlogg.shots=<dir>` | `PreferencesAndMenusTest` | `options-shortcuts.png`, `options-view.png`, `options-folding.png`, `options-advanced.png`, `zoom-in-place.png`, `main.png` |
| `-Dqlogg.shots=<dir>` | `HelpItemsTest` | `warning-marker.png`, `show-log.png`, `guide.png` |
| `-Dqlogg.shots=<dir>` | `ViewFeaturesGuiTest` | `drag-autoscroll.png` |
| `-Dqlogg.shots=<dir>` | `NavigationGuiTest` | `palette.png`, `palette-filtered.png` at 1100x700 |
| `-Dqlogg.shots=<dir>` | `FolderSearchGuiTest` | `folder-search.png`, `folder-search-opened.png` at 1100x700 |
| `-Dqlogg.shots=<dir>` | `MarkCommentsGuiTest` | `gutter.png`, `mark-comment.png`, `marks-list.png` |
| `-Dqlogg.shots=<dir>` | `RowPixelsTest` | `rows-plain.png`, `rows-cjk.png`, `rows-wrapped.png`, `rows-wrapped-selection.png` at 1100x700 |
| `-Dqlogg.shots=<dir>` | `TimeSyncGuiTest` | `time-sync.png`, the screen with the Time Sync cascade open |
| `-Dqlogg.shots=<dir>` | `ControlBoxPixelsTest` | `controls-light.png`, `controls-dark.png` at 1100x700 |
| `-Dqlogg.column.shots=<dir>` | `ColumnShotsProbe` (`tools/screenshots.sh`) | `columns-csv-light.png`, `-dark.png`, `columns-clef-light.png`, `-dark.png` at 1100x600; mock logs go to `-Dqlogg.screenshots.logs=<dir>` when given |
| `-Dqlogg.qc.shots=<dir>` | `TabColorsGuiTest` | Each step of the theme sequence |
| `-Dqlogg.tabstrip.shots=<dir>` | `TabStripButtonsTest` | `tab-list-gtk3-light.png`, `-dark.png` (or `gtk4`) with the tab list open; GTK 4 reads the X root window through `import` |

On cocoa, shots that open a menu or a combo list are not taken: AppKit tracks an
open menu inside `readAndDispatch`, so `EventLoop.runUntil` checks neither its
condition nor its bound until the menu closes, and cocoa
`Combo.setListVisible` does not open the list. `GuideScreenshotsTest` and
`TabStripButtonsTest.screenshotsWithTheMenuOpen` then skip, and
`TimeSyncGuiTest` writes no PNG but still runs its assertions.

Run one alone with `-am`, which builds the modules it needs; without it the
module's dependencies do not resolve:

```
xvfb-run -a ./mvnw -B test -pl qlogg-ui-swt -am -Dtest=ColumnShotsProbe \
  -Dsurefire.failIfNoSpecifiedTests=false -Dqlogg.column.shots=<dir>
```

The probes `ScrollFrameProbe`, `OpenStallProbe`, `RowPaintProbe`, `TabsProbe`
and `FolderWindowProbe` are benchmarks; `qlogg-bench/README.md` describes
them.

## Coverage

Classes in `ui.swt.platform` are marked (platform). "From screen pixels" means
the test reads the screen through `ScreenProbe` and skips where the screen
does not show the window.

### Main window, tabs and focus

| Class | Covers |
|---|---|
| `MaximizeRoundTripTest` | A window placed, maximized before `open`, then unmaximized keeping its placed client size over three cycles. Regression: GTK 3 under Wayland restored it larger, so each session grew the saved window. Skips where no shell maximizes (Xvfb without a window manager) |
| `MainWindowTest` | Requested client size and location (X11 for the position), a huge request clamped to the work area, close requests, the dispatcher after disposal, a refused clipboard write retried once, `&` escaped in notices and `ErrorDialog`, a queued notice waiting behind the one showing and an action's notice shown at once, the queue cleared on close |
| `LogViewTest` | The window over a real document driven by SWT events: painted text, selection, keys, clipboard, scroll bar and wheel, the menu bar's and context menu's order, labels, mnemonics and accelerators, Go to Line, Help windows, About, search bar `N`/`Shift+N`, the busy cursor |
| `FilteredPaneTest` | The filtered pane over a real search: search row, row click to line, sash keys and saved split, context menus, quick find bar, kept sets as tabs, Predefined Filters editing, accessible names. Regression: closing the shown last kept tab showed the wrong set, because disposal fired `SWT.Selection` before the tabs took their new sets |
| `FilteredMinimumGuiTest` | The filtered view keeping at least 3 rows through resizes and a sash drag; a short window keeping a row in each view |
| `TabsTest` | The top row, tab selection, reorder, close, the tab menu, rename, Follow, Opened Files, dropped files and folder drag feedback, the shell's `DropTarget` (on an elevated win32 runner none, and a posted `WM_DROPFILES` instead), keyboard menu placement, a file name with `&` shown as written |
| `TabDotTest` | The `NEW_LINES` and `FOLLOW_STOPPED` dots and tooltip lines, recolored on a theme change, cleared on show |
| `TabColorsGuiTest` | Tab strip pixels through a light and dark sequence and mixed schemes: contrast and the palette's lightness; on win32 dark, the row colors. Skips on GTK 4, where `GC.copyArea` reads white |
| `ScreenProbeTest` | `ScreenProbe` reading a covered shell as not shown (GTK 3; win32 reads through a covering shell) and `assumeDrawn` aborting on an image without the expected color |
| `TabStripButtonsTest` | 30 tabs in a 700 px window: the buttons, the hidden count, the list menu, the wheel over the row; every tool item larger than its icon (fails without `Gtk4ToolItemSizing`) and named through `ToolBarNames`, on GTK 3 also on the ATK object (`AtkNames`); icon ink contrast in every theme |
| `AccessibleNameTest` | `AccessibleName`: the name and the platform's description following `set`, and a control's parts named as children |
| `TabTextsTest` | `TabTexts`: the folder's and each tab's name and help with `&` as written, and on GTK 3 their ATK names. Regression: VoiceOver read the tab group as `x&&y.csv` |
| `TabMoveGuiTest` | Move to New Window, drags out of the window, onto another window's strip and within the strip |
| `TimeSyncGuiTest` | Joining and leaving through both cascades, check marks, `&` in names, a caret move and Scroll All reaching hidden tabs |
| `TimestampsGuiTest` | The time and position fields, Go to Time, Time Offset, the format editor and Time Zone accepting and refusing input |
| `TimeSpreadGuiTest` | Overview bar Time Spread pixels in both modes, the disorder color, the dark palette, Off; the cascade as a radio group |
| `HelpItemsTest` | Debug Log File, the WARN marker and Show Log, Help > User Guide and its fallback after each failure path, `GuideWindow`'s allowed locations, About and Preferences without an application menu. Reads the location from the `changed` event, never `Browser.getUrl`, which blocks on a WebView2 still starting |
| `BrowserRetirementTest` | A guide window closed before its first page loads leaves its browser in the hidden shell until `completed` or the bound, and `MainWindow.awaitClosedBrowsers` returns. Skips without a browser widget and under GTK 4. Regression: a dispose while WebView2 still built its controller blocked the UI thread |
| `GuidePolicyTest` | The built guide making no remote request before a later page without the policy does, and reaching a loopback server with its policy meta removed. Skips without a browser widget and under GTK 4 |
| `PreferencesAndMenusTest` | Apply keeping settings changed elsewhere and writing only the changed box, each tab's controls, zoom in place, the Encoding, Favorites and Recent Files menus, the shortcut editor, live theme choice, dialog modality and icons. Regression: wrapping notes measured on one line opened the dialog wider than 1024 px on GTK 4 |
| `KeyCaptureSurfaceTest` | No menu bar or macOS application menu item holding an accelerator while the Preferences key field has focus, and each key back afterwards. Regression: on macOS the menu bar took `Cmd+S` and the command ran |
| `ShortcutAddGuiTest` | A posted `Ctrl+Shift+O` reaching the shortcut field and Add naming the conflict; skips where posted keys do not reach the field |
| `KeyboardMenuTest` | `KeyboardMenu.below` and `place` on tables and trees with headers, the lower point on cocoa, Shift+F10 requesting exactly one keyboard menu on GTK. Regression: GTK 4 `getBounds` leaves the header out |
| `CocoaWindowMenuTest` | cocoa only: `AXShowMenu` on both views and both tab rows opening the right menu at its place, and each tab element listing only that action. Regression: SWT's own action opened the menu only with the pointer off the window, and an unselected tab's action opened the selected tab's menu and moved the focus to the view |
| `FocusCycleGuiTest` | Focus Next and Previous Region order and wrap, also twice in one event-loop turn, posted keys and tab clicks; `WindowFocusCycle` skipping empty, hidden and disabled regions and counting from a `PendingFocus` area, nested areas included. Parks the pointer first, since a GTK 3 tool tip under it takes a posted key |
| `ViewFocusGuiTest` | A file shown in the window that is not active leaves the other window active, and the view takes the focus when its window is activated or raised |
| `KeySequenceGuiTest` | A pending `Ctrl+E`: menu accelerators cleared, then restored after completion, `Esc`, focus loss, the timeout, a rebuild and a keymap change; the sequences running their commands. Posted keys retry, because one occasionally never arrives on the macOS runners |
| `NavigationGuiTest` | Go Back and Go Forward accelerators and enablement, Reopen Closed Tab, Recently Closed, the command palette filtering and running a command |
| `EncodingSlicesTest` | A fill adding every item and completing once; a disposed shell or `stop` mid-fill ending it without the completion |
| `MainMenuBarTest` | Showing one menu leaving the others unchanged, `&` shown as written, the Encoding menu and Other filling at most `EncodingSlices.SLICE` items per UI turn (regression: one task added every charset and blocked the UI thread on GTK 4), command icons per platform, the cocoa Window menu, tool window menu bars on cocoa (`ToolMenuBars`) |
| `ToolbarInkTest` | GTK only: toolbar, search row and menu icon ink after live switches; a tool bar's sampled background agreeing with `getBackground` |
| `CommandStatesTest` | Every check, radio and file command item's state after `syncMenu` with no document, a document and the filtered view focused |
| `AlwaysOnTopWindowTest` | View > Always on Top as a check item, enabled where supported; on GTK 3 X11, `_NET_WM_STATE_ABOVE`, and dialogs and the history popup staying above (`XWindows`; skips without `xprop`) |
| `FullScreenWindowTest` | View > Full Screen each way, saved bounds unchanged, a toggle during cocoa's animation. Do not resize a full-screen shell in a test: SWT takes it out of full screen on cocoa and GTK |
| `WindowBusyCursorTest` | `PlatformTraits.busyCursor` on the main shell and owned dialogs, owned shells opened while busy, idle clearing each |
| `OpenDocumentsTest` | `OpenDocuments.collect` timing over a fake clock; `await` returning at once outside cocoa |
| `TabWheelTest` | `TabWheel` stepping, summing small counts, a reversal and the end tabs |
| `CloseWithWorkGuiTest` | Closing a tab and a window while searches and an open run: no exception, the other window still works, no thread survives the quit, and the heap reservations return to 0 |
| `OpenPathAtCaretGuiTest` | Open Path at Caret opening `target.log:120` in a second tab at line 120 |

### Log view and rendering

| Class | Covers |
|---|---|
| `ColumnViewGuiTest` | A CSV in column view: CJK cell clipping, rule and header pixels, frozen cells, header drag and fit, Hide and Reset Columns, caret keys between cells, disabled commands, the Column drop-down, the format radio items |
| `ThemeAndHighlightTest` | GTK dark native background (fails under a theme without a dark variant), palette switch pixels, the overview bar, Highlighters menu and `HighlightersDialog` edits, trigger actions and Column field |
| `ViewFeaturesGuiTest` | Wheel modifiers, block selection, drag autoscroll, wrapped-row hits, the line marker, whitespace and folds, scratchpad transforms, Search in Open Files rows. Regressions under follow with text wrap: the viewport shrank to one row, and the top moved by a line until the next append |
| `DragSelectionGuiTest` | Posted drags in both views keeping the press as anchor, with the painted band on the selected rows and columns only |
| `TextGridCasesTest` | `hit`, `wrappedRows`, `wrapFit` and `gutterWidth` on a real font |
| `TextGridTest` | The same cases with no display at fractional and integer advances, plus the wrap hit methods. Regressions: pinning the top to the end alternated two counts until a stack overflow, and a tall line above the top made the top cycle |
| `RowPixelsTest` | Span and selection extents against glyph ink on wrapped ASCII and CJK rows; ASCII glyph height on laid-out and plain rows |
| `ControlBoxesTest` | No display: the control box color at 3:1 or more on every ground of every bundled palette, else the text color |
| `ControlBoxPixelsTest` | A control box's outline and digits painted at 3:1 or more on the light and dark palettes |
| `SyntaxColorsGuiTest` | An `ERROR` token's painted color under a plain row, a color label, a span highlighter and a whole-line rule |
| `MarkCommentsGuiTest` | Commented and plain mark bullets, the gutter tooltip, Edit Mark Comment, the marks list keys, its summary for one and several marks, and its column fit when narrowed and widened |

### Dialogs and tables

| Class | Covers |
|---|---|
| `TableFitTest` | No display: `TableFit.shares`, `room` with SWT's rounding modeled at 125, 150 and 175 %, and `order` |
| `TableFitSurfaceTest` | `TableFit.spread` on a shown table narrowed and widened point by point, the total never past the client area. Regression: at 150 % widening set one column before narrowing the other and left both win32 scroll bars showing. `ScaleSlack` allows one point of rounding at a fractional zoom |
| `TableFitGuiTest` | Keyboard Shortcuts and the command palette fitting a 1100x700 screen with no cell narrower than its text; a cut Keys cell's tool tip |
| `DialogTitlesGuiTest` | Every dialog and tool window: no title holding `&` or ending `...`; column alignment and widths no narrower than the header plus `TableFit.HEADER_PADDING` |
| `ResultTabMenuGuiTest` | The results tab menu's order and items, Keep Results, Close variants, Filter to Tab, keyboard placement |
| `PseudoLocaleSurfaceTest` | In `en-XA`, the main window, its menus, About, Licenses, every dialog and tab page: `PseudoTexts` reports text not from the bundle, non-ASCII lost to `?`, and a control narrower than its text. Each `PseudoTexts.Exemption` names data the bundle does not produce |
| `FolderSearchGuiTest` | Search in Folder: summary, file rows and statuses, the selected file's lines, opening a line, kept sets, the exclude field, `F4`, Clear and Clear All |
| `ToolWindowFitGuiTest` | Search in Folder fitting a small work area and reopening at its closed size; an oversized remembered Marks List size fitted to the monitor |
| `ModalShellsTest` | `ModalShells.owner`, the waits for a modal shell, a native chooser and a disposed window, `ModalStackingCheck.violation`, and a slot's error waiting for another window's modal. Ownership and visibility only: Xvfb has no window manager to stack windows |
| `EncodingComboTest` | `EncodingCombo` listing common charsets until its source delivers, keeping the selection, dropping a delivery after dispose |

### Themes and win32 dark mode

| Class | Covers |
|---|---|
| `ChromeColorsTest` | `Win32ChromeColors` and `NativeChromeColors` on any platform: dark colors per control kind, controls that keep their own, live switches restoring system colors, late controls at `SWT.Skin`, empty-field painting, tool item inks and faded disabled images, a window waiting for its rebuild |
| `ChromeWindowTest` | The main window under `Win32ChromeColors`: each row, field and toolbar through dark, light and dark; the Predefined filters push item. Fails at setup when an earlier test left GTK's dark preference set |
| `MenuIconsTest` | `MenuIcons.icon` for every command, an SVG and both inks for every `ToolIcons` name, per-platform `MenuBehavior` images, ink and disposal |
| `WindowViewsTest` | `WindowViews` rebuild turns: one window per turn, a switch and back rebuilding nothing, every window held by a modal dialog in any window, windows held by `holdWhile` or a native chooser rebuilt after it closes, the notice queue moved to the rebuilt window |
| `LiveThemeGuiTest` | 10 View > Theme switches with 1, 5 and 20 tabs: window state, tool windows, running work and stacking carried; shells, tracked resources and listener fields flat from switch 2 to 10; on win32 menu and title bar pixels. One test per tab count keeps each under the `HangWatchdog` bound. Waits for the guide's first page before the rebuild, because a held browser's hidden shell would change its shell count. Diagnostics go to `target/diagnostics/livew/` |
| `RebuildLayoutGuiTest` | Tab strips and views at their bounds after a rebuild, a maximized window kept maximized, the busy cursor carried through a rebuild |
| `LiveSwitchTest` | A switch with Preferences and Keyboard Shortcuts open (`SlotWindows`): on win32 Preferences replaced with its state and bounds (`SameRectangle`); from screen pixels, pages, tables, scroll tracks, fields and title bars on the new side. Regression: each of those stayed on its creation side until reopen or rebuild |
| `ComboListGuiTest` | A read-only combo's closed field and open list readable under dark and through switches |
| `ComboSelectionGuiTest` | win32 only, dark start: open combo lists under the shipped colorings readable |
| `Win32ContextFieldTest` | win32 only, from screen pixels: a light-built text field behind a modal dialog through three Dark -> Light round trips. Regression: it drew near-black under light |
| `Win32FindRowTest` | win32 only, from screen pixels: the quick find button, box and find row fields dark behind Preferences under Dark and light after the switch back. Regression: a light-built window kept light faces, boxes and borders |
| `Win32DarkDialogsTest` | win32 only: every dialog, tool window and Preferences tab under dark and light starts reading its body color with readable text, tab rows, hover and check box interiors, enabled and disabled push button labels. Where a screen read fails (`windows-11-arm`) it prints the first label through `Control.print`. Saves to `target/diagnostics/win32-dark-dialogs/` |
| `ResourceLeakTest` | Display tracking (`DeviceData.tracking`) through rounds of tabs, theme, zoom and menu sync: each tracked type's count back to the warm-up's, with each new object's allocation stack on failure. SWT does not track `Color` |
| `PlatformBehaviorTest` | Each view-layer platform branch on the running platform against `SWT.getPlatform()` and the loaded GTK version. Each CI platform pins its own row |
| `MainWindowSlotTest` | No display: every `MainView` method reaching the slot's view once (found by reflection) |
| `ActivationOrderTest` | `ActivationOrder` ordering shells by last activation |
| `GuideScreenshotsTest` | Writes the user guide's images except column view; runs only with `-Dqlogg.guide.shots=<dir>` |

### Platform seams (`ui.swt.platform`)

Each test that reflects into SWT resolves every member it uses, so an SWT
upgrade that removes one fails there.

| Class | Covers |
|---|---|
| `PlatformTraitsTest` | No display: every value and seam class for win32, cocoa, GTK 3 and GTK 4, and `windowRaise` on GTK 3 per GDK backend; `LoadedToolkit` choosing GTK 4 from the loaded version; no boolean method but `macKeys`. The tests of the host's own choice are tagged `swt`, since they need the host's fragment |
| `PlatformSeamsTest` | Each platform's seam classes constructed directly: which rebuild windows, record the side, ink menus, minimize, give Always on Top a tool tip, raise link contrast, build tool window menus, wait for launch documents, show the guide notice, draw cell images |
| `WindowStackingTest` | Each stacking class on its own platform: `_NET_WM_STATE_ABOVE` on GTK 3 X11, `WindowManagerStacking` on GTK 4 and Wayland, `WS_EX_TOPMOST`, cocoa window levels with nested dialogs and a minimized tool window leaving its owner on screen |
| `WindowPlacementTest` | Each `WindowPlacement` class: win32's second placement, no position under Wayland, `GtkWindowPlacement.afterOpen` and `Gtk4WindowPlacement.afterOpen` maximizing, `Win32WindowPlacement.fit` and `pixels`, `restore`, `restack` and `openInPlace` without activation |
| `CocoaMenuBehaviorTest` | No display: `popupLocation` moving a point down, and the `SWT.OpenDocument` listener passing a named event's file on and skipping an unnamed one |
| `CocoaAccessibleLabelsTest` | The `AXShowMenu` action's name, description and keyboard `MenuDetect`; on cocoa, `accessibilityPerformAction:` opening a control's menu (`CocoaObjc`) |
| `CocoaTabElementsTest` | The per-tab elements through the listeners on any host: `AXChildren` and the hit test answer them, `AXTabs` keeps the child ids, names and help read `&` as written, and a tab's action selects it before the keyboard `MenuDetect`, leaving the focus on the folder. Regression: an unselected tab's action opened the selected tab's menu and moved the focus to the view |
| `Gtk3NativeNamesTest` | `Gtk3NativeNames` resolving its four members on Linux, chosen only on GTK 3, and on GTK 3 a tool item's ATK name read back (`AtkNames`) |
| `GtkX11RaiseTest` | The reflected SWT members on Linux, `WindowRaise.PLATFORM`, and on GTK 3 under X11 a current server time from each title rewrite, the title kept, and a raise activating a window behind another |
| `CocoaChromeTest` | `CocoaChrome` recoloring to a pinned side that differs from the cached one, including fields created while a menu holds `SWT.Skin`, table and tree headers and combos, and on cocoa a table's top index kept through a side change. Regression: the header covered the first row |
| `CocoaComboListTest` | cocoa only, from screen pixels: a pinned read-only `Combo`'s title and menu items at 4.5:1, except the highlighted row, whose colors macOS draws. Regression: items unreadable under a dark pin |
| `ContrastTest` | No display: `Contrast.readable` lightening, darkening and keeping link colors |
| `DialogColorsTest` | `Win32DialogColors` on any platform: dark dialog colors per control kind, late fields at `SWT.Skin`, unfocused selection fill, empty-field hint painting, `switched` and `replaceOnSwitch`; `NativeDialogColors` changing nothing |
| `DialogGridLinesTest` | `DialogColors.gridLines` and the win32 dark rules and header dividers read from the screen (fails if SWT stops honoring the header line key), `rules` and `rowRules` at 150 % |
| `DialogTabsTest` | Each platform's `DialogTabs` class, `CocoaDialogTabs` Ctrl+PageDown traversal, and on win32 the same key results from both folders |
| `CellImagePlacementTest` | `Win32CellImages` image inset and centering with and without grid lines, also at `swt.autoScale=150`; `Zoom.whole` and `pitch` |
| `Win32MenuInkTest` | `Win32MenuBehavior.ink` following the start side and a `Win32MenuThemes` flush |
| `Win32MenuThemesTest` | The foreign-function names `Win32MenuThemes` resolves; on win32 uxtheme ordinal 136 linking and flushing each way |
| `Win32ElevatedDropTest` | Every `java.lang.foreign` name `Win32ElevatedDrop` uses resolving; on win32 its SWT members, the token read, nothing registered unelevated, a throwing hook returning false from `register`, and a registered shell taking a posted `WM_DROPFILES` until disposal restores SWT's window procedure. Fails after an SWT or JDK change removes a member |
| `Win32ListBoxTest` | win32 only: every member `Win32ListBox` reflects on resolves in this SWT |
| `Win32TitleBarsTest` | win32 only, from screen pixels: `Win32TitleBars.set` turning an open shell's title bar dark and back |
| `Win32FieldThemeTest` | win32 only: `Win32FieldTheme.dark` and `clear` on fields, combos and buttons, and `follow` on a `List` both ways, resolving every member |
| `Win32DisabledButtonTest` | `Win32DisabledButton.label` dropping mnemonic `&` and keeping `&&` as `&` |
| `Win32HeaderTextTest` | `Win32HeaderText.fit` shortening a header to a prefix and `...` with the full text as tool tip |

### Test support

| Class | Covers |
|---|---|
| `SwtUiDispatcherTest` | A canceled timer not running; cancel after dispose doing nothing |
| `HangWatchdogTest` | The dump naming the test and showing the calling thread's stack |
| `DarkPreferenceResetTest` | On GTK, a new `Display` light after the one before it preferred dark |
| `NativeDialogsTest` | The class name `EventLoopWatchdog.NATIVE_DIALOGS` holds |
| `TrimCacheRestoreTest` | The trim cache restored to the starting file, or deleted when there was none |
