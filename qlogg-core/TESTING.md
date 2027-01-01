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
| `IndexerTest` | `lineStart`, `lineEnd` and `lineAt` against `ReferenceIndex`, in any order; a line longer than a block; the sparse fallback and the failure when sparse mode does not fit; cancel, close and the buffer pool's `trim()` |
| `GrowableLineIndexTest` | `retainedBytes()` against the allocation formula in both modes, and equal to the `LINE_INDEX` reservation |
| `LargeFileTest` | A 2.2 GB sparse file, offsets past 2^31 |
| `LineScannerTest` | The line-feed bit scan against a byte loop in one-, two- and four-byte encodings and EBCDIC |

Regression cases in `IndexerTest`:

- `aScanOutlivingTheDrainBoundReturnsItsBuffer` and
  `aFailedReadReturnsItsBuffer`: a lost buffer left the next pass waiting.
- A sparse `lineAt` inside a long line reads at most its distance from the
  checkpoint plus two cache blocks. It read to the end of the line.

## Rotated sets

| Class | Covers |
|---|---|
| `RotatedOracleTest` | Random sets in three charsets, with byte order marks, empty members and missing final LFs, against one file holding the normalized concatenation: reads, every `LineIndex` answer, every line and searches |
| `RotatedBytesTest` | Marks left out, the added LF, reads across boundaries, the last member growing, an incomplete earlier member refused by `RotatedIndex`, a shrunk member failing with `FileChangedException` |
| `RotatedSetTest` | Every naming scheme's base name and members, their order, each `LeftOut.Reason`, the set's encoding; a link to another computer left out, also when retargeted after the listing checked it |
| `RotatedContentTest` | Real files with a 20 ms poll: growth, rename chains, copy-truncate, a new dated member and members dropped, each `ROLLED` with its `LineMap`; the active file missing and returning; `keepClosed` off and on; a CSV set's columns and record scan |
| `MemberLinksFollowTest` | An open set whose member or active file becomes a link to another computer, with and without `keepClosed`: the member leaves and its target is not followed. The user's own link followed, and checked once a roll renames it. The folder `far` stands in for the other computer, and a link in it shows a follow by its access time |
| `LineMapTest` | Lines moving with their member, dropped lines, `dropped()` |
| `RollOverTest` | Regression: a set whose files all start with the same header line, rotated by rename, followed the new file at the last member's name and dropped the member |
| `MemberIdentityTest` | A rename chain followed by file key and, without one as on Windows, by digests; equal copies ambiguous until creation time picks one |

## Text and encodings

| Class | Covers |
|---|---|
| `EncodingDetectorTest` | Every detection rule and its precedence; a forced charset skipping only its own BOM; `TextEncoding` properties |
| `LineDecoderTest` | One trailing CR dropped, a UTF-16 unit containing `0x0d` kept, a malformed byte as U+FFFD |
| `Windows1252Test` | All 256 bytes decoding to one char each and round-tripping; `TextEncoding` and `Charsets` resolving every alias to `Windows1252` |
| `PathAtCaretTest` | Stop chars, quoted paths, `:line:column`, Windows drives and UNC paths, a Java frame, URLs |
| `LogTextTest` | `oneLine` replacing every line break and control character, the `MAX_CHARS` cap; `message` falling back to the class name |
| `BidiControlsTest` | Each bidirectional control written out; other text, other format chars included, returned as is |
| `ControlCharsTest` | Which chars `boxed` covers, their labels and two-column width |

## Formats

`FormatFixture` checks every successful format against the whitespace-only
contract: the output's JSON or XML tokens equal the input's, and the two match
with all whitespace removed.

| Class | Covers |
|---|---|
| `JsonFormatTest` | Layout and idempotence; comments kept; each error at its offset, line and column; 100,000 levels without recursion |
| `XmlFormatTest` | Layout; what stays verbatim, with no entity or DTD read; several top-level items; each refusal at its line and column; 100,000 levels |
| `UnescapeTest` | XML entities and references with unknown ones left as written; JSON escapes, malformed ones refused at their column; the range overloads |

## Search

