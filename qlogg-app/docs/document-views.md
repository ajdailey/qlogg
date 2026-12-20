# Document views

The controllers of one document's main and filtered views, in `app.controller`
of [qlogg-app](../README.md): `LineViewController`, `DocumentController`,
`FilteredController`, `FoldController`, `TextExporter`, `MarksListController`
and `TabDataModel`. Column view is in [Column view](column-view.md) and filter
tabs in [Filter tabs](filter-tabs.md).

## Line view controller

`LineViewController` is the abstract parent of the two views. It holds the
`Viewport`, the `Selection` in rows and the visible `LineBlock`, and runs the
navigation, copy, mark and selection-range commands both views share.
Subclasses map rows to lines (`sourceLine`, `rowOf`, `rows()`).

### Row reads and highlighting

The UI thread maps the visible rows (rows plus one, columns plus a 16-column
margin) to lines, and a `qlogg-read-` worker decodes them. With text wrap on,
the read also takes the screen rows above the top (`firstRowMeasured`): the
view's fit counts up past the top, and a line outside the block counts as one
row. At most one read is in flight; a viewport change during a read starts one
more when it returns. The view paints whatever block is present.

The same read colors the rows with the view's `Highlighter` (`qlogg-core`),
from each row's whole decoded line, and, with syntax colors on
(`setSyntaxColors`), tokenizes them with a `LogTokens.LineMatcher`. Only the
rows read are highlighted. The block's spans and tokens are charged to
`HIGHLIGHT` while it is shown; a block the share refuses shows uncolored.
`marked(line)` and `matched(line)` give the gutter's bullets with one set
lookup per row.

### Navigation and selection

- `End` (`RIGHT_EDGE`) scrolls so the longest line in the decoded block ends at
  the right edge; `$` (`LINE_END`) does the same for the caret's row. `Home`,
  `^` and `0` (`LINE_START`) scroll to the first column.
- Set Selection Start records the caret's row; Set Selection End selects whole
  rows from it to the caret's row.
- `selectWordAt` (double click) selects the letters, digits and underscores
  around a position, or around the char before it, within the decoded column
  window. A row with a char outside printable ASCII selects nothing, because
  the view's hit testing follows the grid.
- `selectedText` reads the selection of one row on a worker, cut at 4,096
  chars, for edits with selection and quick find. An empty or multi-row
  selection shows a notice.
- `M` toggles the marks of the selected rows' lines as one
  `DocumentController.toggleMarks`, for any number of rows.

### Block selection and wrap

`selectBlock` holds a block selection: the display columns between anchor and
caret on every row between them. Copy takes each row's part through
`LineReader.appendColumns` and joins rows with LF. Any stream selection, caret
move or `select` ends block mode.

With text wrap on (`setWrap`, both views of a document at once):

- the first column stays 0, and a read takes up to 65,536 columns per line;
- the viewport's rows follow the lines the view reports as fitting whole
  (`wrapFitted`), so the last lines can scroll into view, and a following view
  re-pins to the end when they change;
- a block selection is refused with a notice;
- a collapsed entry is still one line, wrapped.

With text wrap off, `toggleLineWrap` (Wrap Line, `W`, or the view's line
marker) wraps one line in place per view, keyed by its source line; wrapping
another line unwraps the first. Turning text wrap on unwraps it and disables
the command, each `SearchController.run` unwraps the filtered view's, and a
reload starts without one. While the line is in the visible rows or the
screen rows above the top, the read also decodes it alone from column 0 into
`wrappedLines`, up to the view's columns times its screen rows, and the
viewport's rows follow `wrapFitted`. The other rows keep their column window.

## Copy and save

Copy, save and `selectedText` run the stateless `TextExporter` on a worker. It
builds the text from the rows' source lines with the platform line separator
between them (LF within a block). An empty selection, and Copy This Line, copy
the caret's row. Copy with line numbers puts each source line's number and a
tab before it.

In column view a request carries a `RecordText.Columns`, and `RecordText`
builds each whole row from its record:

| Form | Text of a row |
|---|---|
| `COLUMNS` (Copy, save by default) | The shown cells' full values joined by tabs, escaped (below) |
| `LINES` (Copy Raw Lines, `saveLines(file, true)`) | Every line of the record as in the file |
| `CELL` (Copy Cell) | One cell's full value, unescaped |

`COLUMNS` writes a tab, LF or backslash inside a value as `\t`, `\n` or `\\`,
and a record that did not parse as one value. With line numbers, the record's
first line number comes first. In column view `ViewFeatures.save` calls
`FileDialogService.chooseColumnSaveFile`, whose `SaveTarget.original` selects
`LINES` over `COLUMNS` for `saveLines(Path, boolean)` and `saveAll(Path,
boolean)`.

