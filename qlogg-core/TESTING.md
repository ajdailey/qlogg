# qlogg-core tests

`./mvnw -pl qlogg-core verify` runs them; none needs a display. Module
overview: [qlogg-core](README.md).

## Patterns

| Technique | Use |
|---|---|
| Reference oracles | Each index, search and time lookup is compared with an independent computation: `ReferenceIndex` (a byte-by-byte scan), `String` and `Pattern` on decoded lines, a `TreeSet`, `BigInteger` arithmetic, an in-memory time oracle, a sequential range scan |
| Small budgets | `MemoryBudget.of(bytes)` forces each degraded path: the sparse index, the `MEMORY` stop, a skipped line, a partial snapshot, a refused charge |
| Gates | `GatedSource` blocks one read and a gated `MatcherFactory` signals once matching has started, so cancel and close land at a known point without sleeps |
| Generated large inputs | Sparse files and `GeneratedSource`, a `ByteSource` that computes fixed-width lines from their offset, reach offsets past 2^31 without a multi-gigabyte fixture. The large-file tests run in the default build |
| Chunk and block sweeps | Block sizes of 8 to 64 bytes and chunks of 1 line or 1 byte put CRLF pairs, UTF-16 units and matches on every boundary |

## Line index

| Class | Covers |
|---|---|
| `IndexerTest` | `lineStart`, `lineEnd` and `lineAt` against `ReferenceIndex`, including backward and strided `lineStart` order so a sparse lookup cannot rely on a remembered line; a 64 MiB line in 4 MiB blocks; the sparse fallback (150,000-byte budget) and the failure when sparse mode does not fit (3,000 bytes); a sparse `lineAt` deep in a long line reading at most that distance plus two cache blocks; cancel and close at a known block; the buffer pool's `trim()` |
| `GrowableLineIndexTest` | `retainedBytes()` against the allocation formula in full and sparse mode, and equal to the `LINE_INDEX` reservation |
| `LargeFileTest` | A 2.2 GB sparse file, offsets past 2^31 |
| `LineScannerTest` | The line-feed bit scan against a byte loop in UTF-8, UTF-16, UTF-32LE and IBM037; a line-feed byte inside a UTF-16 unit not counted |

Regression cases:

- `IndexerTest.aScanOutlivingTheDrainBoundReturnsItsBuffer` holds every CPU
  thread past the 5 s end-of-operation wait; the next operation must complete.
  A lost buffer left it waiting.
- `IndexerTest.aFailedReadReturnsItsBuffer`: failed reads past the pool size
  must leave the next pass a buffer. A lost buffer left the pass waiting at 0%.
- A sparse `lineAt` inside a long line read to the end of the line.

## Rotated sets

| Class | Covers |
|---|---|
| `RotatedOracleTest` | 25 random sets per charset (UTF-8, UTF-16LE, UTF-16BE) with byte order marks, empty members, missing final LFs and odd trailing bytes, compared with one file holding the normalized concatenation: size, reads, every `LineIndex` answer, every line and four searches |
| `RotatedBytesTest` | Marks left out, an LF added after a member without one, a partial UTF-16 unit cut, reads across boundaries, the last member growing, an incomplete earlier member refused by `RotatedIndex`, a shrunk member failing with `FileChangedException` |
| `RotatedSetTest` | Every naming scheme's base name and members; numeric tokens; order by modification time with the base last; `ignoreCase`; compressed members, a link to another computer left out, also when retargeted after the listing checked it, the 100-member cap and line feed mismatches left out; the encoding from the newest member |
| `RotatedContentTest` | Real files with a 20 ms poll: members read oldest first as one stream; growth of the last member; rename chains, copy-truncate, a new dated member, a middle member deleted and members dropped, each `ROLLED` with its `LineMap`; the active file missing and returning; `keepClosed` off and on; a CSV set taking its columns from the newest member and restarting the record scan at each member |
| `MemberLinksFollowTest` | An open set whose member's link is retargeted to another computer, or whose ordinary member or active file is replaced by such a link, with and without `keepClosed`: the member leaves and its target is not followed. The user's own link followed, kept through a rescan, and checked once a roll renames it; a link retargeted to a local file. The folder `far` stands in for the other computer, and a link in it shows a follow by its access time |
| `LineMapTest` | Lines moving with their member, dropped lines, `dropped()` |
| `RollOverTest` | Regression: a set whose files all start with the same header or banner line, rotated by rename, followed the new file at the tail's name and dropped the tail. Also an unindexed tail renamed beside a file holding exactly the indexed bytes, with and without file keys |
| `MemberIdentityTest` | A rename chain followed by file key and, without one as on Windows, by digests; a changed tail and a short file not matching; equal copies ambiguous until creation time picks one |

