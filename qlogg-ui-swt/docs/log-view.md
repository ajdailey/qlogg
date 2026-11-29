# Log view

`LogCanvas` paints one `LineViewController` snapshot, the main view's or the
filtered view's; one implementation serves both. `TextGrid` holds the
geometry, `RowPainter` paints rows, `ColumnRowPainter` and `ColumnHeader` the
[column view](#column-view), `PaletteColors` caches colors, `SwtKeys`
translates keys and `OverviewBar` paints the bar beside the main view. Module
overview: [../README.md](../README.md).

## Painting

`LogCanvas` (`SWT.DOUBLE_BUFFERED | SWT.NO_BACKGROUND`) paints the visible rows
of the snapshot's `LineBlock` with their highlight spans and syntax-color
tokens, a bullet column, each
row's source line number in a gutter sized to the document's line count, the
current line and the selection.

- Rows the block does not hold yet stay blank, numbers included, until the
  next read arrives, so painting never touches the file.
- The bullet column shows a mark bullet for a marked line (square when the mark
  has a comment), else a match bullet for a line in the shown results. Context
  rows carry no match bullet.
- With context lines on, a context row (`LineViewController.contextRow`) is
  shaded, and a rule in the line-number color is drawn across the text area on
  top of each row that starts a group (`startsGroup`). In a rotated set's main
  view the same rule marks each member's first line after the first.
- A collapsed entry's row has a triangle at the gutter's right edge and a rule
  under it.
- The first paint in the process that draws a loaded line logs `First paint of
  file text` at DEBUG; the benchmark harness's `startup` command waits for that
  line.

### Text grid

Text sits on a grid of the `FontSettings` font: an empty family is Monospace,
Consolas or Menlo; bold and forced text anti-aliasing apply when set.
`TextGrid` has no SWT types. Its column advance is the `GC.textExtent` width of
1000 digits divided by 1000, kept fractional, and column `c` sits at
`round(c * advance)`. It also sizes the gutter and maps points to columns
(`hit`, `wrappedHit`, `lineWrapHit`, `wrapFit`). Hit testing always uses the
grid.

A printable-ASCII row is drawn as one string with the font's own advances, so
an advance rounded to whole pixels would drift off the glyphs by the fraction
per column (macOS Menlo, GTK 4, fractional Windows scaling).

### Row painting

`RowPainter` paints each screen row, in the plain and the wrapped paint alike,
in this order: the background (base, or the palette's `contextRow` for a
context line, then the current line, then the whole-line highlight), the span
backgrounds, the selection, the text in the line's color, the text again
clipped to each token's columns outside every highlight span in the token's
`PaletteColors.token` color, to each span with a text color and to the
selection, then the control boxes and the whitespace markers. A row with a whole-line highlight color
paints no token, and a span without a text color shows `text` over a token:
token colors meet 4.5:1 only on the palette's own grounds. A translucent color
is blended over the color under it.

### Rows outside printable ASCII

A row outside printable ASCII is laid out in a `TextLayout`, which draws it. A
column table read from the layout (`getLocation`) places the spans, the
selection and the markers on its glyphs. An entry is read when its column is
first placed, since each `getLocation` call on GTK walks the line. The painter
keeps a row's layout and table, keyed by the row's text, while each paint draws
it; `LogCanvas` calls `endPaint` after a paint to release the rest, so a
repaint of an unchanged screen lays out nothing.
Do not measure a prefix alone: GTK draws spaces that lead CJK text in the CJK
font of the run they join, so the prefix measures wider than in the row.

- Line and paragraph separators are laid out as spaces so the row stays one
  line.
- The layout takes its line ascent and leading from the tallest font in the
  line. The painter draws it shifted to put its baseline on the GC font's
  (ascent plus leading); drawn at the row's top, a CJK row sits 1-3 px low.
- `GC.setTextAntialias` does not reach a `TextLayout` on GTK, so forced
  anti-aliasing applies to printable-ASCII rows only.

### Control boxes

`ControlBoxes` draws each control char (`ControlChars.boxed`: C0 except tab,
DEL, C1) as its two uppercase hex digits (`ControlChars.label`) in a box over
its two columns; the row text holds two spaces there and the char is in
`LineBlock.controls`. The drawing is the same on every platform, so the
toolkit never draws a control char: Windows and macOS draw none, with no
width. Search in Folder's line table is a native table, so its cells show each
one as `<`, the label and `>` (`ControlChars.visible`).

- Outline: 1 px, from the left edge of the first column to the pixel before
  the third column, 1 px below the row's top to 2 px above its bottom. A box
  cut by the row's first or last shown column has no outline on that side.
- Digits: at the first column's x on the text baseline. On a row drawn on the
  grid, the digits of every box in the row's own color are one
  `GC.drawString`: a call per box makes a screen of boxes paint 2.5 times as
  long on GTK 3. A box in a span or the selection, or on a laid-out row, draws
  its own digits, clipped to its shown columns.
- Color: the text color of the box's first shown column (selection text, a
  span's text color, the line's text color or the palette's) blended over that
  column's ground at `ControlBoxes.ALPHA` (`0xA6`, 65%): 4.6:1 on the light
  palette's background, 5.6:1 on the dark. Where the blend is under 3:1
  against the ground (a highlighter, color label, selection or scheme
  background), box and digits take the text color itself.
- Copy, save, export and search use the char; a highlight or search span over
  it covers both columns. With Hide ANSI Colors on, a removed ESC has no box.

### Whitespace markers

With whitespace markers on, a tab's first cell shows an arrow, a trailing space
a dot and a lone CR a left arrow in the first of its two cells, with no box.
After the line's last column an LF shows as a corner and a CRLF as a left arrow
and a corner. Only lines whose end lies in the read window get the end marker.

### Resources

The font, `PaletteColors` and the painter's `TextLayout` are disposed with the
canvas, the colors also on a palette change. Painting allocates only a
highlight color seen for the first time; `PaletteColors` keeps at most 512 and
empties the cache before a paint past that.

## Column view

While the tab shows columns (`ColumnController.shown`) the block is a cell
view (`LineBlock.cellView`) and each row paints through `ColumnRowPainter`;
text wrap, the line wrapped in place, block selection and whitespace markers
do not apply. `CellGrid` holds the geometry: composed column `c` of the
frozen cells sits at `columnOffset(c)` right of the gutter, a scrolling
column at `columnOffset(c - firstColumn)`, so the frozen cells stay while the
rest scroll. `Viewport.columns()` is the width right of the frozen cells, and
hit testing maps a point over them to their own columns.

`ColumnRowPainter` paints, per row: the ground across the text area
(selection, gutter color for a header row, current line or context shade),
the cells through `RowPainter` with each cell's text at its grid x, then a
one-pixel rule in the middle of each cell's last column, in
`PaletteColors.cellRule` (`ruleColor`): `CellRule` (`qlogg-app`) blends the
line-number color over the background from alpha `0x60` up until the rule
reaches 3:1 on the background, the current line and the gutter, else takes
the text color. A row outside
printable ASCII paints cell by cell, each clipped at its rule, so a wide or
CJK glyph laid out in a `TextLayout` cannot push or cover the next cell. A
printable-ASCII row cannot overrun a cell and paints its frozen part and its
scrolled part in one pass each. A row that did not parse paints its raw text
across the cells with no rule. The caret row outlines the current cell;
selection covers whole rows. A truncated record (`LineBlock.cut`) shows three
dots in the marker strip, which holds no wrap markers in column view.

`ColumnHeader` is a `Canvas` above the canvas, in a column composite inside
`frame()`, shown only in column view and as high as a row plus 5 px. It
paints on the same `CellGrid` in the canvas's font and palette: gutter color
ground, names in the text color as the format gives them, rules in the rule
color, and repaints with each read and palette change.

| Input over the header | Effect (`ColumnSizing`) |
|---|---|
| Drag within 3 px of a rule | Resizes the cell left of it while the pointer moves, to at least 3 grid columns (`resize`) |
| Double-click on a rule | Fits that cell to the visible rows on a worker (`fit`) |
| Context menu | A check item per column of the format (the last shown one cannot be cleared); Hide Column, Freeze Columns Up To Here for the cell under the pointer; Unfreeze; Fit Columns; Reset Columns; Search in Column for the cell under the pointer (`SearchController.searchInColumn`) |

A screen reader reads each header cell as an accessible child named
`<name> column` (`AccessibleName.Parts`).

## Scrolling

The vertical scroll bar is a `Slider` beside the canvas in `LogCanvas.frame()`,
so `addSide` can place a control between the text and the bar; the canvas
keeps its native horizontal bar with overlay scrolling off
(`setScrollbarsMode(SWT.NONE)`), so the bar stays visible and the client area
ends above it; a GTK3 overlay bar fades in over the bottom row. The slider takes `Viewport`'s maximum, thumb
and selection and hands focus back to the canvas.

| Input | Effect |
|---|---|
| Slider arrow or page click | Scrolls by lines |
| Slider drag | `setScrollbarSelection`, which maps past `int` range |
| Wheel, over the text or the slider | Scrolls by the event count |
| `Alt`+wheel | That many columns |
| `Shift`+wheel | One page per notch |
| `Ctrl`+wheel (`Cmd` on macOS) | `zoomFont` |

## Mouse and keys

- Focus, a click, a key and the context menu make the canvas the view commands
  go to (`ApplicationController.setFocusedView`).
- Keys pass through `SwtKeys` to `SequenceKeys`, which wraps `KeySequencer`.
  Arrow, page, Escape and Return traversal is turned off so those keys reach
  it.
- `SequenceKeys` reports the prefix text to the window when a sequence starts
  and empty text when it ends: completed, canceled by a key, after
  `TIMEOUT_MILLIS` (5 s) without a second stroke, on `FocusOut` or on dispose.
  The window clears its menu accelerators for that interval
  ([main-window.md](main-window.md#input-and-commands)).
- A double click selects the word (letters, digits, `_`) under the pointer
  within the decoded column window of a printable-ASCII row
  (`LineViewController.selectWordAt`).
- A left click without `Shift` outside the bullet column calls
  `LineViewController.rowChosen`, so a click in the filtered view is a jump of
  the navigation history.
- A left click in the bullet column toggles the mark of the clicked row's line.
  Over a commented mark's bullet the canvas tooltip shows the comment;
  elsewhere it shows none.
- An `Alt`-drag, or any drag with Edit > Block Selection on, selects a block of
  columns, painted per row between the two corners' columns.
- A drag that leaves the view above or below scrolls one line at once, then one
  line every 50 ms from a `SwtUiDispatcher.timerExec` timer while the button
  stays down outside, extending the selection to the edge row. Release, focus
  loss and dispose cancel the timer.

### Context menu

The right-click menu (`MenuTable.LOG_VIEW_MENU`, then `LOG_VIEW_CASCADES`)
lists Copy, Copy This Line, Copy with Line Numbers; Locate Source Line; Mark or Unmark, Edit Mark
Comment; Find Selection Forward and Backward; Add Selection to Search, Exclude
Selection from Search, Replace Search with Selection and the Search Limits
cascade; Set Selection Start and End; Save Selection to File, Send Selection to
Scratchpad, Replace Scratchpad with Selection; the Columns cascade (as View >
Columns); Open Path at Caret, Toggle
Fold, Wrap Line, Scroll All Tabs to This Time and the Time Sync cascade; then the Highlighters (None and the sets)
and Color Label (None and the label names) cascades. A right click outside the
selection first moves the caret to that row. Shift+F10 and the Menu key open
the menu at `LogCanvas.belowCaret` and leave the caret
([main-window.md](main-window.md#keyboard-context-menus)). Each `SWT.Show` applies
`CommandStates.enabled` to every command item and `checked` to the check and
radio items (`CommandItems`), as the menu bar does.

The menu is built on the canvas's first `MenuDetect`, not with the canvas: it
costs 35-60 ms per view under GTK 4, which every file open would otherwise pay
twice on the UI thread.

## Text wrap

With text wrap on, each line paints as rows of the view's width in columns,
the number and bullet on its first row, and hit testing walks the wrapped rows.

- A click at or past a row's right edge maps to the boundary that row shares
  with the next. A double click there maps to the row's last column instead
  (`TextGrid.wrappedWordHit`), so it selects the word at the row's end.
- A segment's glyphs wider than the grid run past the right edge, clipped.
- After each new snapshot the canvas counts the lines from the top that fit
  whole, a line not read yet counting one row, and reports it (`wrapFitted`).
  When every line from the top fits, it counts up from the last line instead,
  plus one per row left above the first line. That count does not depend on
  the top, so a view at the end keeps one row count: counting down from the
  top shrinks a following view to one row, and padding that count with the
  rows below the last line alternates between two counts and re-measures
  without end. The count up passes lines above the top, so the controller's
  read starts the screen rows above it (`firstRowMeasured`): a line outside
  the block counts one row, and a tall one just above the top moves the top up
  and down a line on every read.
- The horizontal scroll bar has nothing to scroll.

### Line wrap

With text wrap off, one line per view wraps in place
(`LineViewController.toggleLineWrap`, `W`). It paints from column 0 in segments
of the view's width, as with text wrap on; every other line paints from the
first visible column. `TextGrid.lineWrapHit` and `lineWrapWordHit` walk the
rows as `wrappedHit` does and map a point on any other line to the first
visible column plus the column under it. While a line is wrapped the canvas
reports the lines that fit whole (`wrapFitted`).

With text wrap off, a gutter-colored strip `markerWidth` wide at the right edge
(`markerMargin`) holds the line markers and no text. The columns reported to
`viewportResized` exclude it, so horizontal scrolling, line end, hit testing
and wrapped segments use the narrower width. A row whose line runs past those
columns shows a right chevron in the strip; the wrapped line's first row shows
a left chevron. A click on either toggles the line's wrap without moving the
caret or starting a drag; a double click on one selects nothing. Over a marker
the tooltip reads Wrap line or Unwrap line. With text wrap on, the strip is
gone and rows use the full width.

## Overview bar

`OverviewBar` (14 px wide) paints the `OverviewController`'s last bins: a mark
line where a pixel row holds marks, a match line over it where it holds
matches, a line down its left edge, and a line at the first and at the last
visible line. Pixel rows split the main view's rows, not the file's lines.

Under the lines lies the time-spread layer: each row of the controller's last
`TimeSpread` is filled from its second column on, in `spreadPause` or
`spreadActivity` at one of four alphas, or in `followStoppedDot` where the
row's time runs backward.

A click or drag shows the line under the pointer. A resize reports the height.
The controller computes nothing while the bar is hidden or after it is
disposed.
