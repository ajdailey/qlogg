# Win32 dark mode

On win32 the dark native theme leaves most controls light. `Win32ChromeColors`
colors the main window's rows and fields, `Win32DialogColors` and
`Win32DialogTabs` color dialogs and tool windows. Each sits behind a seam whose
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

`Win32ChromeColors` reads `DialogColors.nativeDark` at its first `apply` and
keeps it, one instance per window: the side the window's controls were created
under, also while the window waits for a rebuild.

### Fields and buttons

SWT gives a `Text` the dark Explorer theme when a color is first set on it under
the dark setting and never removes it. Unfocused and holding text, the field
then draws near-black under light colors. So, until `Win32FieldTheme` changes a
field's theme:

- A dark-themed field holding text keeps the dark colors under light while the
  native setting is dark.
- An empty `Text` takes the system list colors, set explicitly; an empty
  editable `Combo` takes null colors.
- While a `Text` is empty and unfocused, the dark native field draws in its own
  color under any colors, so `Win32EmptyField` fills it from `SWT.Paint` in its
  background and draws its hint in a readable color (`Win32DialogColors.HINT`
  under dark).
- A field is colored again on the `SWT.Modify` that empties it or gives it
  text.

SWT sets a control's theme at creation, so a window that waits for its rebuild
keeps the drawing of its creation side. `Win32ChromeColors.followTheme` changes
it through `Win32ListBox`'s members:

| Window | Native setting | `followTheme` calls | Effect |
|---|---|---|---|
| Built light, painted dark | Dark | `Win32FieldTheme.dark` on each `Text`, `Combo`, push button, check box and radio button | `AllowDarkModeForWindow` true, `SetWindowTheme` `Explorer` (`CFD` for a combo), `WS_BORDER` on a bordered `Text`, as SWT does at creation |
| Built or themed dark, painted light | Light | `Win32FieldTheme.clear` | Theme removed, `WS_EX_CLIENTEDGE` restored, system colors; without it a field holding text stays dark until the rebuild |

Tool bar items and a combo's open list read the current setting themselves and
need neither call.

### Surfaces

`MainWindow` registers the top row, the search row, the quick find bar, the
status bar and each sash of the split. The fields are the path field
(read-only), the pattern and range combos, the two context fields and the quick
find field; the visibility and Column combos are read-only. The walk does not enter
push and arrow buttons, `List`, `Table`, `Tree`, `Spinner`, `ProgressBar`,
`StyledText`, `Browser`, `CTabFolder` or a `ChromeColors.PALETTE_COLORED`
control. A check box (a `Button` with `SWT.CHECK`) is drawn by the native setting
it was created under; `Win32ChromeColors` gives its label `TEXT` under dark and
the system widget text on the light side after a dark start.

`apply` colors the surfaces first, then re-inks the toolbar's and the search
row's `ToolIcons`. The ink is read from a tool bar the walk colors, so a re-ink
before the walk keeps the light-row ink; `ChromeColorsTest` fails in that
order.

A checked tool item draws the checked background of the current native setting,
not the painted row. `apply` and `add(Icons)` therefore call
`ToolIcons.lightChecked` with `DialogColors.nativeDark`: an enabled checked item
takes the light ink only under the dark native setting. Check or uncheck an
inked item only through `ToolIcons.check`, because `setSelection` sends no
event and leaves the ink.

Limits on win32, drawn by SWT or the native control from colors no public API
sets:

- The line `CTabFolder` draws under its strip and around the selected tab, and
  the selection band on the selected tab.
- The top row's separators: a `Label` with `SWT.SEPARATOR` draws an etched light
  pair whatever its colors.
- A bordered field's 1 px frame, set when the field is created: after a light
  start it stays light around the dark field under dark.

### Header text