## Text and encodings

| Class | Covers |
|---|---|
| `EncodingDetectorTest` | Byte order marks (UTF-32 checked before UTF-16); UTF-16 without a BOM from its zero bytes; valid UTF-8 with a truncated last sequence; malformed UTF-8 falling back to ISO-8859-1; a forced charset skipping only its own BOM; `TextEncoding` properties, EBCDIC included |
| `LineDecoderTest` | One trailing CR dropped, a UTF-16 unit containing `0x0d` kept, a malformed byte as U+FFFD, decoding stopping when the output is full |
| `Windows1252Test` | All 256 bytes decoding to one char, the five undefined bytes as C1 code points, the encoder round trip; `TextEncoding` and `Charsets` substituting it for the JDK charset under every alias |
| `PathAtCaretTest` | Run bounds at spaces and punctuation, quoted paths, `:line` and `:line:column` split off, drives and UNC paths, a Java frame's file and line, URLs |
| `LogTextTest` | `oneLine` replacing every line break and control character, the `MAX_CHARS` cap, null; `message` falling back to the class name for a null or blank message |
| `BidiControlsTest` | Each bidirectional control written out; other text, other format chars included, returned as is |
| `ControlCharsTest` | Which chars `boxed` covers (C0 except tab, DEL, C1) and their labels; `LineReader` counting a boxed char once and giving it two columns |

## Formats

`FormatFixture` checks every successful format against the whitespace-only
contract: the output's JSON or XML tokens equal the input's, and the two match
with all whitespace removed.

| Class | Covers |
|---|---|
| `JsonFormatTest` | Layout and idempotence; numbers, escapes and comments kept; each extension and grammar error at its offset, line and column; 100,000 levels without recursion, malformed failing at its end and well formed stopping at `TOO_LONG` |
| `XmlFormatTest` | Layout; mixed content, `xml:space`, the prolog, DOCTYPE, comments, PIs, CDATA and entity references kept, nothing read; several top-level items; each refusal at its line and column; 100,000 levels |
| `UnescapeTest` | XML entities and references with unknown ones left as written, the 253 names; JSON escapes and surrogate pairs, malformed and lone surrogate escapes refused at their column; the range overloads appending only their range |

## Search