### Charges

| Operation | `COPY` charge per selected file byte | Released |
|---|---|---|
| Copy, `selectedText` | 4 bytes (builder and string, up to 2 bytes per char each) | On the UI thread once the text is on the clipboard, refused or canceled |
| Save | 7 bytes (the text plus its UTF-8 bytes) | Once the file is written, refused or canceled |

A column-view copy is charged on `RecordText.bytes`: each row's record bytes,
twice over for `COLUMNS` and `CELL` (escapes, the Time cell) plus 32 bytes per
shown cell; text that outgrows that size is refused as too large.

A selection the share cannot hold is refused with a notice naming both sizes.
The builder is sized once, because a doubling builder peaks above the charge.
Copy holds the `ActivityIndicator` active until it ends.

### Cancel and failure

- One copy or save runs per view; another shows a notice.
- `TextExporter` checks a `CancellationToken` before every row and before
  `AtomicFiles.writeUserFile`. `Esc` (`DocumentController.stop`) cancels the
  running copies of both views, and `detachView` cancels them on tab close, so
  the worker leaves its document entry within one row and `LogDocument.close`
  releases the line index.
- A canceled save writes no file.
- A file shorter than the index snapshot after the rows are read fails the
  copy or save: a read past the end returns less text, not an error.

### Saving to a file

Save Selection writes the selected lines, or the block's columns; Save
Filtered Results writes every filtered row. `SaveNames` proposes the tab title
with the file's extension replaced by `.tsv` in column view or `.txt` in text
view (`orders.csv` proposes `orders.tsv`); a title that does not end with the
file's extension, such as a filter tab's, gets the extension appended.

Both write UTF-8 through `AtomicFiles.writeUserFile` on a `qlogg-read-`
worker, so a new file takes the default mode and a replaced one keeps its group
and mode. The rows are decoded 4,096 at a time and the text encoded on the CPU
pool (`CpuSteps`). A line over `LineReader.MAX_LINE_BYTES` is saved cut, and
the saved notice counts those lines; a block save does not count them.

The chosen path passes `SafePaths.logFile` on a `qlogg-lifecycle-` worker. A
path equal to the `realPath()` of a document open in any window is refused, so
QLogg never writes a file it shows.

## Main view

`DocumentController` is the main view, where row n is line n unless entries are
folded, or, in a [filter tab](filter-tabs.md), the n-th line of a set. It owns the
document's `SearchController` and `FilteredController`.

### Index progress

The indexing thread only posts a flush. A flush runs at most every 50 ms and
reads the latest snapshot. Indexing holds the `ActivityIndicator` active until
it ends; the indexing thread releases it, or `detach` when the document closes
first.

### Go to line

`goToLine(n)` waits until a flush shows line n, then centers it; a line past
the end goes to the last line. `goToLine` and `restorePosition` use the line
count of the last flush, not the live index, because the caret clamps to the
viewport, which lags the index until the next flush. `showLine` moves the
caret to a line and centers it only when it is off screen.

### Navigation history

Go > Go Back and Go Forward walk the document's `NavigationHistory`: the main
view's caret lines that jumps left, at most 100, oldest dropped first. A jump
records the caret's line unless it is the newest entry. A jump after Go Back
drops the entries ahead. Go Back from the newest end records the caret's line
first, so Go Forward returns to it.

| Jump | Records through |
|---|---|
| Go to Line, `+line:N`, Find Next and Previous over search matches | `jumpToLine` |
| Next and previous mark, a Marks List row, Go to Time (not a time sync move) | `recordJump` before `showLine` |
| Go to Top and Bottom, a quick find match | `LineViewController.jump` |
| A click or `Enter` (`GO_TO_RESULT`) on a filtered-view row | `FilteredController.rowChosen` |

Scrolling and caret moves are not jumps. The filtered view moves the main view
on every caret move; the first such move keeps the main view's line as the
departure, the next click or `Enter` records it, and a main-view move of its
own drops it. While typing in quick find with incremental find on, only the
first match is a jump.

Entries are lines, so appends leave them in place. A reload or reopen copies
them to the new controller (`takeOver`); a rotated set's roll-over or toggle
then moves them through its line map (`map`), dropping entries on a dropped
member. Once indexing ends, `clamp` moves entries past the last line onto it
and merges neighbors that became equal.

Go Back and Go Forward are enabled while their direction has an entry
(`canGoBack`, `canGoForward`). A disabled item's accelerator does not fire, so
`DocumentController` fires `navigationChanged` whenever a jump, Go Back, Go
Forward, `takeHistory` or `clamp` changes either answer, and the window syncs
its menu's enablement then.

### Marks

