# qlogg-ui-swt

The SWT views, in package `io.github.ajdailey.qlogg.ui.swt`. They draw and
forward input; behavior lives in `qlogg-app`. The module depends on
`qlogg-app`, `qlogg-core`, slf4j-api and SWT, and is compiled and tested
against the build host's SWT fragment.

---

## Map

| Classes | Contents | Detail |
|---|---|---|
| `MainWindow`, `TabStrip`, `SearchBar`, `ColumnChooser`, `ResultsPane`, `QuickFindBar`, `TabDots`, `TabStripButtons`, `TabStripHeight`, `TabList`, `WindowBusyCursor`, `ResultTabMenu`, `TabWheel`, `AccessibleName`, `OpenDocuments`, `FocusCycle`, `WindowFocusCycle`, `TabClick` | The main window: top row, tab row, split body, search row, filtered view, status bar, busy cursor, focus regions | [docs/main-window.md](docs/main-window.md) |
| `MainMenuBar`, `ToolMenuBars`, `MenuIcons`, `TimeSyncMenu`, `ColorLabelMenu`, `AppMenu`, `AcceleratorHold` | Menu bar, tool window menus on macOS, menu item icons, listed entries, Time Sync and Color Label cascades, macOS application menu, accelerators cleared during a key sequence | [docs/menus.md](docs/menus.md) |
| `LogCanvas`, `TextGrid`, `RowPainter`, `ColumnRowPainter`, `ColumnHeader`, `CellGrid`, `PaletteColors`, `SwtKeys`, `SequenceKeys`, `OverviewBar` | The log view and its column view, its key sequences and the overview bar | [docs/log-view.md](docs/log-view.md) |
| `Dialogs` and the dialog classes, `CommandPaletteWindow`, `TableFit`, `GuideWindow`, `ScratchpadWindow`, `MultiSearchWindow`, `FolderSearchWindow`, `MarksWindow`, `ColorField`, `EncodingCombo`, `RuleColumnField`, `SaveForms` | Dialogs and tool windows | [docs/dialogs.md](docs/dialogs.md) |
| `SwtThemeService`, `Icons`, `ToolIcons` | Native widget theme per platform, dialog colors, the main window's rows under dark on win32, tab strip colors, icons | [docs/theme.md](docs/theme.md) |
| `WindowViews`, `MainWindowSlot`, `RebuildState`, `NativeDialogs` | Rebuilding each main window over its controllers for a theme switch on win32; native choosers counted so a window waits for them | [docs/theme.md](docs/theme.md#window-rebuild) |
| `SwtUiDispatcher` | `UiDispatcher` over the Display | [UI thread](#ui-thread) |
| Package `ui.swt.platform`: `PlatformTraits` and its classes per platform, the seam interfaces (`ThemeFollow` with `WindowRebuild`, `FullScreen`, `MenuBehavior`, `KeyBehavior`, `LaunchDocuments`, `AccessibleLabels`, `WindowPlacement`, `GuideDisplay`, `DialogColors`, `DialogTabs`, `CellImages`, `ChromeColors`, `WindowStacking`, `ToolItemSizing`, `ComboListSelection`, `ListSelection`) and theirs, `KeyboardMenu`, `CocoaChrome`, `NativeTheme`, `NativePrograms`, `Contrast`, `Zoom` | Every view-layer platform difference: native theme and link contrast, full screen, menus, keyboard context menus, launch files, accessible labels, placement, the user guide, dialog colors, dialog tab folders, table cell images, the main window's rows under dark on win32, cocoa shell recoloring, Always on Top, tool item sizing, the dark combo list and list selection on win32 | [docs/main-window.md](docs/main-window.md#platform-traits) |

## UI thread

`SwtUiDispatcher` implements `UiDispatcher` over the Display. It is the only
class that calls `Display.asyncExec` or `timerExec`, and nothing calls
`syncExec`. It drops a submission once the Display is disposed, including when
disposal races the call. `cancelTimer` cancels a `timerExec` task that has not
run.

View classes must not block the UI thread. `ArchitectureTest`
(`qlogg-launcher`) rejects in this module `Future.get`, `Thread.join`,
`Thread.sleep`, `Object.wait`, `Lock.lock`, `Condition.await`,
`Semaphore.acquire`, `BlockingQueue.put` and `take`, `CountDownLatch.await`,
`OperationHandle.await`, `Charset.availableCharsets`, `Charsets.available` and
`java.nio.channels`.

Views read controller state only. They do not use `LogDocument`,
`MutableLineSet`, `LineReader` or `FoldMap`, do not call the `Viewport`
mutators, and use only the enums of `core.search` and `core.watch`.

## Public SWT API

The views use only SWT's public API, so they run unchanged on GTK 3 and GTK 4;
`ArchitectureTest` rejects a dependency on `org.eclipse.swt.internal` and, outside
`ui.swt.platform`, a string starting with that name. Platform differences go
through `PlatformTraits` ([main window](docs/main-window.md#platform-traits)).
`GtkWindowPlacement` and `Gtk3Traits` read the GDK backend system property, an
internal name that fails safe when absent. View > Always on Top, Window >
Minimize of a tool window on cocoa, GTK 4 tool item sizing and the dark win32
combo list, list selection and the field, combo and button themes of a window waiting
for its rebuild are the exceptions:
`Win32Stacking`, `CocoaStacking`, `GtkX11Stacking`, `Gtk4ToolItemSizing`,
`Win32ListBox` and `Win32FieldTheme` reach SWT internals by reflection, and `ArchitectureTest` allows reflection
nowhere else ([main window](docs/main-window.md#always-on-top),
[theme](docs/theme.md#gtk-4-tool-item-size),
[combo lists](docs/theme.md#combo-list-selection),
[lists](docs/theme.md#list-selection),
[text fields](docs/theme.md#chrome-colors)). Dark win32 dialog header
dividers are the last exception: `Win32HeaderLines` sets the Display data key
`org.eclipse.swt.internal.win32.Table.headerLineColor`, and `ArchitectureTest`
allows that string in no other class ([theme](docs/theme.md#dialog-colors)).
`Win32MenuThemes` calls uxtheme `FlushMenuThemes` through `java.lang.foreign`
by reflection after a live theme switch
([theme](docs/theme.md#window-rebuild)).

### GTK 4

GTK 3 is the Linux default. GTK 4 is an experimental opt-in: set `SWT_GTK4=1`,
or pass `--gtk4` to `bin/qlogg`, before starting QLogg (linux-x86_64 only;
linux-aarch64 has no SWT GTK 4 natives and stays on GTK 3). When GTK 4 fails
to load, SWT falls back to GTK 3, and QLogg logs a WARN and uses its GTK 3
behavior. Open SWT GTK 4 defects affect the log view: slow scrolling, custom
painting and missing mouse events.

Under GTK 4, Help > User Guide shows a notice naming the guide's copy and
creates no `Browser`, because WebKitGTK 6.0 aborts the JVM when the browser
starts (measured, Ubuntu 24.04).

## UI text

Every label, title and message comes from `UiText` (`qlogg-app`).

## Testing

Tests are tagged `swt` and open real windows. How they run and what each
class covers is in [TESTING.md](TESTING.md).