| Class | Covers |
|---|---|
| `SearchEngineTest` | A generated corpus against `String` and `Pattern` at chunk settings from 1 line or 1 byte to the defaults, in UTF-8 with and without a BOM and UTF-16LE and BE; catastrophic backtracking canceled within 5 s; the `MEMORY` stop and a skipped line under small budgets; a grown buffer pool kept reserved while the share holds another |
| `StandardMatchersTest` | Byte search against a regex and an independent reference in five charsets, with case folding and whole word; the documented byte-versus-regex differences (U+212A, malformed UTF-8, unaligned UTF-16); the byte path for a regex without metacharacters and for a regex with a literal prefix (`requiredPrefix`) matching `Pattern` |
| `ByteScanTest` | The word-wide scans against a byte loop in heap and direct buffers of both byte orders, over bytes next to the case bit, the sign bit and zero |
| `LineTextTest` | Lines longer than the 8 KiB window decoded from a direct buffer with sequences split at window edges; each equals a one-shot decode |
| `RangeSearchTest` | Range searches against a sequential scan at chunk sizes that cut ranges everywhere; a file cut below its index failing with an `IOException` |
| `MutableLineSetTest` | Random edits against a `TreeSet`: `select`, `rank`, `ceiling`, `floor` and `contains` over 2^40 lines; the array-to-bitmap switch at 4,097 entries and back at 2,048; `retainedBytes()` and `copy` against the `RESULTS` charge |
| `RestrictedSearchTest` | A restricted search against a full search intersected with the set, for set shapes, chunk sizes, read gaps and query kinds, in UTF-16LE and over a sparse index; chained restrictions; the exact bytes `ChunkReader.readRuns` reads for members around the gap; `CANCELED` and `FAILED` mid-chunk; `MAX_RESULTS` |
| `LargeFileSearchTest` | A 2.2 GB sparse file with matches at the first line, past 2^31 bytes and in a partial last line; a line past `MAX_LINE_BYTES` skipped |
| `FolderSearchTest` | The walk (globs, order, subfolders, binary and UTF-16 files, a link to another computer listed unread, also when retargeted after the walk); a 64 MiB file under a 32 MiB budget; the `RESULTS` stop and a retry after `resultsRefused`; cancel of a runaway regex within 1 s with every reservation returned; access errors and links (POSIX); a missing folder, a file as the folder and a bad regex failing; a file failure without a message |
| `ExpressionParserTest` | Operator precedence and negated forms; quoted terms and escapes; each parse error with its reason and column; nesting to `MAX_DEPTH`; column prefixes |
| `ExpressionColumnsTest` | The search bar column applied to each term without its own; a written prefix parsing back to its pattern |
| `SearchLifecycleTest` | 25 rounds of open, index, search and close with cancels at random points; then no thread survives `Workers.close()`, every file is closed and `LINE_INDEX` and `RESULTS` are back to 0 |

- Catastrophic backtracking uses `(.*a){25}x` on 60 `a`s. Java's regex
  memoizes simpler forms such as `(a|aa)+b`, which return at once and test
  nothing.
- `(a|b)*c` on a 400,000-char line overflows the regex stack. The search must
  end `FAILED` with `PatternTooComplexException` naming the line, and the next
  search on the engine must run; `LineFinderTest` checks quick find the same
  way.
- Whole word on a regex ending inside `\Q` or a `(?x)` comment must match as the
  pattern alone does. Regression: the wrapper failed these with "Unclosed
  group".
- `aLongLineStillSearchesAfterThePoolGrew`: each search must end with two
  buffers reserved. Regression: a pool that kept its peak reservation stopped a
  later search with `MEMORY`.
- `MutableLineSetTest` checks the charge for one match in each of 100,000
  buckets is 60% to 125% of the heap measured after a full collection. The
  reading varies by host, so the formula cases pin the exact charge.

## Documents and viewport

