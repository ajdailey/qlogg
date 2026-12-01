# Filter tabs

The filter tab classes in `app.controller` of [qlogg-app](../README.md):
`DerivedTabs`, `Derivation`, `DerivedRows`, `RanSearch`, `RowRestriction` and
`SessionFilterTabs`.

A filter tab is a `DocumentController` over its root tab's `LogDocument` whose
rows are the root lines one search matched. `ApplicationController.filterToTab`
(Search > Filter to Tab, a results tab's context menu) makes one from a tab's
shown result set when its search ran to its end (`SearchController.shownRan`,
a `RanSearch`), else a notice shows. A `qlogg-search-` worker copies the set
(`MutableLineSet.copy`, charged to `RESULTS`), so the parent's next search
leaves the tab as it is; a refused copy shows a notice. A filter tab of a
filter tab makes a chain, every level in root lines.

`DocumentController` takes a `RowMap` and a `DocumentRole` at construction;
callers never check the tab kind.

| | File tab | Filter tab |
|---|---|---|
| `RowMap` | `ColumnRows` over `FoldRows`, or one row per record ([Columns](column-view.md)) | `DerivedRows`: row n is `select(n)`, a line's row `rank(line)` |
| `DocumentRole` | `OwnedDocument`: indexes, reopens on a change, closes | `Derivation`: shares the document and grows the rows |
| Folding, keyword triggers | On | Off; the fold commands are disabled |
| Its search tests | Every line | Its rows below `settledLines` (`RowRestriction`) |
| Title | File name, or a rotated set's | Root title and search: `app.log: ERROR` |
| Tooltip after the path | A rotated set's files | The searches from the root down, `Does not grow` once growth ended |
| Status bar note, tab data dot | A rotated set's note; growth in lines | `N rows`; growth in rows |
| Position, Recently Closed | Recorded | Left out (`ownsDocument()` is false) |
| Session | Path, marks | Parent and search ([Sessions](#filter-tab-sessions)) |

For a line that is not a row, `rank(line)` is the next row.

## Growth

`Derivation` searches the root lines from the rows' last searched line (or
that line's record in the parent's record view) to the parent's
`settledLines`, restricted to the parent's rows, with the parent's columns. It
runs whenever the parent's `settledBytes` passes the rows': a first level on
the document's flush, a deeper level when its parent's growth ends. Growth
ignores the auto-refresh toggle and shows no progress.

- A growth removes the rows from its first line before it searches, so it
  waits while a reader holds the rows: the tab's own search or a child's
  growth. A reader that starts during a growth reads below its first line.
- A growth stopped by the result or memory limit ends growth with a notice. A
  search scoped to end before the end of the file ends growth at that line.

A record search in a filter tab (column view on a multi-line format) tests the
records holding its rows: `RowRestriction` maps the rows to their records'
first lines through `RecordStarts`, a lazy `LineSet` over the rows and the
records, so a tab of continuation lines from a text-view search finds records.
A hit is the record's first line, which may not be a row; the filtered view
shows it and the main view goes to the record's first row.

## Chains and closing

`DerivedTabs` (one per `WindowSet`) holds each filter tab's `Derivation`, whose
parent is a controller in any window.

- A new filter tab's place is in [Tabs](windows-and-tabs.md#tabs)
  (`WindowTabs`, `documentOpened` with the index).
- Closing a file tab closes its filter tabs at every depth in every window.
  Closing a filter tab moves its children under its parent. Closing a window
  does both for its tabs.
- A reload or a change on disk that replaces the root tab derives every level
  again over the new document, parents first, each with empty rows its growth
  fills. Only the root shows a notice. `F5` in a filter tab reloads its root.
- Marks are the root document's. `]`, `[` and the marks list skip marks that
  are not rows (`MarkSteps`, alternating `ceiling` or `floor` on the marks and
  the rows).
- Locate Source Line (`Shift+L`, `Ctrl+E Ctrl+L`, Go menu, log view context
  menu) shows the focused view's caret line in the immediate parent: it shows
  the parent's tab, raises its window, and records a jump in the parent's
  navigation history. In a file tab it is disabled.
- Go to Time searches the root lines and goes to the last row at or before the
  line found, else the first row. Time Spread samples at row boundaries;
  activity counts rows.

## Filter tab sessions

`SessionFilterTabs` saves each filter tab as its parent's `W.N` and its search
(`window.W.tab.N.derived.*`, [settings](settings.md)), and leaves out a filter
tab whose parent is not saved. On restore it derives each tab in its own
window once the window's file tabs are open, matched to their entries by path,
a level after its parent, with empty rows its growth fills. A filter tab whose
parent did not open is dropped; one whose search does not parse is dropped
with a notice. `derived.column` is stored and restored only.
