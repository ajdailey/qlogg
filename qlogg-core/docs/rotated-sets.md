# Rotated sets

`core.rotate` reads a log and its rotated files as one byte stream with one
line index. Module overview: [qlogg-core](../README.md).

## Discovery

`RotatedSet.discover(given, held, fallback, forced, ignoreCase)` lists the
directory of `given` once, not recursively, stats each matching file and reads
the first 64 KiB of each member. It blocks; call it on a worker.
`RotatedSet.rescan(links, ..., keep)` lists an open set's series again,
keeping its `MemberLinks` ([Member links](#member-links)) and its encoding, so
a newer file in another line feed width is left out rather than changing the
set.

`MemberNames` matches names. The base is `given` with its compression
extension and rotation token removed; a token is `\d+([._-]\d+)*`.

| Scheme | Example | Matched as |
|---|---|---|
| Suffix | `app.log.1`, `app.log-20261125`, `app.log.2026-11-25_13` | base + `.`, `_` or `-` + token |
| Before the extension | `app.1.log`, `app-2026-11-25.log`, `app.2026-11-25.0.log` | stem + separator + token + extension |
| Compressed | `app.log.2.gz`, `app.1.log.zip` | either form plus `.gz`, `.bz2`, `.xz`, `.zst`, `.zip` or `.Z` |

`app.log.bak`, `app.logger`, `app2.log` and `app.log.1.tmp` are not members.
Names compare without regard to case when `ignoreCase` is true, as
`OsTraits.fileNamesIgnoreCase` answers on Windows and macOS. A token at the end
is removed before one in front of the extension, so `my-app-1.0.log` opened
alone has the base `my-app.log`.

Members are regular files that pass `SafePaths.logPath`; a file that vanishes
during the listing is skipped. A link to another computer is left out
([Member links](#member-links)). The base file need not exist: with only dated
files, the newest is last.

- Order: the base file last; the others by modification time, oldest first;
  equal times by token compared as numbers, higher first.
- Encoding: the forced charset, or the detection of the newest member that has
  bytes. The set's encoding has byte order mark length 0; each `Member` keeps
  the set's charset with its own mark length. A member whose bytes are not
  valid in the set's charset decodes to U+FFFD.

| `LeftOut.Reason` | Files |
|---|---|
| `COMPRESSED` | Every compressed member |
| `OVER_CAP` | Members older than the newest `MAX_MEMBERS` (100) |
| `ENCODING` | A member with bytes whose line feed differs in width or byte order from the set's (UTF-16 against a one-byte charset, UTF-16LE against BE). An empty member is kept |

## Member links

`MemberLinks` checks a member's link before each access by name, for the life
of the set. One instance, made from the path the user opened, serves the set.

- `local(file)` returns the path to use: the file itself, or where its link
  leads. It throws for a link to another computer or a device
  ([Path validation](files-and-text.md#path-validation)). It reads one
  directory entry for a file in the set's folder that is no link.
- Call `local` directly before the access and use the path it returns. `open`
  and `openReopening` do both; a source from `openReopening` checks again
  before each read.
- The file the user opened (`given`) may lead anywhere, as a log opened alone.
  This goes by name: a member renamed from it is checked under its new name.
  `SetFiles.given` hands the path to a reopen of the set.
- A refused member counts as one that cannot be read: a check reports
  `MISSING`, a read throws `FileChangedException`, and the next listing leaves
  it out ([Follow and roll-over](#follow-and-roll-over)).

## Member identity

`MemberIdentity.read(file, indexedBytes)` records a member;
`find(candidates, links)` returns `FOUND` with the one file that matches, `NONE`, or
`AMBIGUOUS`.

- With a file key (Linux, macOS), a candidate with the same key matches.
- Without one (Windows), a candidate matches when it holds at least
  `indexedBytes` and the CRC32C of the first and last 4 KiB of that region are
  equal. Growth past the region keeps the match. Creation time only picks
  between several matches: NTFS tunneling gives a file created under a
  just-renamed name the old creation time.
- An empty region matches every file, so an empty member is `AMBIGUOUS`
  whenever another member exists.
- `byContent()` drops the file key, so `find` compares digests: a copy of the
  member matches, and the member itself only while it holds the indexed
  bytes.
- `FileCheck` records the digests after each indexing pass, so they extend
  with the member; when a record keeps the previous digests is in
  [Watching](documents.md#watching). Right after a rename, the digests of a
  member whose files all start with the same line (a CSV header, a banner) can
  cover that line alone and match the new file as well; `RollOver` settles
  that case.

## RotatedBytes

`RotatedBytes.open(base, encoding, parts)` concatenates member sources, oldest
first, into one `ByteSource`, and owns them from then on.

- Every member's byte order mark is left out, so the stream has none.
- A member before the last that does not end with LF is followed by one LF in
  the set's encoding. The last member never is, so its partial last line stays
  partial.
- A member before the last keeps the length it had at `open`, cut to whole code
  units (`memberEnd`). A read inside a member that has since shrunk throws
  `FileChangedException`. The last member grows with its file; `size()` follows
  it.
- `read` stops at each member boundary and before an added LF; `path()` is the
  base and `identity()` the last member's.
- `member(i)` is member i in its own offsets, cut at `memberEnd(i)`. Index a
  member through it so its index ends where the stream stops taking its bytes.

## RotatedIndex

`RotatedIndex.of(bytes, snapshots)` is an immutable `LineIndex` over the
stream, built from one member snapshot per member from member 0. Each snapshot
indexes `member(i)` with the member's byte order mark length. Every snapshot
but the last must reach `memberEnd`, or `of` throws
`IllegalArgumentException`; so line numbers below the last given member never
change while it grows.

- Lookups binary-search the members, then look up the member's snapshot and
  add the member's line and byte base. A sparse member's lookups read its
  file.
- `lastLineComplete` is true when the last given member is complete and not
  the last member, otherwise that member's value.
- `maxLineBytes` is the largest member's; `generation` is the sum of the
  members' generations.
- `memberOf(line)` and `memberLine(line)` give a line's member and its line
  in that member.

## Rotated documents

`LogDocument.openRotated(path, forcedCharset, services, detectTimeFormat,
keepClosed, ignoreCase)` opens the set `path` belongs to through
`RotatedContent`. The caller passes the case rule (`OsTraits` on the caller's
side); the document shows the base name and `path()` is the base path, which
need not exist.

- Each member is a `SetMember`: a `FileByteSource`, or a `ReopeningByteSource`
  with `keepClosed`, under the member's current name, and its own
  `GrowableLineIndex` with its own byte order mark. A member before the last
  shows the size it had when it stopped being last.
- `SetBytes` is the one `ByteSource` the document hands out. It holds the
  members and the `RotatedBytes` over them and replaces both when members join;
  a join changes no byte the published index covers.
- Indexing runs member by member, oldest first, as one operation toward the
  listener. The published `RotatedIndex` holds the completed members and the
  growing prefix of the current one. `stopIndexing` leaves later members
  unindexed.
- The timestamp format is detected from the newest member with bytes.
- `files()` returns a `SetFiles`: the path the set was opened by, the loaded
  members in stream order, each with its current name, size and modification
  time from the last listing, and its head digest at open, then the left-out
  files. It reads no file.
- `memberBases(closing)` counts the lines of every member but the last as the
  index will, an added LF included, and returns each member's first line. It
  reads those members, so an owner can place line-numbered state before
  indexing reaches them; `RollOver` counts lines the same way (`LineCounter`).

### Follow and roll-over

`SetFollow` runs one `FileMonitor` watch on the base path with a name
predicate for the series. Each check classifies the last member, and the member
before it once that one is indexed, with `FileCheck`. It lists the series again
(`RotatedSet.rescan`) when either reports anything but growth of the last
member, when a member's `ReopeningByteSource` read another file, when the
directory's modification time moved, while newer files wait to join, and every
10th check. `RollOver` matches the loaded members to the listing by
`MemberIdentity`, by name where a member has no digests yet or its digests
match several files.

| Case | Action | Line numbers |
|---|---|---|
| In place | Renamed members re-pointed; newer files join once one has bytes (`APPENDED`) | Kept |
| Last member short | The file holding its indexed bytes takes its place; the short file joins | Kept |
| Last member repeated (no file keys) | The longer matching file takes its place; the file at the name joins | Kept |
| Copy in progress | The copy is ignored until its size holds for two rescans | - |
| Last member gone | `MISSING` once; the content stays readable and the checks go on | Kept |
| Anything else | `ROLLED` once, with `lineMap()`; the checks stop until the owner's reopen fails | Mapped |

- In place: every member keeps its rank, members before the last keep their
  size, and the last holds at least its indexed bytes. Until a newer file has
  bytes, growth of the renamed last member is an append.
- Last member short: the file at its name holds fewer than its indexed bytes
  and another unmatched file holds them. This is a copy-truncate, or a rename
  where the new file at the name matched the same digests.
- Last member repeated: without file keys, the file at the last member's name
  holds exactly its indexed bytes and another unmatched file matches and holds
  more, as after a rename where the new file repeats the indexed bytes. When
  both hold only the indexed bytes, content cannot tell them apart and the
  member stays at the file found.
- Copy in progress: an unmatched file listed before the last member whose
  bytes are the start of the last member's, while the last member has not
  truncated.
- Anything else covers a member gone, refused by `MemberLinks`, compressed or
  past the cap, a member before the last grown or shrunk, the order changed,
  and the last member rewritten.

`MISSING` and `ROLLED` wait until two rescans in a row agree: a listing taken
while a writer renames the series can miss a member.

A re-pointed member keeps its handle when it holds the renamed file open
(`FileByteSource` with a file key). Otherwise it opens the new name, verified by
file key or by `byContent` digests, and records the digests again, so a
`ReopeningByteSource` reads the renamed file.

### LineMap

`LineMap` lists each old member with its old line base, its line count and its
new line base, or `DROPPED`. `map(line)` translates one old line number;
`dropped()` lists the members that left. New line bases count the lines of the
listing's order: a loaded member's index where it covers the file, the file
itself for the rest, a last line without LF included.
