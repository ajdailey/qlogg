# qlogg-core tests

`./mvnw -pl qlogg-core verify` runs them; none needs a display. Module
overview: [qlogg-core](README.md).

## Patterns

| Technique | Use |
|---|---|
| Reference oracles | Each index, search and time lookup is compared with an independent computation: `ReferenceIndex` (a byte-by-byte scan), `String` and `Pattern` on decoded lines, a `TreeSet`, `BigInteger` arithmetic, an in-memory time oracle, a sequential range scan |
| Small budgets | `MemoryBudget.of(bytes)` forces each degraded path: the sparse index, the `MEMORY` stop, a skipped line, a partial snapshot, a refused charge |
| Gates | `GatedSource` blocks one read and a gated `MatcherFactory` signals once matching has started, so cancellation and close land at a known point without sleeps |
| Generated large inputs | Sparse files (holes read as zeros, little disk used) and `GeneratedSource`, a `ByteSource` that computes fixed-width lines from their offset, reach offsets past 2^31 without a multi-gigabyte fixture. The large-file tests run in the default build |
| Chunk and block sweeps | Block sizes of 8 to 64 bytes and chunks of 1 line or 1 byte put CRLF pairs, UTF-16 units and matches on every boundary |

## Line index

| Class | Covers |
|---|---|
| `IndexerTest` | Every `lineStart` and `lineEnd`, and `lineAt` at every offset for content up to 20,000 bytes (above that at each line's first, second and last byte and inside its LF, since each sparse lookup reads the file). `lineStart` backward and in a strided order, so a sparse lookup that started from a remembered line past its target fails. 4 MiB blocks with one 64 MiB line. The sparse fallback (150,000 bytes refuses the first full block) and the failure when sparse mode does not fit (3,000 bytes). A sparse `lineAt` 2 MiB into a 16 MiB line reads, through a counting `ByteSource`, at most that distance plus two cache blocks; a UTF-16 sparse index stops on a unit. Cancel and close at a known block. An indexer created to keep its pool holding it past the minimum after an operation, and `trim()` returning it |
| `GrowableLineIndexTest` | `retainedBytes()` against the allocation formula for full mode at widths 4-16 and for sparse mode, and equal to the `LINE_INDEX` reservation |
| `LargeFileTest` | A 2.2 GB sparse file, offsets past 2^31 |
| `LineScannerTest` | The line-feed bit scan against a byte-by-byte scan over 2,000 random buffers in UTF-8, UTF-16LE and BE, UTF-32LE and IBM037; a line-feed byte inside a UTF-16 unit not counted |

## Rotated sets

| Class | Covers |
|---|---|
| `RotatedOracleTest` | 25 random sets per charset (UTF-8, UTF-16LE, UTF-16BE) of one to six members with random byte order marks, empty members, missing final LFs, CR before LF and a trailing odd byte in UTF-16 members, indexed in 64-byte blocks with some members sparse. Each set and a random prefix of it are compared with one file holding the normalized concatenation: size, every byte read whole and from 50 random positions, every `LineIndex` answer (`lineAt` at every offset), every line's bytes, and four searches at 3 lines or 64 bytes per chunk |
| `RotatedBytesTest` | Marks left out, an LF added after a member without one in UTF-8 and UTF-16LE, a partial UTF-16 unit cut, a read stopping at each boundary, the last member growing with its index extended, an incomplete member before the last refused by `RotatedIndex`, a shrunk member failing the read with `FileChangedException` |
| `RotatedSetTest` | The base name and match of every naming scheme and the names that are not members; tokens compared as numbers; order by modification time with ties and the base last; a set without a base file; names in another case matching only with `ignoreCase`; compressed members, the 100-member cap and line feed mismatches left out; the encoding from the newest member with bytes, a forced charset |
| `RotatedContentTest` | Real files with a 20 ms poll: members opened oldest first as one stream; `files()` and `memberBases` before indexing, a member without a final LF counted as one line; growth of the last member; a rename chain with a writer still on the renamed file, then the new active file joining, with `keepClosed` off and on; copy-truncate off and on; a copy seen part-way ignored until its size holds for two rescans; a new dated member joining; a member before the last that grows after a later one joined, a middle member deleted, the oldest dropped by a rename chain, by the 100-member cap and by compression, each `ROLLED` with its `LineMap`; the active file missing and returning; a UTF-16 active file after a roll-over left out while the renamed file keeps following; a CSV set taking its columns from the newest member and its record scan starting a record at each member start, past an unclosed quote |
| `LineMapTest` | Lines moving with their member, a dropped member's lines and lines past the old members dropped, `dropped()` |
| `RollOverTest` | Regression: a CSV header and a banner line starting every file, rotated by rename while the tail's digests cover that line alone and its index covers more; the set followed the new file at the tail's name and dropped the tail. Regression: the tail grew past that line unindexed, then was renamed beside a new file holding exactly the indexed bytes; the set rolled with the renamed tail inserted. Both files holding only that line keep the tail at the file found. With file keys and without them (creation time deciding nothing, as after NTFS tunneling). A tail that grew at its name beside another file starting with the same line keeps its place |
| `MemberIdentityTest` | A rename chain followed by file key and, with the key dropped as on Windows, by digests with growth after the rename; a changed tail and a short file not matching; equal copies ambiguous until creation time picks one |

## Text and encodings

| Class | Covers |
|---|---|
| `EncodingDetectorTest` | UTF-8, UTF-16 and UTF-32 byte order marks, UTF-32 checked before UTF-16; the UTF-16 zero-byte pattern without a BOM, zeros at both parities read as UTF-8; valid UTF-8 with a truncated last sequence; malformed UTF-8 falling back to ISO-8859-1; the head buffer left unmoved; a forced charset skipping only its own BOM; `TextEncoding` unit width, line feed and ASCII compatibility, EBCDIC included |
| `LineDecoderTest` | One trailing CR dropped, a UTF-16 unit containing `0x0d` kept, a malformed byte decoded as U+FFFD, decoding stopping when the output is full |
| `Windows1252Test` | All 256 bytes decoding to one char each with no U+FFFD, the five undefined bytes as C1 code points and the rest as the JDK charset, every byte round-tripping through the encoder; chars outside the charset not encoding; `TextEncoding` substituting it for the JDK charset; the detector's fallback decoding a line with all five bytes; `Charsets` resolving the name and every JDK alias to it and other names as the JDK does |
| `PathAtCaretTest` | Runs stopping at spaces and punctuation, quoted paths with spaces, `:line` and `:line:column` split off (a non-number or a number past `int` kept), drives and UNC paths kept whole, a Java frame's file name and line, URLs marked |
| `LogTextTest` | `oneLine` replacing every line break and control character, a forged log entry kept on one line, the `MAX_CHARS` cap, null written as `null` |
| `ControlCharsTest` | `boxed` over every char: C0 except tab, DEL and C1; two-digit uppercase labels; `visible` writing each as `<1B>`; `LineReader.chars` counting a boxed char, a tab and a surrogate pair once; the five undefined windows-1252 bytes decoding to boxed chars; `LineReader.advance` giving a boxed char two columns and a tab its stop |

Regression cases:

- `IndexerTest.aScanOutlivingTheDrainBoundReturnsItsBuffer` holds every CPU
  thread past the 5 s end-of-operation wait, so both scans of a two-buffer
  indexer start after their operation ended. The next operation must
  complete: a lost buffer left it waiting.
- `IndexerTest.aFailedReadReturnsItsBuffer`: failed reads past the pool size
  must leave the next pass a buffer. A lost buffer left the pass waiting at 0%.
- A sparse `lineAt` inside a long line read to the end of the line.

## Formats

`FormatFixture` checks every successful format against the whitespace-only
contract: the output's JSON or XML tokens equal the input's, and the two match
with all whitespace removed.

| Class | Covers |
|---|---|
| `JsonFormatTest` | One member per line and empty containers, idempotence; numbers, escapes and edge whitespace kept; each extension and grammar error at its offset; truncated text at its line and column with CR, LF and CRLF lines; comments kept in place and a line comment followed by a break; a 100,000-level truncated text failing at its end, and a well-formed one stopping at `TOO_LONG`, without recursion |
| `XmlFormatTest` | One element per line; attribute spacing, text-only content, mixed content, `xml:space` preserve and default, the prolog, DOCTYPE, comments, PIs and CDATA kept; entity references kept with nothing read; several top-level items; mismatched and unopened end tags at the name; each unterminated construct and an element open at the end at its line and column; a supplementary char counting two columns; 100,000 levels under preserve unchanged, open at the end and past the limit |
| `UnescapeTest` | XML entities and references, every unknown or invalid reference left as written, the 253 names; every JSON escape and an escaped surrogate pair; each malformed and lone surrogate escape refused at its backslash's column; the range overloads (`JsonStrings`, `XmlReferences`) appending only their range and copying a malformed JSON escape as written |

## Search

| Class | Covers |
|---|---|
| `SearchEngineTest` | A generated corpus (LF and CRLF lines, empty lines, a 735-byte line, no final newline) against `String` and `Pattern`, at chunk settings from 1 line or 1 byte per chunk (every line through the long-line path) to the defaults; the same queries on UTF-8 with and without a BOM and on UTF-16LE and BE with a BOM. Catastrophic backtracking canceled within 5 s. The `MEMORY` stop (100,000 bytes holds two dense buckets) and a skipped line (1,000,000 bytes refuses a 200,000-byte line's buffer; the lines on both sides match and 1 is reported skipped). `aSearchKeepsItsGrownPoolWhileTheShareHoldsAnother` gates the workers until the pool reaches `maxChunksInFlight` buffers; with a share holding another full pool, the search must end with all of them reserved |
| `StandardMatchersTest` | Byte search against a quoted regex and an independent reference on random lines in five charsets, case folding and whole word on and off. windows-1252's five undefined bytes found as C1 code points by a literal and a regex. The documented differences: U+212A folds only in a regex, a malformed UTF-8 byte is U+FFFD only to a regex, an unaligned UTF-16 byte match does not count. A case-sensitive regex without metacharacters runs as bytes and matches what `Pattern` finds. A regex with a literal prefix runs on random UTF-8 (with malformed bytes), Latin-1, windows-1252 and UTF-16 lines in a little-endian direct buffer, as search chunks are, and must match what `Pattern` finds in the decoded text; `requiredPrefix` cases cover quantifiers, `\|`, escapes and inline flags |
| `ByteScanTest` | The word-wide byte, either-byte, byte-pair and count scans against a byte loop at random ranges in heap and direct buffers of both byte orders, over bytes next to the case bit, the sign bit and zero |
| `LineTextTest` | Lines longer than the 8 KiB window decoded from a direct buffer, with sequences and malformed bytes split at window edges, and UTF-16 lines with surrogate pairs, lone surrogates, U+FFFE and odd lengths; each must equal a one-shot heap decode |
| `RangeSearchTest` | Range searches against a sequential scan at chunk sizes that cut ranges at every partition; the range state reported before the scope's last line, also when a restricted search does not test that line; a file cut below its index fails the search and `RangeFinder` with an `IOException` |
| `MutableLineSetTest` | Random adds, toggles, batches and `removeFrom` against a `TreeSet`: `select` and `rank` at every member; `ceiling`, `floor`, `contains` and `rank` around every member and bucket edge, over 4 buckets and over 2^40 lines. The array-to-bitmap switch at 4,097 entries and the return at 2,048; `retainedBytes()` against the formula and equal to the `RESULTS` reservation. `copy` of array and bitmap buckets against the reference, unchanged by later edits to the source, charged its formula cost and released by `clear`, null when `RESULTS` refuses |
| `RestrictedSearchTest` | A restricted search against a full search intersected with the set, for empty, full, dense, sparse, clustered and edge-line sets at chunk sizes from 1 line to the defaults and gaps of 0, 1, 150, 300 and 1,000 bytes and the default, with literal, folded, regex, inverse, whole-word and scoped queries; the same in UTF-16LE and over a sparse index; a chain of three restrictions against the intersection of the three searches; a restricted range search against a sequential scan of the members, inverse and open at the start; members 97 lines apart reading exactly their own bytes; a member starting 1 byte under, at and over the gap after the previous one's end read in one span up to the gap and alone past it, with the exact bytes; two members within the gap read in one span when the chunk holds the span's bytes and alone, without the line between them, at one byte fewer; a closed channel and a file shorter than its index while `ChunkReader.readRuns` reads a chunk of several runs, ending `CANCELED` and `FAILED`; a zero gap reading adjacent members apart; a long line outside the set not read, inside it skipped; `MAX_RESULTS` |
| `LargeFileSearchTest` | A 2.2 GB sparse file of 1 MiB lines with matches at the first line, just past 2^31 bytes and in the partial last line; a second line longer than `MAX_LINE_BYTES` skipped with the lines after it matched |
| `FolderSearchTest` | The walk: name globs, path order, subfolders, exclude globs, a NUL byte listed as not text and a UTF-16LE file with a BOM searched. A 64 MiB file under a 32 MiB budget searched with the match count of a line-by-line reference. The `RESULTS` share of a 4 MiB budget stopping the search with the lines listed so far and no later file, and a refusal the listener frees by `resultsRefused` retried to a complete listing. Cancel while a runaway regex runs ending within 1 s with every reservation returned. POSIX only: an unreadable file and folder listed `ACCESS_DENIED` and a dangling link `UNREADABLE`, a linked file searched, a linked folder not entered, a link to an ancestor walked once. A missing folder, a file given as the folder and a regex that does not compile failing the search |
| `ExpressionParserTest` | Combine expressions: precedence `not`, `and`, `xor`, `or`; `nand`, `nor` and `xnor` as negations, case-insensitive and without spaces; quoted terms keeping regex escapes and `\"`; a text without a quote as one term; each parse error with its reason and column; nesting to `MAX_DEPTH`; column prefixes by name, number and the name grammar's edge chars, and names outside the grammar as unknown words |
| `ExpressionColumnsTest` | The search bar column given to every term without its own, through `and`, `not`, `xor` and `or`, and to a plain text; the first column named in text order; a prefix written by name, by number for a name outside the grammar or all digits, with quotes escaped, parsing back to its pattern; null for a trailing backslash or a backslash before a quote |
| `SearchLifecycleTest` | 25 rounds of open, index, search and close with cancels and closes at random points; then no thread survives `Workers.close()`, every file is closed, and `LINE_INDEX` and `RESULTS` are back to 0 |

- Catastrophic backtracking uses `(.*a){25}x` on 60 `a`s. Java's regex
  memoizes simpler forms such as `(a|aa)+b`, which return at once and test
  nothing.
- `(a|b)*c` on a 400,000-char line overflows the regex stack. The search must
  end `FAILED` with `PatternTooComplexException` naming the line and an empty
  failure handler, and the next search on the engine must run;
  `LineFinderTest` checks quick find the same way.
- Whole word on a regex ending inside `\Q`, inside a `(?x)` comment, and
  inside a `\Q` in such a comment must match as the pattern alone does.
  Regression: the plain wrapper failed these with "Unclosed group".
- `aLongLineStillSearchesAfterThePoolGrew` searches a 100,000-byte line, then
  a 400,000-line file five times, then the line again, with a 600,000-byte
  `IO_BUFFERS` share. Each search must end with two buffers reserved.
  Regression: a pool that kept its peak reservation stopped the last search
  with `MEMORY`.
- `MutableLineSetTest` also checks one match in each of 100,000 buckets is
  charged at least 60% and at most 125% of the heap the set holds after a full
  collection. The heap reading varies by host, so the exact charge is pinned
  by the formula cases, not the heap.

## Documents and viewport

| Class | Covers |
|---|---|
| `LogDocumentTest` | Real files: tab expansion, CR handling, column windows, UTF-16 by BOM, the 1 MiB line cap, a line read past 2^31 bytes in a sparse file, close releasing `LINE_INDEX`, close during indexing, close dropping the document's `BlockCache` blocks, a read after close throwing `ClosedChannelException`, timestamp format detection (ISO, UTF-16 by BOM, none, skipped on request) and `newTimeReader` |
| `InMemoryDocumentTest` | Pasted text, including its format detection |
| `FileCheckTest` | Regression: a record taken after the file was truncated, a keepClosed record whose digest read failed on a file truncated after the size check, and a record whose file was truncated after the first size check and regrew past the indexed bytes before the second, with the head digest complete and extending, keep the identity the copy matches; digests of the truncated or regrown file, or a cleared record, rolled a copy-truncated set |
| `DocumentContentTest` | `LogDocument` over a recording `DocumentContent`: answers taken from the content, the detected columns and the head included, its events reaching every listener, close calling the content once before `closed()`, and a closed document starting nothing |
| `BlockCacheTest` | `concurrentMissesReadTheirOwnBytesWhileArraysAreReused`: four threads of random two-block reads through a four-block cache, every byte checked; fails when a hit is copied after the lock is released, because the array is refilled for another block in between |
| `LogDocumentFollowTest` | Real files with a 20 ms poll: appended lines indexed, including a last line that grew; truncation reported once; rename-rotation and delete-then-recreate (`MISSING`, then `REPLACED`) with the old content still readable; stop loading, then a rewrite grown past the indexed bytes reading as `REPLACED`; close keeping the file open until an admitted operation exits. Failed reopen, symbolic links and `keepClosed`, below |
| `ReopeningByteSourceTest` | Appended bytes read; a rename over the path lands and the next read fails; a rewritten head, a rewritten or truncated tail, a replaced file and a link at the real path throw `FileChangedException`; a deleted file throws `NoSuchFileException`; a retargeted link keeps reading the file opened |
| `FilteredViewTest` | Rows in each `Visibility` over sets past one bucket and at line 2^40: `sourceLine` and `rowOf` agree, the union follows mark toggles and a growing result set once a snapshot is installed, a stale snapshot stays in place and one built for other matches is dropped, `sourceLines` and the cursor agree with `select`, the snapshot is charged and released, a share too small gives a partial snapshot; a domain listing only its marks in both marks modes and rebuilding when it grows |
| `HighlighterTest` | Spans per rule: overlap (the later rule wins), whole line dropping earlier spans, capture groups including an unmatched group, case folding and literal mode, opacity, disabled and empty rules, variance stable per string, tab columns and window clipping, the 256-span cap and its cost, a backtracking pattern abandoned within the bound, a pattern that does not compile |
| `LogTokensTest` | Each ported rule matching its text and not its look-around (`ERRORS`, `my.ERROR`, `[INFO]` not a group); the first rule in order winning at a position; a quoted string with an escaped quote, unclosed, and holding a level; tab columns and window clipping; the 256-token cap; a spent block budget; a rule overflowing the stack on a long line abandoned with the earlier token kept; the token cost and `LineBlock.spanBytes`; the first-char tables against a scan of every rule over 20,000 random lines; CLEF `"@l"` levels Verbose, Information, Warning and Fatal |
| `BoundedCharsTest` | The limit, `used()` and `reset`; `find` taking the limit and a stack overflow as no match; a canceled token ending a run |
| `OverviewBinsTest` | `lineAt` against `BigInteger` up to `Long.MAX_VALUE` lines, `rowOf` past 2^31 lines, bins for dense, sparse, fewer-lines-than-pixels and uneven-span cases |
| `MarkToggleTest` | A contiguous range marked and unmarked, listed rows, unmarking the marks view while walking it, cancel from the progress callback, the results share stop over 2^32 lines; from a worker, batches run on `qlogg-cpu-` and a cancel stops after the batch |
| `LineFinderTest` | Quick find over a tab and a CRLF line: columns after tab expansion, forward and backward from a column, no match either way, the CR excluded, rows limited by a cursor, reads through `readRows`, a canceled token; from a worker, the steps run on `qlogg-cpu-` and a cancel stops the scan within the next step |
| `ContextRowsTest` | `ContextRows` against a brute-force expansion at every match density and line-count cut; an extension continuing from the covered matches, and a rebuild when the last covered match changed; the last match's context following the line count; checkpoints charged to `RESULTS` and a refusal leaving a partial build; the filtered view listing context and marks with group starts, nothing before the build is installed, and a build from replaced rows dropped |
| `MarkCommentsTest` | `clean` replacing control characters, trimming and capping at `MAX_LENGTH`; put, replace and remove charged to `RESULTS`; refusal past `MAX_COMMENTS` and past the budget; removal by lines and from a line; `addAll` keeping only marked lines' comments; unmarking removing the comments |
| `CommentTemplateTest` | `%L %F %P %N %M %E` expanded from the line and path, other `%` kept, path placeholders empty without a file; `{regex}{replacement}` pairs with nested and escaped braces, an incomplete pair kept as text; a regex that does not compile failing every expansion; a missing group or a backtracking regex failing one; the `MAX_EXPANDED_CHARS` cut |
| `TriggersTest` | Over a real document: only enabled rules with an action and a pattern act; every matching rule acts, the higher rule's comment wins, quiet and loud lines counted; an existing comment kept; a failing template keeping its text and reported once; a comment past the cap refused with the mark kept; marks the budget refuses not added; a scan reading at most `BATCH_LINES` and nothing when canceled |
| `ViewportTest` | The scroll bar mapping at line counts up to 2^52: exact endpoints, monotonic both ways, a round trip within one scroll unit, the 2^30 boundary, clamping |

`LogDocumentFollowTest` cases:

- After `reopenFailed()` the next check reports the change again. With no
  file at the path it reports `MISSING` once and nothing more over five checks
  of a second watch, then `REPLACED`. A check that finds the file unchanged or
  grown ends the wait. Regression: one failed reopen stopped the checks for
  good.
- A symbolic link retargeted by an atomic rename reads as `REPLACED`, and a
  reopen of `path()` reads the new target. The same holds for a new target
  with the old creation time that starts with the old bytes, which on Windows
  only the real path tells apart. Growth of a link's target stays `APPENDED`.
  These tests rename through `Renames.replace`, a bounded retry, because
  Windows refuses the rename while a check has the link open.
- With `keepClosed`, a rename-rotation and a rename over the name read as
  `REPLACED` with the old content unreadable, a delete fails reads until the
  file returns, and growth stays `APPENDED`. A tail rewritten under the same
  size and modification time, which the check alone cannot see, is reported
  through the failed read.

`ReopeningByteSourceTest` regression cases:

- A check during the first indexing, held before its first progress event by
  CPU workers blocked on a latch, must classify the file as `UNCHANGED`. It
  reported `APPENDED`, which started a second indexing pass at once and left a
  go to line past the end waiting for it.
- `fastGrowthIsOnlyAppended` appends 5,000-line batches every 20 ms for 3 s
  and accepts only `APPENDED` and `UNCHANGED`. A check during an indexing pass
  compared the file's end with the previous pass's tail digest and reported
  `MODIFIED`, which stopped following. It is a stress test and fails only
  intermittently without the fix.
- `aRewriteAfterStopLoadingIsNotAnAppend` stops the first pass from its first
  progress event, held past 100 ms by a task that takes the single CPU thread
  for 20 ms before each 64 KiB block. A rewrite with the same first 4 KiB, grown
  past the indexed bytes, must read as `REPLACED`: the canceled pass recorded
  no tail, and the check reported `APPENDED` with the old lines showing new
  bytes.
- `truncateAndRegrowBetweenChecksIsReplaced` opens an empty file, appends,
  then truncates and writes longer content through one channel. It must report
  `REPLACED` (or `TRUNCATED` when a check lands between the two calls) and no
  `APPENDED`: the new bytes were indexed after the old ones.

The rename on Windows lands only because the file is opened with delete
sharing and nothing is mapped.

`HighlighterTest` backtracking uses `(.*a){12}$` on 32 `a`s and `!`: JDK 21
returns `(a+)+$` at once and leaves the bound untested. With the line bound
removed, the matcher's 2^26-char budget runs out and the next rule's span is
missing.

## Folding, line markers and ANSI colors

| Class | Covers |
|---|---|
| `FoldMapTest` | `rowOf` and `lineAt` against hand-computed rows on both sides of two entries, refusal of overlapping and one-line entries, cursor snapshots, the `FOLDS` charge up to a full share and back to 0 |
| `ViewFeaturesReadTest` | `FoldClassifier` over a stack trace from inside an entry and with an entry-start rule, a backtracking rule ending on cancel, a continuation rule overflowing the stack on a 400,000-char line finding no match, an entry-start rule that reaches its bound or overflows starting an entry; block columns through a tab; window, copy, block and marked-row edges after a surrogate pair; whitespace markers with CRLF, a lone CR and a last line without LF; hidden ANSI colors in reads and copy; no tokens on a row with a highlighter line color |
| `ControlBoxReadTest` | Control chars read as two spaces each with the box in `LineBlock.controls`, in `read` and `readRows`, and no cells for a row without one; a window edge inside a box keeping the shown half; copy and block copy returning the char, with columns after a box counting two; a highlight covering both columns; with Hide ANSI Colors on a removed ESC having no box and another escape keeping its; with markers a lone CR showing its marker and no box |
| `AnsiSearchTest` | A literal search with `hideAnsi` matches across removed sequences, which a byte search would miss |

## Timestamps

| Class | Covers |
|---|---|
| `BuiltInFormatTest` | Each built-in layout, 0 to 9 fraction digits with dot or comma, each offset form, invalid fields, a leading bracket and CLF inside the line, epoch seconds and milliseconds, the CLEF and log4j XML keys within the first 256 chars and 13 digits exactly, `end()` for each layout and kept after a failed parse, DST overlap and gap, two-digit years, the syslog year from the modification month, id round trip |
| `FormatDetectorTest` | Detection with 80% stack-trace lines, none below 20% or three lines, day-first only with a first field over 12, CLEF and log4j XML heads, ties in table order, only the first 200 non-empty lines counted, a UTF-16LE head after its BOM left unconsumed |
| `UserFormatTest` | A user pattern's group located and parsed, `end()` after the group; an offset in the text; month and day taking the file year, a time alone giving no stamp; the bound and a `StackOverflowError` giving no stamp; invalid definitions refused; two-digit years; fraction digits from the pattern |
| `TimeReaderTest` | `at` walking back through a stack trace, stopping after 10,000 lines or 1 MiB; `next` from a mid-line offset, a final line without LF, stopping after 10,000 lines; lines spanning several buffers; CRLF and UTF-16; a canceled token |
| `TimeSamplesTest` | Evenly spaced samples over a full index, given lines with one past the end reading the last, an empty snapshot, samples snapped to sparse-index checkpoints, `retainedBytes` and `bytesFor` |
| `TimeSearchTest` | `locate` and `locateLinear` against an in-memory oracle for every millisecond target across generated files with equal stamps and continuation lines, from before the first stamp to after the last; `bisectionOverThreeGigabytes` over `GeneratedSource`; descents and jitter; bracket cases; from a worker, `locateLinear` in steps over a 12 MiB file matches the oracle and a cancel from the first progress call ends it |
| `TimeSpreadTest` | Samples built directly (`TimeSamples.of`), so each level boundary, the clamp at 16 and the rows left out of the averages have exact expected values; activity counting given units apart from the lines |

- Two concatenated days must give one descent in 256 samples. A +-5 ms jitter
  must land bisection within 11 ms of the target (two jitter widths plus one
  step).
- The bracket tests place a block at a known probe: 34-byte entries put the
  first probes on lines 500, 250 and 750, also past 2^31 with a shifted block
  in `GeneratedSource`. `aBlockThatFitsItsBracketLandsThereAndStaysConsistent`
  pins what the check leaves unseen; a change that closes the gap updates it.
- Zone cases use `America/New_York` 2025 dates for the DST overlap and gap.
- Two-digit years are checked against a 2026-03 reference on both sides of the
  50-year pivot (`76` in April is 1976, in February 2076, in March a tie that
  takes 1976) and against the current date.
- A `StackOverflowError` in a user format is provoked by a `CharSequence`
  whose `charAt` throws it: the 256-char prefix is too short to overflow the
  regex stack on every platform.

## Columns

Generators write each record from its values, so expected values never come
from a parser.

| Class | Covers |
|---|---|
| `DelimitedParserTest` | 2,000 generated records over `,` `;` `\|` and tab with quoted delimiters, `""`, quoted CR and LF, empty, extra and missing fields; a quote inside an unquoted field kept; an unclosed quote running to the end; the BOM; fields past 1,024 joined into the last column |
| `ClfParserTest` | 1,000 generated common and combined lines with `-` fields, escaped quotes and offsets, the instant against `java.time`; trailing text and every malformed field unparsed |
| `ClefParserTest` | 1,000 generated events in shuffled member order: escapes, surrogate pairs, numbers, nested values, `@@` names, missing `@l`, `@m` or `@mt` with `{Name}`, `{@Name}`, `{$Name}`, format and alignment tokens, `{{ }}` and unknown tokens; nesting at 64 and past it; malformed objects; malformed escapes kept |
| `Log4jXmlParserTest` | 1,000 generated events with shuffled attributes, CDATA and entity-escaped text, NDC, throwable, location, `log4j:data` pairs and unknown elements; split CDATA; unknown and DTD entities left as text; declarations unparsed; a cut record and an out-of-range timestamp |
| `StampParserTest` | Time and Text for a built-in and a user format, a leading bracket, a stack trace line unparsed; schema checks and id round trip |
| `ColumnDetectorTest` | Each rule and threshold; synthetic and syslog text logs and JSON without `@t` detecting as none, under `.csv` and `.tsv` too; the delimiter and header guess; a quoted line feed in the header; UTF-16LE and BE heads; a cut head's last line left out; a chosen format's schema |
| `RecordScanTest` | `RecordScan` against a line-by-line reference (`RecordReference`) over generated CSV, TSV and log4j XML with edges: blocks of 16 bytes to 1 MiB, UTF-16LE, a partial last line; quote, `""` and LF runs in every block size from 2 to 80 bytes; growth in random pieces, cutting lines and records, against one pass; 10 MiB with and without quotes in 4 MiB blocks; the 10,000-line and 1 MiB bounds; a `RESULTS` refusal leaving the classified lines correct; a canceled token before the first block; a forced start restarting the CSV quote state after an unclosed quote and starting a log4j event |
| `RecordRowsTest` | `RecordRows` against starts built line by line, for start and continuation sets of five densities, line 0 in the start set or not, and unclassified lines from 0 to every line: `rowCount`, `rowOf`, `lineAt`, `recordEnd`, the cursor both ways; a hidden header of two lines: row count, rows mapped past it, its lines at row 0, the cursor stopping before it |
| `CellReaderTest` | Column-view rows through `CellReader`: CSV cells cut to their width, the header row and extra fields joined into the last column; TSV, CLF, CLEF and Timestamp cells; a stack line spanning every cell unparsed; the Time cell in another display zone with an offset, and with seven fraction digits; a log4j record read from its first line while the scan covers only the first record and after it covers both, and from a continuation line; the cut marker at the 10,000-line bound; repeated header rows; frozen cells kept while the rest scroll; span rules inside cells, a named column limiting them and an unknown column coloring nothing; whole-line rules on the raw row and on a named column; tokens moved with their cell; the row cache reusing a row and emptied by a new window; a record read's raw text and values; `ColumnFit` widths from the widest value or name with the gap, a tab to its stop, Message cut at 200, a fitted layout keeping its set widths, and no widths from the header record alone; CLEF and log4j XML Level cells colored by their whole level name in either case, and an unknown value left to the text rules |
| `RecordStartsTest` | `RecordStarts` against a walk of the records, over record-start and continuation `RecordLines` with unclassified lines past the end: `size`, `select`, `ceiling`, `floor`, `rank` and `contains` at every line |
| `ColumnSearchTest` | The search oracle: a search with `ColumnSearch` equals parse-then-filter over generated records with edges for every format, multi-line CSV and log4j records included; literal and regex, case, whole word and inverse; column, numbered and whole-row terms combined; values with and without escape bytes; scoped, unrestricted and restricted to random and clustered sets and, on multi-line formats, to the records holding a random set (`RecordStarts`); chunk sizes from 1 line or 1 byte; CSV and log4j in UTF-16LE and log4j over a sparse index. A column the search cannot test ending it `FAILED` with each `ColumnException` reason. The CSV header record and the repeated headers in `ColumnSearch.headers` left out of every search in column view, restricted or not, and searched without a header; a column regex that backtracks without end ending on cancel within 5 s |
| `ColumnTermsTest` | Values the prefilter must parse though the line lacks the literal: a CLEF message rendered from `@mt`, the defaulted Level, Properties; a CSV `""` escape and log4j entity and CDATA text; `""` at a field start, text after a closing quote, quotes in joined extra fields, CDATA split across lines and sections, a numeric reference; 3,000 random CSV records and log4j events built from quotes, delimiters, CDATA markers and references, each verbatim column tested for substrings of its values and noise in both cases against parse-then-match; an unparsed line's empty values |
| `FieldParserFuzzTest` | Random, Latin-1 and mutated records and 20,000-char runs of syntax chars into every parser: no exception, at most `16 * length + 8,192` char reads, and under 64 KiB allocated over a full pass once the buffers have grown (`ThreadMXBean`) |

## Threads, memory and file access

| Class | Covers |
|---|---|
| `MemoryBudgetTest` | Shares dividing the maximum, `reserve` refused past the share and `release`, `charge` overdrawing until released, negative amounts rejected, `CancellationToken` throwing once canceled |
| `ReadBuffersTest` | Two direct little-endian buffers even with an empty `IO_BUFFERS` share; the share and the cap bounding allocation; `trim` dropping free buffers past the minimum; a waiting `acquire` ending on cancel |
| `FileByteSourceTest` | Positional reads, path, real path, size and head digest; a read after close throwing `ClosedChannelException`; a directory and a missing file refused |
| `UtilTest` | `Checks` messages naming the argument; `Streams.readLimited` accepting the limit and refusing more |
| `WorkersTest` | `noTaskRunsAfterCloseReturns` races `tryStart` against `close` 50 times; `rejectedStartIsNotCounted` reads `liveThreads()` after `close` while another thread keeps calling `tryStart`, 200 times |
| `CpuStepsTest` | A step from a virtual thread runs on the pool, one from a platform thread on the caller; an `IOException` and an `Error` reach the caller; a cancel between steps; a call after `close`. `spinningStepsLeaveTheVirtualKindsRunnable`: one step per core spins on the pool while a `qlogg-lifecycle-` and a `qlogg-read-` task still run; with the step inline on the virtual thread it fails. `longWorkInStepsLeavesThePoolToShortTasks`: one stepping task per core loops until a short pool task runs; as one long step it fails |
| `OperationGateTest` | Admission, refusal after close, the idle wait |
| `ChangeDetectorTest` | Growth, truncation, a renamed file replaced under the name, a rewritten head, a same-size edit past the head digest, a touch with the same bytes, a missing path or a directory, a FIFO renamed in after the attribute read |
| `FileMonitorTest` | The poll and the cancel; a directory event for the file, or for a name the watch's predicate accepts, waking a watch long before its poll interval (skipped on macOS, whose `WatchService` polls); a throwing listener |

- `noTaskRunsAfterCloseReturns`: a `start` that checked `closed` before
  `close` set it and started its thread afterwards ran a task after `close`
  returned.
- `rejectedStartIsNotCounted`: a rejected `start` sat in the live set between
  two `closed` checks, so `liveThreads()` read 1 after `close` returned true in
  about 5% of rounds.
- Two `ChangeDetectorTest` growth cases must be `REPLACED`, not `APPENDED`: a
  file opened empty, then written, truncated and regrown longer; and a longer
  rewrite past an unchanged 4 KiB head.
- `aFifoSwappedInAfterTheAttributeReadDoesNotBlockTheCheck` reads the
  attributes through an `AttributeReader` that renames the file aside and a
  FIFO in before it returns, so the race is hit every run. The check must
  return `UNCHANGED` within 30 s through the held `FileByteSource`.
  Regression: the digest opened the path, and the open blocked the follow
  thread until a writer opened the FIFO.
- A `FileMonitorTest` listener that throws on checks 1, 2 and 4 must still be
  called a sixth time, and the handler must receive checks 1 and 4 only.
  Regression: an exception ended the watch thread silently, and with it
  following.

## Atomic writes

| Class | Covers |
|---|---|
| `AtomicFilesTest` | Write and replace leaving no temporary file; a failed move or read keeping the target. The Windows move retry runs on every host through `AtomicFiles.tryMove` with a `Move` that throws: access denied and a sharing-violation `FileSystemException` tried again, a move refused every time throwing after the last attempt, `NoSuchFileException` tried to the last attempt and a plain `IOException` thrown at once. On Windows only: a secret with one ACL entry for the user, the user as owner and no `.qlogg-` directory left, and a file created in `privateDirectory` with only the user's entry from creation. `writeUserFile`: a replaced file keeping its mode and a new one taking the default (POSIX); a symbolic link, dangling or not, staying a link for both writes; written in place for a hard-linked file (`unix` view) and in a folder that is not writable (POSIX, not root); a read-only file refused unchanged |

## Operating system seam

| Class | Covers |
|---|---|
| `OsTraitsTest` | Each `os.name` form selecting one class, every answer of each class from a fixed name, `current()` matching this JVM, each class declaring every non-static `OsTraits` method itself (no default method), `EnvPaths.absolute` refusing null, empty, relative and NUL values; `MacTraits.majorVersion` on full, bare, compatibility (`16.0`, `10.16`) and unparsable versions; `runsInsteadOfOpening` by name per system, and by the execute bit on macOS and Linux (POSIX hosts) |
| `ForegroundRightsTest` | Each system's `foregroundRights` class; on Windows, user32 `AllowSetForegroundWindow` linking through `java.lang.foreign`, so a JDK or Windows change that removes a member fails |
| `RunnableTypesTest` | Every `WINDOWS` and `MAC` extension in either case, trailing dots and spaces on Windows, a `PATHEXT` entry added and malformed entries ignored |
| `SafePathsTest` | `deviceNamesAreRefusedOnWindowsOnly` characterizes the refusal on the host; `deviceFormsFollowTheSystem` checks it for each system through `OsTraits.of`; `aRejectedFormCarriesItsReason` checks the `PathFormException` reason of an empty path, a NUL character and, on Windows, an invalid path |
| `PathCaseTest` | `onDisk` through the Mac rule on any file system: each name taking its directory entry's spelling, a name with no entry keeping its own, an exact entry winning over one in another case where both exist (skipped where names ignore case); the Linux rule leaving the path as given; `same` matching apart from case under the Mac rule only |

## Platform assumptions

| Case | Skips |
|---|---|
| `SafePathsTest`, `ChangeDetectorTest` FIFO (`mkfifo`) | Without POSIX attributes or `mkfifo` |
| `AtomicFilesTest` ACL cases | Outside Windows |
| `SafePathsTest` `/dev/null` | Where the device is absent |
| `SafePathsTest` symbolic links | On Windows |
| `LogDocumentFollowTest`, `ChangeDetectorTest` symbolic links | On Windows without `SeCreateSymbolicLinkPrivilege` |
| `SafePathsTest` held-lock links | Where the file system has no file key |
| `TestkitTest` read-only directory (`TempTrees.delete` rethrows after its bound) | Without POSIX attributes, or when the user can write to it anyway (root) |