| Class | Covers |
|---|---|
| `SearchEngineTest` | A generated corpus against `String` and `Pattern` at chunk settings from 1 line or 1 byte to the defaults, in UTF-8 and UTF-16; catastrophic backtracking canceled; the `MEMORY` stop and a skipped line under small budgets |
| `StandardMatchersTest` | Byte search against a regex and an independent reference in five charsets, with case folding and whole word; the documented byte-versus-regex differences; the `requiredPrefix` path matching `Pattern` |
| `ByteScanTest` | The word-wide scans against a byte loop in heap and direct buffers of both byte orders |
| `LineTextTest` | Lines longer than the 8 KiB window, with sequences split at window edges, equal to a one-shot decode |
| `RangeSearchTest` | Range searches against a sequential scan at chunk sizes that cut ranges everywhere; a file cut below its index failing |
| `MutableLineSetTest` | Random edits against a `TreeSet` over 2^40 lines; the array-to-bitmap switch and back; `retainedBytes()` and `copy` against the `RESULTS` charge and the measured heap |
| `RestrictedSearchTest` | A restricted search against a full search intersected with the set, for set shapes, chunk sizes, read gaps and query kinds; the bytes `ChunkReader.readRuns` reads |
| `LargeFileSearchTest` | A 2.2 GB sparse file with matches past 2^31 bytes; a line past `MAX_LINE_BYTES` skipped |
| `FolderSearchTest` | The walk and each `FileHits.Status`; a link to another computer listed unread, also when retargeted after the walk; a file larger than the budget; the `RESULTS` stop and a retry after `resultsRefused`; cancel with every reservation returned |
| `ExpressionParserTest` | Operator precedence, quoted terms and escapes, column prefixes, each parse error with its reason and column |
| `ExpressionColumnsTest` | The search bar column applied to each term without its own; a written prefix parsing back to its pattern |
| `SearchLifecycleTest` | Rounds of open, index, search and close with cancels at random points; then no thread, open file or reservation is left |

- Catastrophic backtracking uses `(.*a){25}x` on 60 `a`s, and `HighlighterTest`
  `(.*a){12}$`. Java's regex returns at once on simpler forms such as `(a+)+$`
  or `(a|aa)+b`, which would test nothing.
- `(a|b)*c` on a 400,000-char line overflows the regex stack. The search must
  end `FAILED` with `PatternTooComplexException` naming the line, and the next
  search must run; `LineFinderTest` checks quick find the same way.
- Whole word on a regex ending inside `\Q` or a `(?x)` comment must match as the
  pattern alone does. Regression: the wrapper failed these with "Unclosed
  group".
- `aLongLineStillSearchesAfterThePoolGrew`. Regression: a pool that kept its
  peak reservation stopped a later search with `MEMORY`.

## Documents and viewport

| Class | Covers |
|---|---|
| `LogDocumentTest` | Real files: tab expansion, CR handling, column windows, the 1 MiB line cap, a read past 2^31 bytes, close releasing `LINE_INDEX` and the `BlockCache` blocks, also during indexing, a read after close |
| `InMemoryDocumentTest` | Pasted text, including its format detection |
| `FileCheckTest` | Regression: a record taken while the file was truncated lost the identity the copy matches, and a copy-truncated set rolled |
| `DocumentContentTest` | `LogDocument` over a recording `DocumentContent`: events reaching every listener, close calling the content once, a closed document starting nothing |
| `BlockCacheTest` | Eviction, invalidation, a short block read again after growth; concurrent misses, which fail when a hit is copied after the lock is released |
| `LogDocumentFollowTest` | Real files with a 20 ms poll: appends, truncation, rotation, delete-then-recreate, a failed reopen, symbolic links and `keepClosed`; cases below |
| `ReopeningByteSourceTest` | Appended bytes read; a rename over the path, a rewritten head or tail, a replaced file and a link at the real path throwing `FileChangedException`; a deleted file `NoSuchFileException` |
| `FilteredViewTest` | Rows in each `Visibility` past one bucket and at line 2^40; mark toggles and growing results; stale and partial snapshots and their charge |
| `HighlighterTest` | Spans per rule: overlap order, whole-line rules, capture groups, clipping, the 256-span cap, a backtracking pattern abandoned within the bound |
| `LogTokensTest` | Each rule matching its text and not its look-around; rule order; the 256-token cap and block budget; the first-char tables against every rule over random lines |
| `BoundedCharsTest` | The limit and `reset`; `find` treating the limit and a stack overflow as no match; a canceled token |
| `GlobMatcherTest` | Results equal to the platform's `PathMatcher`; case as asked; malformed globs refused; a backtracking glob ending |
| `OverviewBinsTest` | `lineAt` against `BigInteger` up to `Long.MAX_VALUE` lines, `rowOf`, bins for dense, sparse and short documents |
| `MarkToggleTest` | Ranges marked and unmarked, the `RESULTS` stop, batches on `qlogg-cpu-`, cancel after a batch |
| `LineFinderTest` | Quick find columns after tab expansion, both directions, a cursor limit, cancel, steps on `qlogg-cpu-` |
| `ContextRowsTest` | `ContextRows` against a brute-force expansion; extension and rebuild; the `RESULTS` charge and a partial build |
| `MarkCommentsTest` | `clean`; put, replace and remove charged to `RESULTS`; refusal past `MAX_COMMENTS` and the budget; removal with unmarking |
| `CommentTemplateTest` | The placeholders and `{regex}{replacement}` pairs; a bad or backtracking regex; the `MAX_EXPANDED_CHARS` cut |
| `TriggersTest` | Which rules act, comment precedence, a failing template reported once, budget refusals, a scan bounded by `BATCH_LINES` |
| `ViewportTest` | The scroll bar mapping up to 2^52 lines: endpoints, monotonicity, round trip, the 2^30 boundary |

