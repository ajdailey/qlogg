# Column view

The column classes in `app.controller` of [qlogg-app](../README.md):
`ColumnController`, `ColumnFeatures`, `FormatCommands`, `ColumnRows`,
`RecordScanner`, `CellCommands` and `RecordText`. Column formats and record
parsing are in `qlogg-core`.

`ColumnController` (`DocumentController.columns()`) holds a tab's column
format (`ColumnSchema`, null for none), whether column view shows, and the
cells (`ColumnLayout`; `setLayout` re-reads the rows). The view paints it
(ui-swt [Column view](../../qlogg-ui-swt/docs/log-view.md#column-view)).

`ColumnFeatures.configure` sets a new tab's state after its time state:

| Remembered for the file (`positions.conf`) | Format | View |
|---|---|---|
| `.columns` a format id | That format, its schema built from `LogDocument.head()` | Column |
| `.columns` `none` | The detected format (`LogDocument.columns()`) | Text |
| Nothing | The detected format | Column when `view.columns.auto` is on |

- `.header` (`1` or `0`) overrides the CSV and TSV header guess.
- A tab whose format is `clef` or `log4j-xml`, with no timestamp format chosen
  for the file, takes the built-in timestamp format of the same name.
- Toggle Columns (`TOGGLE_COLUMNS`, View > Columns, `Ctrl+E Ctrl+K`; enabled
  while the tab has a format, checked in column view) switches between text
  and column view and records the format id or `none` for the file.
- The View > Columns radio items (`COLUMNS_TEXT` .. `COLUMNS_TIME`,
  `FormatCommands`) choose the view: Text shows text view and records `none`;
  a format shows column view on it and records its id. The tab keeps the
  chosen format, so Toggle Columns returns to it. Timestamp needs the tab's
  timestamp format and is never detected. A `clef` or `log4j-xml` choice sets
  the timestamp format of the same name when none is chosen for the file.
- First Line Is Header (`FIRST_LINE_HEADER`, a check item enabled for a CSV or
  TSV format) and `ApplicationController.setColumnHeader` rebuild the schema
  and record `.header`. Off, the columns are numbered and line 0 is a row.
- A format or header choice sets the schema on every tab of the file: the file
  tab and the filter tabs over it, which read its records. Only the tab the
  choice came from switches view. On a multi-line format the file tab's scan
  starts at once (`ColumnController.scanChosen`) and holds the busy indicator;
  an indexing document starts it when indexing ends.
- Pasted text records nothing.
- A `time` format follows the tab's timestamp format; without one the tab has
  no column format.

## Records

A file tab with a multi-line format (CSV, TSV, `log4j-xml`) runs a
`RecordScanner`, in text view too, so a toggle and the filter tabs over it find
the records read:

- A pass runs after each indexing pass, on a `qlogg-index-` worker inside a
  document entry, through `LogDocument.scanRecords`, and extends the scan over
  growth. A `ROLLED` set or a reload opens a new controller, which scans from
  the start.
- While a pass runs, every 250 ms the rows flush and the notice `Reading
  records: N%` shows.
- A `RESULTS` refusal stops the scan for good with one notice; lines from the
  refused one on stay one row each.
- In a rotated set whose format has a header, a member's first line equal to
  line 0 is a repeated header: searches in column view skip it, as they skip
  line 0.
- `detach` cancels the pass and empties the record set, on the pass's thread
  when one runs.

In column view on a multi-line format, `ColumnRows` maps a file tab's rows
through `RecordRows`: a row is a record, shown at its first line, and lines
past the scanned end are one row each. A schema with a header hides the first
record (`RecordRows(records, true)`): row 0 is the first data record, a header
line maps to row 0, and the cursor never returns a header line. Text view and
the filter tabs keep line 0. Each flush takes the newest snapshot through
`changeRows`, which keeps the top line and the selection on their lines; a
view at row 0 stays at row 0, so turning the header off at the top shows the
header line as the first row. Folding is off while records show; the fold
rules and collapsed entries stay for text view. A filter tab keeps its
`DerivedRows` and reads its parent's records for its searches.

## Rows and commands

In column view `ColumnController.read()` returns the `ColumnRead` both views
pass to a `CellReader` in place of the text read: each row is the record
holding its line, composed into cells (core
[Column-view rows](../../qlogg-core/docs/columns.md#column-view-rows)), so a
filter tab row on a continuation line shows its record. Text wrap, a wrapped
line and whitespace markers do not apply. The `ColumnRead` instance stays the
same until the layout, the time settings, the records snapshot or the repeated
headers change, so the reader's row cache survives vertical scrolling; a
change of the time offset or zone re-reads the rows.

| Command | Column view | Text view |
|---|---|---|
| Copy, Copy with Line Numbers, `selectionText` | The selected rows' shown cells, tab-separated ([Copy and save](document-views.md#copy-and-save)) | Lines |
| Copy Raw Lines (`COPY_RAW_LINES`) | Every line of each selected row's record | Disabled |
| Copy Cell (`COPY_CELL`) | The full value of the caret's cell | Disabled |
| Show Record (`SHOW_RECORD`) | `Name: value` per column, hidden ones included, in a text window (`DocumentHost.showText`) | Disabled |
| `selectedText` | The full value of the cell at the selection start | The selected chars |

The current cell is the cell holding the caret's composed column
(`ColumnLayout.cellAt`). In column view `CellCaret` takes `SCROLL_LEFT` and
`SCROLL_RIGHT` (`Left`, `Right`) to the previous and next cell and
`LINE_START` (`Home`) to the first and `RIGHT_EDGE` and `LINE_END` (`End`,
`$`) to the last, keeping the row and a selection's anchor, and scrolls a
scrolling cell into view. Open Path at Caret reads the
current cell's value and takes its first run holding `/` or `\`, else its
first run. Copy Raw Lines, Copy Cell and Show Record sit in View > Columns and
the log view menu's Columns cascade, with no key. Show Record and the cell
reads run on a `qlogg-read-` worker inside a document entry, with the busy
cursor.

Commands in `CommandStates.OFF_IN_COLUMNS` (text wrap, Wrap Line, block
selection and its extend commands, the fold commands, whitespace markers) are
disabled while the shown tab shows columns, and `ApplicationController.execute`
ignores them there. `LineViewController.wrap()` reads false in column view, so
a tab returns to text view wrapped as it was.

## Layout

`ColumnSizing` (`ColumnController.sizing()`) builds a tab's `ColumnLayout`
from the stored settings of its format (`DocumentHost.columnSettings`,
`columns.*` in `qlogg.conf`, [settings](settings.md#column-layouts)) and
applies the header's edits, storing each through `setColumnSettings`:

- A column takes its stored visibility, else the format's default, and its
  stored width. A column without a width waits for a fit
  (`ColumnLayout.unfitted`): a view's read fits it to the rows it reads
  (`ColumnFit`) once the record scan has classified them, and
  `ColumnController.fitted` takes the result while the layout is unchanged.
  Fitted widths are not stored. A fit takes the widest shown value or the
  column name, plus the gap: at least 3 and at most 60 grid columns, 200 for
  Message, Text and Exception in either case (`ColumnLayout.fitLimit`).
- `resize`, `setShown`, `hide` and `freeze` (the cells up to one; -1
  unfreezes) store and rebuild at once; the last shown column stays. `fit`
  reads the visible rows' records on a `qlogg-read-` worker under the busy
  cursor and stores the widths; a layout changed meanwhile drops them. `reset`
  removes the format's stored entries for the tab's column names and the
  frozen count, so the next read fits every column again.
- A new format moves its column names to the front of the stored entries
  (`ColumnSettings.Format.shown`). Edits change the tab they run in; another
  open tab of the format takes them when it next builds its layout.
