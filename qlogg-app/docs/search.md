# Search

The search controllers in `app.controller` (`SearchController`,
`QuickFindController`, `MultiSearchController`, `FolderSearchController`) and
the search text helpers in `app.search` of [qlogg-app](../README.md). The
matching engine is in `qlogg-core`.

## Document search

`SearchController` (from `DocumentController.search()`) runs one document's
search and holds its field text, toggles and result sets.

### Running a search

`run(text, options)` cancels a running search and starts a new generation with
a new `MutableLineSet` charged to `RESULTS`. Empty text only clears.
`clear()` (Search > Clear Results, enabled while the search state is not
`IDLE`) cancels a running search and empties the current set; kept sets, the
field text and the toggles stay.

- The search covers the lines indexed when it starts, narrowed by the search
  start and end lines and, with `inSelection`, the selected lines. In a
  [filter tab](filter-tabs.md) it tests the tab's rows only,
  below the line where they are decided.
- A combined expression or range end that does not parse fails at once with
  its column. A regex compiles on the search thread and fails there.
- In column view ([columns](column-view.md)) the search tests the
  tab's columns (`ColumnController.search()`), so a `name:"term"` prefix
  works. On a multi-line format the record is the unit, with the records the
  scan read when the search starts. The CSV and TSV header records are not
  tested. Text view searches lines and has no columns.
- A search that starts sets the filtered view to marks and matches.
- Each search searches one index snapshot and records its line count and
  indexed bytes.
- Each search holds the `ActivityIndicator` active until its `finished` call or
  `detach()`, whichever comes first, and a document entry until its `finished`
  call.

### Search bar column