`LogDocumentFollowTest` cases:

- After `reopenFailed()` the next check reports the change again. Regression:
  one failed reopen stopped the checks for good.
- A symbolic link retargeted by an atomic rename reads as `REPLACED`, also when
  only the real path tells the new target apart (Windows). The tests rename
  through `Renames.replace`, because Windows refuses the rename while a check
  has the link open.
- `aCheckBeforeTheFirstProgressIsNotAnAppend`. Regression: `APPENDED` during the
  first indexing started a second pass and left a go to line past the end
  waiting.
- `fastGrowthIsOnlyAppended`. Regression: a check during indexing reported
  `MODIFIED`, which stopped following. The failure is intermittent.
- `aRewriteAfterStopLoadingIsNotAnAppend`: a rewrite with the same head, grown
  past a canceled pass's bytes, must read as `REPLACED`; it read as `APPENDED`.
- `truncateAndRegrowBetweenChecksIsReplaced` must report `REPLACED` or
  `TRUNCATED`, never `APPENDED`.

## Folding, line markers and ANSI colors

| Class | Covers |
|---|---|
| `FoldMapTest` | `rowOf` and `lineAt` around entries, refusal of overlapping and one-line entries, cursor snapshots, the `FOLDS` charge |
| `ViewFeaturesReadTest` | `FoldClassifier` over stack traces, with backtracking and stack-overflowing rules; block columns and copy; whitespace markers; hidden ANSI colors in reads and copy |
| `ControlBoxReadTest` | Control chars read as two-column boxes; window edges, copy and highlights over a box |
| `AnsiSearchTest` | A literal search with `hideAnsi` matching across removed sequences |

## Timestamps

| Class | Covers |
|---|---|
| `BuiltInFormatTest` | Each built-in layout: fraction digits, offsets, invalid fields, `end()`, the DST overlap and gap, two-digit and `syslog` years |
| `FormatDetectorTest` | The detection thresholds, day-first against month-first, ties, a UTF-16LE head |
| `UserFormatTest` | A user pattern's group located and parsed; partial dates taking the file year; the read bound and a stack overflow giving no stamp; invalid definitions refused |
| `TimeReaderTest` | `at` and `next` across stack traces, buffers, CRLF and UTF-16, stopping at their bounds; a canceled token |
| `TimeSamplesTest` | Evenly spaced samples over full and sparse indexes, `retainedBytes` and `bytesFor` |
| `TimeSearchTest` | `locate` and `locateLinear` against an in-memory oracle; bisection over 3 GB of `GeneratedSource`; descents, jitter and bracket cases; cancel |
| `TimeSpreadTest` | Level boundaries, the clamp and the rows left out |

`UserFormatTest` throws its `StackOverflowError` from a `CharSequence`: the
256-char read bound is too short for a pattern to overflow the regex stack on
every platform.

`TimeSearchTest.aBlockThatFitsItsBracketLandsThereAndStaysConsistent` pins the
disorder the bisection check does not detect; a change that closes the gap
updates it.

## Columns

Generators write each record from its values, so expected values never come
from a parser.

