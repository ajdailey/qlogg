# File access and text

`core.io` validates paths and reads files; `core.text` detects the encoding,
decodes lines and bounds text that reaches a logger or a user regex. Module
overview: [qlogg-core](../README.md).

## Path validation

Every path from outside the process goes through `SafePaths`. A log viewer
opens whatever readable file its user names, so a log path is canonicalized
and type-checked, not contained to a directory.

| Method | Rule |
|---|---|
| `logPath`, `logFile` | A log file; rules below |
| `logDirectory` | A folder to search: the form checks, made absolute and normalized, must be an existing directory, resolved to its real path |
| `settingsDirectory` | Absolute, normalized, created with POSIX `rwx------` where supported, resolved to its real path, must be a directory, then refused when another account owns or can write it (`FolderTrust.refusal`: POSIX owner not the user, an other write bit, or a group write bit unless the group is named `user.name`; Windows owner or a write-right allow entry outside the user and `AclTrust.profileAccounts`, on a default profile `SYSTEM` and `Administrators`), then refused with `ParentFolderException` when another account can rename or replace a folder or link above it ([parent folders](#settings-parent-folders)); skipped under a folder named to `acceptUntrusted` (the launcher's portable or `--settings` folder, or a folder with a refused parent) |
| `parentRefusal` | The parent check alone, for a settings folder that need not exist yet |
| `child` | A fixed name matching `[A-Za-z0-9._-]+`, resolved inside the directory |

`logPath` and `logFile`:

- The form checks reject an empty path, a NUL and, on Windows
  (`DeviceNames.opensDevice`), device forms (`\\.\`, `\\?\`, `CON`, `NUL`,
  `COM1`..., with an extension or spaces before it too).
- The path is made absolute and normalized. An existing path resolves to its
  real path and must be a regular file: a FIFO blocks the reader and a device
  never ends.
- A missing path needs an existing parent directory, so a log that appears
  later can be opened.
- The file of the `HeldLock` given, when one is, is rejected under any name.
- `logPath` returns the path as given (absolute, normalized, symbolic links
  kept) and the real path; `logFile` returns the real path.

`FolderLinks.reach` finds where a symbolic link in a listed folder leads,
through `LinkHops.follow`, which reads link entries only and stops at the first
name on another computer (`DeviceNames.onNetwork`) or naming a device. On
Windows a read of a UNC path sends the user's credentials to its host.

- Call `reach` directly before each read of a link's target, again when an
  earlier call checked it, and read the path it returns.
- `FolderSearch` lists a link to another computer `NETWORK_LINK`.
- A rotated set checks a member's link before each access, through
  `MemberLinks`, and leaves out a link to another computer unless it is the file
  the user opened ([Member links](rotated-sets.md#member-links)).
- In a folder that is itself on the network, a link that stays on the folder's
  own share or `/net` host is `LOCAL`, and one to another is `NETWORK`.
- A link target with a root but no drive (Windows, `\dir\x`) is on the link's
  own drive or share.

`HeldLock.of` names a lock file the process holds (the instance or session
lock), compared by real path and file key, so a hard link matches;
`HeldLock.both` joins two. A replace of the name leaves the lock on the old
file. It
reaches `logPath` through `DocumentServices.heldLock`, null when the process
holds no lock.

`FileByteSource.open` validates through `logPath` on every open and opens the
real path, and `ReopeningByteSource` validates with the same `HeldLock` on
every read; `path()` is the path as given and `realPath()` the file opened.

`PathCase` holds the platform's file name case rule. Where names ignore case,
`onDisk` replaces each name of a path with its directory entry's spelling, an
exact match first; a name with no entry keeps its spelling, and symbolic links
stay as given. It lists each directory of the path, so it runs on a worker.
`same` compares two path texts apart from case there. Elsewhere both are exact.

### Settings parent folders

`FolderTrust.ancestorRefusal` walks a settings folder's parents on the path as
given and on its real path: one name at a time from the root, reading
each entry's own attributes (`NOFOLLOW_LINKS`) and following each link (40 at
most), each folder checked as the parent of the next entry and each link by
its owner. It returns
the first refusal from the root. `SafePaths` does not walk a path again once
its parents passed. Link targets in `SettingsLinks.resolve` get no parent walk.

| System | Parent folder accepted | Link accepted |
|---|---|---|
| Linux, macOS (`PosixFolderTrust`) | Owner is `user.name` or uid 0, with no group or other write; group write when the group is named `user.name`; otherwise group or other write only with the sticky bit and the next entry owned by `user.name` or uid 0 | Owner is `user.name` or uid 0 |
| Windows (`WindowsFolderTrust`) | Owner and each applicable allow entry holding `DELETE_CHILD`, `WRITE_ACL` or `WRITE_OWNER` (`WindowsFolderTrust.RENAME`), and each holding `DELETE` on the next entry, name the user, an `AclTrust.profileAccounts` account or `NT SERVICE\TrustedInstaller`. `AclTrust.WRITE` would refuse every drive root, where Authenticated Users may create folders. Not yet run on a Windows host | Owner as for a parent folder |

A group named like the user is the per-user private group that Ubuntu and
other Linux systems create under a default umask of 002. `PosixFolderTrust`
trusts it by name, in `refusal` and in the walk, and does not check its
members; when `user.name` does not resolve, no group is trusted.

## Process lock

`ProcessLock.tryAcquire` takes an exclusive lock on a file, which the OS
releases at process death. It returns null when the lock is held, by another
process or this JVM. Reading the file or closing another channel on it leaves
the lock held.

| System | Call | Detail |
|---|---|---|
| Linux, macOS | `flock(2)` through `Flock` | `open` with `O_RDWR`, `O_CREAT`, `O_CLOEXEC`, `O_NOFOLLOW`, mode 0600; Linux arm64 has its own `O_NOFOLLOW` value (`FLOCK_LINUX_ARM64`). `java.lang.foreign` by reflection, linked once per process; the API is a preview in Java 21 |
| Windows | `FileChannel.tryLock` | Opened with `NOFOLLOW_LINKS`, which the JDK refuses for a link. A lock belongs to its handle; no `java.lang.foreign` class loads |

A symbolic link at the lock path throws `IOException` on every system, so a
planted link never makes the lock create or lock the file it names. On Linux
and macOS a path whose bytes are not valid in the path encoding also throws:
`flock` gets the path's text, which names another file.

A JDK that lacks a name, has a different signature or denies native access
fails the link, and `tryAcquire` throws `IOException`. Do not fall back to
`FileChannel.tryLock` on Linux or macOS: it takes a POSIX record lock, which
any closing channel drops and which does not conflict with `flock` on local
Linux, so two processes could both hold the file.

## Byte sources and buffers

| Class | Contract |
|---|---|
| `FileByteSource` | A `FileChannel` opened for reading; positional reads only, thread-safe |
| `ReopeningByteSource` | Holds no file between reads ([Keep file closed](documents.md#keep-file-closed)). `size()` reads the attributes of the real path |
| `MemoryByteSource` | A byte array in the heap, for pasted text. `path()` is null; the size never changes |
| `BlockCache` | LRU of fixed-size blocks for random reads, keyed by source and block number |
| `ReadBuffers` | Pool of little-endian direct buffers for sequential scans, reused while operations run |

A read after `close` throws `ClosedChannelException` on every `ByteSource`.

- `FileByteSource.identity()` holds the file key (null on Windows), creation
  and modified times, size, the CRC32C of the first 4 KiB and the real path
  opened. On Windows the JDK opens the file with delete sharing, so a writer
  can rename, truncate or delete it while it is open.
- `BlockCache.fromBudget` creates the process's cache: 64 KiB blocks, the
  smaller of the `BLOCK_CACHE` share and 64 MiB, charged for the life of the
  process. A miss loads into an evicted block's array, so a full cache
  allocates nothing. Bytes are copied out under the lock, which is never held
  during I/O. A block read short at end of file is read again when a request
  reaches past it. A document's close calls `invalidate(source)`.
- `ReadBuffers` charges its first two buffers to `IO_BUFFERS` without the
  limit check; past the share, `tryAcquire` returns null and `acquire` waits.
  `trim` drops free buffers past the first two and releases their
  reservation. An `Indexer` trims when an operation ends (unless created to
  keep its pool); `SearchEngine` trims when a search ends with the share
  short of a full pool, and before it refuses a long line's buffer.

Nothing is memory mapped: Java 21 releases a mapping only through garbage
collection, and on Windows a live mapping blocks the writer's truncation.

## Atomic writes

`AtomicFiles` puts the content in a temporary file in the target's
directory (POSIX `rw-------`), then moves it over the target with
`ATOMIC_MOVE`. On failure the target is unchanged and the temporary file is
deleted. Nothing goes to `java.io.tmpdir`.

| Method | A target that is a symbolic link |
|---|---|
| `writeReplacingLink`, `writeOwnerOnly` | The link is replaced; the file it names is unchanged |
| `writeUserFile` | The link, dangling or not, stays; the file it names is replaced |

Where POSIX permissions do not exist (Windows), a move that throws a
`FileSystemException` is tried up to 10 times, 25 ms apart: a target another
process holds open without delete sharing refuses the move for that moment.
Any other `IOException` throws at once. `AtomicFiles.deleteIfExists` retries a
delete the same way.

- `writeReplacingLink(Path, InputStream)` streams the content through a 64 KiB buffer.
- `writeOwnerOnly`, for a secret, where there are ACLs but no POSIX
  permissions (Windows), creates the temporary file in a new `.qlogg-`
  directory beside the target whose ACL is first set to one inheritable entry
  for the current user. The file has that entry from creation, so no other
  account opens it before the content is written. Its ACL is then set to the
  entry explicitly and its owner to the user, which an elevated process does
  not get by default; the move keeps both, and the directory is deleted. The
  user's name is qualified with `USERDOMAIN` first (`Accounts.user`); the
  owner is the fallback when no name resolves.

`writeReplacingLink` and `writeOwnerOnly` are for QLogg's own files. `writeUserFile` writes
a file the user names (Save Selection, Save Filtered Results, filter and
highlighter exports) and keeps its group and mode:

| Target | Write |
|---|---|
| New | Temporary file with the default mode (umask), forced, then moved |
| Existing | Temporary file owner-only while written, then given the target's group and POSIX permissions (Windows: hidden and system attributes), forced, then moved |
| Not writable | `AccessDeniedException`; nothing written |
| More than one hard link, another owner, a group the temporary file cannot take, a directory that is not writable, or a move still refused after its tries | Written in place: truncate, write, force. A failure partway leaves the target partly written |

`PropertiesFiles.read` reads every properties file QLogg loads, its own and
imported ones: at most a given size, one leading UTF-8 BOM dropped, then UTF-8,
or ISO-8859-1 when the bytes hold a malformed UTF-8 sequence. QLogg writes
ASCII with Unicode escapes, which reads the same either way.

## Encoding detection

`EncodingDetector.detect` reads the first 64 KiB and applies the first rule
that matches:

| Rule | Result |
|---|---|
| BOM `EF BB BF`, `FF FE 00 00`, `00 00 FE FF`, `FF FE`, `FE FF`, checked in that order | UTF-8, UTF-32LE, UTF-32BE, UTF-16LE, UTF-16BE; the first line starts after the BOM. A UTF-16LE file whose first char is U+0000 reads as UTF-32LE |
| At least 30% zero bytes at odd offsets and under 5% at even ones (or the reverse) | UTF-16LE (or UTF-16BE) |
| Valid UTF-8; a sequence cut off by the end of the sample counts as valid | UTF-8 |
| None | The fallback charset the caller passes |

`EncodingDetector.forced` applies a charset the user chose and skips that
charset's own BOM. A BOM-sensing `UTF-16` or `UTF-32` follows the BOM's byte
order; for a forced UTF-16 charset only the 2-byte BOMs count.

`TextEncoding` derives the LF unit width (1, 2 for UTF-16, 4 for UTF-32) from
the charset and reads `UTF-16` and `UTF-32` as big-endian. It replaces any
charset named `windows-1252` with `Windows1252`, as `Charsets.forName` and
`Charsets.available`, the only charset lookups, do for that name and each of
its aliases. `Windows1252` decodes the five bytes the JDK leaves undefined
(0x81, 0x8D, 0x8F, 0x90, 0x9D) as the C1 code point of the same value, as the
WHATWG Encoding Standard does, and encodes them back, so every byte decodes to
one char and search patterns encode to the file's bytes.

## Line decoding

`LineDecoder` (one per thread) decodes a line's bytes with malformed and
unmappable input replaced by U+FFFD and drops one trailing CR unit; a lone CR elsewhere stays.
`AnsiCodes` removes ANSI SGR sequences from decoded text.

## Bounded text

`LogText.oneLine` reduces a value that did not originate in QLogg's code (a
path, a pattern, an exception message) to one line before it reaches a logger.
C0 controls, DEL, NEL, U+2028 and U+2029 become `_`, and the result is cut at
1,024 chars. `LogText.message` gives a failure's message on one line, or its
simple class name when the message is null or blank; a failure notice uses it,
so a failure without a message never shows as `null`.
`config/findsecbugs-taint.txt` registers both with find-sec-bugs as removing CR
and LF.

`BoundedChars` is the `CharSequence` a user regex runs over outside a search.
`charAt` throws `BoundedChars.LimitReached` past the limit given to `reset`,
and `used()` counts the reads. `lineLimit(line)` is `8 * length + 65,536`.
Built with a `CancellationToken`, it checks the token every 4,096 reads. A
backtracking pattern ends at the bound instead of stalling the reading thread.

- `find(matcher, line)` runs `find` at the line limit and returns false when
  the limit is reached or the regex stack overflows; an overload returns a
  given `unfinished` value instead. `FoldRules`, `FoldClassifier`, `Triggers`,
  `UserParser` and the app's `HighlightSelector` use it.
- `Highlighter` and `LogTokens` call `reset` with a per-line budget shared by
  their rules; `CommentTemplate` calls it to report a failure message.

## Path at the caret

`PathAtCaret.find` returns the path at a caret in a line's text, with an
optional line and column, and marks a URL; nothing is read from disk.

- A caret between a pair of `"`, `'` or `` ` ``, counted in pairs from the
  line start, takes everything between them.
- Otherwise the run of chars around the caret, or ending at it, stops at
  whitespace, quotes and `< > | ( ) [ ] { } , ; = * ?`; trailing `.` and `:`
  are dropped. A Java frame `(Foo.java:42)` gives `Foo.java`, a file name the
  caller resolves beside the log.
- A trailing `:line` or `:line:column`, from 1, is split off. A single letter
  and a colon is a drive, so `C:\a.txt` keeps its drive; a number past `int`
  stays in the path.
- A run starting with a scheme of two or more chars and `://`, or with
  `mailto:`, `data:`, `javascript:`, `tel:` or `urn:`, is a URL.