`SearchOptions.column` is the search bar's Column drop-down. `RanSearch.parse`
gives it to every term without its own column (`ExpressionColumns.within`), in
the search text, the range end and Select Range. `searchInColumn(name)` (the
header's Search in Column) sets it and focuses the search field.

- The result tab and a filter tab's title show it first, `[level] ERROR`
  (`ResultTabs.label`).
- A filter tab keeps it in `window.W.tab.N.derived.column`, and its restore
  gives it back to the options.
- The toggles saved for new tabs (`searchOption.*`) leave it out.

A column term the view cannot test fails with its own message
(`SearchErrors`), not the regex one: `No column level in this view` for an
unknown column or in text view, and `Column level cannot be searched in a range
search on this format` for a range search or range selection on a multi-line
format. Search All Open Files shows each tab's message in its group. Quick
find reports regex errors through the same helper. `SearchErrors.reason` gives
any other failure's message, or `an internal error; the log has the details`
for a `SearchEngine.WorkerFailure` or a failure without a message.

### Progress reports

The search thread keeps the newest report in an `AtomicReference`, never
replacing a newer generation's, and posts through a `UiUpdateQueue`. A flush
drops a report from an older generation. A replaced search's own `finished`
call empties its result set, so a canceled search that merged one more chunk
still returns its reservation.

### Kept results

With `keepResults` on, a run moves a finished current set into `kept()` instead
of emptying it. A kept set stays charged to `RESULTS` until `removeKept` or
`detach`. `show(index)` picks the set the filtered view shows. `show(set)` and
`removeKept(set)` match a set by identity and ignore one not in `kept()`;
`ResultsPane` calls them with the set its tab holds.

- A search still running is replaced as usual, because its set is still
  growing.
- An auto-refresh running into a finished set is canceled, and the set is kept
  with the appended lines the refresh reached.

### Auto-refresh

With `autoRefresh` (`8`) on, `appended()` searches the lines a finished search
did not cover into the same set and generation, starting at its last line,
which may have grown; that line's result is removed first. In column view on a
multi-line format it starts at that line's record, and waits until the record
scan covers the new lines or stopped at a refusal
(`ColumnController.recordsSettled`).

- The refresh shows no progress and holds no activity. The state stays `DONE`
  with the new match count.
- A refresh that ends with more growth starts another.
- A search stopped at a limit, or whose range ends before the end of the file
  (search end line, in selection), is not refreshed.

### Range search

With `range` on (`TOGGLE_RANGE`, no key), the field text starts a range and
`rangeEnd` ends it (`SearchQuery.rangeEnd`). An empty or malformed end fails at
once. The search start and end lines and the selection scope limit the scan as
for any search, and a range open at the scope's end runs to it. An auto-refresh
starts in the state the engine reported before the last searched line, so an
open range extends over appended lines.

`selectRange()` (`Ctrl+R`) selects the range around the main view's caret with
the field text, the range end and the current toggles. It runs `RangeFinder` on
a `qlogg-search-` worker inside a document entry, matching each block read as
one CPU step, holding the `ActivityIndicator`. A newer request or `cancel()`
stops an older one. With no range there, a notice shows and the selection
stays.

### Toggles, edits and navigation

- `toggle(command)` flips one toggle (keys `4` to `9`, and Range) and fires
  `optionsChanged`.
- `edit(ADD | EXCLUDE | REPLACE, selection)` rewrites the field text with
  `SearchEdits` and runs it when `search.runOnAdd` is on.
- `findNext()` and `findPrevious()` move the caret to the nearest match of the
  shown set after or before the caret's line. With none, a notice shows and
  the caret stays. They read the set on the UI thread, whose read lock a merge
  holds for one chunk.

### History and saved toggles

`DocumentHost.searchRan` (`ApplicationController`, reached through each tab's
`TabHost`) runs for each search. It puts the text first in `search.history.N`,
bounded by `search.historySize`; a range search's end expression goes in before
it. It also saves the toggles, less In selection and the column, as
`searchOption.*`, the range toggle, end expression and context counts
included. A malformed value or an end over 4,096 chars loads the default. A new
document in any window starts with the saved toggles.

## Quick find

`QuickFindController` (from `ApplicationController.quickFind()`) walks
occurrences in the focused view without a result set. It matches fixed text
unless `quickFind.regex` is on; `QuickFindState.ignoreCase` is the inverse of
the bar's Match case box.

- `open` reads a selection within one line of the focused view, up to
  `SEED_CHARS` (1,000), on a worker and puts it in the field, unless the text
  changed or the bar closed before the read returned. Opening does not search.
- A find compiles the pattern with the search's flags
  (`StandardMatchers.regexFlags`) and runs `LineFinder` from a `qlogg-search-`
  worker over the view's `rows()`, 4,096 rows per CPU step (`CpuSteps`),
  holding the `ActivityIndicator` active.
- In column view `LineFinder` searches each row's shown cells, or the raw text
  of a record that did not parse
  ([qlogg-core Columns](../../qlogg-core/docs/columns.md#column-view-rows)).
- A newer find cancels the older one, and a result from an older generation is
  dropped.
- The match becomes the view's selection. With no occurrence left in the
  direction, the notice "Reached end of file" or "Reached start of file" shows
  and the selection stays; there is no wrap.
- With `quickFind.incremental` on, each change to the text searches forward
  again from where the caret was when typing began.
- `*` and `.` (forward), `/` and `,` (backward) find the selected text.

## Search across open files

`MultiSearchController` runs one text and set of toggles as the current search
of every open document, through each document's `SearchController`. Each search
uses its document's encoding and result set and is charged to `RESULTS`.

- `results()` is one `FileResults` group per file in tab order. A group is a
  snapshot of its file at run time.
- Stop cancels every search of the group. A closed or reloaded tab drops its
  group.
- A group stopped by a limit, or with skipped lines, shows the search bar's
  status in its row (`MultiSearchText`).
- A run ignores `inSelection` and leaves each tab's toggle as it was. Each
  tab's search start and end limits apply.

## Search in a folder

`FolderSearchController` (Search > Search in Folder) runs a `FolderSearch`
over a folder's files without opening tabs; core detail is in
[qlogg-core Search](../../qlogg-core/docs/search.md#search-in-a-folder).

- `request()` is the last run's `FolderRequest`. Before a run it takes the
  folder, globs, Include subfolders and exclude globs from `folderSearch.*`
  in `qlogg.conf`, the folder falling back to the shown tab's, and the shown
  tab's search text and toggles.
- `run` saves the folder, globs, Include subfolders and exclude globs to
  `folderSearch.*`, unless one is over 4,096 chars.
- `run` stops the running search, which keeps what it listed, and starts a
  `FolderResultSet` as the shown set.
- These start no set and make `state()` `FAILED` before the search thread: an
  empty folder or text, a glob or combined expression that does not parse, a
  column term (`Search in Folder searches whole lines, not column level`), or
  closed workers. The folder is validated on the search thread.
- `FolderSearchText.status` gives a file row's status from `UiText`;
  `ACCESS_DENIED` shows `Access denied`.
- Mode, case, whole word, inverse and combining apply. Range, In selection,
  context and auto-refresh do not. `view.hideAnsi` applies.
- Progress and the end reach the UI thread through the `UiDispatcher`; events
  of a dropped set are ignored.
- The window's `ActivityIndicator` (the busy cursor) is active while a run
  searches: from `run` until the run ends, is stopped or its set is dropped. A
  run that replaces a running one keeps one count.

`open(file, hit)` goes to a listed line:

- a file tab whose path or real path is the file is selected and goes to the
  line;
- a rotated set tab holding the file goes to the member's first line plus the
  line once the set's index reaches it (`SetJump`);
- otherwise the file opens in a new tab at that line. Another line of a file
  still opening, within 5 s, moves the new tab there instead of opening the
  file again, so fast steps do not race two opens. A failed open of the file
  (`ApplicationListener.documentOpenFailed`) ends that wait.

### Kept result sets

`sets()` lists the runs newest first; `show(set)` picks the set the window
lists and the step keys walk, and ignores a set not in `sets()` or whose
results a refused run closed.

| Operation | Effect |
|---|---|
| New run | Drops the oldest unpinned sets beyond `KEPT_SETS` (10) |
| `togglePin(set)` | A pinned set does not count toward the 10 and is never dropped for memory |
| `drop(set)` (Clear) | Stops its search, closes its `FolderResults`, shows the newest other set |
| `clear()` (Clear All) | Drops every set; closing the main window calls it |
| `RESULTS` refusal during a run | See below |

When `RESULTS` refuses a run's reservation, `FolderListener.resultsRefused`
closes the oldest unpinned other set on the run's thread and the reservation
is retried. The UI thread then drops that set, with one notice per run. The run
does not post the reclaim to the UI thread, which would make its thread wait
on the UI thread.

Every kept set holds its `RESULTS` reservation. Closing the Search in Folder
window stops the running search and keeps the sets. Sets are not saved.

### Step keys

`step(forward)` (Search > Next Folder Match `F4`, Previous Folder Match
`Shift+F4`) opens the next or previous listed line of the shown set across
its files, from the last line opened or stepped to, through `open`. The first
step takes the first or last line; `stepFrom(file)` (a file row chosen in the
window) starts at that file. Passing an end wraps with a notice; a set with no
listed line gives a notice. The keys run from the main window's menu and from
a key filter of the Search in Folder window.

## Predefined filters

`importFilters` and `exportFilters` read or write a user-chosen file on a
`qlogg-lifecycle-` worker (`FilterFile`) and report to a `SettingsFileListener`
on the UI thread. Save as Filter asks for a name (`MainView.askFilterName`),
prefilled with the pattern cut at 64 chars. `saveAsFilter` adds the filter
once, named after the pattern when the name is blank, and refuses a filter
past `FilterFile.MAX_FILTERS` (1,000).

In column view with a search bar column, the saved pattern is the text as one
prefixed term (`ColumnController.filterPattern`, `FilterPatterns.saved`):
`level:"ERROR"`, or the column's number when its name is outside the prefix
grammar. Combining text holding a quote, and a pattern ending in a backslash or
holding one before a quote, are saved as typed.

## Search text helpers

`app.search` holds pure functions, tested without a document.

| Class | Contract |
|---|---|
| `SearchHistory` | `add` puts a search first, drops an equal earlier entry and cuts the list to the size; `completions(prefix, caseSensitive)` lists the entries that extend a prefix, most recent first |
| `FilterPatterns` | `compose` joins filters into search text; `present` reports which filters stand in a text between separators |
| `SearchEdits` | `add` (`text\|sel`, or `text or "sel"`), `exclude` (`"text" and not "sel"`) and `replace`; the selection is escaped for the mode |
| `FilterFile` | Reads and writes filters as `filter.N.name`, `filter.N.pattern`, `filter.N.regex`; an export adds `version=1` |

- `FilterPatterns.compose` joins filters as regex alternatives (`a\|b`, a
  `LITERAL` filter escaped), or as quoted terms joined with `or` with
  combining. A column filter (one prefixed term) renders as that term and makes
  the text combining (`needsCombining`, which the filters menu applies to the
  Combine toggle).
- `SearchEdits.add` to a literal search, and `exclude`, turn combining on.
- `FilterFile.read` validates the path through `SafePaths.logFile` and refuses
  a file over 1 MiB, without `version=1`, with an incomplete entry or with over
  1,000 filters (`FormatException`). It decodes through `PropertiesFiles`
  (UTF-8 BOM, UTF-8, ISO-8859-1). `write` replaces the file through
  `AtomicFiles.writeUserFile`.