| Class | Covers |
|---|---|
| `DelimitedParserTest` | Generated CSV and TSV records with quoting, escapes and line breaks; an unclosed quote; the BOM; fields past the last column |
| `ClfParserTest` | Generated common and combined lines, the instant against `java.time`, every malformed field unparsed |
| `ClefParserTest` | Generated events: escapes, nested values, `@@` names, message templates, the nesting limit, malformed objects |
| `Log4jXmlParserTest` | Generated events with every element; split CDATA; DTD entities left as text; cut records |
| `StampParserTest` | Time and Text cells for built-in and user formats |
| `ColumnDetectorTest` | Each rule and threshold; text logs and JSON without `@t` detecting as none; the delimiter and header guess |
| `RecordScanTest` | `RecordScan` against `RecordReference` in block sizes from 2 bytes to 1 MiB, growth in random pieces, the record bounds, a `RESULTS` refusal, cancel, a forced start after an unclosed quote |
| `RecordRowsTest` | `RecordRows` against starts built line by line, with and without a hidden header |
| `CellReaderTest` | Column-view rows for every format: cell cuts, header rows, multi-line records, frozen cells, highlight and token placement, the row cache, `ColumnFit` widths |
| `RecordStartsTest` | `RecordStarts` against a walk of the records at every line |
| `ColumnSearchTest` | `ColumnSearch` equal to parse-then-filter for every format, query kind, scope and restriction; each `ColumnException` reason; cancel of a backtracking column regex |
| `ColumnTermsTest` | Values the prefilter must parse though the line lacks the literal; random records against parse-then-match |
| `FieldParserFuzzTest` | Random and mutated input into every parser: no exception, char reads within `16 * length + 8,192`, no allocation growth |

## Threads, memory and file access

| Class | Covers |
|---|---|
| `MemoryBudgetTest` | Shares, `reserve` and `release`, `charge` past the limit, `CancellationToken` |
| `ReadBuffersTest` | Two direct buffers even with an empty `IO_BUFFERS` share; the cap; `trim`; a waiting `acquire` ending on cancel |
| `FileByteSourceTest` | Positional reads and identity; a read after close; a directory and a missing file refused |
| `UtilTest` | `Checks` messages; `Streams.readLimited` at and past the limit |
| `WorkersTest` | Thread names, failure routing, rejection after close, `tryStart` and `start` racing `close`. Regressions: `noTaskRunsAfterCloseReturns` (a task ran after `close` returned) and `rejectedStartIsNotCounted` (a rejected `start` was counted as live) |
| `OpenTurnsTest` | A file that does not answer is late and the next one opens; at the limit a file is not started, and with every place taken it waits for one; a share is silent across its folders; closed workers end the open |
| `CpuStepsTest` | Where a step runs, exceptions reaching the caller, cancel, a call after `close`; long work in steps leaving the virtual kinds and the pool runnable |
| `OperationGateTest` | Admission, refusal after close, the idle wait |
| `ChangeDetectorTest` | Each result, a truncated and regrown file included; a FIFO swapped in during the attribute read (regression: the digest opened it and blocked the follow thread) |
| `FileMonitorTest` | The poll and the cancel; a directory event waking a watch before its poll interval; a throwing listener called again (regression: an exception ended the watch) |

## Atomic writes

| Class | Covers |
|---|---|
| `AtomicFilesTest` | A failed write keeping the target and leaving no temporary file; the retries of a refused move or delete; `writeOwnerOnly` and `writeReplacingLink` replacing a link and leaving the file it named; `writeUserFile` keeping mode and links, writing in place for a hard link or a read-only folder, refusing a read-only file; on Windows, the ACL and owner of a secret |

## Operating system seam

Cases that need a network folder use local folders standing in for `/net`; each
system's name rules run on every OS through `OsTraits.of`.

