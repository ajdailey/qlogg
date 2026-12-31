# Columns

`core.columns` splits a record into column values for the built-in formats.
It depends on `core.text`, `core.format` and `core.time`, not on `core.model`
or `core.search`; the record scan and column search are in `core.search`,
the record row map in `core.model`. Parsers are hand-written scanners: no
regex, so no input backtracks, and no XML parser, so nothing reads a DTD, an
entity declaration or an external reference. Module overview:
[qlogg-core](../README.md).

## Formats

| Format | Id | Columns (hidden by default in italics) | Record |
|---|---|---|---|
| CSV | `csv` | Header fields, or `1` to `N` | One line, or several when a quoted field holds a line feed |
| TSV | `tsv` | As CSV | As CSV |
| Apache access log | `clf` | Host, *Ident*, User, Time, Request, Status, Size, Referer, User agent | One line |
| Serilog compact JSON | `clef` | Time, Level, Message, Exception, Properties, *Template*, *Event id* | One line |
| log4j XML | `log4j-xml` | Time, Level, Logger, Thread, Message, Throwable, *NDC*, *Location*, *Properties* | One `<log4j:event>` element over several lines |
| Timestamp | `time` | Time, Text | One line |

`ColumnFormat` holds the id, the fixed columns and `multiLine()`.
`ColumnSchema` adds what a file decides: CSV and TSV columns, delimiter and
header flag, or the timestamp format for `time`. A schema holds at most 1,024
columns. `columnIndex(name)` finds a column by name, ignoring ASCII case, or by
1-based number, as a search term names it.

## Field parsers

`ColumnSchema.parser(TimeContext)` creates a `FieldParser` for one thread.
`parse(record)` returns false for a record that does not parse, which shows
its raw text across all columns. After a parse, `values()` gives each
column's span in one reused buffer, and `nanos()` the Time column's instant
(`TimestampParser.NONE` without one). The next parse overwrites the buffer and
every view `FieldValues.value` returned.

- A parser reads each record char a bounded number of times through `charAt`,
  so a cancelable `CharSequence` cancels it, and grows only its reused buffers.
- Values stop at `FieldValues.MAX_CHARS` (1 Mi chars); `truncated()` reports
  the cut.
- A newline inside a value stays in the value.

Per parser:

- CSV, TSV: RFC 4180 quoting. A quote opens a quoted field only at a field
  start; elsewhere it is literal, so a stray quote does not join lines. `""`
  inside quotes is one quote. Fields past the last column join it with the
  delimiter; missing fields are empty. Every record parses.
- `clf`: `host ident user [time] "request" status size`, optionally
  `"referer" "user agent"`. Quoted values stay as written, backslash escapes
  included; `-` alone is empty. Trailing text or any other shape does not
  parse.
- `clef`: the top-level members of one JSON object, at most 1,024. Message is
  `@m`, else `@mt` with each `{Name}` token, also with a `@` or `$` prefix, a
  format or a width, replaced by the property's value. Level defaults to
  `Information`. Properties lists the other members as `name=value`. Nested
  values stay raw text, at most 64 deep; a deeper value, a malformed object or
  trailing text does not parse.
- `log4j-xml`: the record's first non-blank chars must be the `<log4j:event`
  start tag. Attributes `timestamp` (1 to 13 digits of epoch milliseconds),
  `level`, `logger`, `thread`; text of `log4j:message`, `log4j:throwable` and
  `log4j:NDC`, CDATA as written and other text through `XmlReferences`;
  `log4j:locationInfo` as `class.method(file:line)`; the first 1,024
  `log4j:data` pairs as `name=value`. A record cut before `</log4j:event>`
  keeps what it holds.
- `time`: Time is the line up to `TimestampParser.end()`, Text the rest after
  a `]` closing a leading `[` and the blanks after it. A line without a stamp
  does not parse.

## Detection

`ColumnDetector.detect(head, encoding, fileName, context)` reads the first 200
non-empty lines (CSV and TSV: records) of the head `LogDocument.open` reads:
the file's first 64 KiB, or those of a rotated set's newest member with
bytes, under the set's base name. `LogDocument.columns()` returns the result and `head()`
the head, which the owner passes to `ColumnDetector.schema` for a format the
user chose. The first rule that matches wins; text logs match none.

| Format | File name | Content |
|---|---|---|
| `log4j-xml` | any | A line whose first non-blank chars are `<log4j:event` |
| `clef` | any | At least 3 lines, 80% of them objects with a top-level `@t` |
| `clf` | any | At least 3 lines, 80% of them parse |
| `csv` | `.csv` | At least 2 fields, the same count in 90% of the records |
| `tsv` | `.tsv`, `.tab` | As `csv` |

- The CSV delimiter is `,`, `;` or `|`, whichever gives the most records with
  the most common field count.
- The first record is the header unless a field in it is empty, repeated
  (ignoring case), a number or a built-in timestamp.
- `time` is never detected. `ColumnDetector.schema` builds the schema of a
  format the user chose, with the header guess or its override.

## Records

`RecordScan` (`core.search`) finds the records of a multi-line format in one
pass over the complete lines, on the caller's thread, and `scan` again extends
it from where it stopped as the index grows. Its `MutableLineSet` charges
`RESULTS`:

| Format | Set | A line continues the record when |
|---|---|---|
| CSV, TSV | Continuation lines, usually none | It starts inside a quoted field, by the parser's quote rules |
| `log4j-xml` | Record starts, line 0 included | Its first chars other than spaces and tabs are not `<log4j:event` |