- `]` and `[` go to the next and previous mark among the rows; with none, a
  notice shows. `MarkStepper` runs the step on the UI thread in a file tab and
  in a filter tab with at most 75,000 marks (`MarkSteps.WORKER_MARKS`; a step
  skipping that many takes under 4 ms). Above that the step runs on the CPU
  pool as a `BusyWork` with the `ActivityIndicator` active, holding the rows'
  reader so a growth waits, and steps again while the marks' or rows'
  `version` changed during it. A new `]` or `[` cancels a running step and
  replaces it; `Esc` and tab close cancel it.
- `toggleMarks` runs `MarkToggle` from a `qlogg-search-` worker, one batch of
  4,096 rows per CPU step, with the `ActivityIndicator` active. One toggle runs
  at a time (a second `M` shows a notice), with progress notices at most every
  250 ms. A toggle over more than 4,096 rows reports the count when it ends.
  Unmarking removes the lines' comments.
- Marking reserves from `RESULTS` and stops with a notice at the share's limit.
- Edit Mark Comment (`Shift+M`) calls `MainView.askMarkComment` for the focused
  view's caret line. `setMarkComment` then marks the line if unmarked and sets
  the comment; an empty comment keeps the mark without one. A mark or comment
  the `RESULTS` share refuses, or a comment past 1,000 per document
  (`MarkComments.MAX_COMMENTS`), shows a notice.
- `removeMarks(lines)` removes marks and their comments.

### Stop

`Esc` (`STOP`) cancels a mark toggle, keeping what changed, a mark step on a
worker, and the copies and saves of both views. It also stops loading:
indexing ends and growth stays unindexed until a reload. While a go to time
runs, `STOP` cancels only that and leaves loading for the next press.

A stop during an indexing pass shows `Loading stopped at <n> lines.`
(`StopNotice`) at the first flush after the pass ends, so `<n>` is the line
count of the final index, the count the position field shows. The pass
publishes the lines it appended since its last snapshot when it ends, so a
count read at the stop can be up to one publish interval short. The tab a
reload or reopen puts in its place ends that notice (`endNotice`) once its own
load completes.

### Follow

Follow (`F`, `F10`, `setFollowing`) scrolls to the last line at each flush and
each viewport resize.

- A user move that leaves the bottom (scroll, page, caret, go to line, scroll
  bar) releases follow.
- With `follow.onOverscroll` (`DocumentHost.followOnOverscroll`), scrolling
  down 5 rows past the bottom engages it. The count adds the rows each downward
  scroll could not move; lines arriving between scrolls keep it, an upward
  scroll resets it.
- Indexed growth needs no action beyond the flush, which also calls
  `SearchController.appended`.

### File changes

