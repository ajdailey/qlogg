# QLogg User Guide

QLogg shows large and growing log files without loading them into memory. It
has no telemetry or account, never checks for updates on its own, and needs no
network to run; a second launch passes its files to the running instance over
a loopback connection. On macOS, `Ctrl` in this guide is
`Cmd` and `Alt` is `Option`; Help > Keyboard Shortcuts lists every key for your
platform and Tools > Preferences, Shortcuts changes them. Menus on Linux show
modifiers in GTK's order, `Shift+Ctrl+T` for `Ctrl+Shift+T`.

- [Installing](#installing)
- [Opening files](#opening-files)
- [The main window](#the-main-window)
- [Moving around](#moving-around)
- [Search and the filtered view](#search-and-the-filtered-view)
- [Marks and quick find](#marks-and-quick-find)
- [Highlighters and color labels](#highlighters-and-color-labels)
- [Following a growing file](#following-a-growing-file)
- [Timestamps](#timestamps)
- [Folding multi-line entries](#folding-multi-line-entries)
- [Selecting, copying and saving](#selecting-copying-and-saving)
- [View options](#view-options)
- [Scratchpad](#scratchpad)
- [Sessions, recent files and favorites](#sessions-recent-files-and-favorites)
- [Windows and the running instance](#windows-and-the-running-instance)
- [Menus](#menus)
- [Preferences](#preferences)
- [Help menu and logs](#help-menu-and-logs)
- [Command line](#command-line)
- [Known issues](#known-issues)

## Installing

| System | Download | Result |
|---|---|---|
| Windows | `qlogg-<version>-windows-<arch>-setup.exe` | Setup asks for all users (Program Files; Windows then asks for administrator approval), for you only (your profile), or portable (a folder you choose, with the settings kept in it). The first two add a Start menu shortcut, QLogg under Open With for `.log` and `.txt` files, an Installed apps entry, Open in QLogg on the right-click menu of every file unless you clear it on the components page, and a desktop shortcut when you tick it on the last page; a portable copy registers nothing, and deleting its folder removes it. Run QLogg on the last page starts QLogg without administrator rights |
| Debian, Ubuntu | `qlogg-<version>-linux-<arch>.deb` | `sudo apt install ./<file>.deb`: `qlogg` on the path, QLogg in the applications menu and under Open With for text files |
| Fedora, RHEL | `qlogg-<version>-linux-<arch>.rpm` | `sudo dnf install ./<file>.rpm`, the same |
| Windows, Linux, no install | `qlogg-<version>-windows-<arch>-portable.zip`, `qlogg-<version>-linux-<arch>-portable.tar.gz` | Extract it and run `qlogg.exe` or `bin/qlogg`. The folder holds `portable.txt`, so QLogg keeps its settings, logs and cache there; extracting a newer version over it keeps the settings. On Windows, `register-associations.cmd` in the folder adds Open With and Open in QLogg for your account, and `register-associations /u` removes them |
| macOS | `qlogg-<version>-macos-<arch>.dmg` | Open it and drag QLogg onto the Applications folder beside it; settings are per user. Delete QLogg from Applications to remove it. For `qlogg` on the command line: `sudo ln -s /Applications/QLogg.app/Contents/Resources/bin/qlogg /usr/local/bin/qlogg` |
| macOS, no install | `qlogg-<version>-macos-<arch>.zip` | Extract it and run `QLogg.app`; settings are per user |

On Debian, Ubuntu, Fedora and RHEL, QLogg also installs from a signed
package repository, which the system's updates then keep current. On macOS,
`brew install --cask ajdailey/tap/qlogg` installs QLogg from Homebrew, puts
`qlogg` on the path and upgrades with `brew upgrade` once `brew trust
ajdailey/tap` has trusted the tap; `qlogg@beta` adds the release
candidates. The commands are under Installing in the README, and setup's
command-line switches and exit codes in `docs/installing.md`, at
`github.com/ajdailey/qlogg`.

Running a newer setup or package upgrades QLogg in place. On Windows, setup
and the uninstaller ask you to close QLogg when it is running from the install
folder: close every QLogg window and click Retry, or click Cancel to leave
QLogg as it is. They ask the same, naming the file, when another program has a
file in the install folder open. Installed apps lists an install for all users
as QLogg and one for you only as QLogg (current user); each uninstalls only
itself. Uninstalling keeps your settings, and an upgrade of a portable copy keeps the settings in its
folder. Installing QLogg does not set it as the default program for any file
type. Where `.log` files have no default program chosen, Windows asks which
app to open them with the next time you open one.

Setup refuses a folder QLogg cannot start from, one whose path holds
characters outside the Windows code page (see [Known issues](#known-issues)):
Next on the folder page shows the reason. For you only, that includes the
default folder under a profile with a Japanese name on an English system.
Install for all users, into Program Files, or choose a folder without those
characters.

Open in QLogg opens the file in the running QLogg. With several files
selected, each opens in its own tab of one window. On Windows 11 it is under
Show more options.

![Windows setup: installation type](images/guide/installer-type.png)

![Windows setup: components page with Add to Explorer right-click menu](images/guide/installer-components.png)

![Windows setup: install folder](images/guide/installer-folder.png)

![Windows setup: last page with Run QLogg and the desktop shortcut box](images/guide/installer-finish.png)

## Opening files

Open files with File > Open (`Ctrl+O`), by dropping them on the window, from
File > Recent Files or File > Favorites, or on the command line. Each file
opens in its own tab; a file already open shows its tab. On macOS and Windows a
name typed in another case, such as `APP.LOG` for `app.log`, opens under its
name on disk. A drop always copies, so the source never moves or
deletes the file; folders in a drop are not opened, and a notice says so. The
first lines show at once while indexing continues in the background; `Esc` or
the Stop button stops it. File > Open from Clipboard (`Ctrl+V` in a log view)
opens the clipboard's text, up to 16 MiB, held in memory only. A file that
does not open is reported as `Cannot open <name>: <reason>`, such as
`permission denied`, `its folder does not exist` or, on Windows, `the path
names a Windows device` for a name such as `CON` or `nul.txt`.

Reload (`F5`) reopens the shown file and keeps its marks, mark comments and
color labels.
QLogg detects the encoding from the byte order mark and the content. A file
with no byte order mark that is neither UTF-16 nor valid UTF-8 opens in the
default encoding
from Tools > Preferences, File: windows-1252 unless changed, which shows bytes
0x80 to 0x9F as characters such as curly quotes and the euro sign. The
Encoding menu forces another encoding, and the choice is remembered for the
file.

File > Open in Editor opens the shown file in the application the system uses
for plain text (`.txt` files). When no application is set for plain text, the
file opens in the application set for its own type, unless the system would
run it instead: on Windows a program type such as `.exe`, `.jar` or `.py`, or
an extension in `PATHEXT`; on macOS a type such as `.command`, `.terminal` or
`.jar`, or a file with the execute bit; on Linux a file with the execute bit.
Such a file is refused with a notice. The list of program types cannot name a
type that a program installed later registers to run.

File > Open Path at Caret, also in the log view's context menu, opens the file
whose path is at the caret, such as `logs/app.log` or `C:\work\notes.txt`, in a
tab, and goes to a trailing `:line`; a column after it is ignored. A relative
path is read from the folder of the shown file; text from the clipboard takes
absolute paths only. A Java stack frame such as `(Foo.java:42)` opens
`Foo.java` only when it is beside the log. A path with spaces needs quotes
around it; otherwise the path ends at a space, a quote or one of
`< > | ( ) [ ] { } , ; = * ?`, and a period or colon ending it is dropped. A
file already open shows its tab. A URL is never opened, and a path naming no
file shows a notice in the status bar.

## The main window

![Main window with search results, marks and the overview bar](images/guide/main.png)

- The top row holds Open, Reload and Follow, the file's path (its menu copies
  the path or opens the containing folder), Stop, and the file's size,
  encoding, position and the time of the current line
  ([Timestamps](#timestamps)). The size's tooltip shows when the file last
  changed.
- A tab row appears while a file is open. A tab's menu closes tabs, copies the
  path, opens the folder, renames the tab or moves it to a new window; a middle
  click closes it. File > Close Multiple Tabs closes the tabs around the shown
  one. Closing the shown tab shows the next tab, else the previous one;
  Tools > Preferences, General can show the last used tab instead, which falls
  back to the next tab when no other tab was shown since opening. Closing the
  last tab leaves an empty window, unless Close the window with its last tab
  is on in Tools > Preferences, General; in the last window that quits QLogg.
  File > Close All (`Ctrl+Shift+W`) closes every tab. Window > Opened Files
  and Switch to File (`Ctrl+Shift+O`) list the tabs.
- The buttons at the right end of the tab row open files (+), list every tab
  (the arrow, with the number of tabs the row cannot show) and close the
  current tab (x). The list marks the current tab and shows each tab's dot;
  choosing a tab shows it. The mouse wheel over the tab row shows the previous
  or next tab, one per notch, and stops at the first and last tab. The result
  tabs have the same list button.
- A tab that is not shown gets a dot when its file grows: green for new lines,
  orange when the tab's search, with Auto-refresh on, found new matches,
  purple when a highlighter trigger stopped follow. A reload or truncation
  counts as new lines. Showing the tab clears the dot.
- The overview bar beside the main view marks matches and marks across the
  whole file; a click goes there.
- Below the splitter: the search row, the result tabs and the filtered view.
  `+` and `-` resize the main view; View > Filtered View > Save Splitter
  Position keeps the split. The filtered view keeps at least three rows while
  the window has room for them.
- The status bar shows indexing, follow, compressed files a [rotated
  set](#rotated-files) leaves out, and notices. A warning marker appears
  when QLogg logs a warning; a click opens Help > Show Log.
- Dialogs and tool windows open inside the screen's work area, clear of the
  taskbar or Dock. Tool windows and the Highlighters, Filters and Edit Search
  History dialogs reopen at their last size.

![The tab list open over a row of fourteen tabs](images/guide/tab-list.png)

## Moving around

| Keys | Action |
|---|---|
| Arrows, `j`, `k`, `h`, `l` | Move the current line, scroll sideways |
| `Page Up`, `Page Down` | Move one page |
| `Ctrl+Up`, `Ctrl+Down` | Scroll without moving the current line |
| `Ctrl+Home`, `Ctrl+End`, `G` | First line, last line |
| `Home`, `0`, `^`, `$`, `End` | Line start, line end, right edge of the text |
| `Ctrl+L` | Go to a line |
| `Ctrl+Shift+L` | Go to a time |
| `Alt+Left`, `Alt+Right` (macOS: `Ctrl+Cmd+Left`, `Ctrl+Cmd+Right`) | Go back to the line before a jump, and forward again |
| `Ctrl+PageDown`, `Ctrl+PageUp` | Next and previous tab |
| `Space` | Switch between the main and the filtered view |
| `F6`, `Shift+F6` | Move the keyboard focus to the next or previous region: main view, filtered view, tab row, result tabs, search field. On a tab row the arrow keys select a tab and keep the focus there, and `Shift+F10` opens its menu; clicking another tab focuses its log view |
| `Ctrl`+wheel, `Ctrl+=`, `Ctrl+-`, `Ctrl+0` | Zoom in, out, back to the Preferences size |
| `Alt`+wheel, `Shift`+wheel | Scroll sideways, scroll by pages |
| `Ctrl+Shift+P` | Command palette |
| `Shift+F10`, the Menu key | The context menu: in the log view below the current line, on a tab row for the selected tab. On Linux with GTK 4 only `Shift+F10`; macOS has no such key |
| `F11` (macOS: `Ctrl+Cmd+F`) | Full screen |
| `Cmd+M` (macOS) | Minimize the window in front, a tool window included |

Two-stroke keys start with `Ctrl+E`, such as `Ctrl+E Ctrl+T` for line numbers.
The status bar shows `Ctrl+E -` until the second key, which goes to the
sequence even when a menu uses it: `Ctrl+E Ctrl+,` goes to the previous mark
and does not open Preferences. `Esc`, a key with no sequence, moving the focus
out of the log view or 5 seconds without a key cancels it.

Go > Go Back and Go Forward walk each tab's last 100 jumps: Go to Line, a
`+line:N`, Go to Time, Go to Top and Bottom, Find Next and Previous, the next or
previous mark, a Marks List row, a quick find match, and a click or `Enter` on
a filtered-view row. Scrolling and moving the current line are not jumps. A
reload keeps the jumps; a shorter file moves those past its end to its last
line. Go Back and Go Forward are gray when there is no jump in that direction.

View > Command Palette lists every menu command with its group (the menu
path) and keys, Window > Minimize and Zoom included on every platform. Type
letters of the command's name in order, such as `gtl` for Go to Line. The first
row is selected and the arrow keys move the selection; `Enter` or a double
click runs the command. Commands that cannot run now are gray, do not run, and
list below the commands that can run with an equally good match.

![Command palette filtered by gtl](images/guide/palette.png)

## Search and the filtered view

Type a pattern in the search row and press `Enter`. Matching lines appear in
the filtered view below the main view; a click there goes to the line in the
main view. `n` and `N` (`F3`, `Shift+F3`; on macOS also `Cmd+G`,
`Cmd+Shift+G`) go to the next and previous match.

The icon toggles beside the field; the keys work in a log view:

| Toggle | Key | Effect |
|---|---|---|
| Match case | `4` | Case-sensitive search |
| Regular expression | `5` | Java regular expression, else plain text |
| Whole word | | The match must be a whole word |
| Inverse | `6` | Lines that do not match |
| Combine | `7` | Expressions such as `"error" and not "retry"` |
| In selection | | Only the selected lines |
| Auto-refresh | `8` | Search lines appended to a growing file |
| Keep results | `9` | The next search adds a result tab instead of replacing the results |
| Range | | Every line from a line matching the pattern through the next line matching the range end |

With Combine on, a search text containing a double quote is an expression:
terms in double quotes (`\"` is a quote inside a term), joined by the operators
below and grouped with parentheses. Operator words are case-insensitive;
operators of equal precedence apply left to right. A text without a double
quote is one term.

| Operator | A line matches when | Precedence |
|---|---|---|
| `not`, `!` | The operand does not match | 1, first |
| `and`, `&` | Both operands match | 2 |
| `nand` | Not both match | 2 |
| `xor` | Exactly one matches | 3 |
| `xnor` | Both or neither match | 3 |
| `or`, `\|` | Either matches | 4 |
| `nor` | Neither matches | 4 |

### Limits, views and filters

- Search > Search Limits > Set Search Start and Set Search End limit every
  search to the lines between; Clear Search Limits removes the limit.
- The filtered view lists matches, marks or both (`1`, `2`, `3`; `v` and `V`
  cycle).
- The history drop-down recalls earlier patterns. Tools > Predefined Filters
  stores named patterns, with import and export; a click on a filter's Regex
  box, or `Space` on the selected filter, switches it between regex and
  literal text.
- `Shift+A`, `Shift+E` and `Shift+R` add the selected text to the search,
  exclude it, or replace the search with it.
- Search > Clear Results, or the close button on the Results tab, stops the
  shown tab's search and empties its results; kept result tabs stay. A kept
  result tab's close button removes that tab.
- A result tab's context menu holds Close, Close Others and Close All, which
  act as the tabs' close buttons do, Keep Results, and Filter to Tab for that
  tab's results.
- Each search that runs, including selected log text added with `Shift+A`,
  `Shift+E` or `Shift+R`, is saved to the search history in `qlogg.conf`.
  Search > Clear Search History removes the history.

### Context lines

The two number fields after the pattern set the context lines: the filtered
view lists that many lines above and below each result, on a shaded
background, with a rule above each group.

- Counts, `n` and `N`, the overview bar and the bullets in the margin use the
  results only.
- A kept result tab keeps the counts its search ran with; a changed count
  applies to the next search.
- The context lines after the last result fill in as the file grows, with or
  without Auto-refresh.

### Range search

With Range on, a field for the end pattern appears beside the pattern. The
results are every line from a line matching the pattern through the next line
matching the end, both lines included.

- A range still open at the end of the file runs to the end and, with
  Auto-refresh, extends as the file grows.
- Inverse lists the lines outside the ranges.
- The search start, end and In selection limits apply as for any search.
- Search > Select Range Around Line (`Ctrl+R` in a log view) selects the
  range around the current line of the main view: the nearest line at or
  above it that matches the pattern, through the next line matching the end,
  or the last line when none does.

### Filter tabs

Search > Filter to Tab opens the shown results as a tab of their own, right of
the tab they came from, after that tab's other filter tabs. The search must
have run to its end. The tab is named after the file and the search, such as
`app.log: ERROR`; its tooltip lists the searches from the file down, and the
status bar shows its row count.

- A filter tab lists the lines the search found, with their line numbers in
  the file. It grows as the file grows, whatever the Auto-refresh setting. A
  search stopped by the result or memory limit, or limited to end before the
  end of the file, does not grow, and the tooltip says so.
- A search in a filter tab searches its lines only. Filter to Tab there makes
  a filter tab of a filter tab; each searches the one it came from.
- In column view on a multi-line format, a search in a filter tab tests the
  records holding its lines, so a tab made from a text-view search of
  continuation lines finds their records.
- Marks are the file's: a mark set in a filter tab marks that line in every
  tab of the file. Next and previous mark, the filtered view's Marks mode and
  the Marks list show the marks among the tab's lines.
- Go > Locate Source Line (`Shift+L` in a log view, or `Ctrl+E Ctrl+L`) shows
  the current line in the tab the filter tab came from, raising its window if
  it is in another one. Go Back returns to where that tab was.
- Go to Time goes to the last line of the tab at or before the time. Folding
  is off in a filter tab.
- Closing the file's tab closes its filter tabs. Closing a filter tab keeps
  the filter tabs made from it; they search the tab it came from instead.
- Reload, and a file that is truncated, replaced or rolled over, rebuild every
  filter tab from its search, with one notice.

### Searching all open files

Search > Search All Open Files (`Ctrl+Shift+S`) runs the search in every tab;
each tab's filtered view gets the results for its file. It ignores In
selection; each tab's search start and end lines apply. The Search in Open
Files window lists each file with its match count and state under a summary;
choosing a row shows that tab, and Stop stops every file's search.

### Searching a folder

Search > Search in Folder (`Ctrl+Shift+F`, `Cmd+Shift+F` on macOS, or
`Ctrl+E Ctrl+D`) searches the files of a folder without opening a tab for
each. It opens with the last search of this run. Before the first one, it
takes the folder, file names, Include subfolders and Exclude of the last folder
search, kept between runs of QLogg, and the shown tab's search text and
toggles; with no folder kept, the shown file's folder.
File names takes globs separated by `;`; the default `*.log*` matches a log
and its rotated copies. Exclude takes globs the same way and leaves out the
files they match, such as `*.gz` for compressed rotations. Include subfolders
searches the folders below it; links to folders are not followed. The busy
cursor shows on the main window and the Search in Folder window while the
search runs.

The upper table lists each file with its matches; selecting a file lists its
matching lines below, with a control character shown as its code, such as
`<1B>` for ESC. Double-click a line, or press Enter, to open the file at
that line, or to go there in the tab that already shows it; a line of a file
in an open rotated set goes to that line in the set's tab, once the set has
loaded that far. Compressed or
binary files show Not text, and files that cannot be read show why, such as
Access denied for a folder or file your account cannot read. When
the matching lines fill the memory set aside for results, the oldest unpinned
earlier result set is dropped first, with a notice; when none is left, the
search stops and says so; narrow the search or the file names.

Results lists the last ten searches, newest first, while QLogg runs; choosing
one shows its files. Pin keeps a search past the ten, Clear drops the shown
one and Clear All drops every one. Closing the window stops a running search
and keeps the results.

`F4` and `Shift+F4` (Search > Next Folder Match and Previous Folder Match) go
to the next and previous matching line of the shown results, across files,
opening the file as a double-click does; they work in the window and in the
main window. Selecting a file starts the next step there. Passing the last or
first line wraps around with a notice.

![Search in Folder results, with a compressed file shown as Not text](images/guide/folder-search.png)

## Marks and quick find

`m` marks or unmarks the selected lines; a click in the bullet column marks
one line. `]` and `[` go to the next and previous mark. Marks show in the
gutter, the overview bar and the filtered view.

### Mark comments

`M` (Go > Edit Mark Comment) asks for a comment on the current line and
marks the line when it has no mark; an empty comment keeps the mark without
one. A commented mark has a square bullet, and the pointer over it shows the
comment. Unmarking a line drops its comment. A comment is one line of at most
200 characters; a file keeps at most 1,000.

### Marks list

Go > Marks List lists the shown tab's marks with line number, comment and
the start of the line, and follows the tab you show. The comment and text
columns share the window's width. `Enter` or a double click goes to the line,
`Delete` or `Backspace` removes the selected marks and `F2` edits a comment in
the list. It lists the first 10,000 marks.

### Quick find

Quick find (`Ctrl+F`, `'` forward, `"` backward) searches the shown view from
the current line without changing the filtered view. Opening it with a
selection within one line, up to 1,000 characters, puts the selection in the
field; `Enter` then finds the next occurrence in the direction the bar opened
with. Match case is off by default.
`Esc` closes the bar. `*` and `/` find the selected text forward and backward.

## Highlighters and color labels

![Highlighters dialog](images/guide/highlighters.png)

A highlighter set is a list of rules: a pattern, plain text or regular
expression, that colors the whole line or only the matched text, with
optional capture groups, opacity and color variance. Several sets can be
active at once from the Highlighters menu. Highlighters > Automatic
Highlighters picks a set when a file opens, by file name or first line. Sets
import and export from the Configure Highlighters dialog.

Color labels color every occurrence of the selected text: `Ctrl+D` takes the
next color, `Ctrl+Shift+1` to `Ctrl+Shift+9` a given one, `Ctrl+Shift+D`
clears them (also `Ctrl+Shift+0` on Linux and macOS); Highlighters > Color
Label and the log view context menu list the labels by name. Highlighters >
Highlight Search Matches colors the last search's matches.

### Syntax colors

QLogg colors the structure of every log line: timestamps, levels (error,
warning, info, debug, trace), `[thread]` groups, stack frames and
`Caused by` lines, exception and class names, URLs, the names in `key=value`
pairs and quoted strings. View > Syntax Colors turns this on or off for every
open file; it is on by default. A row colored by a whole-line highlighter shows no
syntax colors. A highlighter span, a color label, a search match or the
selection shows its own text color, or the plain text color, over the text it
covers. Each view color scheme has its own syntax colors.

### Keyword triggers

A rule can also act on lines appended to an open file (Configure
Highlighters, "On appended lines"). Every matching rule of an active set
acts, whatever its color precedence. Lines already in the file when it opens
or reloads never trigger.

| Action | Effect |
|---|---|
| Stop follow | Follow turns off. The status bar names the rule; a tab that is not shown gets the purple dot. |
| Set mark with comment | The line is marked. A comment on the line stays; otherwise the comment is the template with its placeholders expanded. |
| Do not light the tab dot | The line does not count as new, and a search match on it does not count as a new match. |

A comment template expands these placeholders:

| Placeholder | Expands to |
|---|---|
| `%L` | Line number |
| `%F` | Full path |
| `%P` | Directory |
| `%N` | File name |
| `%M` | File name without its extension |
| `%E` | Extension |
| `{regex}{replacement}` | The line with every match of `regex` replaced; `$1` is the first group, so `{.*user=(\w+).*}{$1}` gives the user name |

A template whose regular expression fails is kept as typed.
A comment keeps its first 200 characters. The session file
(`qlogg_session.conf`) saves trigger comments with the other mark comments,
so a `{regex}{replacement}` template writes log text there.

## Following a growing file

Follow (`f`, `F10`, the Follow button, or `-f` on the command line) keeps the
end of the file in view as lines arrive. Scrolling up stops following;
scrolling down past the last line starts it again (View > Follow on
Overscroll). View > Follow New Files follows every file as it opens.

### Rotation and deletion

A file that is truncated, replaced or rotated reopens by name with its results
cleared; a search with Auto-refresh on runs again. A deleted file keeps its
content on screen until a file with that name appears again; with [Keep file
closed](#keep-file-closed) on, only the lines already read stay.

When the file cannot be opened at that moment, for example between a log
rotator's rename and its create, the tab keeps its content, shows one notice
and reads Waiting to reopen in the status bar in place of Following. QLogg
tries again at each check of the file, once a second by default, and following
resumes when the file opens.

### Rotated files

File > Include Rotated Files, or `--rotated` on the command line, shows a log
and its rotated files as one tab: `app.log` with `app.log.1`, `app.log.2`, or
dated names such as `app.log-20261125` and `app-2026-11-25.log`. Opening
`app.log.1` this way opens the whole set; on macOS and Windows, `APP.LOG.1`
opens it too and the tab uses the names as they are on disk. The files run
oldest first by
modification time, with the active file last; a plain open of the active file
shows the set's tab. Choosing the item again shows the newest file alone.
Marks, mark comments and the caret move with their lines either way.

- The tab reads `app.log +2`, counting the files before the active one, and its
  tooltip lists each file with its size and modification time.
- Line numbers run through the whole set; Go to Line and `+line:N` use them.
  The position field adds the current line's file and its line in that file,
  such as `app.log.1:1,204`, and a rule marks where each file starts.
- A set shows at most 100 files. Older files, files in another encoding and
  compressed files (`.gz`, `.zip` and the like) are not shown; a notice counts
  each kind, the tooltip names them, and the status bar counts compressed
  files.
- The set follows its log through rotation. When the rotator renames the files
  or copies and truncates the active one, line numbers stay. When a file
  leaves the set or the order changes, the tab reloads with its line numbers
  renumbered: marks, comments, color labels, the caret and Go Back move with
  their lines, a following tab keeps following, a search with Auto-refresh on
  runs again, filter tabs follow, and a notice names the files that left and counts the marks that left with
  them.
- A set opens at its end and remembers no position. Its session marks are kept
  per file and find the file again after a rotation between sessions; marks on
  a file that left the set are counted in a notice. Recently Closed and Reopen
  Closed Tab reopen a set as a set.

### Keep file closed

Keep file closed opens a file only for each read instead of holding it open
while its tab is open. It is on by default on Windows, where a file held open
can refuse a rename over it, so a program that rotates its log by renaming can
do so while the log is open in QLogg. Windows 11 build 26300 allows renaming
and deleting a held file. It is off by default on Linux and macOS, where
a rename over an open file succeeds.

With it on, the earlier content of a rotated, moved or deleted file cannot be
read: only lines already read stay on screen, and a deleted file shows a
notice. A rename that lands during a read is still refused, and a retry
succeeds.

To turn it off, clear Tools > Preferences, Advanced, Keep file closed, or set
`follow.keepClosed=false` in `qlogg.conf`. A change applies to files opened or
reloaded afterwards.

## Timestamps

![Time of the current line and the time across a selection](images/guide/timestamps.png)

QLogg finds the timestamp at the start of each line when a file opens: ISO
8601 (`2026-03-01 05:00:00.002`, with `T`, a comma or a zone offset), dates
with slashes or dots, `01 Mar 2026`, syslog (`Mar  1 05:00:00`), Common Log
Format, Java logging (`Mar 01, 2026 5:00:00 AM`), epoch seconds or
milliseconds, Serilog compact JSON (`"@t"`) and log4j XML events
(`timestamp="..."`). A line without a timestamp, such as a stack trace line, takes
the time of the line above it.

### Time field

The top row shows the current line's time. Its tooltip names the format, the
time zone and the offset; a click opens Go to Time. A file without timestamps
leaves it empty and disables the timestamp commands.

### Selection difference

Within one line the position field counts the selected characters, a tab or
a control character being one, for example `Sel 3 chars`. With several lines
selected, it adds the time from the first
to the last selected line, for example `Sel 4 lines  +00:01:23.456`, or
`+2d 03:00:00.000` past a day. A negative time means the lines are out of
order. In the filtered view the lines are the selected rows' lines.

### Timestamp format

View > Timestamps > Format picks another format, or None. QLogg remembers the
format you pick for each file.

Edit Formats defines your own: a name, a regular expression whose group named
`ts` finds the time in the first 256 characters, and a pattern such as
`yyyy-MM-dd HH:mm:ss.SSS`. The editor shows the value it reads from the
current line before you save.

### Time zone

Times without a zone are read in the zone set in View > Timestamps > Time Zone
for the file, else `time.zone` in `qlogg.conf`, else the system zone. Times
show in `time.displayZone`, else the system zone, so files written in
different zones compare on one clock.

### Time offset

View > Timestamps > Time Offset shifts every time the tab shows, as
`[+-][d.]HH:mm:ss[.fff]` or as the time the current line should show; zero
clears it. The line text does not change. The session keeps the offset, and a
reload keeps it.

### Go to Time

Go to Time (`Ctrl+Shift+L`, Go menu) takes `yyyy-MM-dd HH:mm:ss`, or
`HH:mm:ss` on the current line's date, with an optional fraction. QLogg goes to
the first line with that time, else the last line before it, and stops
following. A time before the first line goes to the first line.

A file whose timestamps go backward, such as two logs joined together, is
searched line by line with progress in the status bar. QLogg finds such a file
by sampling it, so a short out-of-order stretch can go unnoticed; Go to Time
can then land beside that stretch instead of on the time.

While a go to time runs, `Esc` stops it and any running mark, copy or save;
loading goes on until a second `Esc`.

### Scroll All Tabs to This Time

Scroll All Tabs to This Time (Go menu, log view context menu) moves every
other tab with a timestamp format, in every window, to the current line's time
and stops its following. Each tab applies its own time offset.

### Time Sync

Time Sync (tab and log view context menus) keeps tabs on one time. Check
another tab to join it: that tab moves to this tab's time, or, when it is in a
group already (its number shows beside it), this tab joins and moves to its
time.

- Moving the current line in a member moves the others shortly after; a
  hidden tab moves too.
- A move reaching a member stops its following, but following in a member
  moves nobody.
- The tab's tooltip shows its group.
- Uncheck a tab or choose Leave Time Sync to leave. A group left with one tab
  ends.
- Groups survive a reload and a move to another window, and the session keeps
  them.

### Time spread

View > Timestamps > Time Spread shades the [overview bar](#the-main-window) by
how the lines spread over time, for every open file with a format. Off is the
default.

| Mode | Shades rows |
|---|---|
| Activity | Where lines come at least twice as fast as the average |
| Pauses | That span at least twice the average time |

The color deepens at 4, 8 and 16 times. Purple rows are places where the time
goes backward. A click still goes to the line under the pointer. A growing file
updates at most every 2 seconds.

![Time spread, Activity: the burst of lines shows dark in the overview bar](images/guide/time-spread-activity.png)

![Time spread, Pauses: each long gap shows as a line in the overview bar](images/guide/time-spread-pauses.png)

## Folding multi-line entries

![Collapsed stack traces](images/guide/folds.png)

A fold hides an entry's continuation lines, such as a stack trace, under its
first line. `Alt+Backspace` collapses or expands the entry at the current line;
`Ctrl+E Ctrl+C` collapses every entry as it scrolls into view and
`Ctrl+E Ctrl+X` expands them all. Going to a line, a match or a mark inside a
collapsed entry expands it. Copy, mark and save skip hidden lines. The overview
bar shrinks a collapsed entry to one line and shows its hidden matches and
marks there; a click on it leaves the entry collapsed.

By default a line continues the entry above it when it starts with white
space, `at `, `Caused by:` or `... N more`. Tools > Preferences, Folding changes
the rules for every file:

![Preferences, Folding tab](images/guide/options-folding.png)

- **Entry start pattern**: when set, every line it does not match continues
  the entry above. A pattern such as `^\d{4}-\d{2}-\d{2}` suits logs whose
  entries start with a date.
- **Continuation patterns**: one per line, used while the entry start pattern
  is empty; a line matching any of them continues the entry above.

Patterns are Java regular expressions found anywhere in the line, so anchor
them with `^`. A pattern that does not compile is refused with the reason.

## Column view

![A CSV file in column view](images/guide/columns-csv-light.png)

Column view splits each line into cells under a header of column names.
QLogg detects these formats when a file opens:

| Format | Detected by |
|---|---|
| CSV | A `.csv` name and the same field count on most lines; the first line names the columns unless a field in it is empty, repeated, a number or a time |
| TSV | As CSV, with a `.tsv` or `.tab` name |
| Apache access log | Common or combined format lines |
| Serilog compact JSON (CLEF) | JSON objects with an `@t` time |
| log4j XML | `<log4j:event>` elements, one event over several lines |

A file in a detected format opens in column view while Tools > Preferences,
View, Open a file in a detected column format in column view is on, the
default. Text files match no format and open as text.

View > Columns chooses the view of the tab's file, and QLogg remembers the
choice for the file:

- Text, CSV, TSV, Apache Access Log, Serilog CLEF, log4j XML and Timestamp
  are radio items; the checked one is the tab's view. Timestamp splits each
  line into its [timestamp](#timestamps) and the rest, and needs a timestamp
  format; QLogg never detects it.
- Toggle Columns (`Ctrl+E Ctrl+K`) switches between text view and the
  detected or last chosen format.
- First Line Is Header, for CSV and TSV: on, the first line names the
  columns and is not a row; off, the columns are numbered and the first line
  is a row. The view keeps its top row, or shows the first line at the top
  when it was at the top.
- A filter tab and a [rotated set](#rotated-files) use the format of the file
  they show, and a choice in either applies to that file.

- A row is a record: a log4j event, or a CSV record whose quoted field holds a
  line break, is one row. Line numbers stay the file's.
- A CSV or TSV header line is not a row; the header shows its names. Text
  view shows it as line 1. In a [rotated set](#rotated-files) each later
  file's header line shows as a shaded row.
- The Time cell shows the time in the display zone with the tab's
  [time offset](#time-offset). Level cells take the level colors of
  [syntax colors](#syntax-colors).
- A line that does not parse spans the row.
- `Left` and `Right` move the current cell, `Home` and `End` to the first and
  last.
- Text wrap, Wrap Line, block selection, folding and Show Whitespace are off.

![A CLEF file in column view, Dark](images/guide/columns-clef-dark.png)

The header sets the cells for every file of the format:

- Drag the rule after a name to resize the column, to at least 2 characters
  of text; double-click it to fit the column to the shown rows.
- The header's context menu shows or hides each column, and holds Hide
  Column, Freeze Columns Up To Here, Unfreeze, Fit Columns, Reset Columns and
  Search in Column. Frozen columns stay at the left while the rest scroll.
- QLogg stores widths, hidden columns and the frozen count per format, by
  column name, for up to 256 names. A column without a stored width fits the
  first rows read.

### Searching columns

In column view the Column drop-down beside the search field limits the search
to one column: All Columns, then the tab's column names. Search in Column in
the header's context menu sets it and moves to the search field. The result
tab shows the column, such as `[level] ERROR`.

With Combine on, a term can name its own column before its quote, by name or
number: `level:"ERROR" and message:"timeout"`. A name starts with a letter,
`_` or `@` and holds letters, digits, `_`, `@`, `.` and `-`; reach any other
column, such as `User agent`, by its number. The drop-down applies to every
term without a column. A search naming a column the tab does not have stops with "No column level in this view",
in text view too. Search All Open Files reports it for each tab, and Search
in Folder refuses column terms. Save as Filter from a drop-down search saves
the text with the column as a prefix, `level:"ERROR"`; such a filter turns
Combine on when the filters menu adds it.

On a multi-line format the record is the unit: a match anywhere in an event
lists the event. A range search there cannot use column terms, and context
lines are off.

### Highlighters in columns

Configure Highlighters' Column field names the column a rule tests, picked
from the shown tab's names or typed; empty tests the whole row. A rule that
colors the line tests that column's value; one that colors matches colors them
inside that column's cells. Without a column, a match colors inside each cell.
Text view ignores the field.

### Copying and saving columns

| Command | Copies |
|---|---|
| Copy (`Ctrl+C`) | The selected rows' shown cells, tab-separated; a tab, line break or backslash in a value is written `\t`, `\n` or `\\` |
| Copy with Line Numbers | The same, each row's first line number first |
| View > Columns > Copy Raw Lines | Every line of each selected row as in the file |
| View > Columns > Copy Cell | The current cell's full value |

Save Selection and Save Filtered Results ask for the form as the file type:
Columns, tab-separated, or Original lines. The proposed name is the file's
with a `.tsv` extension in place of its own, such as `orders.tsv` for
`orders.csv`. View > Columns > Show Record opens the current row as one
`Name: value` line per column, full values included.
The log view's context menu has the same Columns cascade.

## Selecting, copying and saving

Drag or use `Shift` with the arrows to select lines; `Ctrl+A` selects all.
`Alt`-drag, `Alt+Shift` with the arrows, or Edit > Block Selection selects a
rectangle of columns. Edit > Set Selection Start and End select the lines
between two chosen lines.

`Ctrl+C` copies the selection, or the current line without one. Edit > Copy
with Line Numbers puts each line's number in front. File > Save Selection and
Save Filtered Results write the lines to a file in UTF-8; a file they replace
keeps its permissions. `Esc` stops a copy or
save that is still running; a stopped save writes no file. One copy or save
runs at a time. Both take the first MiB of a longer line, and the saved notice
counts the lines cut. A copy or save fails when the file became shorter while
it was read.

## View options

The View menu holds line numbers in either view, text wrap (`w`, and Wrap New
Files), Wrap Line (`W`), markers for tabs, trailing spaces and line ends,
hiding ANSI color sequences (for display, copy and search), [syntax
colors](#syntax-colors), the overview bar, and the light, dark and system
themes. Light and dark also apply to scroll bars, menus and other controls at
once. With no file open, the log and results areas show the log views'
background.

| System | Theme switch |
|---|---|
| Windows | The system theme follows a change of the Windows setting. The title bar, menu bar, controls, dialogs, toolbar, search row, quick find bar, status bar and splitter turn dark |
| Linux | The GTK theme must have a dark variant. The system theme takes the desktop setting at start; a change applies at the next start |
| macOS | Every theme applies to windows, dialogs and controls at once, and the system theme follows a change of the macOS setting. Menus and the menu bar follow the macOS setting |

On Windows each window is rebuilt for a switch, pausing it for a fraction of a
second; tabs, searches, marks, tool windows and running work stay. A window
with a dialog open is rebuilt when the dialog closes. Its title bar, text
fields and log view scroll bars change at once, and open dialogs change in
place. Preferences reopens in place with its settings and
tab, and the menu bar changes once Preferences closes.

With text wrap off, a line that runs past the right edge shows a chevron in a
narrow strip there. Clicking it, or `W` on the current line, wraps that one
line in place; the chevron on its first row, or `W` again, unwraps it. Each
view wraps one line at a time. Text wrap and a reload unwrap it, and a new
search unwraps the filtered view's.

Both views show a control character (any below a space except tab, DEL, and
0x80 to 0x9F) as its hex code in a small box, such as `1B` for escape, two
columns wide. Copy, save and search keep the character itself.

### View colors

Tools > Preferences, View, View colors picks the colors of the log views,
gutter, overview bar and tab strips apart from the theme, as a terminal profile
does.
Follow theme, the default, uses the theme's light or dark colors. Light and
Dark use those colors whatever the theme, so the log views can be dark in
light chrome and the reverse. A named scheme keeps its colors through every
theme change, including a system appearance change; menus, dialogs and other
controls keep following the theme. On Windows under Dark, the toolbar, search
row, quick find bar and status bar are the gray of the title bar under every
scheme. A change applies at once.

![View colors in Tools > Preferences, View](images/guide/options-view-colors.png)

![The Nightwater scheme in light chrome](images/guide/view-colors-nightwater.png)

| Scheme | Colors |
|---|---|
| Light | Navy on white |
| Dark | Light gray-blue on navy |
| Sandstone | Gray-blue on cream |
| Nightwater | Gray-blue on dark teal |
| Garden Light | Charcoal on light gray |
| Garden Dark | Light gray on charcoal |
| Legal Pad | Black on light yellow |
| Paper | Black on white |
| Midnight | White on black |
| Phosphor | Green on black |
| Graphite | Gray on black |

In each scheme in the table, text reaches a contrast of 4.5:1 on each row
color, the match highlight and the default color labels; each syntax color
reaches 4.5:1 on the view, the caret's line, context lines and filtered rows,
and line numbers reach 4.5:1 on the gutter and the view. QLogg does not check
the contrast of a scheme file you add.

To add a scheme, put a file named `<id>.properties` in the `colors` folder of
the settings directory ([Settings directory](#settings-directory)); QLogg reads
the folder at start, at most 64 files in name order, and lists the schemes
after the bundled ones. `<id>` is 1 to 64 letters, digits, `-` and `_`, and is
not `follow`, `light`, `dark` or a bundled scheme's id. The file sets
`dark=true` or `dark=false`, which picks the color
label variants, an optional `name=` shown in the list, and each of these keys
as `#rrggbb`:

| Keys | Colors |
|---|---|
| `text`, `background`, `currentLine`, `contextRow`, `resultRow` | Line text, the view, the caret's line, context lines, filtered rows |
| `selection`, `selectionText` | Selected text |
| `match`, `mark`, `labelGray` | Search match, marked line, the gray color label |
| `gutter`, `lineNumbers`, `matchMarker`, `markMarker` | Gutter, its numbers and bullets; also the tab strip background |
| `overview`, `overviewFrame`, `spreadPause`, `spreadActivity` | Overview bar and its time spread |
| `newLinesDot`, `newMatchesDot`, `followStoppedDot` | Tab dots; `followStoppedDot` also marks time running backward |

Optional keys set the syntax colors. A missing one takes the Light or Dark
scheme's color by `dark`; an invalid one does the same, and the log records a
warning.

| Keys | Colors |
|---|---|
| `token.number` | Timestamps |
| `token.invalid`, `token.escape`, `token.type`, `token.keyword2`, `token.comment` | Error, warning, info, debug and trace levels; `token.comment` also stack frames, `token.escape` also a backslash escape in a quoted string |
| `token.keyword` | `Caused by`, `Suppressed`, `Traceback` and exception names |
| `token.delimiter`, `token.function` | `[thread]` groups, class names |
| `token.link`, `token.attribute`, `token.string` | URLs, the names in `key=value` pairs, quoted strings |

A file over 64 KiB, or with a missing or invalid `dark` or color key from the
first table, is skipped, and the log records one warning naming it.

## Scratchpad

Tools > Scratchpad holds text tabs. `Ctrl+Z` in a log view appends the
selection to it and `Ctrl+Shift+Z` replaces its text. The Transform menu acts
on the selection, or on the whole tab without one: Base64 and hex both ways,
URL Decode (`+` is a space), Format JSON, Format XML, JSON Unescape and XML
Unescape. The line under the tabs shows the selection's CRC32, number base and
epoch time.

Format JSON and Format XML change only the whitespace between items, two
spaces per level. Strings, comments, element text, CDATA and
`xml:space="preserve"` content stay as written; JSON `//` and `/* */` comments
are kept. Malformed or truncated input is left unchanged, and the line under
the tabs names the first error with its line and column. Format XML refuses an
unterminated tag, quote, comment, CDATA section, processing instruction or
DOCTYPE, an end tag that does not match, and an element left open; it does not
validate the XML otherwise. JSON Unescape reads the escapes
of a JSON string's content (without its quotes) and refuses a malformed one.
XML Unescape replaces the XML and HTML 4.01 named entities and numeric
references and leaves anything else as written.

## Sessions, recent files and favorites

QLogg restores the last session at start when no file is given (Tools >
Preferences, General; `-s` and `-n` decide for one run): the tabs of each
window, the shown tab, tab names, follow, marks, mark comments, time offsets,
time sync groups and each window's position, size, maximized state and Always
on Top. A start that does not restore the session, as with files on the command
line or `-n`, does not save its tabs either, so the saved session stays as it
was. A filter tab is saved as the tab it came from and its search, and runs
the search again at start. A session keeps at most 1,000
mark comments over all tabs; a notice counts any left out. Each file's position
and forced encoding are remembered; `+line:N` wins over the position.

After QLogg closes on an internal error, the next start shows a status bar
notice pointing to Help > Show Log, once. The next start that would restore the
session opens without its tabs and windows; files named on the command line
still open. Settings, window size and file positions are kept.

File > Recent Files lists recent files; Clean Up drops missing ones and Clear
Recent Files empties the list. File > Reopen Closed Tab (`Ctrl+Shift+T`) takes
the newest file off Recently Closed and opens it. File > Recently Closed lists
the last 20 files whose tabs you closed; a reopened file returns to its
position, and Clear Recently Closed empties the list. Open All on either list
opens every listed file and names any it could not open. File > Favorites
adds, removes and opens favorite files.

![File > Recently Closed](images/guide/recently-closed.png)

## Windows and the running instance

Window > New Window opens another main window.

View > Always on Top keeps a window above other windows; each window has its
own setting, and a new window starts without it. Dialogs the window opens stay
above it. On Linux under Wayland or GTK 4 the item is gray; use Always on Top
in the window manager's window menu (`Alt+Space`) instead.

View > Full Screen (`F11`; `Ctrl+Cmd+F` on macOS) fills the screen with the
window; the same command returns it. Each window has its own state, and none is
saved. On Linux and Windows the menu bar stays; on macOS the window moves to its
own space, the menu bar shows at the top edge, and the window's green button
does the same. `Esc` does not leave full screen. A restart opens each window at
its size before full screen.

### Moving tabs between windows

A tab moves between windows with everything it shows: its position,
selection, marks, search results, filtered view, folds, follow state and name
stay, and the file is not read again.

- Drag a tab onto another QLogg window: over its tab row, the tab lands where
  it is dropped; anywhere else in that window, after the last tab.
- Drag a tab outside every QLogg window: a new window opens at the drop point,
  where the window system allows placing it.
- The tab menu and Window > Move to New Window move a tab to a new window. A
  window left without tabs stays open.

A tab does not move into a window that already shows the same file, or while
its file is reloading.

### Launching QLogg again

A launch without `-m` hands its files to the QLogg already running for the
same settings directory and exits. The files open in the window used last,
which comes to the front. A file a window shows already is shown in that tab
instead of a second one, with `+line:N` and `-f` applied. On macOS, files
opened from the Finder or dropped on the Dock icon arrive the same way.

When the running QLogg's `instance.endpoint` file is not owned by the user or
is open to other accounts, the launch opens its own window and QLogg's log
names the reason. Another account that can write to the settings directory, as
with a portable installation in a shared folder, can delete that file and so
make the next launch open its own window.

## Menus

Each menu in order; `;` separates the groups and a cascade's items are in
parentheses. Help > Keyboard Shortcuts lists the keys.

| Menu | Items |
|---|---|
| File | Open, Open from Clipboard, Include Rotated Files; Recent Files (the files, Open All, Clean Up, Clear Recent Files), Reopen Closed Tab, Recently Closed (the files, Open All, Clear Recently Closed), Favorites (Add to Favorites, Remove from Favorites, the files); Open Containing Folder, Open in Editor, Open Path at Caret; Save Selection to File, Save Filtered Results to File; Close, Close All, Close Multiple Tabs (Close Others, Close to the Left, Close to the Right); Exit |
| Edit | Copy, Copy This Line, Copy with Line Numbers, Select All; Set Selection Start, Set Selection End, Block Selection; Copy Full Path, Copy File Name |
| Search | Find, Find Next, Find Previous; Search Field, Clear Results, Filter to Tab, Search All Open Files, Search in Folder, Next Folder Match, Previous Folder Match; Add Selection to Search, Exclude Selection from Search, Replace Search with Selection, Select Range Around Line; Search Options (Match Case, Regular Expression, Inverse Match, Combine Expressions, Range Search; Auto-Refresh, Keep Results, Search After Add, Exclude or Replace), Search Limits (Set Search Start, Set Search End, Clear Search Limits); Edit Search History, Clear Search History |
| Go | Go to Line, Go to Time, Go to Top, Go to Bottom; Go Back, Go Forward, Locate Source Line; Mark or Unmark, Next Mark, Previous Mark, Edit Mark Comment, Marks List; Scroll All Tabs to This Time |
| View | Follow File, Follow New Files, Follow on Overscroll; Reload, Stop Loading; Overview Bar, Line Numbers, Line Numbers in Filtered View; Text Wrap, Wrap Line, Wrap New Files, Show Whitespace, Hide ANSI Colors, Syntax Colors; Folding (Toggle Fold, Fold All, Unfold All), Columns (Toggle Columns; Text, CSV, TSV, Apache Access Log, Serilog CLEF, log4j XML, Timestamp; First Line Is Header; Copy Raw Lines, Copy Cell, Show Record), Timestamps (Format; Edit Formats; Time Zone, Time Offset; Time Spread (Off, Activity, Pauses)), Filtered View (Marks and Matches, Marks, Matches; Next Filtered View Mode, Previous Filtered View Mode; Grow Main View, Shrink Main View, Save Splitter Position); Zoom In, Zoom Out, Reset Zoom; Theme (Light, Dark, System), Always on Top, Full Screen; Command Palette |
| Highlighters | Configure Highlighters, Automatic Highlighters; None and the highlighter sets; Highlight Search Matches; Next Color Label, Clear Color Labels, Color Label (None and the nine labels) |
| Encoding | Auto; the common encodings, Other |
| Tools | Predefined Filters, Save as Filter; Scratchpad; Preferences |
| Window | (macOS: Minimize `Cmd+M`, Zoom;) New Window; Move to New Window; Next Tab, Previous Tab, Switch to File, Opened Files; Focus Next Region, Focus Previous Region |
| Help | User Guide, Keyboard Shortcuts, Command-Line Options; Show Log, Debug Log File, Open Log Folder, Open Settings Folder; Report an Issue, Check for Updates; About QLogg |

On macOS, About QLogg, Preferences and Exit (as Quit) are in the QLogg menu.
While a tool window such as Preferences, Marks or Scratchpad is in front, the
menu bar keeps the main window's menus and shortcuts, which act on the window
that opened it; File > Close (`Cmd+W`), Minimize and Zoom act on the tool
window, and minimizing a tool window, from the menu or its title bar, leaves
the main window on screen. Elsewhere Minimize and Zoom are not in the Window
menu, where the title bar has them; the command palette and Tools >
Preferences, Shortcuts still list them, and they act on the window in front.

The log view's context menu holds the copy commands, Locate Source Line, the
mark, search, search limit, selection and save commands, the Columns cascade,
Open Path at Caret, Toggle Fold, Wrap Line, Scroll All Tabs to This Time, and
the Time Sync, Highlighters and Color Label cascades. Find Selection Forward
and Backward,
Send Selection to Scratchpad and Replace Scratchpad with Selection are only
there and on their keys. Rename Tab and Reset Tab Name are only in a tab's
context menu.

## Preferences

Tools > Preferences (`Ctrl+,`; on macOS, QLogg > Preferences) has these tabs:

| Tab | Setting | Default | Effect |
|---|---|---|---|
| General | Load the last session at startup | On | A start without files restores the session |
| General | Recent files kept | 20 | Length of File > Recent Files, 1 to 50 |
| General | Search history size | 50 | Patterns the search history keeps, 1 to 1,000 |
| General | Search at once after add, exclude and replace | On | `Shift+A`, `Shift+E` and `Shift+R` run the search |
| General | Quick find searches while typing | On | Quick find moves as you type |
| General | Quick find uses regular expressions | Off | Quick find patterns are regular expressions, else plain text |
| General | Follow files when they open | Off | View > Follow New Files |
| General | Follow when scrolling down past the last line | On | View > Follow on Overscroll |
| General | Close the window with its last tab | Off | Closing the last tab closes the window; in the last window, QLogg quits |
| General | After closing the shown tab, show the last used tab | Off | Closing the shown tab shows the tab you used before it, not the next tab |
| View | Font, Size | Platform monospace font and size | The log views' font; size 4 to 72 |
| View | Bold, Force anti-aliasing | Off | Text drawing |
| View | View colors | Follow theme | [View colors](#view-colors) |
| View | Open a file in a detected column format in column view | On | [Column view](#column-view) |
| File | Default encoding | windows-1252 | Used when detection finds no other encoding |
| File | Use directory change notifications | On (Windows, Linux), Off (macOS) | Notices file changes from system events between checks; on macOS it adds nothing to the check interval |
| File | Check interval (ms) | 1000 | How often open files are checked for changes, 100 to 60,000 |
| Shortcuts | The command list | Built-in keys | Add and Remove change the selected command's keys, Default Keys restores them and Restore All Defaults restores every command's; an Add that changes nothing says why, such as keys another command holds |
| Advanced | Stop a search after this many matches | 0, no limit | Takes effect at the next start |
| Advanced | Keep file closed | On (Windows), Off (Linux, macOS) | [Keep file closed](#keep-file-closed) |
| Folding | Entry start pattern, Continuation patterns | The rules in [Folding multi-line entries](#folding-multi-line-entries) | Restore Defaults brings the built-in rules back |

### Settings directory

QLogg keeps its files in the first of these that applies:

| Mode | When | Directory |
|---|---|---|
| Explicit | `--settings <dir>` | `<dir>` |
| Portable | `portable.txt` or `qlogg.conf` exists in the installation directory, the parent of `lib/` | The installation directory |
| Portable (Linux) | `portable.txt` or `qlogg.conf` exists in `bin/`, beside the `qlogg` script, and neither in the installation directory | `bin/` |
| Per-user | Otherwise | Linux `$XDG_CONFIG_HOME/qlogg` (default `~/.config/qlogg`), Windows `%APPDATA%\QLogg`, macOS `~/Library/Application Support/QLogg` |

Either file selects portable mode whatever it holds, so an empty `qlogg.conf`
does too. QLogg writes `qlogg.conf` at its first save; an archive never holds
one, so unpacking a newer archive over a portable folder keeps the settings.
In a macOS bundle the installation directory is `QLogg.app/Contents/app`,
inside the signed bundle; portable use there goes through `--settings`.

| File | Contents |
|---|---|
| `qlogg.conf` | Settings (Java properties, `version=1`) |
| `qlogg_session.conf` | The session: each window's tabs, position, size, maximized state and Always on Top |
| `positions.conf` | Position, encoding override, timestamp and column choices of the last 500 files |
| `qlogg_error.flag` | Present after QLogg closed on an internal error, until the next session restore skips the tabs; holds `noticeShown` once a launch showed the notice |
| `instance.lock`, `instance.endpoint` | Single-instance lock and handoff endpoint |
| `logs/` | Debug log files |
| `colors/` | User color schemes, `<id>.properties` ([View colors](#view-colors)) |
| `cache/` | This guide's copy; the universal jar's SWT natives in `cache/swt` (explicit and portable mode); on Windows, the guide browser's data in `cache\webview2` |
| `qlogg.conf.invalid` and the like | A malformed file's last copy, kept at the next save |

In explicit and portable mode on Linux, QLogg uses the settings directory as
its home folder, so GTK's `.swt/trims.prefs` lands there too.

In explicit and portable mode, QLogg saves a file or folder path inside the
installation directory relative to it: tabs, Recent Files, Recently Closed,
favorites, File > Open's folder, the Search in Folder folder and remembered
file positions. A moved or copied installation keeps them. A path outside the
installation, and every path in per-user mode, is saved in full. Settings saved
in full by an earlier version are rewritten relative at the first save.

In explicit and portable mode on Linux, Help > User Guide opens this guide in
your system browser, because the embedded browser keeps its cache in your home
folder. GTK's input method support still creates an empty `~/.config/ibus/bus`
folder there, and with the experimental GTK 4 backend (`--gtk4`) the graphics
driver writes its shader cache to `~/.cache/mesa_shader_cache` on every run.

## Help menu and logs

| Item | Action |
|---|---|
| User Guide | This guide, in its own window; when the window cannot show it within 15 seconds, and on Linux in portable and `--settings` mode, in your system browser. Under GTK 4 a notice names the guide's file instead |
| Keyboard Shortcuts (`F1`) | Every binding, with a filter and Copy |
| Command-Line Options | The `--help` text |
| Show Log | QLogg's recent log lines |
| Debug Log File | Writes the log at DEBUG to `qlogg.log` in the settings directory's `logs` folder; a QLogg started with `-m`, or one that could not reach the running instance, writes `qlogg-<pid>.log` there, and the running instance deletes those older than 7 days when it starts with this on |
| Open Log Folder, Open Settings Folder | The folder in the file manager |
| Report an Issue | Copies the runtime details, then opens the project's issue page in the browser |
| Check for Updates | Opens the project's latest release page in the browser; QLogg itself connects to nothing |
| About QLogg | Version, license and runtime details; on macOS in the QLogg menu |

![Keyboard Shortcuts](images/guide/shortcuts.png)

## Command line

```text
qlogg [options] [[+line:N] file]...
java -jar qlogg.jar [options] [[+line:N] file]...
```

| Option | Effect |
|---|---|
| `-h`, `--help`, `--help-all` | Print usage and exit 0 |
| `-v`, `--version` | Print `qlogg <version>` and exit 0 |
| `-d`, `--debug <level>` | Log level on stderr: `1` INFO, `2` DEBUG, `3` or more TRACE, or `error`, `warn`, `info`, `debug`, `trace`; WARN by default. Show Log (INFO) and the `-l` file (DEBUG) take it when it is finer. It applies to QLogg's own loggers; the Java runtime's stay at INFO |
| `-l`, `--log` | Also write the log at DEBUG to `logs/qlogg.log` in the settings directory for this run; a QLogg that is not the running instance (`-m`, or a failed handoff) writes `logs/qlogg-<pid>.log` |
| `-m`, `--multi` | Run as an independent instance: no handoff, and the saved session and window size stay as they are |
| `-s`, `--load-session` | Restore the last session |
| `-n`, `--new-session` | Start without the last session and leave it saved as it was |
| `-f`, `--follow` | Follow the files given |
| `--rotated` | Open each file with its [rotated files](#rotated-files) (`app.log.1`, `app-2026-11-25.log`) as one tab, oldest first; without it a file opens alone |
| `--window-width <px>`, `--window-height <px>` | Client-area size for this run, each independently, not saved; without them, the size at the last exit, else 1024 x 768 |
| `--window-x <px>`, `--window-y <px>` | Window position; ignored on Wayland, where the compositor places windows, and under GTK 4, which cannot move a window |
| `--settings <dir>` | [Settings directory](#settings-directory), created owner-only when missing |
| `+line:N` | Open the next file at line N once indexing reaches it; a line past the end goes to the last line |
| `--gtk4` | Linux, `bin/qlogg` only: use the experimental GTK 4 backend (linux-x86_64) by setting `SWT_GTK4=1`; without the GTK 4 libraries QLogg runs on GTK 3 and logs a warning. It is not passed to Java, so `qlogg.jar`, `qlogg.exe` and `qlogg.cmd` reject it |
| `--` | End of options; the remaining arguments are files |
| `file` | Files to open, a tab each; the last one is shown. Without `-m` they go, with `-f`, `--rotated` and `+line:N`, to the [running instance](#launching-qlogg-again) for the same settings directory; a running instance without rotated sets refuses `--rotated`, and the launch opens its own window |

Without `-s` or `-n`, the session is restored when no file is given and
Load the last session at startup is on. A run that does not restore the
session does not save its tabs. Options combine: `-mf`, `--opt=value`, `-d2`.
A command-line error prints a message to stderr.

| Exit status | Meaning |
|---|---|
| `0` | Normal exit, or the files went to the running instance |
| `1` | Command-line error: unknown option, bad value, `-s` with `-n`, `+line:N` without a file, unusable `--settings`; or the window or log could not be set up, with `qlogg: <reason>` on stderr |
| `2` | Unsupported platform or Java, not started from `qlogg.jar`, or the macOS main-thread relaunch failed |
| `3` | The SWT natives could not be prepared or the display could not start, for example without the GTK libraries |
| `4` | An internal error ended the run; the session is saved unless that quit failed too |

On Windows `qlogg` is `qlogg.exe`, or `qlogg.cmd` where Windows blocks the
`.exe`. `qlogg.exe` runs QLogg in its own process and exits with the statuses
above; a batch file that runs it waits until QLogg closes, unless the launch
hands its files to a running QLogg, and `start "" qlogg.exe` returns at once.
`qlogg.exe` copied out of its folder shows that it cannot find Java or
`<folder>\lib\qlogg.jar` and exits 1; run it from the QLogg folder or a
shortcut to it. `qlogg.cmd` exits 0 once Java starts. Both print `-h`, `-v`
and error messages only when the output is redirected or piped, as in
`qlogg.cmd -v | more`.
`qlogg.cmd` passes a file name dropped on it or typed after it as given,
including `&`, `^`, `%` and `!`, and runs nothing in it, so dropping files on it
is safe. A program that passes an unquoted `|`, `<` or `>` to `qlogg.cmd` has
it acted on by cmd.exe before the script runs; no file name holds one. Started
from a command prompt opened with `cmd /q`, `qlogg.cmd` cannot read its
arguments: it prints `qlogg.cmd could not read its arguments through "<file>".`
and starts nothing. A batch file that runs `call qlogg.cmd` keeps its echo
setting. A program reading `qlogg.cmd`'s output through a pipe reaches its end
once the QLogg window opens; QLogg's later output is discarded.

A file name with characters outside the Windows code page for non-Unicode
programs, such as a Japanese name on an English system:

| Launch | Result |
|---|---|
| Dropped on `qlogg.exe` or `qlogg.cmd`, or passed to either by a program or shortcut | Opens |
| Typed after `qlogg.exe` at a command prompt | Opens |
| Typed after `qlogg.cmd` at a command prompt | Opens under console code page 65001 (`chcp 65001`); under another code page, not opened, and a message names it with `?` in place of the characters |
| `java -jar qlogg.jar`, quoted | Not opened; a message names it with `?` in place of the characters |
| `java -jar qlogg.jar`, unquoted | Java reads `?` as a wildcard: no file named at that launch opens, and a message names the pattern |

A launch with that message does not restore the previous session unless `-s`
is given, and while QLogg runs it opens its own window beside the running one.
Neither launcher starts from a folder outside the code page (see [Known
issues](#known-issues)).

### JVM options file

The launchers set the maximum heap to half of the physical memory.
`qlogg.exe` and, on Linux, `bin/qlogg` pass the options in `qlogg.vmoptions`
to Java after their own (`--enable-native-access=ALL-UNNAMED
-XX:MaxRAMPercentage=50 -Xms64m -XX:GCTimeRatio=1`), so an `-Xmx` there sets
the maximum heap:

```text
# Maximum heap for large searches
-Xmx8g
```

| Launcher | Files read, in order |
|---|---|
| `qlogg.exe` | `qlogg.vmoptions` beside `qlogg.exe` |
| `bin/qlogg` on Linux | `qlogg.vmoptions` in the install folder, the parent of `bin` (`/opt/qlogg/qlogg.vmoptions` for the `.deb` and `.rpm`); then `$XDG_CONFIG_HOME/qlogg/qlogg.vmoptions`, by default `~/.config/qlogg/qlogg.vmoptions`, except in a portable folder |

A later option wins, so on Linux the per-user file wins over the install
folder's. No launcher reads the file from the current directory. `qlogg.cmd`,
`java -jar` and the macOS app read no options file, and the `qlogg.l4j.ini` of
QLogg 0.1.0 is not read. On macOS QLogg keeps `-XX:MaxRAMPercentage=50`;
started from a terminal through `qlogg`, Java also reads the
`JAVA_TOOL_OPTIONS` variable, as in `JAVA_TOOL_OPTIONS=-Xmx8g qlogg`, and
prints `Picked up JAVA_TOOL_OPTIONS` on standard error. The Windows
uninstaller keeps a `qlogg.vmoptions` in the install folder; the `.deb` and
`.rpm` do not own the file, so removing the package leaves it.

The file is UTF-8, with or without a BOM. Each line holds one option, as
written: no quoting and no variable expansion. Spaces and tabs around a line
are dropped, and blank lines and lines starting with `#` are skipped. A file
holds at most 65,536 bytes, 4,096 bytes a line and 256 options. On Windows each
option must fit the code page for non-Unicode programs.

The memory options are checked before Java starts, and a value out of range is
refused, not adjusted:

| Option | Value | Allowed |
|---|---|---|
| `-Xmx` | Digits with an optional `k`, `m`, `g` or `t`, either case | 128m to the physical memory |
| `-Xms` | The same | At most the physical memory, and the last one at most the maximum heap: the last `-Xmx`, else the last `-XX:MaxRAMPercentage`, else 50% of the physical memory |
| `-XX:MaxDirectMemorySize=` | The same | At most the physical memory |
| `-XX:MaxRAMPercentage=`, `-XX:InitialRAMPercentage=` | Digits with an optional fraction | 1 to 90 |

The physical memory is what Windows reports, or `MemTotal` in `/proc/meminfo`
on Linux; both are slightly below the installed amount. When it cannot be read,
the bounds that use it are dropped.

A file that cannot be read or is over the size limit stops the launch with
`QLogg cannot read <file>: <reason>.`; a line over a limit, or a malformed or
out-of-range value, with `QLogg cannot read <file>, line <n>: <reason>.`, for
example
`QLogg cannot read /opt/qlogg/qlogg.vmoptions, line 2: -Xmx64m is out of range: 128m to 15872m.`
`qlogg.exe` shows the message in a dialog and `bin/qlogg` prints it to
standard error; both exit 1. An option Java rejects stops `qlogg.exe` with
`QLogg could not start Java with the options in <file>.`, and `bin/qlogg`
with Java's own message.

## Known issues

- Windows: QLogg does not start from a folder whose path holds characters
  outside the Windows code page for non-Unicode programs, such as a profile
  folder with a Japanese user name on an English system. Setup refuses such a
  folder, and `qlogg.exe` started from one, such as an unpacked zip, shows a
  message naming the folder and exits. Install or unpack QLogg in a folder
  whose path the code page can represent.
- Windows: with Keep file closed on, the default, the folder that holds an
  open log can be renamed from outside QLogg, but a folder above it cannot
  while File, Use directory change notifications is on; turn that off as well
  to rename any folder above it. With Keep file closed off, renaming either
  folder is refused while the file is open.
- macOS: menus and the menu bar follow the macOS appearance setting, not the
  QLogg theme.
- Linux: GTK 4 is an experimental opt-in on linux-x86_64 (`bin/qlogg --gtk4`).
- macOS: `Cmd+Shift+3`, `Cmd+Shift+4` and `Cmd+Shift+5` take screenshots and
  do not reach QLogg; set those color labels from Highlighters > Color Label.
- macOS: dragging only folders over the window shows the copy cursor; the drop
  opens nothing and a notice says folders are not opened.
