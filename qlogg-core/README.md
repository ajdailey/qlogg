# qlogg-core

Model-side code: thread ownership, the memory budget, file access, text
handling, the line index, search, timestamps, file monitoring and the document
model. It has no SWT and no logging dependency, and its tests run without a
display.

---

## Map

| Package | Contents | Detail |
|---|---|---|
| `core.concurrent` | `Workers`, background operations, `OperationGate`, `MemoryBudget` | [Threads and memory budget](docs/threads-and-memory.md) |
| `core.io` | `SafePaths`, `PathCase`, byte sources, `BlockCache`, `ReadBuffers`, `AtomicFiles`, `PropertiesFiles`, `ProcessLock` | [File access and text](docs/files-and-text.md) |
| `core.text` | Encoding detection, `LineDecoder`, `AnsiCodes`, `LogText`, `BoundedChars`, `PathAtCaret`, `BidiControls` | [File access and text](docs/files-and-text.md) |
| `core.index` | `GrowableLineIndex` (full and sparse), the parallel `Indexer` | [Line index](docs/line-index.md) |
| `core.search` | `SearchEngine`, matchers, combining expressions, range search, `MutableLineSet`; column terms and record search, `RecordScan`, `SortedLines` | [Search](docs/search.md), [Columns](docs/columns.md#records) |
| `core.folder` | `FolderSearch`: search in a folder without opening its files | [Search](docs/search.md#search-in-a-folder) |
| `core.time` | Timestamp formats and parsers, format detection, lookups by time, time spread | [Timestamps](docs/timestamps.md) |
| `core.columns` | Column formats (CSV, TSV, Apache access log, Serilog CLEF, log4j XML, timestamp), their field parsers, format detection | [Columns](docs/columns.md) |
| `core.watch` | `FileMonitor`, `ChangeDetector` | [File monitoring](docs/file-monitoring.md) |
| `core.rotate` | Rotated sets: member discovery and order, `MemberIdentity`, `RotatedBytes`, `RotatedIndex`, `LineMap`, `SetFiles` | [Rotated sets](docs/rotated-sets.md) |
| `core.model` | `LogDocument`, `LineReader`, `Viewport`, `LineFinder` | [Documents](docs/documents.md) |
| `core.model` | Folding, `Highlighter`, syntax colors (`LogTokens`), keyword triggers, marks, `OverviewBins`, `FilteredView` | [View models](docs/view-models.md) |
| `core.model` | `RecordRows`, the column view's row map over records | [Columns](docs/columns.md#records) |
| `core.format` | `PrettyPrint` for JSON and XML, `JsonStrings`, `XmlEntities` and `XmlReferences` unescape | [Formats](#formats) |
| `core.util` | `Checks`, `Streams` | [Utilities](#utilities) |
| `core.util.os` | `OsTraits` and one class per operating system, `EnvPaths`, `RunnableTypes`, `Accounts` | [Operating system seam](#operating-system-seam) |

## Threads

`Workers` creates every thread; nothing else creates a thread, an executor, a
`ThreadFactory` or a `java.util.Timer`. Blocking work runs on named virtual
threads and CPU-bound work on a fixed platform pool.

| Class or call | Thread |
|---|---|
| `Indexer` coordinator, `IndexListener` | `qlogg-index-` |
| `SearchEngine` coordinator, `SearchListener`, `ChunkReader.readRuns` (restricted chunk reads) | `qlogg-search-` |
| `FolderSearch` coordinator, `FolderListener` | `qlogg-search-` |
| Index block scans, search chunk matching, `CpuSteps` steps | `qlogg-cpu-N` |
| `FileMonitor` watch, `MonitorListener` | `qlogg-follow-` |
| `LogDocument.closeAll` | `qlogg-lifecycle-`, one per document |
| `LogDocument.open`, `LineReader`, `TimeReader`, `TimeSearch`, `FoldClassifier`, `LineFinder`, `RangeFinder`, `MarkToggle`, `RecordScan.scan` | The caller's worker; these block |
| `Viewport`, `FoldMap`, `FilteredView` | Confined to one thread (the UI thread in the app) |

Given `Workers`, `LineFinder`, `MarkToggle`, `TimeSearch.locateLinear` and
`RangeFinder` matching run in `CpuSteps` steps on the CPU pool. Listener calls
from a coordinator must not block toward the UI thread.
`OperationGate.enter` and `exit`, `MutableLineSet` reads and `MarkComments` are
safe from the UI thread.

## Memory budget

Every structure that grows with a file reserves from a `MemoryBudget` share
before it allocates and releases on close; a refused reservation degrades it.
Shares and holders are in
[Threads and memory budget](docs/threads-and-memory.md#memory-budget).

## Document lifecycle

Every operation on a document's file holds a `LogDocument` entry
(`enter()`, `exit()`) while it runs. Callers cancel their operations before
`LogDocument.close`, which waits a bounded time for entries to exit. Detail in
[Documents](docs/documents.md#operations-and-close).

## Path and file rules

- Every path from outside the process goes through `SafePaths`.
- `AtomicFiles` replaces a file through a temporary file in the target's
  directory; nothing goes to `java.io.tmpdir`. `writeUserFile` follows a
  symbolic link and keeps a user file's group and mode; `writeReplacingLink`
  and `writeOwnerOnly` replace the link. Settings reads open through
  `SettingsLinks.open` and writes resolve through `SettingsLinks.resolve`, then
  `writeReplacingLink`, so a link swapped in after the check is refused on read
  and replaced on write.
- Reads of a log, settings or endpoint file, and the debug log's append, open
  through `OsTraits.regularOpen()`, so a FIFO is refused without blocking.
  `AtomicFiles.deleteIfExists` deletes a file another process may hold open on
  Windows.
- Nothing is memory mapped.
- A value that did not originate in QLogg's code passes `LogText.oneLine`
  before it reaches a logger.

## Formats

`core.format` serves the scratchpad's format and unescape transforms and the
`core.columns` parsers' unescapes. Each call runs on the caller's thread, with
no cancel; the caller bounds the input.

| Class | Contract |
|---|---|
| `PrettyPrint` | `json` and `xml` change only the whitespace between tokens: two spaces per level, LF breaks. Strings, comments, element text, mixed content, `xml:space="preserve"` content, CDATA, PIs and the DOCTYPE stay verbatim. Output past `maxChars` throws `TOO_LONG` |
| `JsonStrings` | `unescape` reads RFC 8259 escapes in a string's content without its quotes and throws on a malformed one. The range overload, for the column parsers, copies a malformed escape as written |
| `XmlEntities` | `unescape` replaces the five XML entities, the 252 HTML 4.01 names and decimal and hex references; anything else stays as written |
| `XmlReferences` | `unescape` over a char range, as `XmlEntities.unescape`, appending to a `StringBuilder`. `codePoint` returns the code point a reference body names |

Refusals throw `FormatException` with a `Reason`, the offset and its 1-based
line and column (`\n`, `\r\n` and `\r` end a line; a column counts chars).

- JSON is RFC 8259 plus `//` and `/* */` comments, which are kept. Trailing
  commas, single quotes, unquoted names, NaN and Infinity are refused.
- XML is split into tags, comments, PIs, CDATA, the DOCTYPE and text, not
  parsed: no entity, DTD or external reference is read. An unterminated
  construct and unbalanced tags are refused. Several top-level items format as
  a sequence; text at the top level leaves the input unchanged.
- Both layouts keep their nesting on an explicit stack: recursion would
  overflow on deep input.

## Utilities

`core.util` depends on no other QLogg package (`ArchitectureTest`).

| Class | Contract |
|---|---|
| `Checks` | `atLeast` and `notNegative` throw `IllegalArgumentException` naming the argument |
| `Streams` | `readLimited` reads a stream to its end and throws `IOException` once it passes the limit, so an oversized file is refused rather than truncated |

## Operating system seam

`OsTraits` returns each value that differs between operating systems and
creates the system's class of each seam whose behavior differs; callers call a
seam on every system without checking the system first.
`OsTraits.current()` picks `WindowsTraits`, `MacTraits` or `LinuxTraits` once
from `os.name`; a name that is neither Windows nor macOS takes the Linux
answers. No other class in core, app or the launcher reads `os.name`, and
`app.controller` does not call `current()`: a controller takes the system, or a
value from it, from its caller (`ArchitectureTest`). Tests take another
system's answers from `OsTraits.of(name)`.

| Method | Windows | macOS | Linux | Caller |
|---|---|---|---|---|
| `deviceNames` | `WindowsDeviceNames` | `MacDeviceNames` | `FileNames` | `SafePaths` refuses a path `DeviceNames.opensDevice` matches: `\\.\`, `\\?\`, `CON`, `NUL`, `COM1`... on Windows, none elsewhere. `LinkHops` ends at a name `DeviceNames.onNetwork` matches: a UNC path on another share on Windows; elsewhere `/net` itself and `/net/<host>` of another host than the file's. macOS ignores case there and drops a leading `/System/Volumes/Data` |
| `confinement` | `WindowsFileConfinement` | `MacFileConfinement` | `LinuxFileConfinement` | `PlatformSetup` and `UserGuide.embedded`; see [Browser data folder](#browser-data-folder) |
| `foregroundRights` | `WindowsForegroundRights` | `NoForegroundRights`: nothing | `NoForegroundRights` | `Launcher.handOff`, before the handoff |
| `dialogMemory` | `NoDialogMemory`: nothing | `MacDialogMemory` | `NoDialogMemory` | `StartFolder`, before a file dialog |
| `folderTrust` | `WindowsFolderTrust`: owner and write-right allow entries among the user and `AclTrust.profileAccounts` of `USERPROFILE` | `PosixFolderTrust`: owner the user, no other write, no group write unless the group has the user's name | as macOS | `SafePaths.settingsDirectory` (with the [parent walk](docs/files-and-text.md#settings-parent-folders)), `SettingsLinks` |
| `regularOpen` | `WindowsRegularOpen`: a plain open, then the type (no FIFO in the file namespace); `openNoFollow` refuses a link, then opens with `NOFOLLOW_LINKS`, which the JDK refuses for a link swapped in; `openNoFollowHeld` adds `NOSHARE_DELETE`; `openAppend` creates the file and refuses a link | `PosixRegularOpen`: `open` with `O_NONBLOCK`, the type read through `/dev/fd/<n>`; `openNoFollow` adds `O_NOFOLLOW`, and `openNoFollowHeld` is the same open; `openAppend` creates a missing file `rw-------`, then opens with `O_WRONLY`, `O_APPEND` and `O_NOFOLLOW` | as macOS, through `/proc/self/fd/<n>` | `FileByteSource`, `ReopeningByteSource`, `RotatedSet`, `MemberIdentity`, `ChangeDetector`, `PropertiesFiles`; `openNoFollow` for `SettingsLinks.open`; `openNoFollowHeld` for `EndpointFile`; `openAppend` for `LogFileHandler` |
| `userSettings` | `%APPDATA%\QLogg` | `~/Library/Application Support/QLogg` | `$XDG_CONFIG_HOME/qlogg`, else `~/.config/qlogg` | `SettingsLocation` per-user mode |
| `launcherDirectory` | null | null | `<home>/bin` | `SettingsLocation` ([portable mode](../qlogg-app/docs/settings.md#settings-directory)) |
| `macKeymap` | false | true | false | `Keymap.defaults()` |
| `takesCtrlShiftZero` | true | false | false | `Keymap.defaults()`: no `Ctrl+Shift+0` for Clear Color Labels |
| `keepFileClosedByDefault` | true | false | false | `FollowSettings.defaults`: the `follow.keepClosed` default |
| `watchServiceByDefault` | true | false | true | `MonitorSettings.defaults`: the `monitor.watchService` default |
| `fileNamesIgnoreCase` | true | true | false | `PathCase.of`; `DocumentOpener` passes its `ignoreCase` to the rotated-set calls |
| `fileLock` | `CHANNEL` | `FLOCK_MACOS` | `FLOCK_LINUX`; `FLOCK_LINUX_ARM64` where `os.arch` is `aarch64` or `arm64` | `ProcessLock`, `Flock.Constants` ([process lock](docs/files-and-text.md#process-lock)) |
| `runsInsteadOfOpening` | `RunnableTypes.windows` with `PATHEXT` | `RunnableTypes.mac`, or the execute bit | the execute bit | `PathCommands.openInEditor` fallback |

`MacDialogMemory` reads and removes the preference `NSOSPLastRootDirectory`,
which Apple does not document, through CoreFoundation and `java.lang.foreign`.
It takes the path from the bookmark data and must not resolve the bookmark:
that reaches for the folder and hangs with it. A call that fails logs a WARN,
and the dialog opens as before.

`WindowsForegroundRights` calls user32 `AllowSetForegroundWindow(ASFW_ANY)`
through `java.lang.foreign`, a preview API in Java 21, so it resolves every name
by reflection and links the call at its first use.

On Windows a file on a deduplicated volume or of a cloud client is a reparse
point, which the JDK calls no regular file with `NOFOLLOW_LINKS`. `isRegular` takes it for the file it is, when
it leads to its own place (`ReparsePoints.leadsAway`), and `WindowsRegularOpen`
opens it without that option. Ask `isRegular`, not
`Files.isRegularFile(file, NOFOLLOW_LINKS)`.

`PosixRegularOpen` links libc `open` and `close` the same way, once per
process. The open returns at once for a FIFO; a regular file is then opened as
a `FileChannel` through its descriptor entry, so the channel reads the file the
type check saw. The type is instead checked before and after a plain open,
which a FIFO swapped in between can block:

- when linking fails or the descriptor folder is missing;
- for a non-ASCII path where `sun.jnu.encoding` is not UTF-8, or one whose bytes
  are not valid UTF-8.

`PathCase` uses `fileNamesIgnoreCase` for the on-disk spelling of opened paths
and the case-blind match of stored ones; its `ignoreCase` is also the flag of
`RotatedSet.discover`, `MemberNames.of` and `LogDocument.openRotated`. The value
is true on macOS for its default case-insensitive volumes.

`OsTraits.description()` is the About line: `os.name`, `os.version` and
`os.arch`.

### Browser data folder

`PlatformSetup` calls `confineHome` and `placeBrowserData` on every system
before the Display exists.

| `FileConfinement` | Windows | macOS | Linux |
|---|---|---|---|
| `confineHome` | nothing | nothing | sets `user.home` to the settings directory outside per-user mode |
| `placeBrowserData` | as listed below the table | returns true | returns true |
| `embedsGuide` | true | true | per-user mode only |

`placeBrowserData` throws nothing: on a failure it calls `BrowserData.failed`,
where `PlatformSetup` logs one WARN, and returns false; Help > User Guide then
opens the guide outside the embedded browser. A delete of the folder's contents
calls `BrowserData.cleared`, where `PlatformSetup` logs one INFO line.

`WindowsFileConfinement`:

- Sets `org.eclipse.swt.browser.EdgeDataDir` to the WebView2 data folder
  `BrowserData.folder` creates. WebView2 writes the folder as the unelevated
  user, even under an elevated QLogg.
- Adds one inheritable full-access ALLOW entry for the user (`Accounts.user`,
  never the folder's owner), unless one already lets the user write.
- When it adds the entry, or a directory directly inside lacks a user write
  entry, first deletes the folder's contents without following links: Windows
  does not pass a new inheritable entry to existing children.
- Refuses a folder that is a symbolic link or a junction (`ReparsePoints`), and `PlatformSetup`
  one that leads through a link below the settings folder (`SafePaths.passesLink`):
  whoever can write a portable settings folder could name any folder of the user.
- Fails on a DENY write entry naming the user, before any delete. A DENY entry
  for a group (Everyone, Users) is not checked: Java cannot test the token's
  group membership.

### Runnable types

`RunnableTypes` lists the file name extensions a system runs, or follows to
another target, when asked to open the file with its default application.
`windows(name, pathext)` matches `RunnableTypes.WINDOWS` and each `.`-prefixed
`PATHEXT` entry, case-insensitively, after dropping trailing dots and spaces as
Windows does. `mac(name)` matches `RunnableTypes.MAC`: `.terminal`, `.command`
and `.tool` run in Terminal, `.jar` in Jar Launcher, and `.fileloc`, `.webloc`
and `.inetloc` open their target, none needing the execute bit. Both lists are
denylists: a program installed later can register another extension.

## Testing

`./mvnw -pl qlogg-core verify` runs the tests; none needs a display. The
strategy, the reference oracles and the platform skips are in
[TESTING.md](TESTING.md).

The test jar carries `testkit` for the other modules' tests and `qlogg-bench`:

| Class | Use |
|---|---|
| `SyntheticLog` | Deterministic log writer |
| `SyntheticRecords` | Deterministic records in each column format, optionally with escapes, quotes and line breaks inside values |
| `Poll.until` | Bounded poll for state another thread produces |
| `OnWorker` | Runs a body on a `qlogg-search-` virtual thread and returns its value or what it threw |
| `Renames.replace` | Atomic rename over a target, retried up to 5 s while Windows refuses it because the target is open |
| `TempTrees.delete` | Deletes a tree and retries until a bound, because Windows keeps a file a terminated child process had open delete-pending for a moment |