- A record holds at most 10,000 lines (`MAX_RECORD_LINES`), and a line
  starting 1 MiB (`MAX_RECORD_BYTES`) or more after the record's first byte
  starts a new one, so a stray quote cannot make the rest of the file one
  record. `RecordBounds` applies these bounds and the forced starts below.
- The scan reads blocks of whole lines into one buffer from the caller's
  `ReadBuffers`.
- A line in the forced starts `scan` takes starts a record outside quotes.
  `LogDocument.scanRecords` passes a rotated set's member starts
  (`memberStarts`), so no record spans members, and reads through the
  indexing buffers (`Indexer.buffers()`).
- A `RESULTS` refusal stops the scan for good (`refused()`); lines from the
  refused entry on stay unclassified.
- The scan compares encoded units. In a charset where the quote, delimiter,
  space, tab or event tag does not encode to one unit per char, every line is
  a record.

`snapshot()` returns `RecordLines` over the set and the classified line count;
lines from that count on are one record each, and set entries past it are not
read, so the snapshot stays valid while the scan goes on. A search
([Record search](search.md#record-search)) and `RecordRows` (`core.model`)
read it. `RecordRows` maps rows to record first lines by `rank` and `select`
on the set, or on its complement (a binary search over `rank`) for a
continuation set, with the `rowOf`, `lineAt` and `cursor` calls `FoldMap` has.
`RecordRows(records, true)` leaves out the first record, a CSV or TSV header:
row 0 is the second record, a header line maps to row 0, and the cursor
returns no header line.

## Column search

A column term tests one column's value; see
[Column terms](search.md#column-terms). On a verbatim column the prefilter
(`RecordEscapes.mayHold`) parses a record only when its bytes can put the
term's literal in a value. A CSV, TSV or log4j value is a run of the record's
chars with markup removed or replaced, so an occurrence of the literal that the
bytes lack spans such markup, and its chars before the first one are the
bytes right before it:

| Format | Parsed when the record holds the literal or | Columns not verbatim |
|---|---|---|
| CSV, TSV | A quote right after a proper prefix of the literal | None |
| `clf` | Nothing else | None |
| `clef` | `\` | Level (defaulted), Message (rendered from `@mt`), Properties |
| `log4j-xml` | `<![CDATA[`, `]]>` or a reference `&...;` right after a proper prefix of the literal; a reference whose char starts the literal | Location, Properties |
| `time` | Nothing else | None |

These tests need a byte-aligned, ASCII-compatible encoding. In any other a
record is parsed when it holds the literal or any of `ColumnSchema.escapes()`
(`"` for CSV and TSV; `&` and `<![CDATA[` for `log4j-xml`).

## Column-view rows

`CellReader` (`core.model`) reads the column view's visible rows through a
`LineReader`. A `ColumnRead` carries what it needs besides the lines:

| Component | Content |
|---|---|
| `layout` | `ColumnLayout`: the schema columns shown, in order, each width in grid columns, and the frozen cell count |
| `context` | The zone and file date the parser reads stamps with |
| `time` | `TimeCell`: the display zone and the tab's time offset |
| `records` | The `RecordLines` of a multi-line format, or null when a line is a record |
| `headers` | A rotated set's repeated member headers |

- `ColumnLayout.of` shows every column not hidden by default at its
  `defaultWidth`. A cell may wait for a fit (`unfitted`) at that width;
  `fitted(widths)` returns the layout with those cells sized.
- A row's line reads as the whole record holding it, from the record's first
  line (`RecordLines.startOf`), its lines joined by LF and cut at
  `LineReader.MAX_LINE_BYTES` chars, so a filter tab row on a continuation
  line shows its record. `record(index, line, view)` returns that parse as a
  `CellRecord`; copy, Show Record and quick find read through it.
- A parsed record composes into cells: each value cut to its cell's width less
  one column and padded, the last column left for the rule between cells. A
  line feed in a value shows as its control box. A record that does not parse
  shows its raw text from column 0 across every cell.
- The Time cell shows the parsed instant plus the offset in the display zone
  (`TimeCell`); a stamp that did not parse shows as written.
- Row text holds the frozen cells, then the window of the scrolled cells;
  `LineBlock.frozenColumns()` gives the split, `cellCount` and `cellStart` the
  cells in composed columns (one array shared by every parsed row). `unparsed`,
  `header` (line 0 of a file with a header line, and the repeated headers) and
  `cut` flag a row. A record cut at a `RecordScan` or line read bound shows the
  truncation marker.
- Highlights: a whole-line rule tests the raw record, or the value of the
  column it names; a match-only rule colors matches inside each shown cell's
  value, or only in its column's cells. A rule naming a column the format lacks
  colors nothing in column view. Syntax tokens run over each cell's value,
  except that a Level cell whose whole value is a level name takes that level's
  kind (`LevelNames`), so Serilog's and log4j's names color as the text levels
  do. Spans are in composed columns, clipped to each cell's shown chars.
- `LineFinder.find` with a `ColumnRead` searches each shown cell's full value
  in cell order and reports the match in composed columns, cut to the cell's
  shown columns.
- Only the listed rows are read. Finished rows stay in a cache of at most 512
  rows and 512 Ki chars of text and spans, not charged to a share. A row is
  reused while its record has the same lines and byte range and the read has
  the same `ColumnRead`, window, highlighter, syntax-color and ANSI settings;
  any other read empties the cache.
- `ColumnFit.widths` reads the records of listed lines through a `CellReader`
  and returns each cell's widest shown value or column name plus the gap,
  within `ColumnLayout.fitLimit`; the result is empty when no record parsed.
- Cost, measured with `ColumnProbe` (`compose`): see
  [qlogg-bench](../../qlogg-bench/README.md).