| Class | Covers |
|---|---|
| `LogDocumentTest` | Real files: tab expansion, CR handling, column windows, UTF-16 by BOM, the 1 MiB line cap, a read past 2^31 bytes, close releasing `LINE_INDEX` and the `BlockCache` blocks, close during indexing, a read after close, timestamp format detection |
| `InMemoryDocumentTest` | Pasted text, including its format detection |
| `FileCheckTest` | Regression: a record taken while the file was truncated (or truncated and regrown between the size checks) rolled a copy-truncated set; it must keep the identity the copy matches |
| `DocumentContentTest` | `LogDocument` over a recording `DocumentContent`: values taken from the content, events reaching every listener, close calling the content once, a closed document starting nothing |
| `BlockCacheTest` | Concurrent misses through a small cache, every byte checked; fails when a hit is copied after the lock is released |
| `LogDocumentFollowTest` | Real files with a 20 ms poll: appends, truncation, rename-rotation, delete-then-recreate, a rewrite after stop loading, close waiting for an admitted operation; failed reopen, symbolic links and `keepClosed` below |
| `ReopeningByteSourceTest` | Appended bytes read; a rename over the path, a rewritten head or tail, a replaced file and a link at the real path throwing `FileChangedException`; a deleted file `NoSuchFileException` |
| `FilteredViewTest` | Rows in each `Visibility` past one bucket and at line 2^40; mark toggles and growing results; stale and mismatched snapshots; the snapshot charge and a partial snapshot |
| `HighlighterTest` | Spans per rule: overlap order, whole-line rules, capture groups, folding, literal mode, disabled rules, tab columns and clipping, the 256-span cap, a backtracking pattern abandoned within the bound |
| `LogTokensTest` | Each rule matching its text and not its look-around; rule order; quoted strings; the 256-token cap and block budget; a stack overflow abandoning the rule; the first-char tables against every rule over 20,000 random lines; CLEF `"@l"` levels |
| `BoundedCharsTest` | The limit and `reset`; `find` treating the limit and a stack overflow as no match; a canceled token |
| `GlobMatcherTest` | Results equal to the platform's `PathMatcher` over a table of globs and names, skipping a name the platform splits into folders; case as asked; malformed globs refused; a backtracking glob on a 20,000-char name within 30 s |
| `OverviewBinsTest` | `lineAt` against `BigInteger` up to `Long.MAX_VALUE` lines, `rowOf` past 2^31, bins for dense, sparse and short documents |
| `MarkToggleTest` | Ranges marked and unmarked, the results share stop over 2^32 lines; on a worker, batches run on `qlogg-cpu-` and cancel stops after the batch |
| `LineFinderTest` | Quick find columns after tab expansion, both directions, the CR excluded, a cursor limit, cancel; on a worker, steps run on `qlogg-cpu-` |
| `ContextRowsTest` | `ContextRows` against a brute-force expansion; extension and rebuild; the `RESULTS` charge and a partial build; the filtered view with context and marks |
| `MarkCommentsTest` | `clean`; put, replace and remove charged to `RESULTS`; refusal past `MAX_COMMENTS` and the budget; removal with unmarking |
| `CommentTemplateTest` | The `%` placeholders; `{regex}{replacement}` pairs; a bad or backtracking regex; the `MAX_EXPANDED_CHARS` cut |
| `TriggersTest` | Which rules act, comment precedence, counts, a failing template reported once, budget refusals, a scan bounded by `BATCH_LINES` |
| `ViewportTest` | The scroll bar mapping up to 2^52 lines: endpoints, monotonicity, round trip, the 2^30 boundary, clamping |

`LogDocumentFollowTest` cases:

- After `reopenFailed()` the next check reports the change again; with no file
  at the path it reports `MISSING` once, then `REPLACED` when the file returns.
  Regression: one failed reopen stopped the checks for good.
- A symbolic link retargeted by an atomic rename reads as `REPLACED`, including
  a new target with the old creation time and bytes, which on Windows only the
  real path tells apart. The tests rename through `Renames.replace`, because
  Windows refuses the rename while a check has the link open.
- With `keepClosed`, a rename reads as `REPLACED`, a delete fails reads until
  the file returns, and a tail rewritten under the same size and modification
  time is reported through the failed read.

`ReopeningByteSourceTest` regression cases:

- A check during the first indexing must classify the file as `UNCHANGED`. It
  reported `APPENDED`, which started a second pass and left a go to line past
  the end waiting.
- `fastGrowthIsOnlyAppended` accepts only `APPENDED` and `UNCHANGED` under
  appends every 20 ms. A check during indexing reported `MODIFIED`, which
  stopped following. It fails only intermittently without the fix.
