# Documents

`core.model` models an open file: `LogDocument`, line reads, the viewport and
quick find. Folding, highlighting, marks and the filtered view are in
[View models](view-models.md). Module overview: [qlogg-core](../README.md).

## LogDocument

`LogDocument` is one open file. `DocumentServices` carries the shared
`Workers`, `Indexer`, `SearchEngine`, `BlockCache`, `MemoryBudget`, fallback
charset and the held instance and session locks (`SafePaths.HeldLock`, null
without either).
The six-argument constructor, without the lock, is for tests and benchmarks;
`withFallbackCharset` keeps the lock.

The file state sits behind the package-private `DocumentContent`: the bytes,
the line index, indexing, the watch and the operation gate. `SingleFileContent`
holds one file or pasted text; `RotatedContent` holds a rotated set
([Rotated sets](rotated-sets.md#rotated-documents)). Both keep their gate,
pass and reopen state in `ContentOperations` and their digests in `FileCheck`.
`LogDocument` keeps the marks, the reader settings, the listeners and the close
sequence.

| Method | Contract |
|---|---|
| `open(path, forcedCharset, services)` | Validates the path against the held lock (`FileByteSource.open`), detects the encoding, timestamp format and column format from the first 64 KiB, and creates the line index. Blocks; run it on a worker |
| `open(..., detectTimeFormat)` | `false` skips the timestamp format detection, for a file whose format the owner remembers |
| `open(..., detectTimeFormat, keepClosed)` | `true` reads through a `ReopeningByteSource` ([Keep file closed](#keep-file-closed)) |
| `openRotated(path, forcedCharset, services, detectTimeFormat, keepClosed, ignoreCase)` | A document over the rotated set `path` belongs to ([Rotated sets](rotated-sets.md#rotated-documents)) |
| `ofText(name, text, maxBytes, services)` | A document over pasted text ([Pasted text](#pasted-text)) |
| `startIndexing()`, `stopIndexing()` | Starts the `Indexer` and returns; cancels indexing, leaving later growth unindexed while the document is open |
| `index()`, `status()` | Published state, read without I/O. `status()` carries the file size, modification time and the missing flag |
| `timeFormat()` | The detected format, null for none |
| `columns()`, `head()` | The detected column format, null for none, and the head it was detected from, for a schema the owner builds from a chosen format ([Columns](columns.md#detection)) |
| `scanRecords(scan, index, token)`, `memberStarts(index)` | Extends a `RecordScan` through the indexing buffers; a rotated set's member starts (null for one file) start records ([Columns](columns.md#records)) |
| `files()`, `memberBases(closing)` | A rotated set's `SetFiles`, and the first line of each member counted before indexing; null and `{0}` for one file |
| `newTimeReader(parser)` | A `TimeReader` through the shared `BlockCache` |
| `openedModifiedMillis()` | The modification time at open, for `TimeContext` |
| `marks()`, `markComments()` | The marked lines (`MutableLineSet`) and their `MarkComments`, both charged to `RESULTS`; `close` empties them |
| `path()`, `realPath()`, `name()` | The path as given (absolute, normalized), the file opened, and the file name of `path()` |

A symbolic link stays a link: the watch follows it, a retarget reads as
`REPLACED`, and the owner's reopen opens the new target.

### Pasted text

`ofText` holds the UTF-8 bytes in a `MemoryByteSource`, charged to `PASTED`
until `close`; its timestamp format is detected as for a file. Text over
`maxBytes` or the share throws `PastedTextException` with the size and the
limit. The document reports `inMemory()`, has a null `path()` and ignores
`startWatching`.

### Operations and close

Every operation on the file holds an `OperationGate` entry while it runs:
indexing, each watch check, and every read, search and scan a controller
starts (`enter()`, `exit()`). Callers cancel their own operations before
closing.

`close(bound)`:

1. Closes the gate, so `enter` fails.
2. Cancels indexing and the watch.
3. Waits up to the bound for every entry to exit and for the watch to end.
4. Releases the index reservation, closes the file, drops its blocks from the
   `BlockCache` and calls `DocumentListener.closed()`.

`close` returns false when an operation outlived the bound. The reservation
then stays held, and that operation reads a closed file and ends on
`ClosedChannelException`.

`closeAll(documents, workers, bound)` closes each document on its own
`qlogg-lifecycle-` worker, so shutdown with several stuck documents takes one
bound rather than one per document. It returns the documents that did not
close cleanly.

## Watching

`startWatching(monitor)` checks the path on each `FileMonitor` call
([File monitoring](file-monitoring.md)):

| Result | Document action |
|---|---|
| `APPENDED` | Indexes from `GrowableLineIndex.resumeOffset()`, so a partial last line is scanned again. One indexing operation runs at a time; growth seen while one runs starts another when it ends |
| `TRUNCATED`, `REPLACED`, `MODIFIED` | Reported once; the document stops checking and its owner reopens the path, which follows a renamed log by name |
| `MISSING` | Reported once; the open file stays readable unless the document keeps its file closed. A file that reappears is reported as `REPLACED` |
| `UNCHANGED` | Reported when only the size or modification time moved, for the status fields |
| `ROLLED` | Rotated sets only: reported once with `lineMap()` when a roll-over changes line numbers; the document stops checking until its owner's reopen fails |

After each completed or canceled indexing operation `FileCheck.record` takes
the modification time, the CRC32C of the indexed tail, and extends the head
digest over the indexed bytes up to 4 KiB. It keeps the previous record when:

- the file holds fewer than the indexed bytes before or after the digests;
- the recorded head reads with another digest (a truncated file regrown past
  the indexed bytes);
- a digest read fails (a `keepClosed` read of a truncated file).

A rotated set matches a copy-truncate's copy by these digests. A file opened
empty has no recorded head, so its first record checks the size only.

### Failed reopen

An owner whose reopen fails must call `reopenFailed()`; otherwise following
ends with the status unchanged. The call resumes the checks, and the next one
reports the change again or `MISSING`. It returns true for the first failure of
a run, for one notice per run. `status().reopenWaiting()` holds until a reopen
replaces the document or a check classifies the file as `UNCHANGED` or
`APPENDED`.

## Keep file closed

With `keepClosed`, the document reads through a `ReopeningByteSource`, so
nothing holds the file between reads and a writer on Windows can rename over
the path.

- `open` reads the head through a held channel, so a rotation during an open
  fails the first indexing pass, which the next check reports, and not the
  open.
- Each `read` validates the real path captured at open through
  `SafePaths.logFile`, opens it, and compares, with the channel open, the file
  key (without one, the creation time), the head digest, and the tail digest
  `FileCheck.record` passes to `expect`. The read runs on that verified
  channel, so old offsets never read a new file.
- A rotated set's member is checked first by `MemberLinks`
  ([Member links](rotated-sets.md#member-links)); a refusal reads as a mismatch.
- A mismatch throws `FileChangedException` and sets `changed()`; a missing
  file throws `NoSuchFileException`. A failed read takes the normal error path
  of its caller.
- A symbolic link is not followed again: the source stays on the real path
  until the watch reports the retarget.
- The next check reports `REPLACED` when `changed()` is set and
  `ChangeDetector` saw `UNCHANGED` or `APPENDED`. Until the owner reopens,
  reads fail and blocks already in `BlockCache` stay readable.
- A read or a check holds a handle for its length, so a rename that lands
  inside one is refused and succeeds on a retry.

## LineReader

`LineReader` (one per thread, from `newReader()`) decodes lines through the
shared `BlockCache`; `newReader(cache)` reads through another cache, so a scan
of many lines does not evict the shared blocks. It reads at most the first
1 MiB (`MAX_LINE_BYTES`) of a line, so a longer line shows and copies its first
MiB.

| Method | Returns |
|---|---|
| `read(index, first, count, firstColumn, columns)` | A `LineBlock` of lines cut to the display columns `[firstColumn, firstColumn + columns)`, with each line's full display width. Tabs expand to spaces, a control char shows as spaces with its box in `LineBlock.controls`, and a trailing CR is dropped |
| `readRows(index, firstRow, lines, count, firstColumn, columns)` | Listed lines as consecutive rows; `LineBlock.sourceLine(row)` gives each row's line. The views read through it |
| `readRows(..., highlights)` | Also colors each row from its whole decoded line through a `Highlighter.LineMatcher` (`LineBlock.spans(row)`) |
| `readRows(..., highlights, markers)` | With `markers` true, also one whitespace marker per char (`LineBlock.whitespace`) and the line end (`LineBlock.terminator`) |
| `readRows(..., highlights, tokens, markers)` | Also tokenizes, through a `LogTokens.LineMatcher`, each row whose highlight has no line color (`LineBlock.tokens(row)`) |
| `appendText(index, line, fromColumn, toColumn, out)` | Appends the chars whose display column lies in the range, tabs kept, for copy |
| `appendColumns(index, line, fromColumn, toColumn, out)` | As `appendText` for a block selection; a tab partly inside the range becomes one space per covered column. Nothing is padded |
| `decodedLine(index, line)` | The decoded line, tabs kept, valid until the next call; quick find matches on it |

- Display columns: one per char, a tab advances to the next multiple of 8, a
  control char (`ControlChars.boxed`: C0 except tab, DEL, C1) takes two, and
  the low half of a surrogate pair takes none. A window or selection edge
  keeps or drops a surrogate pair whole.
- Whitespace markers mark a tab start, a trailing space and a lone CR, which
  shows as two spaces with its marker in the first and no box. The terminator
  is `LF`, `CRLF` (`LineDecoder.droppedCarriageReturn()`), or `NONE` for a
  last line without LF.
- A lookup in a sparse index reads the file and can throw
  `UncheckedIOException`.
- After `LogDocument.setHideAnsi(true)` every reader of the document removes
  ANSI SGR sequences (`AnsiCodes`) at decode, so display, highlighting, syntax
  tokens, copy, columns and quick find all see the stripped text. A search sees
  it only with `SearchQuery.hideAnsi` set.

## Viewport

`Viewport` is the visible window (top line, rows, first column, columns) and
its scroll bar mapping; the UI thread owns it. With
`maxTop = max(0, lineCount - rows)` and `SCROLLBAR_RANGE` = 2^30:

| Mode | When | Thumb | Maximum | Selection for `top` |
|---|---|---|---|---|
| One unit per line | `maxTop <= 2^30` | `rows` | `maxTop + rows` | `top` |
| Scaled | `maxTop > 2^30` | `max(1, rows * 2^30 / maxTop)` | `2^30 + thumb` | `round(top / maxTop * 2^30)` |

The scaled mapping and its inverse run in `double`, exact at both ends for
`maxTop < 2^53`. Keys, the wheel and go to line set the top line directly;
only a thumb drag goes through `setScrollbarSelection`.

`Selection` (anchor, caret), `TextPosition` (line, display column), `Rgb` and
`DocumentId` are value records.

## Quick find

`LineFinder.find(reader, index, rows, pattern, line, column, forward, token)`
returns the nearest `Match` (line, start and end display columns) after or
before a position, visiting the lines a `RowCursor` lists, or null when none is
left in that direction.

- Forward, a match starts at or after the column on the start line; backward,
  it starts before it. Empty matches are skipped.
- It blocks; run it on a worker. The overload taking `Workers` runs in
  `CpuSteps` steps on the CPU pool; the one taking a `ColumnRead` searches
  column-view cells ([Column-view rows](columns.md#column-view-rows)).
- It checks the token every 1,024 lines and every 4,096 chars a matcher reads,
  so a backtracking regex ends on cancel.
- A regex that overflows the stack on a line throws
  `PatternTooComplexException`.