Once `setHeaderBackground` is set, SWT custom-draws the header without an
ellipsis, so a column narrower than its text clips it, and it aligns column 0 by
the column's style while win32 draws column 0's cells left. Create column 0
`SWT.LEFT` and open each column at least as wide as its header text
([Table columns](dialogs.md#table-columns)). `Win32HeaderText.follow` handles a
column narrowed by hand: at each column resize it sets the column text shortened
with `...`, and the whole text as the column's tool tip. Read the whole text
through `HeaderTexts.full`, as `TableFit` does.

### List and combo selection

SWT 3.136.0 draws the selected row of a `List` and of a drop-down combo's open
list; QLogg paints neither.

- A `List` created under the dark native setting takes `DarkMode_Explorer` with
  `AllowDarkModeForWindow` off. With it on, Windows 11 draws the selected row
  solid white under white text. The `windows-2025` runner never draws the white
  row, so only a Windows host check shows a regression.
- SWT themes a `List` only at creation, so at a live switch
  `Win32FieldTheme.follow` gives it the new side's theme ([live
  switch](theme.md#live-switch)). A combo's list follows at its next drop-down.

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
and every other surface light. `apply` gives the shell `WINDOW` with
`INHERIT_DEFAULT`; when the shell shows (`SWT.Show`) it sets each control's
colors where they are still the defaults, so a color the dialog set stays. A
control created after the dialog opens is colored at its `SWT.Skin` event.

- Push buttons keep the native dark drawing, except a disabled one's label,
  which reads as enabled: `Win32DisabledButton` paints it `#808080` from
  `SWT.Paint`, in dialogs and, while the button has the dark theme, in main
  windows.
- A read-only combo takes `FACE` for the reason in [Chrome
  colors](#chrome-colors).
- `Win32EmptyField` fills an empty, unfocused single-line `Text` with the field
  color and draws its hint (`setMessage`) in `HINT`, because the native hint is
  unreadable on it.
- A `ToolBar` takes the body as its own color, not only through
  `INHERIT_DEFAULT`: SWT fills a hot or checked item with a shade of the bar's
  own color, which is light by default.

A table with grid lines calls `Dialogs.gridLines` in place of
`setLinesVisible(true)`; `ArchitectureTest.gridLinesOnlyThroughDialogColors`
fails a `setLinesVisible` call outside `ui.swt.platform`. The win32 list view
draws native grid lines light under dark, and no public API colors them. While
`Win32DialogColors` colors the dialog, the native lines are off and
`Win32GridLines`, an `SWT.Paint` listener, draws them. Rules below the last item
step by the last two items' pitch: a multiple of `getItemHeight` drifts at a
fractional zoom. Predefined Filters, the Preferences Shortcuts table and
Keyboard Shortcuts show grid lines.

SWT draws the header dividers of a table with header colors in a light color
unless the Display data key
`org.eclipse.swt.internal.win32.Table.headerLineColor` holds a color. `apply`
sets it through `Win32HeaderLines` under dark and clears it under light once no
dark dialog is open. The key is Display-wide, and only a dark dialog's
tables have header colors. This is a listed Public SWT API exception;
`ArchitectureTest.headerLineKeyOnlyInWin32HeaderLines` keeps the key in that
class. If an SWT upgrade drops the key, the dividers draw light and
`DialogGridLinesTest` fails on win32.

| Stays native | Drawn |
|---|---|
| `Spinner` arrows | Light buttons beside the dark field |
| `Slider` track | Native: `style` sets no color on a slider and gives its parent `INHERIT_DEFAULT`, because SWT fills the track with any background it has or inherits |
| Disabled text | The system gray; `Dialogs.disabledText` colors only the command palette's disabled rows |
| `List` selection | Native, under SWT's `DarkMode_Explorer` ([List and combo selection](#list-and-combo-selection)) |
| `Table` and `Tree` selection | Focused: native dark with white text. Unfocused: the native row is almost the field color, so `Win32UnfocusedSelection` draws `#747474` with white text |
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

On cocoa a tab change can leave the window as AppKit's first responder, so the
next Ctrl+PageDown reaches no control. `CocoaDialogTabs` runs on each tab
change: when no visible control has focus, the new page's first focusable
control gets it, else a childless 1x1 `Canvas` below the pages, whose page
traversals reach the folder.

`CTabFolder` draws the selected tab in its own color only while focus is in the
folder, and draws its outline, separators and selection bar in system colors.
Ctrl+PageDown and Ctrl+PageUp from a page control must work the same in either
folder; `DialogTabsTest` posts them to both on win32 and fails where they
differ. No tab title carries a mnemonic.

The colors follow `DialogColors.NATIVE_DARK`, which a switch sets: a dialog
opened after a switch takes the new side, and an open one is recolored or
replaced at the switch ([Live switch](theme.md#live-switch)).
`Dialogs.background` reports a new dialog's background, from which About picks
its logo, and `Dialogs.disabledText` the gray of a disabled table row.