- `aRewriteAfterStopLoadingIsNotAnAppend`: a rewrite with the same head, grown
  past a canceled pass's bytes, must read as `REPLACED`; it read as `APPENDED`.
- `truncateAndRegrowBetweenChecksIsReplaced` must report `REPLACED` (or
  `TRUNCATED`) and never `APPENDED`.

The rename on Windows lands only because the file is opened with delete
sharing and nothing is mapped.

`HighlighterTest` backtracking uses `(.*a){12}$` on 32 `a`s and `!`; JDK 21
returns `(a+)+$` at once and leaves the bound untested.

## Folding, line markers and ANSI colors

| Class | Covers |
|---|---|
| `FoldMapTest` | `rowOf` and `lineAt` around entries, refusal of overlapping and one-line entries, cursor snapshots, the `FOLDS` charge |
| `ViewFeaturesReadTest` | `FoldClassifier` over stack traces, with backtracking and stack-overflowing rules; block columns, windows and copy after a surrogate pair; whitespace markers; hidden ANSI colors in reads and copy |
| `ControlBoxReadTest` | Control chars read as two-column boxes in `read` and `readRows`; window edges, copy and highlights over a box; boxes with Hide ANSI Colors and line markers |
| `AnsiSearchTest` | A literal search with `hideAnsi` matching across removed sequences |

## Timestamps

| Class | Covers |
|---|---|
| `BuiltInFormatTest` | Each built-in layout: fraction digits, offsets, invalid fields, CLF, epoch values, the CLEF and log4j XML keys, `end()`, DST overlap and gap, two-digit and syslog years, id round trip |
| `FormatDetectorTest` | The detection thresholds (80% with stack traces, none below 20% or three lines), day-first only with a first field over 12, table-order ties, the 200-line limit, a UTF-16LE head |
| `UserFormatTest` | A user pattern's group located and parsed; partial dates taking the file year; the bound and a `StackOverflowError` giving no stamp; invalid definitions refused |
| `TimeReaderTest` | `at` and `next` across stack traces, buffers, CRLF and UTF-16, stopping after 10,000 lines or 1 MiB; a canceled token |
| `TimeSamplesTest` | Evenly spaced samples over full and sparse indexes, `retainedBytes` and `bytesFor` |
| `TimeSearchTest` | `locate` and `locateLinear` against an in-memory oracle for every millisecond target; bisection over 3 GB of `GeneratedSource`; descents, jitter and bracket cases; `locateLinear` in steps on a worker with cancel |
| `TimeSpreadTest` | Level boundaries, the clamp at 16 and the rows left out, from samples built with `TimeSamples.of` |

- Two concatenated days must give one descent in 256 samples. A +-5 ms jitter
  must land bisection within 11 ms of the target.
- The bracket tests place a block at a known probe, also past 2^31.
  `aBlockThatFitsItsBracketLandsThereAndStaysConsistent` pins what the check
  leaves unseen; a change that closes the gap updates it.
- Zone cases use `America/New_York` 2025 dates for the DST overlap and gap.
- Two-digit years are checked against a 2026-03 reference on both sides of the
  50-year pivot and against the current date.
- A `StackOverflowError` in a user format comes from a `CharSequence` whose
  `charAt` throws it: the 256-char prefix is too short to overflow the regex
  stack on every platform.

## Columns

Generators write each record from its values, so expected values never come
from a parser.

