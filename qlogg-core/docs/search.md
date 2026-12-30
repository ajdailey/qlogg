# Search

`core.search` runs a query over a document's lines and holds the matching
line numbers. Module overview: [qlogg-core](../README.md). Quick find
(`LineFinder`) is in [Documents](documents.md#quick-find).

## SearchEngine

`SearchEngine.search(source, query, results, listener)` searches the lines of
the source's current index snapshot, limited to `SearchQuery.scope` (null for
every indexed line), and adds the matching line numbers to a `MutableLineSet`
in ascending order.

A coordinator on a `qlogg-search-` virtual thread cuts the range into chunks
of whole lines (10,000 lines or 2 MiB, whichever comes first; a longer line is
a chunk of its own), reads each chunk through `ChunkReader` in one positional
read (a restricted chunk: one per run) and submits it to the CPU pool. A
worker splits its chunk at LF units, drops a trailing CR from each line and
matches it, or each record of a [record search](#record-search). The
coordinator merges results in chunk order, so they stay in line order however
chunks finish, and no match spans two chunks. At most `maxChunksInFlight`
chunks (default three per CPU thread) are read but not merged.

`SearchListener.progressed` runs at most every 100 ms and once at the end,
before `finished`; both run on the coordinator thread.

### Restricted search

`SearchQuery.restriction` (a `LineSet`, null for every line; `restrictedTo`
sets it) limits the search to its members, read as if the text held only
those lines: a range opens and closes on members, and `inverse` returns the
non-matching members. The results are a subset of the set.

- A chunk starts at the next member and ends at the last member that keeps it
  within `chunkLines` lines and `chunkBytes` bytes, as a full search's chunk
  does.
- A chunk of more than one line is split into runs and read by
  `ChunkReader.readRuns` on a `qlogg-search-` virtual thread, then matched on
  the CPU pool, so up to `maxChunksInFlight` chunks' reads are in flight at
  once. A run spans whole lines from a member to a member and is one
  positional read into the chunk's buffer.
- A run takes the next member when it starts at most `SearchSettings.gapBytes`
  (default 16 KiB) after the previous member's `lineEnd`, with the lines
  between them; a longer gap is not read. A chunk of consecutive members is
  one run. Bytes read are at most a full search's. 16 KiB is the measured
  best of 4, 16 and 64 KiB (`DerivedSetProbe`).
- The worker walks each run's lines at LF and matches the members only.
- Splitting a chunk into runs costs index lookups per run and per `gapBytes`
  a run spans; on a sparse index each lookup reads from a checkpoint.
- A change to the set below the searched end while the search runs leaves the
  result undefined.

### Record search

A query with `SearchQuery.withColumns` and `ColumnSearch.records` (the
`RecordLines` of a [`RecordScan`](columns.md#records) taken when the search
starts) tests records instead of lines, restricted or not. A range search tests
lines (`SearchQuery.records()` is null).

- A record is tested when its first line is in the scope and, for a restricted
  search, a member. A record that starts in the scope is read whole, past the
  scope's end if it runs on. A member that continues a record tests nothing;
  to test the records holding a set's lines, restrict to `RecordStarts` (the
  set over the same `RecordLines`), as a filter tab does.
- With a `ColumnSchema.header`, the header records are not tested: line 0 and
  the lines of `ColumnSearch.headers`, which repeat the header, such as a
  rotated set's member starts.
- `SearchedLines.cut` ends a chunk before a record start; a record longer than
  the chunk bounds is a chunk of its own, read as a long line is. A restricted
  chunk's runs cover whole records, and the gap rule measures from a record's
  last line to the next tested record.
- The thread that cuts or reads a chunk copies its record bounds
  (`RecordMarks`), so workers do not read the shared set.
- The worker hands the matcher each record's span: its first line's first
  byte to its last line's end, a CR before the last LF dropped, internal CRs
  and LFs kept. `^` anchors at the record start; a byte literal matches across
  lines. A hit adds the record's first line.
- A record that `IO_BUFFERS` refuses is skipped as a long line is and counts
  as one skipped line.

### Outcomes

| End | Outcome | Limit |
|---|---|---|
| Range searched | `COMPLETED` | `NONE` |
| `maxResults` reached (0 is no limit) | `COMPLETED` | `MAX_RESULTS`; the results stop at the limit |
| `RESULTS` refuses the next chunk's matches | `COMPLETED` | `MEMORY`; the results up to the last whole chunk stay |
| `cancel()`, a read on a closed source, or closed workers | `CANCELED` | `NONE` |
| A regex that does not compile (`PatternSyntaxException`), a term naming a column the query cannot test (`ColumnException`), a regex that overflows the stack on a line (`PatternTooComplexException` with the line), an I/O error, or a file shorter than its index | `FAILED` | `NONE` |
| A worker ended with an exception the workers' failure handler logged | `FAILED` with `SearchEngine.WorkerFailure`, whose message is for the log only | `NONE` |

### Buffers and long lines

- A chunk reads into a pooled direct buffer of `chunkBytes` (`ReadBuffers`,
  from `IO_BUFFERS`).
- A line longer than `chunkBytes` reads into a heap buffer, and 3 bytes per
  line byte (the bytes and their decoded chars) are reserved from
  `IO_BUFFERS` until it is matched. A refused reservation trims the pool and
  retries once.
- A search that ends with less of `IO_BUFFERS` free than a full pool
  (`maxChunksInFlight` x `chunkBytes`) trims the pool, so a pool grown by an
  earlier parallel search does not hold the share. With more free, the pool
  stays for the next search, which saves reallocating its direct buffers
  (`SearchTrimProbe`).
- A long line that `IO_BUFFERS` refuses with nothing in flight, or that is
  longer than `SearchEngine.MAX_LINE_BYTES` (`Integer.MAX_VALUE - 8`), is
  skipped. It is not matched, not reported as a match under inverse, and the
  search continues after it. `SearchListener.finished` reports the count of
  skipped lines; `progressed` counts them as searched.

### Cancellation and runaway regexes

Cancellation is checked before each chunk, every 1,024 lines in a worker, and
every 4,096 `charAt` calls a regex makes on `LineText.chars()` or on a column
value (`LineText.checked`), so a regex that backtracks without end stops on
cancel.

A worker catches a `StackOverflowError` from a regex (`(a|b)*c` raises one on
a 400,000-char line) and the search ends with `PatternTooComplexException`.
The pool thread survives and nothing reaches the workers' failure handler.
`LineFinder` (quick find) throws the same exception.

## Matching

`StandardMatchers` compiles a query into one `LineMatcher` per worker. Each
term takes one of these forms:

| Term | Runs as |
|---|---|
| Literal, case-sensitive, byte-aligned encoding, no `hideAnsi` | Byte search for the pattern encoded in the document charset |
| Literal, case folded, ASCII pattern, byte-aligned ASCII-compatible encoding, no `hideAnsi` (`foldsAsciiOnly`) | Byte search folding `A`-`Z` |
| Any other literal: one whose pattern does not encode, or whole word in an encoding that is not ASCII-compatible | `Pattern.quote` regex on decoded text |
| Non-empty case-sensitive regex with no metacharacter (`\ ^ $ . \| ? * + ( ) [ ] { }`) and no U+FFFD | As a case-sensitive literal |
| Any other regex | `java.util.regex.Pattern` on decoded text with `StandardMatchers.regexFlags`: `UNIX_LINES`, plus `CASE_INSENSITIVE \| UNICODE_CASE` when case folds |

- A byte search finds candidates eight bytes per `getLong` (`ByteScan`) by the
  pattern's first byte and its last nonzero byte together, then compares the
  rest. Workers split chunks at LF the same way.
- A case-sensitive regex whose first chars before any metacharacter form a
  literal of 3 or more encoded bytes (`worker-1` in `worker-1[0-5]`) runs that
  literal as a byte search first and decodes only the lines that contain it.
  A `|` anywhere gives no literal; a quantifier `?`, `*` or `{` drops the
  literal's last char. Not with `hideAnsi`, and only in a byte-aligned
  encoding.
- `LineText` decodes a line in a direct buffer through an 8 KiB heap window,
  because the JDK decoders' fast loops run only on heap buffers. UTF-16LE and
  UTF-16BE lines copy units to chars; a line with an odd byte count, a
  surrogate or U+FFFE goes to the decoder.

Byte search and regex differ in what they see:

- Byte search runs only where a byte match is a character match: UTF-8,
  US-ASCII, single-byte charsets, and UTF-16 or UTF-32 at unit-aligned
  offsets. Other multi-byte charsets (Shift_JIS, GBK) run as regex.
- A byte search sees the file's bytes; a regex sees malformed input as
  U+FFFD.
- Byte folding folds ASCII letters only, so `k` does not match U+212A KELVIN
  SIGN, which a case-folded regex matches. `StandardMatchers.foldsAsciiOnly`
  reports which a case-folded literal gets; the match highlight
  (`HighlightComposer.matchRule`) uses it to fold as the search did.

Line and option rules:

- The line excludes LF and a trailing CR. `^` and `$` anchor at its ends, and
  `UNIX_LINES` makes no other char a line terminator.
- Whole word: a term matches only where the chars before and after it are not
  `[A-Za-z0-9_]`. A byte search checks the bytes around the match
  (ASCII-compatible encodings only); otherwise `StandardMatchers.wholeWord`
  wraps the regex in `(?<!\w)(?:...)(?!\w)`. A pattern that ends inside `\Q`,
  a `(?x)` comment, or a `\Q` inside such a comment (`Pattern` reads it as a
  quote) gets `\E`, a line feed or both before the closing parenthesis.
- Inverse negates the whole expression.
- With `SearchQuery.hideAnsi`, `LineText` removes ANSI SGR sequences from the
  decoded chars and every literal runs as a quoted regex, because the file's
  bytes still hold the sequences.

### Column terms

A term with a column (`SearchExpression.Term.column`) tests that column's
value. `ColumnTerms` compiles it for one matcher; each line or record is
parsed once (`FieldParser`), by the first column term that needs its values.

- The name resolves through `ColumnSchema.columnIndex`: a column name,
  ignoring ASCII case, or a 1-based number.
- The value is tested with a `Pattern`: a literal quoted and case folded as a
  whole-line literal of the same text folds (`foldsAsciiOnly`), a regex with
  `regexFlags`, whole word through `wholeWord`. A record that does not parse
  has empty values.
- Prefilter: on a `ColumnSchema.verbatim` column, a term whose every match
  holds a literal (the literal itself, or a case-sensitive regex's
  `requiredPrefix` of any length) is parsed only when the line's bytes can put
  that literal in a value (`RecordEscapes.mayHold`; the rules per format are
  in [Column search](columns.md#column-search)).
- `StandardMatchers.create` throws `ColumnException`, a
  `PatternSyntaxException` at index -1, when the query has no
  `ColumnSearch` (`NO_COLUMNS`: text view, Search in Folder), the schema has
  no such column (`NO_SUCH_COLUMN`), or a multi-line format is tested line by
  line (`LINES_ONLY`: a range search, or a `ColumnSearch` without records).

### Combining expressions

`ExpressionParser.parse(text, mode, combining)` reads the combining syntax:

- Terms in double quotes. `\"` is a quote inside a term; other backslashes
  stay, so regex escapes pass through.
- Operators `and` `&`, `or` `|`, `xor`, `not` `!`, the aliases `nand`, `nor`
  and `xnor`, and parentheses. Operator words are case-insensitive.
- Precedence, highest first: `not`, `and`, `xor`, `or`.
- Combining text without a double quote is one term.
- A term may name a column directly before its opening quote:
  `level:"ERROR"`. The name matches `[A-Za-z_@][A-Za-z0-9_@.-]*` or is a
  1-based number; any other word before a quote is `UNKNOWN_WORD`.
- `ExpressionColumns.within(expression, name)` gives every term without a
  column the column `name` (the search bar's Column drop-down), `first`
  returns the first column a term names, and `prefixed(name, number,
  pattern)` writes one term with its prefix, the number when the name is
  outside the grammar, or null for a pattern the quoted form cannot carry (a
  trailing backslash, or a backslash before a quote).
- A syntax error throws `ExpressionException` with a `Reason` and a 1-based
  column; nesting deeper than 256 is an error.

## Range search

A query with `SearchQuery.rangeEnd` set is a range search. A line matching
`expression` opens a range, and the first later line matching `rangeEnd`
closes it. The results are every line from the opening line through the
closing line; a range still open at the end of the scope runs to it.

- Workers match each line against both expressions (each with the query's
  case, whole-word and ANSI rules, not inverted) and return both hit lists.
  The coordinator walks them in chunk order and carries the open state across
  chunks, so the chunk partition cannot change the result.
- The opening line is not tested against the end, and a start line inside an
  open range neither opens nor closes anything.
- `inverse` returns the lines outside every range.
- `scope` limits the scan; `rangeOpen` states whether a range is open before
  the scope's first line. A skipped line inside an open range is in it.
- When a range search completes with no limit,
  `SearchListener.rangeOpenBeforeLast` reports whether a range was open
  before the scope's last line. A search from that line on (an auto-refresh)
  starts from that state.

`RangeFinder.around` finds the range around one line: the nearest line at or
above it matching the start, through the first later line matching the end, or
the last line. It returns null when no start precedes the line or that range
closed above it. It reads blocks of whole lines (4,096 lines, 1 MiB) through
one heap buffer and matches the first 1 MiB of a longer line. It looks back
only to the nearest start, so where start lines repeat before an end, its
range begins later than the range search's.

## Result sets

`MutableLineSet` holds line numbers in buckets of 65,536 lines: a sorted
`char[]` of the low 16 bits up to 4,096 entries, else a 1,024-word bitmap. A
bitmap returns to an array at 2,048 entries or fewer. Counts of the entries
before each bucket make `rank` and `select` a binary search over buckets.

- Cost (`retainedBytes()`): 40 B per bucket (object and array header), plus
  2 B per array slot padded to 8 B or 8 KiB per bitmap, plus 20 B per slot of
  the bucket directory, which doubles as it grows. These are HotSpot sizes
  with compressed references (heaps under 32 GiB).
- With a budget, the set holds exactly `retainedBytes()` of `RESULTS`.
  `addSorted` reserves an upper bound of the batch's growth first and adds
  nothing when the share refuses; `add` and `toggle` charge without the limit
  check; removals and `clear()` release.
- A `ReentrantReadWriteLock` guards the set. A writer holds it for one batch
  and never across I/O, so a reader on the UI thread waits at most for one
  chunk merge.
- `version()` counts changes, so a reader detects a toggle that left the size
  unchanged.
- `copy(budget)` copies the set under one read lock, with each array bucket
  and the directory cut to their entry counts, so the copy costs at most the
  source's `retainedBytes()`. It reserves the copy's whole cost from
  `RESULTS` first and returns null when the share refuses.

## Search in a folder

`core.folder.FolderSearch` searches the files of a folder without opening
them as documents the application shows. `start(query, results, listener)`
runs a coordinator on a `qlogg-search-` virtual thread:

1. `SafePaths.logDirectory` validates the folder and returns its real path.
2. The walk takes files whose name matches `names` (`;`-separated globs,
   `NamePattern.DEFAULT` is `*.log*`) and not `exclude`
   (`NamePattern.excludes`, which matches nothing when blank), in subfolders
   only with `recursive`, and sorts them by path.
3. Each file in turn: a second `FolderLinks.reach` check, `LogDocument.open`
   of the path it returns with encoding detection, a full index, a
   `SearchEngine` search into a `MutableLineSet`, a `LineReader` read of each
   matching line (4,096 lines per CPU step; the `RESULTS` reservations and
   `FolderListener` calls stay on the coordinator), then close. The heap holds
   one file's index and result set at a time.

| `FileHits.Status` | When |
|---|---|
| `SEARCHED` | The file was searched; `matches()` counts its matching lines and `size()` the lines listed |
| `UNREADABLE` | A file or folder the walk cannot read, a link whose target is missing, or a file that does not open or index; `detail()` gives the reason |
| `ACCESS_DENIED` | As `UNREADABLE`, for an `AccessDeniedException`: permissions refuse listing the folder or reading the file; `detail()` is null |
| `NETWORK_LINK` | A symbolic link that leads to another computer (`FolderLinks.reach`) at the walk or directly before the open, its target unread; `detail()` is null |
| `NOT_TEXT` | A one-byte encoding with a NUL byte in the first 64 KiB, such as a compressed rotation `app.log.2.gz` |
| `FAILED` | That file's search failed, for example a regex that overflows the stack on one of its lines; the walk goes on. `detail()` is null for a `SearchEngine.WorkerFailure` |

- A symbolic link to a file is searched, because an open follows it. A link
  to a folder is not entered.
- A folder whose real path the walk has entered is skipped: Windows reports a
  directory junction as a folder, and one naming an ancestor would recur until
  the path is too long. Each entered folder's real path holds `RESULTS` as a
  walked file does until the walk ends.
- A regex that does not compile ends the search `FAILED` with the
  `PatternSyntaxException`.
- `FolderListener.progressed` runs at most every 100 ms and once at the end,
  before `finished`; both run on the coordinator thread.
- Cancellation is checked at every walked entry, every 50 ms while a file
  indexes or searches, and at every listed line. The file in progress is
  canceled and closed before `finished`, and is not listed.

### Folder search memory

Each walked file reserves 96 B plus 2 B per path char from `RESULTS`; each
listed line reserves 80 B plus 2 B per char, its text cut at 512 chars.
`FolderResults` holds these reservations until `close()`. A refused
reservation, here or in a file's `SearchEngine` search, first calls
`FolderListener.resultsRefused` on the coordinator thread. A true return means
the listener released `RESULTS` bytes, such as an older run's results: the
reservation is retried, or the file searched again. Otherwise the search
stops: the file in progress keeps the lines listed so far (`complete()`
false), `limited()` turns true, and the search ends `COMPLETED` with
`SearchLimit.MEMORY`.

A run reads files through its own `Indexer` and its own line cache rather than
the shared ones:

- The run's `Indexer` uses 1 MiB blocks, 2 per CPU thread, and keeps its pool
  until the run ends (`Indexer(workers, settings, false)`, then `trim()`). The
  shared indexer trims its pool after every file, and a trimmed direct buffer
  frees its native memory only at a later GC, so one pool per file would
  accumulate.
- `LogDocument.newReader(cache)` reads the listed lines through a 64 KiB cache
  of 8 KiB blocks, so a listing neither fills nor evicts the shared
  `BlockCache`.
