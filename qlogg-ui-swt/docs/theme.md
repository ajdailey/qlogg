# Theme and icons

`SwtThemeService` applies `ui.theme` to native widgets and reports system
appearance changes; `CocoaChrome` recolors native widgets on macOS;
`DialogColors` and `DialogTabs` color dialogs and `ChromeColors` the main
window's rows and fields under dark on win32
([win32 dark mode](win32-dark.md)); `TabStrip.colorTabs` colors the tab strips; `Icons` and
`ToolIcons` load the images. Module overview: [../README.md](../README.md).

## Palette

The palette comes from `ApplicationController.theme()`: the theme's, or the
`view.colors` scheme's. The `light` and `dark` schemes hold the theme palettes,
so the log views can take either side in either chrome. A palette change
recolors both log views, the overview bar, the tab strips and the tab dots at
once: each view disposes its `PaletteColors` and creates them from the new
palette. Native widgets take `ui.theme` alone through
`Display.setDarkThemePreferred`, so a light scheme can sit in dark chrome and
the reverse.

| Surface | Colors from |
|---|---|
| `LogCanvas` (main and filtered), gutter, `OverviewBar`, `TabDots`, the main, results and scratchpad tab strips, `TabStripButtons` and their icons' ink, the empty log and results areas | The palette |
| Toolbars, search row, status bar, sash, dialogs, `MarksWindow` table, the scratchpad's text | Native, `ui.theme`; `ToolIcons` inks from the native background |
| Top row, search row, quick find bar, status bar, sash and their fields on win32 under dark | `Win32ChromeColors` ([Chrome colors](win32-dark.md#chrome-colors)) |
| Shells, lists and headers on cocoa | `CocoaChrome`, the pinned side; skips `PALETTE_COLORED` controls |
| Dialogs and tool windows on win32 under dark | `Win32DialogColors`, `Win32DialogTabs` ([Dialog colors](win32-dark.md#dialog-colors)) |

## Native widget theme

`SwtThemeService` reaches native widgets through the platform's `ThemeFollow`:
`GtkThemeFollow`, `Win32ThemeFollow` or `CocoaThemeFollow`. It reads the system
setting through `NativeTheme.systemDark` (`Display.isSystemDarkTheme()`) and
turns `SWT.Settings` into a change event. Its `preferDark` calls
`ThemeFollow.preferDark`, then `ThemeFollow.showOnWindows` with the
`WindowRebuild` the launcher set (`WindowRebuild.NONE` until then).

| Platform | At start and at a switch | System appearance change |
|---|---|---|
| GTK | `SwtThemeService.open` calls `setDarkThemePreferred` for Light and Dark, and `preferDark` at each switch; the GTK theme's dark variant applies to existing widgets at once | SWT reads the system setting once at Display creation, so a change applies at the next start |
| win32 | Widgets read the setting only when created, so `open` sets it before the first Shell (System: the system setting at that moment). A switch runs `showOnWindows` ([Window rebuild](#window-rebuild)) | `NativeTheme.poll` reads `Display.isSystemDarkTheme()` every 500 ms, because SWT sends `SWT.Settings` only 2 s after `WM_SETTINGCHANGE`; under System a change acts as a switch |
| cocoa | `start` pins the application appearance to the side `ui.theme` resolves to in every mode; a switch pins the new side and `CocoaChrome` recolors every shell ([Cocoa chrome](#cocoa-chrome)); no rebuild | SWT sends no `SWT.Settings`, so `NativeTheme.poll` reads the setting every 500 ms; under System a change re-pins, since SWT has no call that unpins |

A GTK `Link` keeps the link color of its creation through a theme change, and
Adwaita's dark link color has 3.25:1 on its window background. Each new `Link`
calls `SwtThemeService.colorLink`, and `SwtThemeService` calls
`ThemeFollow.settingsChanged` at each `SWT.Settings`; `GtkThemeFollow` then
gives every link the system link color raised to 4.5:1 on its background
(`Contrast.readable`, moved toward white or black). win32 and cocoa do nothing
there.

## Window rebuild

On win32 the menu bar, title bar, scroll bars and buttons take the theme only
when created: a repaint, `setMenuBar`, a resize or a minimize and restore leaves
the menu bar `#ffffff` after `setDarkThemePreferred(true)`. At a change of side
(against `DialogColors.nativeDark`), `Win32ThemeFollow.showOnWindows` sets the
preference and `DialogColors.NATIVE_DARK`, calls `Win32MenuThemes.flush`,
brings the title bars, scroll bars and open dialogs to the new side
([Live switch](#live-switch)), and calls `WindowRebuild.rebuild`.

The pop-up menu theme (menu bar menus, cascades, context menus) is
process-wide: uxtheme draws menus in their first side until `FlushMenuThemes`
runs, which SWT 3.136.0 never calls and no public API reaches.
`Win32MenuThemes.flush` calls it as uxtheme ordinal 136 (no exported name):
`LoadLibraryA("uxtheme.dll")`, then `GetProcAddress` by ordinal, through
`java.lang.foreign` by reflection, because that API is a preview in Java 21.
It links once per process. Every launcher passes
`--enable-native-access=ALL-UNNAMED`, so the link prints no restricted-method
warning. A failed link or call logs one WARN, and menus keep the start side
(`NativeTheme.startDark`). `Win32MenuThemes.shownDark` reports the side menus
show; the menu icons' ink follows it.

`WindowViews` implements `WindowRebuild`. The launcher wraps each `MainWindow`
in a `MainWindowSlot`, which implements `MainView` by forwarding to the current
window, so `ApplicationController`, its sub-controllers and their hosts keep one
view. `WindowViews` rebuilds one window per UI turn, starting on the turn after
the request, so no window is disposed inside its own menu or key handler. A
window waits, rechecked every 250 ms, while it owns a visible modal shell (the
command palette included), a native chooser runs over it, a menu bar menu shows,
or a modeless window it owns holds input (`WindowViews.holdWhile`): Preferences
while open, Marks List while a comment edit is open, the scratchpad while a
transform runs. Disposing any of them would drop the user's input or the
dialog's result. It also waits while any other window shows a modal or native
chooser (`ModalShells.shown`): the new shell could open over it and leave it out
of reach. Every `FileDialog`, `DirectoryDialog`, `ColorDialog` and `MessageBox`
opens through `NativeDialogs`, which counts it on its top-level shell.

`WindowViews` records the side each window was built under and rebuilds a
window only while that side differs from the current one: a switch and back
before a window's turn leaves it alone, and a window opened after a switch is
not rebuilt. A hidden window, or one whose controller shuts down, takes the
side without a rebuild.

`MainWindowSlot.rebuild` reads a `RebuildState`, detaches the old window
(`MainWindow.detach` stops listening and disposes the views), builds a
`MainWindow` over the same controller, adds the tabs, applies the state, and
disposes the old shell last, so `WindowViews.anyOpen`, the launcher's event loop
condition, never sees no window. It then redraws the frames of the new window
and its owned windows (`RebuildState.redrawFrames`,
`WindowPlacement.redrawFrame`: `SWP_FRAMECHANGED` on win32, nothing elsewhere),
because an inactive caption keeps the other side's shade until redrawn.
Documents, view positions, searches, marks, follow, quick find, kept results
and the shown set live in the controllers and carry unchanged. Running work
continues (Search in Folder through `FolderSearchWindow.keepSearch`), and the
busy count stays in the slot, so the busy cursor shows on the new window and its
reopened tool windows. The new window takes over the old one's `NoticeQueue`
(`MainWindow.takeNoticesFrom`): the notice showing stays with the time it has
left, and the waiting ones keep their order. The new window's tab strips lay
out again once `CTabFolder` measures their buttons on a later UI turn
([Tab strip height](main-window.md#tab-strip-height)).

| Carried by `RebuildState` | How |
|---|---|
| Bounds, maximized, full screen, title | Placed before the tabs (`WindowPlacement.restore`), the restore bounds before the maximize (GTK maximizes again after open, `WindowPlacement.afterOpen`); full screen after open |
| Minimized | Minimized again after open, with the restore bounds kept; activates only another main window that was active |
| Always on Top | `setOnTop` before open |
| Focus (main view, filtered view, search row, quick find) and the active shell | Restored when the main window or one of its tool windows was active |
| Marks, Search in Open Files, Search in Folder, scratchpad, Show Log, Keyboard Shortcuts, user guide | Reopened at the old bounds with the scratchpad's tabs and text, the log text, the shortcuts filter and the guide's last location |
| Tool window stacking order | `WindowPlacement.restack` in `ActivationOrder`, before the active shell is activated |
| Context menus | Closed |

A rebuild of one window takes 187 to 334 ms on `windows-2025` with 1 to 20
tabs, over the 100 ms UI bound; a switch is rare and user-initiated, so the
stall is accepted. The user guide reloads at its last anchor; JavaScript is
off, so the scroll position within a section is lost.

`WindowPlacement.restore` gives a new shell the bounds of the shell it
replaces. On win32 under monitor-specific scaling (SWT 3.136.0's default),
`getBounds` and `setBounds` convert through whole points, so at 150% a value 1
px above a multiple of 3 px grows by 1 px. `Win32WindowPlacement.restore`
compares the two shells' sizes (`getSize`) and client area offsets
(`Display.map`), which SWT returns in fractional points, and sets the source's
pixels with `SetWindowPos` through `Win32ListBox`'s members. A minimized source,
or a value that is no whole pixel, keeps SWT's rounding. Elsewhere `restore` is
`setBounds`.

`WindowPlacement.restack` (win32 `moveAbove`, which does not activate;
elsewhere nothing) stacks the reopened tool windows in the old order, which
`ActivationOrder`, an `SWT.Activate` Display filter, records: on win32 a user
raises an owned window only by activating it. Without it the last reopened
window ends on top.

### Live switch

At a change of side on win32, `Win32ThemeFollow.showOnWindows` brings the open
windows to the new side before `WindowRebuild.rebuild`, so a main window that
waits for its rebuild behind Preferences matches its dialogs.
`Win32FieldTheme.follow` gives a control the window theme SWT 3.135.0 gives it
at creation on that side, through `Win32ListBox`'s members, then redraws its
frame (`SWP_FRAMECHANGED`), where its scroll bars draw:

| Control | Dark | Light |
|---|---|---|
| `Tree`, `Table` | `Explorer`, `AllowDarkModeForWindow` true | `Explorer`, `AllowDarkModeForWindow` false |
| A table's header (`LVM_GETHEADER`), a tree's scrolling parent window | `Explorer`, `AllowDarkModeForWindow` true | No theme |
| `Combo` | `CFD`, `AllowDarkModeForWindow` true | No theme |
| `Text`, `List`, `Button`, `Slider`, a `Canvas` with scroll bars or a border | `Explorer`, `AllowDarkModeForWindow` true | No theme |
| A bordered field, list, table, tree or canvas | `WS_BORDER` | `WS_EX_CLIENTEDGE` |

The table is read from SWT 3.135.0 source (`createHandle` of `Scrollable`,
`Tree`, `Table`, `Combo` and `Slider`, `OS.setTheme`). An unthemed scroll bar
keeps the side of its creation (the log view track `#f0f0f0` under dark until
the rebuild). SWT 3.136.0 gives a `List` created under dark `DarkMode_Explorer`
without `AllowDarkModeForWindow` (`List.maybeEnableDarkSystemTheme`); `follow`
keeps the row above, and a list's selected row stays readable under dark and
light with either version (measured on build 26300).

- Main windows: `Win32ThemeFollow` themes every `Slider`, `Tree`, `Table` and
  scrolled `Canvas`, so the log views' scroll bars change at once. Fields,
  combos and buttons follow through `Win32ChromeColors`
  ([Chrome colors](win32-dark.md#chrome-colors)).
- Title bars: SWT 3.136.0 sets `DWMWA_USE_IMMERSIVE_DARK_MODE` only when it
  creates a shell under the dark setting. `Win32TitleBars.follow` calls
  `Shell.setDarkThemePreferred`, public API that sets that attribute, on every
  open shell, then redraws its frame.
- Dialogs: `Win32DialogColors.switched` brings each open dialog of the other
  side over. Preferences registers through `DialogColors.replaceOnSwitch`
  (`WindowDialogs`), because its tab folder (`DialogTabs`) is a `CTabFolder` or
  the native `TabFolder` by the side it was created on, and an unreplaced one
  reads light after a switch to dark. On a later UI turn a new Preferences
  opens at the old bounds and stacking place, active only when the old one is
  (`WindowPlacement.openInPlace`), with the old one's fields (applied or not),
  shortcut overrides, Shortcuts filter, tab and messages; then the old one is
  disposed. The replacement waits, rechecked every 250 ms, while a native
  chooser or a child shell runs over it, and holds the window's rebuild from its
  constructor (`WindowViews.holdWhile`). Not carried: focus, the Shortcuts tab's
  selected command and a captured key not yet added. Every other dialog and tool
  window is recolored in place (`restyle`): each control follows, takes the
  `style` colors or has `unstyle` clear the ones `style` set, so a color the
  dialog set stays. The grid rules, unfocused selection, empty-field hint and
  list and combo selection hooks read at each paint or message whether the
  dialog is colored.

Not followed until the window is rebuilt or the dialog reopened: the menu bar
(no public SWT API redraws it in the other side); About's logo, picked at
creation; a `Spinner`'s arrows; a colored push button's corner radius, which SWT
reads at creation (`Button.useDarkModeExplorerTheme`); the user guide's page,
which its HTML colors.

## Cocoa chrome

Pin the application appearance only together with `CocoaChrome`. cocoa SWT
caches its widget colors under the system appearance at Display creation, and a
pinned appearance that differs draws native text over the cached backgrounds
(white on light gray).

While the pinned side differs from the cached one, `CocoaChrome` gives each
shell the pinned side's window color with `INHERIT_FORCE`, from constants
measured on macOS 15. A `TabFolder` stops that inheritance, so its check boxes
get a transparent background and its titles the text color. Tables, trees,
lists, editable combos, fields, spinners and a `CTabFolder` get list colors. A
`PALETTE_COLORED` control keeps its colors. A `SWT.Show` filter covers shells
opened later and an `SWT.Skin` listener controls created later.

SWT sends `SWT.Skin` from `readAndDispatch` and layout, neither of which runs
while a menu tracks. A control whose `CocoaChrome.STYLED` side is not the pinned
one is therefore also styled at its `SWT.Show` and, while a pop-up menu shows,
by a sweep of every shell each 100 ms through the `UiDispatcher` timer, which
runs during tracking. A menu bar sends `SWT.Show` with its shell and no
`SWT.Hide`, so it does not start the sweep. Each control of a recolored shell
receives `SWT.Settings`, so `ToolIcons` re-inks.

Back on the cached side the colors return to null, except Table and Tree
headers: they carry explicit list colors from creation, because null header
colors draw blank labels in dark. A visible Table header is hidden and shown
again when its side changes (`ThemeFollow.HEADER_DARK`), so it repaints right of
the last column too; a Tree repaints at once.

A control type `CocoaChrome.style` does not list keeps SWT's cached colors
behind text AppKit draws in the pinned appearance; a new type that SWT paints
with cached colors needs a row there. Composites, sash forms, tool bars and
labels take the forced shell background. Links, push and toggle buttons, scroll
bars, sliders, progress bars and the guide's `Browser` take their colors from
AppKit (links, sliders and progress bars unverified). `LogCanvas`,
`OverviewBar` and `TabStripButtons` paint from the palette.

Limits on cocoa:

- A read-only `Combo` (an `NSPopUpButton`) keeps null colors on every side.
  SWT writes a Combo's foreground into each item title of its menu, and AppKit
  draws that menu in the pinned appearance, where an explicit white title draws
  `#656565` on `#323232` (2.2:1); with no color the items are readable on both
  pinned sides (measured, macOS 15, SWT 3.135.0).
- AppKit draws menus and the menu bar whole, so they stay readable. Menus from
  the menu bar follow the macOS appearance setting, not the QLogg theme:
  pinning them takes internal SWT members and a deprecated AppKit selector.
- `Display.getSystemColor` returns the cached side for the life of the
  process: `COLOR_WIDGET_NORMAL_SHADOW` (the sash grip) is one gray on both
  sides, and `NativeDialogColors.disabledText` keeps the start side, which
  still reads dimmer than enabled rows in the command palette.

## Tab strip colors

`TabStrip.colorTabs` colors the main, results and scratchpad tab strips from
the palette on every platform, at creation and on each palette change.
`CTabFolder` copies the Display's list colors when created, and the Display
reads them once, so an uncolored strip would keep them through a theme change.

| Tab | Background | Label and close button |
|---|---|---|
| Selected, focus inside the folder | `background` | `text` |
| Selected, focus elsewhere | `gutter` | `text` |
| Unselected | `gutter` | `text` |

- `CTabFolder` draws the selection background only while focus is inside the
  folder and keeps one selection foreground for both cases, so that foreground
  must read on `gutter` and on `background`. `text` on both reads at 4.5:1 or
  more in every bundled scheme; `text` on `selection` falls to 2.86:1
  (Nightwater).
- The strips follow the palette, not `ui.theme`: a fixed scheme keeps them
  through a theme change.
- `colorTabs` sets `ChromeColors.PALETTE_COLORED`, and `CocoaChrome` leaves such
  a control alone: an appearance change does not change the palette, so nothing
  would restore the colors it wrote.

## Icons

| Class | Images |
|---|---|
| `Icons` | The 16 to 256 px application PNGs rendered by `tools/icons.sh`. `DARK` is the window and taskbar icon; `LIGHT` is for in-app use with the light palette. Owned by the views that create them |
| `ToolIcons` | The toolbar, toggle, dialog and menu item icons: `icons/tool/NAME-light-16.png` (dark ink) or `NAME-dark-16.png` (light ink), with the 32 px PNG at 200% zoom. Created on first use and disposed with the owner |

`ToolIcons` picks the ink from the background of its ink source, the owner or a
tool bar given as `ToolIcons(Control, Control)`, because toolbars are native or,
on win32 under dark, painted by `Win32ChromeColors`. `reink` reads the source
through `PlatformTraits.shownBackground` and swaps the image of every item given
to `apply`. It runs on `SWT.Settings`, from the Display or from `CocoaChrome` on
the owner, and on the UI turn after a palette change, once native controls have
restyled.

GTK refreshes `getBackground` and sends `SWT.Settings` only on the first
`Display.sleep` after `setDarkThemePreferred`, so on GTK `shownBackground`
prints a visible source into a 2 px image and reads its corner pixel; a hidden
source, or a `print` that fails (GTK 4), falls back to `getBackground`. A plain
`Composite` prints white in either theme, so the search row and Predefined
Filters take a tool bar of theirs as the source. win32 and cocoa read
`getBackground`.

A menu item given to `apply(MenuItem, String)` follows the same ink. On GTK a
disabled menu item on a dark background shows a copy at 40% opacity
(`showState`), because GTK's disabled effect brightens the image there.
`fadeDisabled(true)` gives every tool item of a set the same faded copy through
`setDisabledImage`; `Win32ChromeColors` turns it on under dark, where SWT's
disabled copy maps the light ink to a gray brighter than the enabled ink
(`ChromeColorsTest` asserts the faded copy at 2.5:1 or more on `#202020`).
`fadeDisabled(false)` returns SWT's own disabled image. A set created with
`ToolIcons(Control, boolean)` keeps that ink; `MenuIcons` uses it on win32 with
the side pop-up menus show (`Win32MenuThemes.shownDark`). Menu icons:
[menus.md](menus.md).

A set created with a background color (`ToolIcons(Control, Color)`) is for a
palette-painted surface, the tab strip buttons: `reink` leaves it alone, and
`follow` takes the ink of the palette's next `gutter`.

The About dialog picks the logo variant from the background of the label that
holds it, not from the palette or the main shell.

### GTK 4 tool item size

SWT 3.136.0 on GTK 4 wraps a `ToolItem`'s GtkPicture in a box that measures 0
high for any width under GTK 4.14, so the tool bar lays an image-only item out
at its padding (12 px) and shows no icon. `ToolIcons.apply` calls
`ToolItemSizing.PLATFORM.keepIconSize` before `setImage`.
`PlatformTraits.toolItemSizing` returns `Gtk4ToolItemSizing` on GTK 4, which
turns off the picture's shrinking through SWT internals
(`ToolItem.imageHandle`, `GTK4.gtk_picture_set_can_shrink`);
`NativeToolItemSizing` does nothing on the other backends. This is a listed
Public SWT API exception, and ArchUnit `reflectionOnlyInExceptionClasses` keeps
reflection to the exception classes. If an SWT upgrade renames either internal,
the items fall back to SWT's layout and
`TabStripButtonsTest.everyToolItemIsLargerThanItsIcon` fails in the GTK 4 lane.

Every item and button image goes through `ToolIcons`, which ArchUnit
`iconsOnlyThroughToolIcons` enforces; the tab dots (`TabStrip`, `TabList`) and
`NativeCellImages`, which sets the Predefined Filters check box images, are the
exemptions.

### Icon build

`src/icons/*.svg` is the hand-authored icon set (16 px grid, strokes in
`currentColor`). At `generate-resources` the build copies JSVG (MIT, build
only) and runs `src/build/IconRenderer.java` with the Java source launcher,
which renders every SVG in both inks at 16 and 32 px into
`target/generated-resources/icons`; the jar includes them.
