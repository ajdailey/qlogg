# Win32 dark mode

On win32 the dark native theme leaves most controls light. `Win32ChromeColors`
colors the main window's rows and fields, `Win32DialogColors` and
`Win32DialogTabs` color dialogs and tool windows, and `Win32ComboListSelection`
and `Win32ListSelection` paint list selections. Each sits behind a seam whose
GTK and cocoa class does nothing or stays native ([platform
traits](main-window.md#platform-traits)). The switch itself is in
[theme.md](theme.md#window-rebuild).

## Chrome colors

`MainWindow` takes a `ChromeColors` from `PlatformTraits.chromeColors` and
calls it on every platform: `Win32ChromeColors` on win32, where the dark native
theme leaves a `ToolBar`, `Composite`, `Label`, `Link` and every field light,
and `NativeChromeColors`, whose methods do nothing, on GTK and cocoa.

| Method | `Win32ChromeColors` | `NativeChromeColors` |
|---|---|---|
| `add(Control)` | Lists a surface and colors it for the current side; a control created later under it is colored at its `SWT.Skin` event | Nothing |
| `add(ChromeColors.Icons)` | Lists an icon set; sets its checked ink and faded disabled copies | Nothing |
| `apply(boolean)` | Colors every surface for a side, then sets each icon set's checked ink, fades and re-inks it | Nothing |
| `dispose()` | Removes the `SWT.Skin` listener | Nothing |

While `ui.theme` resolves to dark (`ThemeController.dark`, reported by
`PaletteListener.themeChanged`), every control under a surface takes the
neutral grays of `Win32DialogColors`, whatever the `view.colors` scheme:

| Control | Dark | Light |
|---|---|---|
| Surface, label, check box | `WINDOW` `#202020`, `TEXT` `#ffffff` | null |
| `Link` | System link color raised to 4.5:1 (`Contrast.readable`) | null |
| `Composite` | `SWT.INHERIT_DEFAULT`, so native push buttons show no light corners | `SWT.INHERIT_NONE` |
| `Text`, editable `Combo` | `FIELD` `#2b2b2b`, `TEXT` | See below |
| Read-only `Combo` | `FACE` `#333333`, `TEXT`: the dark native theme draws the closed field dark but leaves its drop-down list white unless the combo has colors | null |

The grays match what win32 draws under the dark preference (measured,
`windows-2025` at 100%): title bar `#202020`, push button face and closed
read-only combo `#333333`, scroll bar track `#171717`, bordered field frame
`#646464`. An uncolored `Text` or editable combo stays `#ffffff`: the dark
preference leaves edit fields light. `FIELD` lies between the title bar and the
button face.

`Win32ChromeColors` reads `DialogColors.nativeDark` at its first `apply` and
keeps it, one instance per window: the side the window's controls were created
under, also while the window waits for a rebuild. SWT 3.136.0 gives a `Text`
the `DarkMode_Explorer` theme when a color is set on it under the dark setting
and never removes it, and that field draws `#212121` under light colors. So,
until `Win32FieldTheme` changes a field's theme (below):

- A dark-themed field holding text keeps the dark colors under light while the
  native setting is dark.
- An empty `Text` takes the system list colors, set explicitly; an empty
  editable `Combo` takes null colors.
- While a `Text` is empty and unfocused, `Win32EmptyField` fills it from
  `SWT.Paint` in its background (the system one under light, `FIELD` under
  dark) with any hint in `Win32DialogColors.HINT` (`#9a9a9a`, 5.03:1) under
  dark, because the dark native field draws `#212121` there under any colors.
- A field is colored again on the `SWT.Modify` that empties it or gives it
  text.

A window built light takes the dark colors only while it waits for its rebuild,
and SWT reads the setting when it creates a control, so its push buttons, check
boxes, field borders and combos keep the light drawing. A bordered `Text`
created under the dark setting has `WS_BORDER`, under the light one
`WS_EX_CLIENTEDGE`; a `Combo` created under dark gets `SetWindowTheme` `CFD`
(`Combo.createHandle`). `Win32ChromeColors.followTheme` handles both directions
through `Win32ListBox`'s members:

| Window | Native setting | `followTheme` calls | Effect |
|---|---|---|---|
| Built light, painted dark | Dark | `Win32FieldTheme.dark` on each `Text`, `Combo`, push button, check box and radio button | `AllowDarkModeForWindow` true, `SetWindowTheme` `Explorer` (`CFD` for a combo), `WS_BORDER` on a bordered `Text`, as SWT does at creation |
| Built or themed dark, painted light | Light | `Win32FieldTheme.clear` | Theme removed, `WS_EX_CLIENTEDGE` restored, system colors; without it a field holding text stays `#2b2b2b` after Dark -> Light until the window is rebuilt |

Tool bar items read the current setting at each paint and need neither call. A
combo's open list takes `DarkMode_Explorer` from SWT at each drop-down under
the dark setting (`Combo.updateDropDownTheme`) whatever theme the combo has.

`MainWindow` registers the top row, the search row, the quick find bar, the
status bar and each sash of the split. The fields are the path field
(read-only), the pattern and range combos, the two context fields and the quick
find field; the visibility combo is the read-only one. The walk does not enter
push and arrow buttons, `List`, `Table`, `Tree`, `Spinner`, `ProgressBar`,
`StyledText`, `Browser`, `CTabFolder` or a `ChromeColors.PALETTE_COLORED`
control; `TabStripButtons` paints itself from the palette and is not
registered. A check box (a `Button` with `SWT.CHECK`) is drawn by win32 by the
native setting it was created under; `Win32ChromeColors` gives its label
`#ffffff` under dark and the system widget text on the light side after a dark
start.

`apply` colors the surfaces first, then re-inks the toolbar's and the search
row's `ToolIcons`. The ink is read from a tool bar the walk colors, so a re-ink
before the walk keeps the light-row ink; `ChromeColorsTest` fails in that
order.

A checked tool item draws the checked background of the current native setting,
not the painted row, because SWT reads the setting at each paint: after a dark
start that fill is dark under dark and light (`#c0c0c0`) under light, and after
a light start it stays light (`#cce8ff`). `apply` and `add(Icons)` therefore
call `ToolIcons.lightChecked` with `DialogColors.nativeDark`: an enabled
checked item takes the light ink only under the dark native setting; its faded
disabled copy keeps the set's ink, because a disabled checked item draws the
row. `ToolIcons` re-inks a check item on its `SWT.Selection`. Check or uncheck
an inked item only through `ToolIcons.check`, because `setSelection` sends no
event.

Limits on win32, drawn by SWT or the native control from colors no public API
sets:

- The 1 px `COLOR_WIDGET_NORMAL_SHADOW` line `CTabFolder` draws under its strip
  and around the selected tab, and the 4 px `#6d6d6d` selection band on the
  selected tab (2.97:1 on the row), both in package-private renderer code.
- The top row's separators: a `Label` with `SWT.SEPARATOR` draws an etched
  pair, 1 px `#a0a0a0` and 1 px `#ffffff`, whatever its colors.
- A table header under dark dialog colors: once `setHeaderBackground` is set,
  SWT 3.136.0 custom-draws the header with `DrawText`, no `DT_END_ELLIPSIS`, 6
  px in from each column edge, and aligns column 0 by the column's style while
  win32 draws column 0's cells left. Every QLogg table creates column 0
  `SWT.LEFT` (`TableColumn.setAlignment` ignores column 0 on win32) and opens
  each column at least as wide as its header text (`TableFit.headerMinima`).
  `Win32DialogColors` calls `Win32HeaderText.follow`: at each column resize a
  column narrower than its text shows the longest prefix that fits plus `...`,
  with the whole text as the tool tip and under a data key `HeaderTexts.full`
  reads; `TableFit` measures with it.
- A bordered field's 1 px frame, set when the field is created: after a light
  start it stays `#ffffff` around the dark field under dark.

### Combo list selection

Under the dark native setting Windows 11 draws the selected (and hover) row of
a drop-down combo's open list white on white, read-only or editable, whatever
the combo's colors (measured at 150%, build 26300); no dark `SetWindowTheme`
theme and no `WM_CTLCOLORLISTBOX` answer changes that row. Every `Combo` is
created with `ComboListSelection.PLATFORM.draw`. `NativeComboListSelection`
does nothing on GTK and cocoa.

`Win32ComboListSelection` subclasses the list window through `Win32ListBox`,
which reaches SWT's `internal.Callback` and `internal.win32.OS` under an
`ArchitectureTest` exception. While `ListHook.dark()` holds it paints the
selected row after each `WM_PAINT` and `WM_TIMER`, after each selection move
(which the list draws without one), and into the `WM_PRINTCLIENT` DC. The
opening slide renders the list through `WM_PRINT`/`WM_PRINTCLIENT` before any
`WM_PAINT`, so the hook posts the list a private message (`WM_APP + 0xf42`)
when it shows and invalidates the list when that arrives; a combo
`SWT.Selection` on the open list (a keyboard move) invalidates it too.

| Combo | Selected row under the dark native setting | Under light |
|---|---|---|
| In a dialog `Win32DialogColors` colors | `Palette.DARK`'s selection, `#2f5f88`, white text | Not colored there |
| In a dialog not colored | `SWT.COLOR_LIST_SELECTION` and `COLOR_LIST_SELECTION_TEXT`, the light list's selection | Native |
| Main window (search row) | `Palette.DARK`'s selection | Native |

The hook reads the side at each message: a dialog combo follows its dialog
recolored at a live switch, and a main window combo reads
`DialogColors.nativeDark`, applied at the next paint.
`Win32DialogColors.dialog` tells dialogs from main windows when the combo is
created: `apply` marks every shell it runs on. SWT 3.135.0 gives the list
`DarkMode_Explorer` at each drop-down under the dark setting and never removes
it, and the themed list draws the white-on-white row under light too. Outside a
colored dialog, `ListHook.before` therefore clears the theme at the list's
first message under light after a dark one (`AllowDarkModeForWindow` false,
`SetWindowTheme` with no theme). SWT 3.136.0 clears that theme itself at the
first drop-down after the display turns light (`Combo.updateDropDownTheme`);
the hook stays, and the selected row reads the same with either version
(measured on build 26300).

Disposing the combo restores the window procedure. A `SWT.SIMPLE` combo is left
native. If an SWT upgrade drops a member, one WARN is logged, the native
selection stays and `Win32ListSelectionTest` fails on win32.

### List selection

Under the dark native setting Windows 11 draws the selected row of a `List`
solid `#ffffff` below the dialog's white text, focused or not. Every `List` is
created with `Dialogs.list`, which calls `ListSelection.PLATFORM.draw`;
`ArchitectureTest.listsOnlyThroughDialogs` rejects `new List` elsewhere.
`NativeListSelection` does nothing on GTK and cocoa.

`Win32ListSelection` subclasses every single-selection list in a dialog through
`Win32ListBox`, the subclass and row painting it shares with
`Win32ComboListSelection`. While `Win32DialogColors` colors the dialog it
paints the selected row `#626262` with focus and
`Win32UnfocusedSelection.BACKGROUND` (`#747474`) without, white text, as a dark
dialog tree draws its rows. It paints after each `WM_PAINT`, into the
`WM_PRINTCLIENT` DC, and after any message that moves the selection or the
focus, covering the native focus outline. The hook reads at each message
whether the dialog is colored, so it follows a live switch; unpainted, a native
`List` keeps its light selection after a switch to dark. A list outside a
dialog or a `SWT.MULTI` list is left native. Disposing the list restores the
window procedure. If an SWT upgrade drops a member, one WARN is logged, the
native selection stays and `Win32ListSelectionTest` fails on win32.

## Dialog colors

`Dialogs.shell` calls `DialogColors.apply` on every dialog and tool window
shell before its children exist; a shell built another way calls it too, and
`ArchitectureTest.ownedShellsTakeDialogColors` fails an owned `new Shell`
without it.
`DialogColors.platform` returns `PlatformTraits.dialogColors` of the running
platform:

| Class | When | Colors |
|---|---|---|
| `Win32DialogColors` | win32 while `DialogColors.nativeDark` holds, from creation or a live switch ([Live switch](theme.md#live-switch)) | `WINDOW` `#202020`, fields and lists `FIELD` `#2b2b2b`, read-only combos `FACE` `#333333`, text `#ffffff`, links the system link color raised to 4.5:1 on the body; none under light |
| `NativeDialogColors` | GTK, cocoa | None set |

A dark win32 start draws the title bar, push buttons and read-only combos dark
and every other surface light (SWT 3.135.0, `windows-2025`). `apply` gives the
shell `WINDOW` with `INHERIT_DEFAULT`; when the shell shows (`SWT.Show`) it
sets each control's colors where they are still the defaults, so a color the
dialog set stays. A control created after the dialog opens is colored at its
`SWT.Skin` event.

- Push buttons keep the native dark drawing, except a disabled one's label:
  native `#cccccc` on `#333333` (7.87:1) reads as enabled, so
  `Win32DisabledButton` paints it `#808080` (3.20:1) from `SWT.Paint`, in
  dialogs and, while the button has the dark theme, in main windows.
- A read-only combo takes `FACE` for the reason in [Chrome
  colors](#chrome-colors).
- A link takes `Contrast.readable` of `COLOR_LINK_FOREGROUND` on `#202020`
  (`#3f8cd8`, 4.62:1, for `#0066cc`; computed, not measured).
- A field's text draws white on `#2b2b2b` (14.16:1), read-only and multi-line
  included. `Win32EmptyField` fills an empty, unfocused single-line `Text` with
  the field color and draws its hint (`setMessage`) in `#9a9a9a` (5.03:1); the
  native hint is `#6d6d6d` read-only (2.74:1) and `#575757` editable (1.96:1).
  The field repaints on focus and modification.
- A `ToolBar` takes the body as its own color, not only through
  `INHERIT_DEFAULT`: under the dark native theme SWT fills a hot or checked
  item with a shade of the bar's own color, `#d8d8d8` from the default
  `#f0f0f0`.

A table with grid lines calls `Dialogs.gridLines` in place of
`setLinesVisible(true)`; `ArchitectureTest.gridLinesOnlyThroughDialogColors`
fails a `setLinesVisible` call outside `ui.swt.platform`. The win32 list view
draws its native grid lines in `COLOR_3DFACE`, `#f0f0f0` under dark, and no
public API colors them. While
`Win32DialogColors` colors the dialog, the native lines are off and
`Win32GridLines`, an `SWT.Paint` listener, draws `#404040` rules one point
above each shown item's top after the first (from `TableItem.getBounds`) and on
the last pixel column of each column. Below the last item the rules step by the
difference of the last two tops; a multiple of `getItemHeight` drifts, because
at 150% a 29 px row is 19.33 pt, rounded to 19. Elsewhere the native lines
show, a live switch included. Predefined Filters, the Preferences Shortcuts
table and Keyboard Shortcuts show grid lines.

SWT draws the header dividers of a table with header colors in `COLOR_3DFACE`
unless the Display data key
`org.eclipse.swt.internal.win32.Table.headerLineColor` holds a color. `apply`
sets it through `Win32HeaderLines`: `#404040` under dark, cleared under light
once no dark dialog is open. The key is Display-wide, and only a dark dialog's
tables have header colors. This is a listed Public SWT API exception; ArchUnit
`headerLineKeyOnlyInWin32HeaderLines` keeps the key in that class. If an SWT
upgrade drops the key, the dividers draw light and `DialogGridLinesTest` fails
on win32.

| Stays native | Drawn |
|---|---|
| `Spinner` arrows | Light buttons beside the dark field |
| `Slider` track | Native: `style` sets no color on a slider and gives its parent `INHERIT_DEFAULT`, because SWT fills the track with any background it has or inherits |
| Disabled text | The system gray, `#808080` on the body; `Dialogs.disabledText` (`#9a9a9a`) colors only the command palette's disabled rows |
| `List` selection | Painted by `Win32ListSelection` ([List selection](#list-selection)) |
| `Table` and `Tree` selection | Focused: native dark with white text. Unfocused: native `#252525` and `#333333`, 1.1:1 on the field, so `Win32UnfocusedSelection` draws `#747474` with white text |
| `Browser` (the user guide) | The page's own colors |
| `FileDialog`, `ColorDialog` | The system dialogs |

A native `TabFolder` keeps a light tab row and a white frame around the page
after a dark start, and no public API colors either. Preferences and Configure
Highlighters therefore take their folder from `Dialogs.tabs`, which calls
`PlatformTraits.dialogTabs`; `ArchitectureTest.tabFoldersOnlyThroughDialogTabs`
fails a `TabFolder` created outside `ui.swt.platform`:

| Class | When | Folder |
|---|---|---|
| `Win32DialogTabs` | win32 under dark (`DialogColors.nativeDark`, read when the dialog is built) | A flat `CTabFolder` without a border: tab row, unselected tabs and pages `#202020`, selected tab `#2b2b2b`, text `#ffffff` |
| `NativeDialogTabs` | win32 under light, GTK | The native `TabFolder` |
| `CocoaDialogTabs` | cocoa | The native `TabFolder`, keeping keyboard focus on a control across a tab change |

On cocoa SWT hides the old page on a tab change, and when no ancestor of the
focused control takes focus (`NSTabView` takes none with Full Keyboard Access
off), AppKit's first responder becomes the window and the next Ctrl+PageDown
reaches no control. `CocoaDialogTabs` runs on each tab change: when no visible
control has focus, the new page's first focusable control gets it, else a
childless 1x1 `Canvas` below the pages, whose page traversals reach the folder.

`CTabFolder` draws the selected tab `#2b2b2b` only while focus is in the
folder, and `#202020` while a dialog button holds it; its outline, separators
and selection bar use system colors in package-private renderer code.
Ctrl+PageDown and Ctrl+PageUp from a page control reach either folder through
SWT's traversal and wrap at the ends; Ctrl+Tab changes no tab in either, and a
mnemonic reaches the shown page's buttons only. `DialogTabsTest` posts these
keys to both folders on win32 and fails where they differ. No tab title carries
a mnemonic.

The colors follow `DialogColors.NATIVE_DARK`, which a switch sets: a dialog
opened after a switch takes the new side, and an open one is recolored or
replaced at the switch ([Live switch](theme.md#live-switch)).
`Dialogs.background` reports a new dialog's background, from which About picks
its logo, and `Dialogs.disabledText` the gray of a disabled table row.