| Class | Covers |
|---|---|
| `OsTraitsTest` | `os.name` selecting one class, every answer of each class, and each class declaring every method itself (no default method) |
| `FileConfinementTest` | Linux and macOS `placeBrowserData` returning true without touching `BrowserData`; on Windows, the user's entry added once, contents the user cannot write deleted first, `cleared` called only for a delete, and a DENY entry for the user returning false with nothing deleted; a junction in the folder's place refused with its target untouched (regression: the target was emptied) |
| `ForegroundRightsTest` | Each system's class; on Windows, `AllowSetForegroundWindow` linking, so a JDK or Windows change that removes a member fails |
| `MacDialogMemoryTest` | On macOS, the CoreFoundation calls link and run, and nothing is remembered after `forget` |
| `FolderTrustTest` | `PosixFolderTrust` and `WindowsFolderTrust` on injected owners, permissions and ACL entries and on real folders: other accounts, group write, the per-user private group, a user name that does not resolve, a dangling link checked without its target, and the parent checks and walk |
| `ReparsePointsTest` | A link or junction leads away, also to a sibling that differs in case only, an entry below one does not; a reparse point in its own place is the file it is; `isRegular` for files, folders, links and missing entries |
| `RegularOpenTest` | Regular and missing files, folders, links and FIFOs through `open`, `openNoFollow`, `openNoFollowHeld` and `openAppend`, linked and unlinked; each FIFO refused within 30 s; on Linux the calls linking, and a name that is not UTF-8 opening its own file |
| `RunnableTypesTest` | The `WINDOWS` and `MAC` extensions in either case, trailing dots and spaces, `PATHEXT` entries |
| `FolderLinksTest` | Where a link in a folder leads: local, chained, relative, to a device, to another host; on Windows a target without a drive taken on the link's drive (`SubstDrive`) |
| `MemberLinksTest` | Only the name the user opened leading to another computer; a reopening source refusing a parent folder replaced by a link |
| `AncestorWalkTest` | On Windows, a link target without a drive checked on the link's drive (`SubstDrive`) |
| `SafePathsTest` | Each refused path form and its reason; held lock files; a settings folder or parent folder others can write refused, and `acceptUntrusted`; a link under an accepted folder still refused by `SettingsLinks` |
| `SettingsLinksTest` | A settings file's link chain followed only through links and folders the user owns |
| `PropertiesFilesTest` | A BOM-prefixed file; a FIFO refused within 30 s (regression: a FIFO named `qlogg.conf` blocked the launch) |
| `ProcessLockTest` | A second acquire in the JVM and in a child JVM, a killed holder, reading and closing the file keeping the lock, racing threads, a binding that fails; a symbolic link at the lock path refused without creating or locking its target; a folder name that is not UTF-8 refused on Linux |
| `PathCaseTest` | `onDisk` and `same` under the Mac and Linux rules on any file system |

## Platform assumptions

| Case | Skips |
|---|---|
| `SafePathsTest`, `ChangeDetectorTest`, `RegularOpenTest`, `PropertiesFilesTest` FIFO (`mkfifo`) | Without POSIX attributes or `mkfifo` |
| `SafePathsTest` settings folder modes, `FolderTrustTest` real folder | Without the `posix` view |
| `SafePathsTest` group-write refusal, `FolderTrustTest` real-folder group refusals (`ForeignGroup`) | When the folder's group has the user's name and the user has no other group |
| `FolderSearchTest` links to another computer, and every symbolic link case not listed below | Where symbolic links cannot be created |
| `MemberLinksFollowTest` target not followed | Where the file system records no access time for a link; the member leaving is still asserted |
| `AtomicFilesTest` ACL cases, `FileConfinementTest` grant, `ForegroundRightsTest` link, `AncestorWalkTest`, `FolderLinksTest` rooted target | Outside Windows; the last two also without the right to create links or a free drive letter |
| `AtomicFilesTest` mode and read-only cases | Without the `posix` (or `unix`) view, or when the user can write anyway (root) |
| `SafePathsTest` `/dev/null` | Where the device is absent |
| `SafePathsTest` symbolic links, `FolderSearchTest` access errors and links to a parent folder | On Windows; the access errors also as root |
| `LogDocumentFollowTest`, `ChangeDetectorTest`, `ReopeningByteSourceTest` symbolic links | On Windows without `SeCreateSymbolicLinkPrivilege` |
| `SafePathsTest` held-lock links, `MemberIdentityTest` and `ChangeDetectorTest` file-key cases | Where the file system has no file key |
| `FileMonitorTest` event cases | On macOS, whose `WatchService` polls |
| `OsTraitsTest` execute bit | On Windows |
| `PathCaseTest` exact-entry case | Where names ignore case |
| `TestkitTest` read-only directory (`TempTrees.delete` rethrows after its bound) | Without POSIX attributes, or when the user can write to it anyway (root) |