| Class | Covers |
|---|---|
| `DelimitedParserTest` | 2,000 generated records over `,` `;` `\|` and tab with quoting, escapes, line breaks and field-count edges; an unclosed quote; the BOM; fields past 1,024 joined into the last column |
| `ClfParserTest` | 1,000 generated common and combined lines, the instant against `java.time`, every malformed field unparsed |
| `ClefParserTest` | 1,000 generated events: escapes, nested values, `@@` names, message templates, nesting at and past 64, malformed objects and escapes |
| `Log4jXmlParserTest` | 1,000 generated events with CDATA, entities, NDC, throwable, location and `log4j:data`; split CDATA; DTD entities left as text; cut records |
| `StampParserTest` | Time and Text cells for built-in and user formats; schema and id round trip |
| `ColumnDetectorTest` | Each rule and threshold; text logs and JSON without `@t` detecting as none, under `.csv` and `.tsv` too; delimiter and header guess; UTF-16 heads; a cut head |
| `RecordScanTest` | `RecordScan` against `RecordReference` over generated CSV, TSV and log4j XML in block sizes from 2 bytes to 1 MiB, UTF-16LE, growth in random pieces; the 10,000-line and 1 MiB bounds; a `RESULTS` refusal; cancel; a forced start after an unclosed quote |
| `RecordRowsTest` | `RecordRows` against starts built line by line: `rowCount`, `rowOf`, `lineAt`, `recordEnd`, the cursor, a hidden header |
| `CellReaderTest` | Column-view rows through `CellReader` for every format: cell cuts, header rows, multi-line records, the 10,000-line cut marker, frozen cells, highlight and token placement in cells, the row cache, `ColumnFit` widths, Level cell colors |
| `RecordStartsTest` | `RecordStarts` against a walk of the records at every line |
| `ColumnSearchTest` | `ColumnSearch` equals parse-then-filter over generated records for every format, query kind, scope and restriction, in UTF-16LE and over a sparse index; each `ColumnException` reason; header records left out; cancel of a backtracking column regex within 5 s |
| `ColumnTermsTest` | Values the prefilter must parse though the line lacks the literal (CLEF templates, escapes, CDATA, references); 3,000 random records against parse-then-match |
| `FieldParserFuzzTest` | Random and mutated input into every parser: no exception, at most `16 * length + 8,192` char reads, under 64 KiB allocated per pass once buffers have grown |

## Threads, memory and file access

| Class | Covers |
|---|---|
| `MemoryBudgetTest` | Shares, `reserve` and `release`, `charge` overdrawing, negative amounts rejected, `CancellationToken` |
| `ReadBuffersTest` | Two direct buffers even with an empty `IO_BUFFERS` share; the share and cap; `trim`; a waiting `acquire` ending on cancel |
| `FileByteSourceTest` | Positional reads, path, real path, size and head digest; a read after close; a directory and a missing file refused |
| `UtilTest` | `Checks` messages; `Streams.readLimited` at and past the limit |
| `WorkersTest` | Races of `tryStart` against `close` (below); `queuedCpuTasks` |
| `CpuStepsTest` | Where a step runs, exceptions reaching the caller, cancel, a call after `close`. `spinningStepsLeaveTheVirtualKindsRunnable` and `longWorkInStepsLeavesThePoolToShortTasks` fail when a long task runs as one step |
| `OperationGateTest` | Admission, refusal after close, the idle wait |
| `ChangeDetectorTest` | Growth, truncation, replacement, a rewritten head, a same-size edit past the head digest, a touch, a missing path or directory, a FIFO swapped in |
| `FileMonitorTest` | The poll and the cancel; a directory event waking a watch before its poll interval; a throwing listener |

- `noTaskRunsAfterCloseReturns`: a `start` that checked `closed` before `close`
  set it ran a task after `close` returned.
- `rejectedStartIsNotCounted`: a rejected `start` sat in the live set, so
  `liveThreads()` read 1 after `close` returned true in about 5% of rounds.
- Two `ChangeDetectorTest` growth cases must be `REPLACED`, not `APPENDED`: a
  file truncated and regrown longer, and a longer rewrite past an unchanged
  4 KiB head.
- `aFifoSwappedInAfterTheAttributeReadDoesNotBlockTheCheck` swaps a FIFO in
  during the attribute read; the check must return `UNCHANGED` within 30 s.
  Regression: the digest opened the path and blocked the follow thread until a
  writer opened the FIFO.
