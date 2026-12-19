# qlogg-ui-swt

The SWT views, in package `io.github.ajdailey.qlogg.ui.swt`. They draw and
forward input; behavior lives in `qlogg-app`. The module depends on
`qlogg-app`, `qlogg-core`, slf4j-api and SWT, and is compiled and tested
against the build host's SWT fragment. The build renders the toolbar and menu
icons from `src/icons/*.svg` ([theme](docs/theme.md)).

---

## Map

| Classes | Contents | Detail |
|---|---|---|
| `MainWindow`, `TabStrip`, `SearchBar`, `ColumnChooser`, `ResultsPane`, `QuickFindBar`, `TabDots`, `TabStripButtons`, `TabStripHeight`, `TabList`, `WindowBusyCursor`, `ResultTabMenu`, `TabWheel`, `AccessibleName`, `OpenDocuments`, `FocusCycle`, `WindowFocusCycle`, `TabClick` | The main window's rows, tab strips, split, filtered view, status bar, busy cursor and focus regions | [docs/main-window.md](docs/main-window.md) |
| `MainMenuBar`, `EncodingSlices`, `ToolMenuBars`, `MenuIcons`, `CommandItems`, `ActiveWindow`, `TimeSyncMenu`, `ColorLabelMenu`, `AppMenu`, `AcceleratorHold` | Menu bar, macOS tool window menus, menu icons, Time Sync and Color Label cascades, macOS application menu, accelerators held during a key sequence | [docs/menus.md](docs/menus.md) |
| `LogCanvas`, `TextGrid`, `RowPainter`, `ColumnRowPainter`, `ColumnHeader`, `CellGrid`, `ControlBoxes`, `PaletteColors`, `SwtKeys`, `SequenceKeys`, `OverviewBar` | The log view, column view, key sequences and overview bar | [docs/log-view.md](docs/log-view.md) |
| `Dialogs` and the dialog classes, `WindowDialogs`, `TextWindow`, `CommandPaletteWindow`, `TableFit`, `GuideWindow`, `ErrorExitBox`, `ScratchpadWindow`, `MultiSearchWindow`, `FolderSearchWindow`, `MarksWindow`, `ColorField`, `EncodingCombo`, `RuleColumnField`, `SaveForms`, `KeyCapture` | Dialogs and tool windows | [docs/dialogs.md](docs/dialogs.md) |
| `ModalShells` | Waits for visible modal dialogs and native choosers, and the innermost modal owner | [docs/dialogs.md](docs/dialogs.md#modal-shells) |
| `SwtThemeService`, `Icons`, `ToolIcons` | Native widget theme, cocoa chrome, tab strip colors, icons | [docs/theme.md](docs/theme.md) |
| `Win32ChromeColors`, `Win32DialogColors`, `Win32DialogTabs`, `Win32ComboListSelection`, `Win32ListSelection` (`ui.swt.platform`) | Main window, dialog and list colors under dark on win32 | [docs/win32-dark.md](docs/win32-dark.md) |
| `WindowViews`, `MainWindowSlot`, `RebuildState`, `ActivationOrder`, `NativeDialogs` | Rebuilding a main window over its controllers for a theme switch on win32 | [docs/theme.md](docs/theme.md#window-rebuild) |
| `SwtUiDispatcher` | `UiDispatcher` over the Display | [UI thread](#ui-thread) |
| Package `ui.swt.platform` | `PlatformTraits`, the seam interfaces and their classes per platform, and helpers (`KeyboardMenu`, `CocoaChrome`, `NativeTheme`, `NativePrograms`, `Contrast`, `Zoom`) | [docs/main-window.md](docs/main-window.md#platform-traits) |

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

The views use only SWT's public API, so they run unchanged on GTK 3 and GTK 4.
`ArchitectureTest` rejects a dependency on `org.eclipse.swt.internal` and,
outside `ui.swt.platform`, a string starting with that name. Platform
differences go through `PlatformTraits`
([main window](docs/main-window.md#platform-traits)). `GtkWindowPlacement` and
`Gtk3Traits` read SWT's GDK backend system property, and `GtkTraits` and
`LoadedToolkit` its GTK version property; both are internal names that fail
safe when absent.

The classes below are the exceptions. `ArchitectureTest` allows reflection in
no other view class and the header line key in no class but
`Win32HeaderLines`:

| Class | Reaches | Detail |
|---|---|---|
| `Win32Stacking`, `CocoaStacking`, `GtkX11Stacking` | View > Always on Top; Window > Minimize of a cocoa tool window | [main window](docs/main-window.md#always-on-top) |
| `Gtk4ToolItemSizing` | GTK 4 tool item size | [theme](docs/theme.md#gtk-4-tool-item-size) |
| `Gtk3NativeNames` | GTK 3 tool item names for screen readers | [main window](docs/main-window.md#tool-item-names) |
| `GtkX11Raise` | Raising a window on GTK 3 under X11 with the X server time | [main window](docs/main-window.md#raise) |
| `Win32ListBox` | The dark win32 combo list and list selection | [combo lists](docs/win32-dark.md#combo-list-selection), [lists](docs/win32-dark.md#list-selection) |
| `Win32FieldTheme` | Field, combo and button themes of a window waiting for its rebuild | [text fields](docs/win32-dark.md#chrome-colors) |
| `Win32HeaderLines` | The Display data key `org.eclipse.swt.internal.win32.Table.headerLineColor` for dark dialog header dividers (no reflection) | [win32 dark](docs/win32-dark.md#dialog-colors) |
| `Win32MenuThemes` | uxtheme `FlushMenuThemes` through `java.lang.foreign`, by reflection, after a live theme switch | [theme](docs/theme.md#window-rebuild) |
| `Win32ElevatedDrop` | SWT internals, by reflection, and shell32, user32, advapi32 and kernel32 through `java.lang.foreign`, for the classic file drop on an elevated window | [main window](docs/main-window.md#input-and-commands) |

### GTK 4

GTK 3 is the Linux default. GTK 4 is an experimental opt-in on linux-x86_64
(`SWT_GTK4=1`; linux-aarch64 has no SWT GTK 4 natives). When GTK 4 fails to
load, SWT falls back to GTK 3, and `LoadedToolkit` logs a WARN and QLogg uses
its GTK 3 behavior. Open SWT GTK 4 defects affect the log view: slow
scrolling, custom painting and missing mouse events.

Under GTK 4, Help > User Guide shows a notice naming the guide's copy and
creates no `Browser`, because WebKitGTK 6.0 aborts the JVM when the browser
starts (measured, Ubuntu 24.04).

## UI text

Every label, title and message comes from `UiText` (`qlogg-app`).

## Testing

Tests are tagged `swt` and open real windows. How they run and what each
class covers is in [TESTING.md](TESTING.md).