| Monitor state | Effect |
|---|---|
| `MISSING` | A notice and the status note; the content stays (notice text below) |
| `TRUNCATED`, `REPLACED`, `MODIFIED`, `ROLLED` | `DocumentHost.reopenChanged` ([Reload and reopen](windows-and-tabs.md#reload-and-reopen)) |

With `follow.keepClosed` the `MISSING` notice says the file cannot be read
until it returns. The notice is left out while a failed reopen waits, because
that run showed one. `DocumentOpener` reads `follow.keepClosed` at each open,
so a change applies to files opened or reloaded afterwards. An indexing pass
ended by `FileChangedException` shows no failure, because the check that
follows reloads the tab.

### Detach and close

`detach()` drops every later result and detaches the search and the filtered
view. `close()` also closes the document on a worker, in a file tab only.

### Highlighter and overview

`refreshHighlights` builds one `Highlighter` for both views from the rules
`HighlightComposer` returns. It runs when a search starts or clears, the
settings change, the palette changes or a label changes. The color labels
(`LabelState`) are charged to `HIGHLIGHT`; a state the share refuses is not
applied.

`overview()` is the `OverviewController`: bins of matches and marks per pixel
row, computed on a `qlogg-search-` worker from `OverviewBins` while the bar
shows. One computation runs at a time, the newest generation is kept, and the
bins are charged to `HIGHLIGHT`.

- The bar spreads the main view's rows, so a collapsed entry takes one row's
  share and its hidden lines count in that row's pixel. `refresh` maps each
  pixel row through `sourceLine` on the UI thread, a binary search of the
  `FoldMap` that reads no file.
- `jumpTo(y)` shows the line of the row under the pointer.
- A fold change refreshes the bar.
- It stops computing when the bar is removed with its tab (`barRemoved`) and
  starts again at the next `setGeometry`.
- It also holds the time spread ([Timestamps](timestamps.md#time-spread)).

## Folding

In a file tab `DocumentController` maps rows to lines through a `FoldMap`, so a
collapsed entry is one row. `FoldController` finds entry bounds with
`FoldClassifier` on a `qlogg-read-` worker, one classification at a time and
only around the visible rows.

| Command | Effect |
|---|---|
| Toggle Fold | Classifies around the caret's line and collapses its entry, or expands a collapsed one |
| Fold All | Collapses each entry as the region around the visible rows is classified; an entry the user expands stays expanded until the next Fold All |
| Unfold All | Expands every entry |
| New rules (Tools > Preferences, Folding, through `setViewOptions`) | Reach the open files of every window and expand their folds |

- A fold change keeps the top line and the selection on their lines.
- Go to line, find next and previous, mark jumps, filtered-view clicks and
  quick find expand the entry that hides their line (`revealRow`). An overview
  click goes to a row and expands nothing.
- Copy, mark toggles and save walk `rows()`, so they skip lines hidden in a
  fold. The filtered view lists lines regardless of folds.
- A Toggle Fold pressed while a classification runs waits for it and then
  runs. A later press replaces a waiting one; Fold All, Unfold All or new rules
  drop it.
- An entry the `FOLDS` share refuses stays expanded, with one notice per
  document.

## Filtered view

`FilteredController` is the filtered view over `FilteredView` (`qlogg-core`):
the shown result set's lines, the marks, or both. Its rows change when the
search flushes, the marks change or the mode changes. A mode change keeps the
caret on its line or the next listed one. Moving the caret to a row shows its
line in the main view; a click or `Enter` makes that a jump of the
[navigation history](#navigation-history). Its line numbers are the source
lines' and toggle apart from the main view's.

In marks and matches mode, the marks outside the matches come from a snapshot
a `qlogg-search-` worker builds as one CPU step (`MarkSnapshots.build`), at
most one at a time and not while a mark toggle runs. Until it arrives the rows
keep the previous snapshot, so the UI thread never walks the marks. In a
filter tab the view lists only the marks among the tab's rows, in marks mode
through the same snapshot, rebuilt when the rows grow.

### Context lines

Context counts come from the shown set's toggles
(`SearchController.shownOptions`: the current search's as it ran, or a kept
set's), so a kept set keeps its counts.

- After the matches change, `ContextRows.extend` runs from a `qlogg-search-`
  worker as one CPU step before the marks snapshot, one build at a time. The
  rows stay on the installed build until the next arrives.
- `grew(lineCount)` re-reads the rows when the line count changes, so the last
  result's context extends with the file without a search.
- `contextRow` and `startsGroup` feed the row shading and the group rule.
  Navigation, counts, the overview bar and the gutter bullets read the matches
  only.

## Marks list

`MarksListController` backs Go > Marks List: the shown tab's first 10,000
marks among its rows, each as line, comment and the line's first 160 chars. It
reads them on a `qlogg-read-` worker under `LogDocument.enter`, one read at a
time.

- It follows `activeDocumentChanged`, `documentReplaced` and `documentClosed`,
  and reads again when a content event finds the marks' or comments'
  `version()` changed.
- Each row reserves 96 bytes plus 2 per char from `RESULTS` while listed; rows
  past a refusal are left out.
- Listing another document, or `close`, cancels a read before its next row.
  `close` releases the rows and removes its listeners.

## Tab data dot

`TabDataModel` (`ApplicationController.tabData()`) keeps a `TabDataState` per
tab of one window. It listens to each document's `DocumentViewListener` and
`SearchViewListener` from `ApplicationController.start`, before indexing
begins, and to the `ApplicationListener` events. A close or move out detaches
the listeners.

| State | Set on a tab that is not shown when |
|---|---|
| `NEW_LINES` | Its row count grows after the first indexing pass (in a filter tab, once `deriving()` is false), or a background reload or reopen indexes at least one line |
| `NEW_MATCHES` | Its search's match count grows from `DONE` to `DONE` within one generation, which only the auto-refresh of appended lines does |
| `FOLLOW_STOPPED` | A keyword trigger turned follow off |

- A new search run never sets a state.
- A state replaces only a lower-ranked one (`outranks`).
- Showing the tab sets `NONE`. A reload or reopen keeps the tab's state.

While a quiet rule acts on a document (`TriggerController.defersDot`), its
growth waits for the trigger scan. `NEW_LINES` needs a scanned line no quiet
rule matched. `NEW_MATCHES` needs a new match on such a line, checked once the
scan covers the last new match. At most 10,000 new matches are checked per
growth; past that the growth counts as matching.

## Tab and result text

`TabTips.text` builds a document tab's tooltip from its path, state and sync
group. `ResultTabs` builds the filtered view's result-set tab text, tooltips
and accessible name; `FolderSearchText` and `MultiSearchText` build the Search
in Folder and Search All Open Files text.