- A `FileMonitorTest` listener that throws must keep being called, and the
  handler must receive each throw. Regression: an exception ended the watch
  thread silently, and with it following.

## Atomic writes

| Class | Covers |
|---|---|
| `AtomicFilesTest` | No temporary file left; a failed move or read keeping the target; the Windows move retry, run on every host through `AtomicFiles.tryMove` with a throwing `Move`; `deleteIfExists`, and on Windows its retry past a handle opened without delete sharing; on Windows, the secret's and `privateDirectory`'s single ACL entry; a secret and an own file (bytes and stream) replacing a symbolic link and leaving the file it named; `writeUserFile` keeping mode and links, writing in place for a hard link or a read-only folder, refusing a read-only file |

## Operating system seam

| Class | Covers |
|---|---|
| `OsTraitsTest` | `os.name` selecting one class, every value of each class, `current()`, each class declaring every method itself, `EnvPaths.absolute`, `runsInsteadOfOpening` by name and execute bit; the Linux lock kind by architecture and both `os.arch` spellings of arm64 |
| `FileConfinementTest` | Linux and macOS `placeBrowserData` returning true without touching `BrowserData`; on Windows, a folder without inherited entries and the user at read and execute getting one full-access entry and becoming writable with no `cleared` call, since nothing was deleted, and a second call leaving the ACL unchanged; existing unwritable WebView2 files deleted before the entry is added, and nothing deleted on a second call; a directory inside a granted folder without a user write entry deleted, with no second entry; one `cleared` call for each delete and none otherwise; a DENY write entry for the user returning false with one `failed` call and nothing deleted |
| `ForegroundRightsTest` | Each system's class; on Windows, `AllowSetForegroundWindow` linking through `java.lang.foreign`, so a JDK or Windows change that removes a member fails |
| `FolderTrustTest` | Each system's `FolderTrust` class; `PosixFolderTrust` and `WindowsFolderTrust` on injected owners, permissions and ACL entries (another owner, group or other write, a write entry for another account refused; read and inherit-only entries accepted; a well-known group such as `\Everyone` named without its backslash); `PosixFolderTrust` on a real folder and link; a user name that does not resolve skipping only the owner part, injected and with `user.name` set to a mock name; a dangling link checked without its target; group write trusted for a group named like the user, injected and on a real folder where the system makes one, and refused for another group name, other write or an unresolved user; real-folder group refusals moved to another of the user's groups (`ForeignGroup`); the parent checks on injected owners, modes and ACLs (root, the sticky bit, a drive root's create-folder entry, each rename right), and the walk on real folders: a parent others can write refused for an existing and a missing child, accepted with the sticky bit, and refused through a link into it |
| `RegularOpenTest` | A regular file opening and reading, a missing file as `NoSuchFileException`, a folder refused; on Linux a name that is not UTF-8 opening its own file, not the one named with U+FFFD; a FIFO refused within 30 s (a blocked open fails the test and a writer releases it); on Linux the calls linking, and an unlinked `PosixRegularOpen` still refusing the FIFO; `openNoFollow` refusing a link and a FIFO, linked and unlinked; `openNoFollowHeld` refusing both, and stopping a rename on Windows; `openAppend` creating an owner-only file, appending, writing with the interrupt flag set, and refusing a link, a folder and a FIFO with and without a reader |
| `RunnableTypesTest` | Every `WINDOWS` and `MAC` extension in either case, Windows trailing dots and spaces, `PATHEXT` entries |
| `FolderLinksTest` | Where a link in a folder leads: local, chained, relative and to a device; in a network folder, local on its own host only; a network file walked past its own `/net/<host>`; `/net` itself a link, as on macOS; a rooted target on the link's own drive (Windows, `SubstDrive`). Local folders stand in for `/net`; `onNetwork` for each system through `OsTraits.of` |
| `MemberLinksTest` | Only the name the user opened leading to another computer; a reopening source refusing a parent folder replaced by a link |
| `AncestorWalkTest` | A rooted link target walked on the link's own drive (Windows, `SubstDrive`) |
| `SafePathsTest` | Device names refused on Windows only, checked for each system through `OsTraits.of`; the `PathFormException` reason of each rejected form; held lock files, joined by `HeldLock.both`, rejected with their own refusals; an existing settings folder at `rwxrwxr-x` or `rwxr-xrwx` refused and one at `rwxr-xr-x` accepted; a settings path that is a file refused as `<path> is not a folder`; a folder `acceptUntrusted` named and a folder under it passing, a folder outside refused, and a link in the tree still refused by `SettingsLinks`; a folder under a parent others can write refused with `ParentFolderException` until `acceptUntrusted` |
| `SettingsLinksTest` | A settings file's link chain followed when the user owns it into the user's folders, and `open` reading its target; refused into a folder others can write, and for another owner through an injected `FolderTrust` |
| `PropertiesFilesTest` | A BOM-prefixed file; a FIFO refused within 30 s. Regression: a FIFO named `qlogg.conf` blocked the launch in the open |
| `ProcessLockTest` | A second acquire in the JVM and in a child JVM (`LockMain`), a killed holder, reading and closing the file keeping the lock, 16 racing threads, a link that fails, the constants per system; a symbolic link at the lock path, dangling or to a file, refused on the `flock` and channel paths without creating or locking its target, which on Linux checks the running architecture's `O_NOFOLLOW`; on Linux a folder name that is not UTF-8 refused, with no lock file in the folder named with U+FFFD |
| `PathCaseTest` | `onDisk` and `same` under the Mac and Linux rules on any file system |

## Platform assumptions

| Case | Skips |
|---|---|
| `SafePathsTest`, `ChangeDetectorTest`, `RegularOpenTest`, `PropertiesFilesTest` FIFO (`mkfifo`) | Without POSIX attributes or `mkfifo` |
| `SafePathsTest` settings folder modes, `FolderTrustTest` real folder | Without the `posix` view |
| `SafePathsTest` group-write refusal, `FolderTrustTest` real-folder group refusals (`ForeignGroup`) | When the folder's group has the user's name and the user has no other group |
| `SettingsLinksTest`, `MemberLinksTest`, `MemberLinksFollowTest` | Where symbolic links cannot be created |
| `MemberLinksFollowTest` target not followed | Where the file system records no access time for a link; the member leaving is still asserted |
| `AtomicFilesTest` ACL cases, `FileConfinementTest` grant, `ForegroundRightsTest` link, `AncestorWalkTest`, `FolderLinksTest` rooted target | Outside Windows; the last two also without the right to create links or a free drive letter |
| `AtomicFilesTest` mode and read-only cases | Without the `posix` (or `unix`) view, or when the user can write anyway (root) |
| `SafePathsTest` `/dev/null` | Where the device is absent |
| `SafePathsTest`, `FolderSearchTest` symbolic links and permissions | On Windows; `FolderSearchTest` permissions also as root |
| `LogDocumentFollowTest`, `ChangeDetectorTest`, `ReopeningByteSourceTest` symbolic links | On Windows without `SeCreateSymbolicLinkPrivilege` |
| `SafePathsTest` held-lock links, `MemberIdentityTest` and `ChangeDetectorTest` file-key cases | Where the file system has no file key |
| `MemberIdentityTest` creation-time case | Where both copies get one creation time |
| `FileMonitorTest` event cases | On macOS, whose `WatchService` polls |
| `OsTraitsTest` execute bit | On Windows |
| `PathCaseTest` exact-entry case | Where names ignore case |
| `LineScannerTest` charsets | Where the JDK lacks the charset |
| `FieldParserFuzzTest` allocation bound | Without per-thread allocation measurement |
| `TestkitTest` read-only directory (`TempTrees.delete` rethrows after its bound) | Without POSIX attributes, or when the user can write to it anyway (root) |
