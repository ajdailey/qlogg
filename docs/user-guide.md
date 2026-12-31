# QLogg User Guide

QLogg is a log viewer for Windows, Linux and macOS. It opens large and growing
log files without loading them into memory, runs locally, needs no account and
needs no network connection.

- [Network use and privacy](#network-use-and-privacy)
- [Install QLogg](#install-qlogg)
- [Start QLogg](#start-qlogg)
- [Open files](#open-files)
- [Move around a file](#move-around-a-file)
- [Search and the filtered view](#search-and-the-filtered-view)
- [Marks and quick find](#marks-and-quick-find)
- [Highlighters and color labels](#highlighters-and-color-labels)
- [Follow a growing file](#follow-a-growing-file)
- [Timestamps](#timestamps)
- [Fold multi-line entries](#fold-multi-line-entries)
- [Column view](#column-view)
- [Copy and save lines](#copy-and-save-lines)
- [View options](#view-options)
- [Scratchpad](#scratchpad)
- [Sessions and recent files](#sessions-and-recent-files)
- [Tabs and windows](#tabs-and-windows)
- [Customize QLogg](#customize-qlogg)
- [Settings folder](#settings-folder)
- [Command line](#command-line)
- [Logs and troubleshooting](#logs-and-troubleshooting)
- [Uninstall QLogg](#uninstall-qlogg)
- [Menus](#menus)

## Network use and privacy

QLogg has no telemetry and no account, and it never checks for updates on its
own. It opens a web address in the system browser only when you choose one of
these:

- **Help > Report an Issue...**
- **Help > Check for Updates...**
- The project link in **Help > About QLogg**

The **Help > User Guide** window loads only this guide, with JavaScript off.
**File > Open Path at Caret** never opens a web address.

A second launch of QLogg passes its files to the running QLogg over a
connection that stays on your computer (see
[Launch QLogg again while it runs](#launch-qlogg-again-while-it-runs)).

Installing from the package repository or Homebrew uses the network. Every
file in [Downloads](#downloads) installs without a network connection.

## Install QLogg

### Downloads

Each release offers these files. `<arch>` is `x86_64` or `aarch64`.

| File | Platform | Install type | Works offline |
|---|---|---|---|
| `qlogg-<version>-windows-<arch>-setup.exe` | Windows | Setup: for all users, for you only, or portable | Yes |
| `qlogg-<version>-windows-<arch>-portable.zip` | Windows | Portable copy | Yes |
| `qlogg-<version>-linux-<arch>.deb` | Debian, Ubuntu | Package | Yes |
| `qlogg-<version>-linux-<arch>.rpm` | Fedora, RHEL | Package | Yes |
| `qlogg-<version>-linux-<arch>-portable.tar.gz` | Linux | Portable copy | Yes |
| `qlogg-<version>-macos-<arch>.dmg` | macOS | Disk image | Yes |
| `qlogg-<version>-macos-<arch>.zip` | macOS | App without install | Yes |
| `qlogg-<version>.zip` | Any platform with Java 21 installed | The universal `lib/qlogg.jar` with the `bin/qlogg` and `qlogg.cmd` scripts | Yes |

On Linux, QLogg needs glibc 2.34 or later: Ubuntu 22.04, Debian 12, RHEL 9,
Fedora 35 or newer. On an older system it shows the glibc it needs and the
glibc it found, and does not start.

Every file except the universal zip includes its own Java runtime. Silent
setup, its switches and exit codes, the install folders and the package
repository channels are in `docs/installing.md` in the QLogg source
repository.

### Install on Windows

1. Run `qlogg-<version>-windows-<arch>-setup.exe`. Setup starts without
   administrator rights.
2. On the **Installation Type** page, choose one:
   - **For all users (administrator rights required)**: installs into
     Program Files. Windows asks for administrator approval when you click
     **Next**.
   - **For me only**: installs into your user profile.
   - **Portable**: copies QLogg into a folder you choose and keeps its
     settings in that folder. Nothing is registered with Windows.

   ![Windows setup: installation type](images/guide/installer-type.png)

3. For all users and for me only, the components page offers
   **Add to Explorer right-click menu**, which adds **Open in QLogg** to the
   right-click menu of every file. Clear it to leave the menu out.

   ![Windows setup: components page with Add to Explorer right-click menu](images/guide/installer-components.png)

4. Choose the install folder.

   ![Windows setup: install folder](images/guide/installer-folder.png)

5. On the last page, select **Create a desktop shortcut** if you want one,
   and leave **Run QLogg** selected to start QLogg. QLogg starts without
   administrator rights.

   ![Windows setup: last page with Run QLogg and the desktop shortcut box](images/guide/installer-finish.png)

For all users and for me only, setup adds a Start menu shortcut, QLogg under
**Open With** for `.log` and `.txt` files, and an entry in **Installed apps**:
**QLogg** for all users, **QLogg (current user)** for you only.

Setup refuses a folder QLogg cannot use, and **Next** on the folder page shows
the reason:

- A folder whose path holds characters outside the Windows code page for
  non-Unicode programs, such as a profile folder with a Japanese user name on
  an English system. For **For me only**, this can include the default folder.
  Install for all users, or choose a folder without those characters.
- For all users, a folder outside Program Files.
- For all users and for me only, a folder that holds a portable copy
  (`portable.txt` or `qlogg.conf`).
- For a portable copy, a folder that holds an installed QLogg, a folder under
  Program Files or Windows, or a folder you cannot write to.

To install without prompts, use silent setup, described in
`docs/installing.md`.

### Install on Linux from the package repository

The signed package repository serves amd64 and arm64 packages, and the
system's updates then keep QLogg current.

Debian and Ubuntu, releases:

```sh
sudo mkdir -p /etc/apt/keyrings
sudo curl -fsSLo /etc/apt/keyrings/ajdailey-packages.asc https://ajdailey.github.io/packages/ajdailey-packages.asc
sudo curl -fsSLo /etc/apt/sources.list.d/ajdailey.sources https://ajdailey.github.io/packages/ajdailey.sources
sudo apt update && sudo apt install qlogg
```

Fedora and RHEL, releases:

```sh
sudo curl -fsSLo /etc/yum.repos.d/ajdailey.repo https://ajdailey.github.io/packages/ajdailey.repo && sudo dnf install qlogg
```

For release candidates as well as releases, use the testing channel:

- Debian and Ubuntu: in the third command, replace `ajdailey.sources` at the
  end of the address with `ajdailey-testing.sources`.
- Fedora and RHEL: replace `ajdailey.repo` at the end of the address with
  `ajdailey-testing.repo`.

The package installs QLogg in `/opt/qlogg`, puts `qlogg` on the path, and adds
QLogg to the applications menu and under **Open With** for text and log files.

### Install a downloaded Linux package

QLogg needs the system GTK 3 libraries (`libgtk-3-0t64` or `libgtk-3-0` on
Debian and Ubuntu, `gtk3` on Fedora and RHEL). The package manager installs
them when they are missing and a package source is available.

- Debian and Ubuntu: `sudo apt install ./qlogg-<version>-linux-<arch>.deb`
- Fedora and RHEL: `sudo dnf install ./qlogg-<version>-linux-<arch>.rpm`

The result is the same as an install from the package repository, without the
automatic updates.

### Install on macOS

- **Homebrew**: run the following commands. `qlogg` is then on the path, and
  `brew upgrade` upgrades QLogg.

  ```sh
  brew tap ajdailey/tap && brew trust ajdailey/tap
  brew install --cask ajdailey/tap/qlogg
  ```

  For release candidates as well as releases, install `ajdailey/tap/qlogg@beta`
  instead. The two casks cannot be installed together.
- **Disk image**: open `qlogg-<version>-macos-<arch>.dmg` and drag QLogg onto
  the Applications folder beside it. To run `qlogg` from a terminal, link it
  onto the path:

  ```sh
  sudo ln -s /Applications/QLogg.app/Contents/Resources/bin/qlogg /usr/local/bin/qlogg
  ```

- **Zip**: extract `qlogg-<version>-macos-<arch>.zip` and run `QLogg.app`.

On macOS, settings are per user for every install type (see
[Settings folder](#settings-folder)).

### Use a portable copy

A portable copy keeps its settings, logs and cache in its own folder and
registers nothing with the system.

1. Extract `qlogg-<version>-windows-<arch>-portable.zip` or
   `qlogg-<version>-linux-<arch>-portable.tar.gz` into a folder that only
   your account can write to, such as one in your home or user folder. On
   Windows, **Portable** in setup gives the same result. In a folder other
   accounts can write to, such as one on a shared drive, QLogg logs a
   warning at each start ([Fix a settings folder that QLogg refuses](#fix-a-settings-folder-that-qlogg-refuses)).
2. Run `qlogg.exe` in the `qlogg` folder on Windows, or `qlogg/bin/qlogg` on
   Linux.

The folder holds `portable.txt`, which keeps QLogg's files in the folder. To
upgrade, extract the newer archive over the old folder: an archive holds no
`qlogg.conf`, so the settings stay.

The universal `qlogg-<version>.zip` runs on every platform with Java 21
installed: run `qlogg/bin/qlogg`, or `qlogg\qlogg.cmd` on Windows. It holds no
`portable.txt`, so it keeps its settings per user.

Keep the `lib` folder together: `lib/swt` holds the system libraries of each
platform. `qlogg.jar` without it, and the macOS app, unpack their libraries to
your account's cache folder at the first start. That folder must allow running
files: if it is on a file system mounted with `noexec`, QLogg does not start.
On Linux, `XDG_CACHE_HOME` sets another folder.

### Upgrade QLogg

| Install | Upgrade |
|---|---|
| Windows setup | Run the newer setup. It upgrades the existing install in place, including a portable folder |
| Package repository | The system's updates install the new version (`sudo apt upgrade`, `sudo dnf upgrade`) |
| Downloaded `.deb` or `.rpm` | Install the newer package with the same command |
| Homebrew | `brew upgrade` |
| Disk image | Drag the new QLogg onto the Applications folder and replace the old one |
| Portable copy | Extract the newer archive over the old folder |

An upgrade keeps your settings. On Windows, setup and the uninstaller stop when
QLogg is running from the install folder, with the message
`QLogg is running from <folder>. Close every QLogg window and click Retry, or click Cancel to leave QLogg as it is.`
They show the same prompt, naming the file, when another program holds a file
in the install folder open.

### Open files from the file manager

Installing QLogg never makes it the default program for a file type.

| System | How to open a file in QLogg |
|---|---|
| Windows | Right-click the file and choose **Open With** or **Open in QLogg**. On Windows 11, **Open in QLogg** is under **Show more options**. With several files selected, each opens in its own tab of one window |
| Linux | Right-click the file and choose **Open With**, then QLogg |
| macOS | Right-click the file and choose **Open With**, then QLogg, or drop the file on the QLogg icon in the Dock |

**Open in QLogg** opens the file in the running QLogg. Where `.log` files have
no default program, Windows asks which app to use the next time you open one.

A portable copy registers nothing. On Windows, run `register-associations.cmd`
in the `qlogg` folder to add **Open With** for `.log` and `.txt` files and
**Open in QLogg** for your account only. `register-associations /u` removes
them.

## Start QLogg

### Start QLogg for the first time

Start QLogg from the Start menu on Windows, the applications menu on Linux, or
the Applications folder on macOS, or run `qlogg` in a terminal.

Releases are signed. A downloaded copy can show one of these prompts at first
start:

| System | Prompt | Action |
|---|---|---|
| Windows | SmartScreen: "Windows protected your PC" | Choose **More info**, then **Run anyway** |
| Windows | "The publisher could not be verified", for `qlogg.cmd` from a zip extracted without unblocking it (**Properties**, **Unblock**) | Choose **Run** |
| macOS | macOS asks whether to open an app downloaded from the Internet | Choose **Open** |

The first start creates the settings folder (see
[Settings folder](#settings-folder)) and opens an empty window.

### Main window

![Main window with search results, marks and the overview bar](images/guide/main.png)

| Part | Shows |
|---|---|
| Toolbar | **Open**, **Reload** and **Follow**; the file's path, whose context menu copies the path or file name and opens the containing folder; **Stop**; the file's size (its tool tip shows when the file last changed), encoding and position; and the time of the current line ([Time of the current line](#time-of-the-current-line)) |
| Tab row | One tab per open file. See [Tabs](#tabs) |
| Log view | The file, with line numbers and mark bullets in the gutter |
| Overview bar | Beside the log view: matches and marks across the whole file. Click to go there |
| Search row | Below the splitter: the search field, its toggles and the context line counts ([Search and the filtered view](#search-and-the-filtered-view)) |
| Result tabs and filtered view | The lines the search found, the marked lines, or both |
| Status bar | Indexing progress, follow state, the compressed files a [rotated set](#open-a-log-with-its-rotated-files) leaves out, and notices. A **Warnings** link appears when QLogg logs a warning and opens **Help > Show Log** |

The first lines of a file show at once while indexing continues in the
background. `Esc` in the log view or **Stop** stops it, and the window stays
usable throughout.

Notices in the status bar:

- Each notice shows for 8 seconds.
- The result of a command you choose shows at once. Other notices, such as
  several at startup, show one after another, and a notice that a command's
  result interrupts shows again afterward.
- A repeat of a notice that is showing or waiting is skipped.

`+` and `-` in the log view resize the main view;
**View > Filtered View > Save Splitter Position** keeps the split. The filtered
view keeps at least three rows while the window has room for them. With no file
open, the log and results areas show the log views' background.

### Find a command or key

- **View > Command Palette...** (`Ctrl+Shift+P`, macOS: `Cmd+Shift+P`) lists
  every menu command with its menu path and keys. Type letters of the command's
  name in order, such as `gtl` for Go to Line. The first row is selected and
  the arrow keys move the selection; `Enter` or a double click runs the
  command. Commands that cannot run now are gray and list below the commands
  that can run with an equally good match.

  ![Command palette filtered by gtl](images/guide/palette.png)

- **Help > Keyboard Shortcuts** (`F1`) lists every key for your platform, with
  a filter and **Copy**. It updates when Preferences changes a key, and a cell
  cut off shows its full text as a tool tip. To change a key, see
  [Change key bindings](#change-key-bindings).

  ![Keyboard Shortcuts](images/guide/shortcuts.png)

- **Help > User Guide** opens this guide in its own window. On Linux with a
  portable copy or `--settings`, and when the window cannot show the guide in
  time, the guide opens in the application your system uses for web pages; if
  none opens it, a notice names the file. On Linux with GTK 4, a notice names
  the guide's file.
- **Help > Command-Line Options** shows the `qlogg --help` text.

On Linux, menus show modifiers in GTK's order, such as `Shift+Ctrl+T` for
`Ctrl+Shift+T`.

### Use QLogg with the keyboard or a screen reader

| Windows and Linux | macOS | Action |
|---|---|---|
| `F6`, `Shift+F6` | `F6`, `Shift+F6`; on a Mac keyboard `Fn+F6` unless the function keys act as standard function keys | Move the focus to the next or previous region: main view, filtered view, tab row, result tabs, search field |
| `Shift+F10`, the Menu key | `VO+Shift+M` (VoiceOver) | Open the context menu: in the log view below the current line, on a tab row for the selected tab. On Linux with GTK 4 only `Shift+F10` works |
| Arrow keys on the focused tab row | Arrow keys on the focused tab row | Select a tab and keep the focus on the tab row |

Clicking another tab focuses its log view. With VoiceOver, `VO+Shift+M` on a
tab selects that tab and opens its menu, and the focus stays on the tab row.

A screen reader reads the log view as "Log", the filtered view as
"Filtered results" with its match count, the overview bar as "Overview", the
column header as "Columns", each toolbar and tab row button by its name, and
each tab by its name, adding "selected" on the selected tab. VoiceOver reads no
tab position.

## Open files

### Open a file

Open a file in any of these ways. Each file opens in its own tab, and a file
already open shows its tab.

- **File > Open...** (`Ctrl+O`, macOS: `Cmd+O`), or **Open** in the toolbar.
- Drop the file on the window. A drop always copies, so the source never moves
  or deletes the file. Folders in a drop are not opened, and the notice
  `Folders are not opened` shows.
- **File > Recent Files**, **File > Recently Closed** or **File > Favorites**
  (see [Sessions and recent files](#sessions-and-recent-files)).
- The command line (see [Command line](#command-line)), or a file manager (see
  [Open files from the file manager](#open-files-from-the-file-manager)).
- **File > Open from Clipboard** (`Ctrl+V` in a log view, macOS: `Cmd+V`)
  opens the clipboard's text, up to 16 MiB, held in memory only.

On macOS and Windows, a name typed in another case, such as `APP.LOG` for
`app.log`, opens under its name on disk.

A file that does not open is reported as `Cannot open <name>: <reason>`, such
as `permission denied`, `its folder does not exist` or, on Windows,
`the path names a Windows device` for a name such as `CON` or `nul.txt`. The
message shows in a dialog when you opened the file, and in a status bar notice
when the command line, another launch or the session named it.
**Help > Show Log** keeps the message with the file's full path.

A file handed over by another launch, and the window raise that goes with it,
wait while a dialog is open.

### Reload a file

**View > Reload** (`F5`) or **Reload** in the toolbar reopens the shown file and
keeps its marks, mark comments and color labels.

### Choose the encoding

QLogg detects the encoding from the byte order mark and the content. A file
with no byte order mark that is neither UTF-16 nor valid UTF-8 opens in the
**Default encoding** on the **File** tab of **Tools > Preferences...**:
windows-1252 unless changed, which shows bytes 0x80 to 0x9F as characters such
as curly quotes and the euro sign.

To force another encoding, choose it from the **Encoding** menu, or
**Encoding > Other** for one not listed. **Encoding > Auto** returns to
detection. QLogg remembers the choice for the file, and the status bar shows
the encoding with `(forced)`. An encoding that QLogg cannot search is refused
with `<encoding> is not supported: QLogg cannot search files in this encoding`.

### Open a file in an editor

**File > Open in Editor** opens the shown file in the application the system
uses for plain text (`.txt` files). When no application is set for plain text,
the file opens in the application set for its own type, unless the system would
run it:

- Windows: a type that Windows runs, installs, mounts or applies, such as
  `.exe`, `.jar`, `.py`, `.msix`, `.iso` or `.theme`, or an extension in
  `PATHEXT`.
- Linux: a file with the execute bit.
- macOS: a type such as `.command`, `.terminal` or `.jar`, or a file with the
  execute bit.

Such a file is refused with the notice `<name> is a program; it is not opened`.
A program type that a program installed later registers to run is not on this
list.

### Open the path at the caret

**File > Open Path at Caret**, also in the log view's context menu, opens the
file whose path is at the caret, such as `logs/app.log` or
`C:\work\notes.txt`, in a tab, and goes to a trailing `:line`; a column after
it is ignored. A file already open shows its tab.

- A relative path is read from the folder of the shown file. Text from the
  clipboard takes absolute paths only.
- A Java stack frame such as `(Foo.java:42)` opens `Foo.java` only when it is
  beside the log.
- A path with spaces needs quotes around it. Otherwise the path ends at a
  space, a quote or one of `< > | ( ) [ ] { } , ; = * ?`, and a period or colon
  ending it is dropped.
- A web address is never opened, and a path naming no file shows a notice in
  the status bar.

## Move around a file

| Windows and Linux | macOS | Action |
|---|---|---|
| Arrow keys, `J`, `K`, `H`, `L` | Arrow keys, `J`, `K`, `H`, `L` | Move the current line, scroll sideways |
| `PgUp`, `PgDn` | `PgUp`, `PgDn` | Move one page |
| `Ctrl+Up`, `Ctrl+Down` | `Cmd+Up`, `Cmd+Down` | Scroll without moving the current line |
| `Ctrl+Home`, `Ctrl+End`, `Shift+G` | `Cmd+Home`, `Cmd+End`, `Shift+G` | First line, last line |
| `Home`, `0`, `^`, `$`, `End` | `Home`, `0`, `^`, `$`, `End` | Line start, line end, right edge of the text |
| `Ctrl+L` | `Cmd+L` | Go to a line |
| `Ctrl+Shift+L` | `Cmd+Shift+L` | Go to a time ([Go to a time](#go-to-a-time)) |
| `Alt+Left`, `Alt+Right` | `Ctrl+Cmd+Left`, `Ctrl+Cmd+Right` | Go back to the line before a jump, and forward again |
| `Ctrl+PgDn`, `Ctrl+PgUp` | `Cmd+PgDn`, `Cmd+PgUp` | Next and previous tab |
| `Space` | `Space` | Switch between the main and the filtered view |
| `Ctrl`+wheel, `Ctrl+=`, `Ctrl+-`, `Ctrl+0` | `Cmd`+wheel, `Cmd+=`, `Cmd+-`, `Cmd+0` | Zoom in, out, back to the Preferences size |
| `Alt`+wheel, `Shift`+wheel | `Option`+wheel, `Shift`+wheel | Scroll sideways, scroll by pages |
| `F11` | `Ctrl+Cmd+F` | Full screen |

**Help > Keyboard Shortcuts** lists every key, and [Menus](#menus) every
command.

### Two-stroke keys

Some commands use two keys in a row, starting with `Ctrl+E` (macOS: `Cmd+E`),
such as `Ctrl+E Ctrl+T` (macOS: `Cmd+E Cmd+T`) for line numbers. The status bar
shows `Ctrl+E -` (macOS: `Cmd+E -`) until the second key. The second key goes to
the two-stroke command even when a menu uses it: `Ctrl+E Ctrl+,` (macOS:
`Cmd+E Cmd+,`) goes to the previous mark and does not open Preferences.

`Esc`, a key with no two-stroke command, moving the focus out of the log view,
or 5 seconds without a key cancels it.

### Go back and forward

**Go > Go Back** and **Go > Go Forward** walk each tab's last 100 jumps. A jump
is one of these:

- **Go to Line**, a `+line:N` on the command line, **Go to Time**,
  **Go to Top** and **Go to Bottom**.
- **Find Next** and **Find Previous**, the next or previous mark, a
  **Marks List** row and a quick find match.
- A click or `Enter` on a filtered view row.

Scrolling and moving the current line are not jumps. A reload keeps the jumps,
and a shorter file moves those past its end to its last line. **Go Back** and
**Go Forward** are gray when there is no jump in that direction.

## Search and the filtered view

### Search a file

1. Type a pattern in the search field. **Search > Search Field**
   (`Ctrl+S`, macOS: `Cmd+S`) moves the focus there.
2. Press `Enter` or click **Search**.

Matching lines appear in the filtered view below the main view, and the status
bar shows the count, such as `1,204 matches`. **Stop** stops a running search.
A click on a filtered view row goes to the line in the main view.

To step through the matches:

| Windows and Linux | macOS | Action |
|---|---|---|
| `F3`; in a log view also `N`, `Ctrl+G` | `Cmd+G`, `F3`; in a log view also `N` | Next match |
| `Shift+F3`; in a log view also `Shift+N`, `Ctrl+Shift+G` | `Cmd+Shift+G`, `Shift+F3`; in a log view also `Shift+N` | Previous match |

### Search options

The toggles beside the search field change the next search. The keys work in a
log view, and **Search > Search Options** holds the same settings.

| Toggle | Key | Effect |
|---|---|---|
| **Match case** | `4` | Case-sensitive search |
| **Regex** | `5` | Java regular expression; off, plain text |
| **Whole word** | | The match must be a whole word |
| **Inverse** | `6` | Lines that do not match |
| **Combine** | `7` | Expressions such as `"error" and not "retry"` ([Combine search terms](#combine-search-terms)) |
| **In selection** | | Only the selected lines |
| **Auto-refresh** | `8` | Search lines appended to a growing file |
| **Keep results** | `9` | The next search adds a result tab instead of replacing the results |
| **Range** | | Every line from a line matching the pattern through the next line matching the range end ([Search a range of lines](#search-a-range-of-lines)) |

### Combine search terms

With **Combine** on, a search text containing a double quote is an expression:
terms in double quotes (`\"` is a quote inside a term), joined by the operators
below and grouped with parentheses. Operator words are not case-sensitive, and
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

For column terms such as `level:"ERROR"`, see [Search columns](#search-columns).

### Limit a search and choose what the filtered view lists

- **Search > Search Limits > Set Search Start** and **Set Search End** limit
  every search to the lines between. **Clear Search Limits** removes the limit.
- The filtered view lists **Marks and matches**, **Marks** or **Matches**
  (`1`, `2`, `3`; `V` and `Shift+V` cycle). The same choices are under
  **View > Filtered View**.
- `Shift+A`, `Shift+E` and `Shift+R` add the selected text to the search,
  exclude it, or replace the search with it. With
  **Search at once after add, exclude and replace** on in Preferences, the
  search then runs.

### Search history and predefined filters

- The search field's drop-down recalls earlier patterns. Each search that runs,
  including selected text added with `Shift+A`, `Shift+E` or `Shift+R`, is
  saved to the history in `qlogg.conf`.
- **Search > Edit Search History...** edits the history, and
  **Search > Clear Search History** removes it.
- **Tools > Predefined Filters...** stores named patterns, with **Import...**
  and **Export...**. A click on a filter's **Regex** box, or `Space` on the
  selected filter, switches it between a regular expression and plain text.
  **Tools > Save as Filter** saves the current search.

### Keep and close result tabs

- **Search > Clear Results**, or the close button on the **Results** tab,
  stops the shown tab's search and empties its results. Kept result tabs stay.
- A kept result tab's close button removes that tab.
- A result tab's context menu holds **Close**, **Close Others** and
  **Close All**, which act as the close buttons do, **Keep Results**, and
  **Filter to Tab** for that tab's results.

### Show context lines

The two number fields after the pattern set the context lines: the filtered
view lists that many lines above and below each result, on a shaded
background, with a rule above each group.

- Counts, the next and previous match keys, the overview bar and the bullets in
  the margin use the results only.
- A kept result tab keeps the counts its search ran with; a changed count
  applies to the next search.
- The context lines after the last result fill in as the file grows, with or
  without **Auto-refresh**.

### Search a range of lines

With **Range** on, a field for the end pattern appears beside the pattern. The
results are every line from a line matching the pattern through the next line
matching the end, both lines included.

- A range still open at the end of the file runs to the end and, with
  **Auto-refresh**, extends as the file grows.
- **Inverse** lists the lines outside the ranges.
- The search start, end and **In selection** limits apply as for any search.
- **Search > Select Range Around Line** (`Ctrl+R` in a log view, macOS:
  `Cmd+R`) selects the range around the current line of the main view: the
  nearest line at or above it that matches the pattern, through the next line
  matching the end, or the last line when none does.

### Open results in a filter tab

**Search > Filter to Tab** opens the shown results as a tab of their own, to the
right of the tab they came from, after that tab's other filter tabs. The search
must have run to its end; otherwise the notice
`Filter to Tab needs a search that ran to its end.` shows. The tab is named
after the file and the search, such as `app.log: ERROR`. Its tool tip lists the
searches from the file down, and the status bar shows its row count.

- A filter tab lists the lines the search found, with their line numbers in
  the file. It grows as the file grows, whatever the **Auto-refresh** setting.
  A search stopped by the result or memory limit, or limited to end before the
  end of the file, does not grow, and the tool tip says `Does not grow`.
- A search in a filter tab searches its lines only. **Filter to Tab** there
  makes a filter tab of a filter tab; each searches the one it came from.
- In column view on a multi-line format, a search in a filter tab tests the
  records holding its lines, so a tab made from a text view search of
  continuation lines finds their records.
- Marks belong to the file: a mark set in a filter tab marks that line in
  every tab of the file. Next and previous mark, the filtered view's **Marks**
  mode and the **Marks List** show the marks among the tab's lines.
- **Go > Locate Source Line** (`Shift+L` in a log view, or `Ctrl+E Ctrl+L`,
  macOS: `Cmd+E Cmd+L`) shows the current line in the tab the filter tab came
  from, raising its window if it is in another one. **Go Back** returns to
  where that tab was.
- **Go to Time** goes to the last line of the tab at or before the time.
  Folding is off in a filter tab.
- Closing the file's tab closes its filter tabs. Closing a filter tab keeps the
  filter tabs made from it; they search the tab it came from instead.
- **Reload**, and a file that is truncated, replaced or rolled over, rebuild
  every filter tab from its search, with one notice.

### Search all open files

**Search > Search All Open Files** (`Ctrl+Shift+S`, macOS: `Cmd+Shift+S`) runs
the search in every tab, and each tab's filtered view gets the results for its
file. It ignores **In selection**; each tab's search start and end lines apply.
The **Search in Open Files** window lists each file with its match count and
state under a summary. Choosing a row shows that tab, and **Stop** stops every
file's search.

### Search a folder

**Search > Search in Folder...** searches the files of a folder without opening
a tab for each.

1. Select **Search > Search in Folder...** (`Ctrl+Shift+F` or
   `Ctrl+E Ctrl+D`; macOS: `Cmd+Shift+F` or `Cmd+E Cmd+D`). The window opens
   with the last search of this run. Before the first one, it takes the folder,
   **File names**, **Include subfolders** and **Exclude** of the last folder
   search, kept between runs, and the shown tab's search text and toggles; with
   no folder kept, the shown file's folder.
2. Set the fields:
   - **Folder**: the folder to search, or **Browse...**.
   - **File names**: patterns with `*` and `?` wildcards, separated by `;`.
     The default `*.log*` matches a log and its rotated copies.
   - **Exclude**: patterns in the same form, for files to leave out, such as
     `*.gz` for compressed rotations.
   - **Include subfolders**: also search the folders below it. Links to
     folders are not followed.
   - **Search**: the search text.
3. Click **Search**. The busy cursor shows on the main window and the
   **Search in Folder** window while the search runs, and **Stop** stops it.

![Search in Folder results, with a compressed file shown as Not text](images/guide/folder-search.png)

The upper table lists each file with its matches. Selecting a file lists its
matching lines below, with a control character shown as its code, such as
`<1B>` for ESC. Double-click a line, or press `Enter`, to open the file at that
line, or to go there in the tab that already shows it. A line of a file in an
open rotated set goes to that line in the set's tab, once the set has loaded
that far.

- Compressed or binary files show **Not text**. A file that cannot be read
  shows why, such as **Access denied** for a folder or file your account cannot
  read.
- A symbolic link to another computer (a network share on Windows, a path under
  `/net` on Linux and macOS) shows **Not read: link to another computer**. Open
  the file itself to read it. In a folder that is itself on a share or under
  `/net/<host>`, links to that same share or host are searched, and links to
  others are not.
- When the matching lines fill the memory set aside for results, the oldest
  unpinned earlier result set is dropped first, with a notice. When none is
  left, the search stops and says so; narrow the search or the file names.
- **Results** lists the last ten searches, newest first, while QLogg runs;
  choosing one shows its files. **Pin** keeps a search past the ten, **Clear**
  drops the shown one and **Clear All** drops every one.
- Closing the window stops a running search and keeps the results.

`F4` and `Shift+F4` (**Search > Next Folder Match** and
**Previous Folder Match**) go to the next and previous matching line of the
shown results, across files, opening the file as a double-click does. They work
in the **Search in Folder** window and in the main window. Selecting a file
starts the next step there. Passing the last or first line wraps around with a
notice.

## Marks and quick find

### Mark lines

`M` marks or unmarks the selected lines (**Go > Mark or Unmark**), and a click
in the bullet column marks one line. `]` and `[` go to the next and previous
mark. Marks show in the gutter, the overview bar and the filtered view.

### Comment on a mark

1. Select **Go > Edit Mark Comment...** (`Shift+M`). It asks for a comment on
   the current line.
2. Type the comment and click **OK**. A line without a mark is marked. An empty
   comment keeps the mark without one.

A commented mark has a square bullet, and the pointer over it shows the
comment. Unmarking a line drops its comment. A comment is one line of at most
200 characters, and a file keeps at most 1,000 comments.

### List the marks

**Go > Marks List...** lists the shown tab's marks with line number, comment
and the start of the line, and follows the tab you show. It lists the first
10,000 marks.

- `Enter`, a double click or **Go to Line** goes to the line.
- `Delete`, `Backspace` or **Remove Marks** removes the selected marks.
- `F2` or **Edit Comment** edits a comment.

### Find text with quick find

Quick find searches the shown view from the current line without changing the
filtered view.

1. Open the quick find bar: **Search > Find...** (`Ctrl+F`, macOS: `Cmd+F`),
   `'` to search forward or `"` to search backward. A selection within one
   line, up to 1,000 characters, goes into the field.
2. Type the text. With **Search while typing** on, the bar moves as you type. `Enter`
   finds the next occurrence in the direction the bar opened with.
3. Press `Esc` to close the bar.

**Match case** is off by default. `*` and `/` find the selected text forward
and backward.

## Highlighters and color labels

### Configure highlighters

![Highlighters dialog](images/guide/highlighters.png)

A highlighter set is a list of rules. Each rule has a pattern, plain text or a
regular expression, that colors the whole line or only the matched text, with
optional capture groups, opacity and color variance. The higher rule in the
list wins.

1. Select **Highlighters > Configure Highlighters...**.
2. On the **Highlighter Sets** tab, select or add a set under **Sets**, then
   add rules under **Highlighters (the higher one wins)**.
3. Set the rule's pattern, **Ignore case**, **Color the whole line**,
   **Text color**, **Background**, **Opacity (0-255)** and
   **Color variance (%)**, and click **OK**.

- Several sets can be active at once from the **Highlighters** menu.
- **Highlighters > Automatic Highlighters...** picks a set when a file opens.
  The first matching rule wins: **File name** patterns use `*` and `?`
  wildcards, and **First line** patterns are regular expressions.
- **Import...** and **Export...** in the dialog read and write sets.
- **Highlighters > Highlight Search Matches** colors the last search's
  matches; the **Match Highlight** tab sets the color.

### Label text with a color

Color labels color every occurrence of the selected text.

| Windows and Linux | macOS | Action |
|---|---|---|
| `Ctrl+D` | `Cmd+D` | Label the selection with the next color |
| `Ctrl+Shift+1` to `Ctrl+Shift+9` | `Cmd+Shift+1` to `Cmd+Shift+9` | Label it with a given color |
| `Ctrl+Shift+D`; on Linux also `Ctrl+Shift+0` | `Cmd+Shift+D`, `Cmd+Shift+0` | Clear the color labels |

**Highlighters > Color Label** and the log view's context menu list the labels
by name. The **Color Labels** tab of **Configure Highlighters...** names them
and sets which take part in the **Next Color Label** cycle (`Ctrl+D`). On
macOS, `Cmd+Shift+3`, `Cmd+Shift+4` and `Cmd+Shift+5` take screenshots; set
those labels from **Highlighters > Color Label**.

### Syntax colors

QLogg colors the structure of every log line: timestamps, levels (error,
warning, info, debug, trace), `[thread]` groups, stack frames and `Caused by`
lines, exception and class names, web addresses, the names in `key=value`
pairs, and quoted strings. **View > Syntax Colors** turns this on or off for
every open file; it is on by default.

- A row colored by a whole-line highlighter shows no syntax colors.
- A highlighter span, a color label, a search match or the selection shows its
  own text color, or the plain text color, over the text it covers.
- Each view color scheme has its own syntax colors.

### Act on appended lines

A highlighter rule can also act on lines appended to an open file. In
**Configure Highlighters...**, set the actions under **On appended lines**:

| Action | Effect |
|---|---|
| **Stop following** | Follow turns off. The status bar names the rule, and a tab that is not shown gets the purple dot |
| **Set mark with comment** | The line is marked. A comment on the line stays; otherwise the comment is the template with its placeholders expanded |
| **Do not light the tab dot** | The line does not count as new, and a search match on it does not count as a new match |

Every matching rule of an active set acts, whatever its position in the list.
Lines already in the file when it opens or reloads never trigger.

A comment template expands these placeholders:

| Placeholder | Expands to |
|---|---|
| `%L` | Line number |
| `%F` | Full path |
| `%P` | Folder |
| `%N` | File name |
| `%M` | File name without its extension |
| `%E` | Extension |
| `{regex}{replacement}` | The line with every match of `regex` replaced; `$1` is the first group, so `{.*user=(\w+).*}{$1}` gives the user name |

A template whose regular expression fails is kept as typed. A comment keeps its
first 200 characters.

**Note:** The session file `qlogg_session.conf` saves these comments with the
other mark comments, so a `{regex}{replacement}` template writes log text
there.

## Follow a growing file

### Follow a file

**View > Follow File** (`F`, `F10`, **Follow** in the toolbar, or `-f` on the
command line) keeps the end of the file in view as lines arrive.

- Scrolling up stops following. Scrolling down past the last line starts it
  again while **View > Follow on Overscroll** is on.
- **View > Follow New Files** follows every file as it opens.
- The status bar shows `Following`.

A tab that is not shown gets a dot when its file grows:

| Dot | Meaning |
|---|---|
| Green | New lines. A reload or truncation counts as new lines |
| Orange | The tab's search, with **Auto-refresh** on, found new matches |
| Purple | A highlighter rule stopped follow ([Act on appended lines](#act-on-appended-lines)) |

Showing the tab clears the dot.

### Rotation and deletion

A file that is truncated, replaced or rotated reopens by name with its results
cleared, and a notice names it. A search with **Auto-refresh** on runs again.

A deleted file keeps its content on screen until a file with that name appears
again, and the status bar shows `File missing`. With
[Keep file closed](#keep-file-closed) on, only the lines already read stay.

When the file cannot be opened at that moment, for example between a log
rotator's rename and its create, the tab keeps its content, shows one notice,
and the status bar shows `Waiting to reopen` in place of `Following`. QLogg
tries again at each check of the file, once a second by default, and following
resumes when the file opens.

### Open a log with its rotated files

**File > Include Rotated Files**, or `--rotated` on the command line, shows a
log and its rotated files as one tab: `app.log` with `app.log.1`, `app.log.2`,
or dated names such as `app.log-20261125` and `app-2026-11-25.log`.

- Opening `app.log.1` this way opens the whole set. On macOS and Windows,
  `APP.LOG.1` opens it too, and the tab uses the names as they are on disk.
- The files run oldest first by modification time, with the active file last.
  A plain open of the active file shows the set's tab.
- Choosing the item again shows the newest file alone. Marks, mark comments and
  the caret move with their lines either way.
- The tab reads `app.log +2`, counting the files before the active one, and its
  tool tip lists each file with its size and modification time.
- Line numbers run through the whole set, and **Go to Line** and `+line:N` use
  them. The position field adds the current line's file and its line in that
  file, such as `app.log.1:1,204`, and a rule marks where each file starts.
- A set shows at most 100 files. Older files, files in another encoding and
  compressed files (`.gz`, `.zip` and the like) are not shown. A notice counts
  each kind, the tool tip names them, and the status bar counts compressed
  files.
- A rotated file that is a symbolic link to another computer is left out
  without a notice, unless it is the file you open. In a folder on a share or
  under `/net/<host>`, links to that same share or host are included.

The set follows its log through rotation:

- When the rotator renames the files, or copies and truncates the active one,
  line numbers stay.
- When a file leaves the set or the order changes, the tab reloads with its
  lines renumbered. Marks, comments, color labels, the caret and **Go Back**
  move with their lines, a following tab keeps following, a search with
  **Auto-refresh** on runs again, and filter tabs follow. A notice names the
  files that left and counts the marks that left with them.

A set opens at its end and follows; it remembers no position. When QLogg
restores a session, a set follows only if it did when you quit. Its session marks are kept
per file and find the file again after a rotation between sessions; marks on a
file that left the set are counted in a notice. **Recently Closed** and
**Reopen Closed Tab** reopen a set as a set.

### Keep file closed

**Keep file closed** opens a file only for each read instead of holding it open
while its tab is open, so a program that rotates its log by renaming can do so
while the log is open in QLogg.

| System | Default | Reason |
|---|---|---|
| Windows | On | A file held open can refuse a rename over it. Windows 11 build 26300 allows renaming and deleting a held file |
| Linux, macOS | Off | A rename over an open file succeeds |

With it on, the earlier content of a rotated, moved or deleted file cannot be
read: only lines already read stay on screen, and a deleted file shows a
notice. A rename that lands during a read is still refused, and a retry
succeeds.

To change it, select **Tools > Preferences...**, then the **Advanced** tab, and
set **Keep file closed: open a log only while reading it**, or set
`follow.keepClosed=false` in `qlogg.conf`. A change applies to files opened or
reloaded afterward.

## Timestamps

![Time of the current line and the time across a selection](images/guide/timestamps.png)

### Timestamp formats QLogg detects

QLogg finds the timestamp at the start of each line when a file opens:

- ISO 8601 (`2026-03-01 05:00:00.002`, with `T`, a comma or a zone offset).
- Dates with slashes or dots, and `01 Mar 2026`.
- Syslog (`Mar  1 05:00:00`) and Common Log Format.
- Java logging (`Mar 01, 2026 5:00:00 AM`).
- Epoch seconds or milliseconds.
- Serilog compact JSON (`"@t"`) and log4j XML events (`timestamp="..."`).

A line without a timestamp, such as a stack trace line, takes the time of the
line above it. A file without timestamps leaves the time field empty and
disables the timestamp commands.

### Time of the current line

The time field at the end of the toolbar shows the current line's time. Its
tool tip names the format, the time zone and the offset, and a click opens
**Go to Time**.

### Time across a selection

Within one line the position field counts the selected characters, a tab or
a control character being one, for example `Sel 3 characters`. With several lines
selected, it adds the time from the first to the last selected line, for
example `Sel 4 lines  +00:01:23.456`, or `+2d 03:00:00.000` past a day. A
negative time means the lines are out of order. In the filtered view the lines
are the selected rows' lines.

### Choose a timestamp format

**View > Timestamps > Format** picks another format, or **None**. QLogg
remembers the format for each file.

To define your own format:

1. Select **View > Timestamps > Edit Formats...**.
2. Fill in **Name**; **Find (regular expression with a group named ts)**,
   whose `ts` group finds the time in the first 256 characters; and
   **Pattern**, such as `yyyy-MM-dd HH:mm:ss.SSS`.
3. Check the value the dialog reads from the current line, shown as
   `Caret line: <time>`, and click **OK**.

### Set the time zone

Times without a zone are read in the zone set in
**View > Timestamps > Time Zone...** for the file, else `time.zone` in
`qlogg.conf`, else the system zone. Times show in `time.displayZone`, else the
system zone, so files written in different zones compare on one clock.

### Shift the times of a tab

**View > Timestamps > Time Offset...** shifts every time the tab shows. Enter
the offset as `[+-][d.]HH:mm:ss[.fff]`, or the time the current line should
show; zero clears it. The line text does not change. The session and a reload
keep the offset.

### Go to a time

1. Select **Go > Go to Time...** (`Ctrl+Shift+L`, macOS: `Cmd+Shift+L`), or
   click the time field.
2. Enter `yyyy-MM-dd HH:mm:ss`, or `HH:mm:ss` on the current line's date, with
   an optional fraction, and click **OK**.

QLogg goes to the first line with that time, else the last line before it, and
stops following. A time before the first line goes to the first line, with the
notice `The time is before the first timestamp; showing the first`.

A file whose timestamps go backward, such as two logs joined together, is
searched line by line with progress in the status bar and the notice
`Timestamps are not in order; searched every line`. QLogg finds such a file by
sampling it, so a short out-of-order stretch can go unnoticed, and
**Go to Time** can then land beside that stretch instead of on the time.

While a go to time runs, `Esc` stops it and any running mark, copy or save;
loading goes on until a second `Esc`.

### Scroll all tabs to a time

**Go > Scroll All Tabs to This Time**, also in the log view's context menu,
moves every other tab with a timestamp format, in every window, to the current
line's time and stops its following. Each tab applies its own time offset.

### Keep tabs on one time

**Time Sync**, in the tab and log view context menus, keeps tabs on one time.
Check another tab to join it: that tab moves to this tab's time, or, when it is
in a group already (its number shows beside it), this tab joins and moves to
its time.

- Moving the current line in a member moves the others shortly after; a
  hidden tab moves too.
- A move reaching a member stops its following, but following in a member
  moves nobody.
- The tab's tool tip shows its group.
- Uncheck a tab or choose **Leave Time Sync** to leave. A group left with one
  tab ends.
- Groups survive a reload and a move to another window, and the session keeps
  them.

### Show the time spread

**View > Timestamps > Time Spread** shades the overview bar by how the lines
spread over time, for every open file with a format. **Off** is the default.

| Mode | Shades rows |
|---|---|
| **Activity** | Where lines come at least twice as fast as the average |
| **Pauses** | That span at least twice the average time |

The color deepens at 4, 8 and 16 times. Purple rows are places where the time
goes backward. A click still goes to the line under the pointer. A growing file
updates at most every 2 seconds.

![Time spread, Activity: the burst of lines shows dark in the overview bar](images/guide/time-spread-activity.png)

![Time spread, Pauses: each long gap shows as a line in the overview bar](images/guide/time-spread-pauses.png)

## Fold multi-line entries

![Collapsed stack traces](images/guide/folds.png)

A fold hides an entry's continuation lines, such as a stack trace, under its
first line.

| Windows and Linux | macOS | Action |
|---|---|---|
| `Alt+Backspace` | `Option+Backspace` | Collapse or expand the entry at the current line (**View > Folding > Toggle Fold**) |
| `Ctrl+E Ctrl+C` | `Cmd+E Cmd+C` | Collapse every entry as it scrolls into view (**Fold All**) |
| `Ctrl+E Ctrl+X` | `Cmd+E Cmd+X` | Expand every entry (**Unfold All**) |

- Going to a line, a match or a mark inside a collapsed entry expands it.
- Copy, mark and save skip hidden lines.
- The overview bar shrinks a collapsed entry to one line and shows its hidden
  matches and marks there; a click on it leaves the entry collapsed.

### Change the fold rules

By default a line continues the entry above it when it starts with white
space, `at `, `Caused by:` or `... N more`. To change the rules for every file:

1. Select **Tools > Preferences...**, then the **Folding** tab.

   ![Preferences, Folding tab](images/guide/options-folding.png)

2. Set one of these:
   - **Entry start pattern**: every line it does not match continues the entry
     above. A pattern such as `^\d{4}-\d{2}-\d{2}` suits logs whose entries
     start with a date.
   - **Continuation patterns**, one per line, used while the entry start
     pattern is empty: a line matching any of them continues the entry above.
3. Click **OK**. Changing the patterns expands every fold.

Patterns are Java regular expressions found anywhere in the line, so anchor
them with `^`. A pattern that is not valid is refused with the reason.
**Restore Defaults** brings the built-in rules back.

## Column view

![A CSV file in column view](images/guide/columns-csv-light.png)

Column view splits each line into cells under a header of column names.

### Column formats

QLogg detects these formats when a file opens:

| Format | Detected by |
|---|---|
| CSV | A `.csv` name and the same field count on most lines; the first line names the columns unless a field in it is empty, repeated, a number or a time |
| TSV | As CSV, with a `.tsv` or `.tab` name |
| Apache access log | Common or combined format lines |
| Serilog compact JSON (CLEF) | JSON objects with an `@t` time |
| log4j XML | `<log4j:event>` elements, one event over several lines |

A file in a detected format opens in column view while
**Open a file in a detected column format in column view** is on, on the
**View** tab of **Tools > Preferences...**; it is on by default. Text files
match no format and open as text.

### Choose the view of a file

**View > Columns** chooses the view of the tab's file, and QLogg remembers the
choice for the file:

- **Text**, **CSV**, **TSV**, **Apache Access Log**, **Serilog CLEF**,
  **log4j XML** and **Timestamp** are radio items; the checked one is the tab's
  view. **Timestamp** splits each line into its timestamp and the rest, and
  needs a timestamp format; QLogg never detects it.
- **Toggle Columns** (`Ctrl+E Ctrl+K`, macOS: `Cmd+E Cmd+K`) switches between
  text view and the detected or last chosen format.
- **First Line Is Header**, for CSV and TSV: on, the first line names the
  columns and is not a row; off, the columns are numbered and the first line
  is a row. The view keeps its top row, or shows the first line at the top
  when it was at the top.
- A filter tab and a rotated set use the format of the file they show, and a
  choice in either applies to that file.

The log view's context menu has the same **Columns** submenu.

### Rows and cells

- A row is a record: a log4j event, or a CSV record whose quoted field holds a
  line break, is one row. Line numbers stay the file's.
- A CSV or TSV header line is not a row; the header shows its names. Text
  view shows it as line 1. In a rotated set each later file's header line
  shows as a shaded row.
- The Time cell shows the time in the display zone with the tab's time offset.
  Level cells take the level colors of [Syntax colors](#syntax-colors).
- A line that does not parse spans the row.
- `Left` and `Right` move the current cell, and `Home` and `End` move to the
  first and last.
- Text wrap, **Wrap Line**, block selection, folding and **Show Whitespace**
  are off.

![A CLEF file in column view, Dark](images/guide/columns-clef-dark.png)

### Change the column layout

The header sets the cells for every file of the format:

- Drag the rule after a name to resize the column, to at least 2 characters
  of text. Double-click it to fit the column to the shown rows.
- The header's context menu shows or hides each column, and holds
  **Hide Column**, **Freeze Columns Up To Here**, **Unfreeze**,
  **Fit Columns**, **Reset Columns** and **Search in Column**. Frozen columns
  stay at the left while the rest scroll.
- QLogg stores widths, hidden columns and the frozen count per format, by
  column name, for up to 256 names. A column without a stored width fits the
  first rows read.

### Search columns

In column view, the **Column** drop-down beside the search field limits the
search to one column: **All Columns**, then the tab's column names.
**Search in Column** in the header's context menu sets it and moves to the
search field. The result tab shows the column, such as `[level] ERROR`.

With **Combine** on, a term can name its own column before its quote, by name
or number: `level:"ERROR" and message:"timeout"`.

- A name starts with a letter, `_` or `@` and holds letters, digits, `_`, `@`,
  `.` and `-`. Reach any other column, such as `User agent`, by its number.
- The drop-down applies to every term without a column.
- A search naming a column the tab does not have stops with
  `No column level in this view`, in text view too. **Search All Open Files**
  reports it for each tab, and **Search in Folder** refuses column terms.
- **Save as Filter** from a drop-down search saves the text with the column as
  a prefix, `level:"ERROR"`. Such a filter turns **Combine** on when the
  filters menu adds it.

On a multi-line format the record is the unit: a match anywhere in an event
lists the event. A range search there cannot use column terms, and context
lines are off.

### Highlighters in columns

The **Column (empty for the whole row)** field in
**Configure Highlighters...** names the column a rule tests, picked from the
shown tab's names or typed.

- A rule that colors the line tests that column's value.
- A rule that colors matches colors them inside that column's cells.
- Without a column, a match colors inside each cell.
- Text view ignores the field.

### Copy and save columns

| Command | Copies |
|---|---|
| **Edit > Copy** (`Ctrl+C`, macOS: `Cmd+C`) | The selected rows' shown cells, tab-separated; a tab, line break or backslash in a value is written `\t`, `\n` or `\\` |
| **Edit > Copy with Line Numbers** | The same, each row's first line number first |
| **View > Columns > Copy Raw Lines** | Every line of each selected row as in the file |
| **View > Columns > Copy Cell** | The current cell's full value |

**Save Selection to File...** and **Save Filtered Results to File...** ask for
the form as the file type: **Columns, tab-separated (.tsv)** or
**Original lines (.txt)**. The proposed name is the file's with a `.tsv`
extension in place of its own, such as `orders.tsv` for `orders.csv`.

**View > Columns > Show Record** opens the current row as one `Name: value`
line per column, full values included.

## Copy and save lines

### Select lines

- Drag, or use `Shift` with the arrow keys. `Ctrl+A` (macOS: `Cmd+A`) selects
  all.
- `Alt`-drag (macOS: `Option`-drag), `Alt+Shift` with the arrow keys (macOS:
  `Option+Shift`), or **Edit > Block Selection** selects a rectangle of
  columns.
- **Edit > Set Selection Start** and **Set Selection End** select the lines
  between two chosen lines.

### Copy and save the selection

- **Edit > Copy** (`Ctrl+C`, macOS: `Cmd+C`) copies the selection, or the
  current line without one. **Edit > Copy with Line Numbers** puts each line's
  number in front.
- **File > Save Selection to File...** and
  **File > Save Filtered Results to File...** write the lines to a file in
  UTF-8. A file they replace keeps its permissions.

`Esc` stops a copy or save that is still running; a stopped save writes no
file. One copy or save runs at a time. Both take the first MiB of a longer line,
and the saved notice counts the lines cut, such as
`Saved 120 lines to <file>; 2 lines cut at 1 MiB`. A copy or save fails when the
file became shorter while it was read.

## View options

### Display options

The **View** menu holds:

- **Line Numbers** (`Ctrl+E Ctrl+T`, macOS: `Cmd+E Cmd+T`) and
  **Line Numbers in Filtered View**.
- **Text Wrap** (`W`) and **Wrap New Files**.
- **Wrap Line** (`Shift+W`).
- **Show Whitespace**: markers for tabs, trailing spaces and line ends.
- **Hide ANSI Colors**: hides ANSI color sequences for display, copy and
  search.
- **Syntax Colors** ([Syntax colors](#syntax-colors)).
- **Overview Bar**.
- **Zoom In**, **Zoom Out** and **Reset Zoom** (see
  [Change the log view font](#change-the-log-view-font)).
- **Theme** ([Change the theme](#change-the-theme)).

### Wrap one long line

With text wrap off, a line that runs past the right edge shows a chevron in a
narrow strip there. Click it, or press `Shift+W` on the current line, to wrap
that one line in place; the chevron on its first row, or `Shift+W` again,
unwraps it. Each view wraps one line at a time. Text wrap and a reload unwrap
it, and a new search unwraps the filtered view's line.

### Control characters

Both views show a control character (any below a space except tab, DEL, and
0x80 to 0x9F) as its hex code in a small box, such as `1B` for escape, two
columns wide. Copy, save and search keep the character itself.

A file name with a bidirectional control character, which can reverse how the
rest of the name reads, shows each one as its code, such as `<U+202E>`. Tab
titles and their tool tips, the window title, the toolbar path, menus, and the
**Switch to File**, **Search in Open Files** and **Search in Folder** windows
show names this way.

## Scratchpad

**Tools > Scratchpad...** holds text tabs.

- `Ctrl+Z` in a log view (macOS: `Cmd+Z`) appends the selection to the
  scratchpad, and `Ctrl+Shift+Z` (macOS: `Cmd+Shift+Z`) replaces its text.
- The **Transform** menu acts on the selection, or on the whole tab without
  one: **To Base64**, **From Base64**, **To Hex**, **From Hex**,
  **URL Decode** (`+` is a space), **Format JSON**, **Format XML**,
  **JSON Unescape** and **XML Unescape**.
- The line under the tabs shows the selection's CRC32, number base and epoch
  time.

**Format JSON** and **Format XML** change only the whitespace between items,
two spaces per level:

- Strings, comments, element text, CDATA and `xml:space="preserve"` content
  stay as written; JSON `//` and `/* */` comments are kept.
- Malformed or truncated input is left unchanged, and the line under the tabs
  names the first error with its line and column.
- **Format XML** refuses an unterminated tag, quote, comment, CDATA section,
  processing instruction or DOCTYPE, an end tag that does not match, and an
  element left open. It does not validate the XML otherwise.

**JSON Unescape** reads the escapes of a JSON string's content (without its
quotes) and refuses a malformed one. **XML Unescape** replaces the XML and
HTML 4.01 named entities and numeric references and leaves anything else as
written.

## Sessions and recent files

### Session restore

QLogg restores the last session at start when no file is given, while
**Load the last session at startup** is on, on the **General** tab of
**Tools > Preferences...**. The session holds every window open when QLogg
ended: the tabs of each window, the shown tab, tab names, follow, marks, mark
comments, time offsets, Time Sync groups, and each window's position, size,
maximized state and **Always on Top**.

- A window you close before the last one is not restored. To bring every
  window back, quit with **File > Exit** (macOS: **Quit** in the QLogg menu)
  while they are open.
- `-s` and `-n` on the command line decide for one run.
- A start that does not restore the session, as with files on the command line
  or `-n`, does not save its tabs either, so the saved session stays as it was.
- With `-s` and files on the command line, the files open after the session and
  the last one that opens is the shown tab. A file the session already has
  keeps its one tab. Until they open, the title bar shows only QLogg.
- A filter tab is saved as the tab it came from and its search, and runs the
  search again at start.
- A session keeps at most 1,000 mark comments over all tabs; a notice counts
  any left out.

Each file's position and forced encoding are remembered. A `+line:N` on the
command line wins over the position.

### Reopen recent and closed files

- **File > Recent Files** lists recent files. **Clean Up** drops missing ones
  and **Clear Recent Files** empties the list.
- **File > Reopen Closed Tab** (`Ctrl+Shift+T`, macOS: `Cmd+Shift+T`) takes the
  newest file off **Recently Closed** and opens it.
- **File > Recently Closed** lists the last 20 files whose tabs you closed. A
  reopened file returns to its position, and **Clear Recently Closed** empties
  the list.
- **Open All** on either list opens every listed file and names any it could
  not open.

![File > Recently Closed](images/guide/recently-closed.png)

### Favorites

**File > Favorites > Add to Favorites** and **Remove from Favorites** change
the list; choose a file in **File > Favorites** to open it.

### After an internal error

When QLogg closes on an internal error, it writes the error to
`logs/crash-<time>-<pid>.log` in the settings folder, keeping the newest 10
such files. Once its windows have closed, a message box names the error and
that file.

The next start shows a status bar notice naming the file, once. The next start
that would restore the session opens without its tabs and windows; files named
on the command line still open. Settings, window size and file positions are
kept. To report the error, see [Report an issue](#report-an-issue).

## Tabs and windows

### Tabs

![The tab list open over a row of fourteen tabs](images/guide/tab-list.png)

- A tab's context menu closes tabs, copies the path or file name, opens the
  folder, renames the tab (**Rename Tab...**, **Reset Tab Name**), joins
  [Time Sync](#keep-tabs-on-one-time), or moves the tab to a new window. A
  middle click closes a tab.
- The buttons at the right end of the tab row open files (**+**), list every
  tab (the arrow, which shows the number of tabs the row cannot show) and close
  the current tab (**x**). The list marks the current tab and shows each tab's
  dot; choosing a tab shows it. The result tabs have the same list button.
- The mouse wheel over the tab row shows the previous or next tab, one per
  notch, and stops at the first and last tab.
- **Window > Opened Files** and **Window > Switch to File...**
  (`Ctrl+Shift+O`, macOS: `Cmd+Shift+O`) list the tabs.
- **File > Close Multiple Tabs** closes the tabs around the shown one, and
  **File > Close All** (`Ctrl+Shift+W`, macOS: `Cmd+Shift+W`) closes every tab.

Closing the shown tab shows the next tab, else the previous one. With
**After closing the shown tab, show the last used tab** on in Preferences, it
shows the tab you used before it instead, or the next tab when no other tab was
shown since opening.

Closing the last tab leaves an empty window, unless
**Close the window with its last tab** is on in Preferences; in the last window
that quits QLogg. Moving a window's last tab to another window acts the same
way ([Move a tab to another window](#move-a-tab-to-another-window)).

### Open another window

**Window > New Window** opens another main window. Settings, the theme, key
bindings and **Recent Files** are shared; each window has its own tabs.

Dialogs and tool windows open centered over their window, inside the screen's
work area clear of the taskbar or Dock, and shrunk to fit when the work area is
smaller. Tool windows and the highlighter, filter and search history dialogs
reopen at their last size.

On macOS the **Window** menu starts with **Minimize** (`Cmd+M`) and **Zoom**,
which switches the window between its size and filling the screen.

- While a tool window such as Preferences, Marks or Scratchpad is in front, the
  menu bar keeps the main window's menus and shortcuts, which act on the window
  that opened it. **File > Close** (`Cmd+W`), **Minimize** and **Zoom** act on
  the tool window.
- Minimizing a tool window, from the menu or its title bar, leaves the main
  window on screen.

On Windows and Linux the title bar has Minimize and Zoom and the **Window** menu
leaves them out; the command palette and the **Shortcuts** tab of Preferences
still list them, and they act on the window in front.

### Move a tab to another window

A tab moves between windows with everything it shows: its position, selection,
marks, search results, filtered view, folds, follow state and name stay, and
the file is not read again.

- Drag a tab onto another QLogg window. Over its tab row, the tab lands where
  it is dropped; anywhere else in that window, after the last tab.
- Drag a tab outside every QLogg window. A new window opens with its top-left
  corner at the drop point, moved onto the screen where it does not fit there.
  Under Wayland or GTK 4 the window system places it.
- **Window > Move to New Window** or **Move to New Window** in the tab's
  context menu moves a tab to a new window.

Moving a window's last tab out of it acts like closing that tab: the window
stays open and empty, or, with **Close the window with its last tab** on, the
window closes. When that window closes, **Move to New Window** opens the new
window where the old one was.

A tab does not move into a window that already shows the same file, or while
its file is reloading.

### Keep a window on top or full screen

**View > Always on Top** keeps a window above other windows, with its dialogs
above it.

- Each window has its own setting, which the session restores; a new window
  starts without it. It has no default key.
- On Linux it needs GTK 3 on X11. Under Wayland or GTK 4 the item is disabled;
  use the window manager's window menu (`Alt+Space` on most desktops).

**View > Full Screen** (`F11`, macOS: `Ctrl+Cmd+F`) fills the screen with the
window, and the same command returns it.

- Each window has its own state, and none is saved. A restart opens each window
  at its size before full screen.
- On Windows and Linux the menu bar stays. On macOS the window moves to its own
  space, the menu bar shows at the top edge, and the window's green button does
  the same.
- `Esc` does not leave full screen.

## Customize QLogg

### Change preferences

1. Select **Tools > Preferences...** (`Ctrl+,`; macOS: **QLogg > Preferences...**,
   `Cmd+,`).
2. Select a tab. `Ctrl+PgDn` and `Ctrl+PgUp` from a field select the next and
   previous tab; on macOS the focus moves into the new tab, so the keys repeat.
3. Change the settings and click **OK** or **Apply**.

Every setting applies to the running windows without a restart, unless the
table says otherwise.

| Tab | Setting | Default | Effect |
|---|---|---|---|
| General | Load the last session at startup | On | A start without files restores the session ([Session restore](#session-restore)) |
| General | Recent files kept | 20 | Length of **File > Recent Files**, 1 to 50 |
| General | Search history size | 50 | Patterns the search history keeps, 1 to 1,000 |
| General | Search at once after add, exclude and replace | On | `Shift+A`, `Shift+E` and `Shift+R` run the search |
| General | Quick find searches while typing | On | Quick find moves as you type |
| General | Quick find uses regular expressions | Off | Quick find patterns are regular expressions, else plain text |
| General | Follow files when they open | Off | **View > Follow New Files** |
| General | Follow when scrolling down past the last line | On | **View > Follow on Overscroll** |
| General | Close the window with its last tab | Off | Closing the last tab, or moving it to another window, closes the window; in the last window, QLogg quits |
| General | After closing the shown tab, show the last used tab | Off | Closing the shown tab shows the tab you used before it, not the next tab |
| View | Font, Size | Platform monospace font and size | [Change the log view font](#change-the-log-view-font) |
| View | Bold, Force anti-aliasing | Off | How text is drawn |
| View | View colors | Follow theme | [Choose view colors](#choose-view-colors) |
| View | Open a file in a detected column format in column view | On | [Column formats](#column-formats) |
| File | Default encoding | windows-1252 | Used when detection finds no other encoding |
| File | Use folder change notifications | On (Windows, Linux), Off (macOS) | Notices file changes from system events between checks; on macOS it adds nothing to the check interval |
| File | Check interval (milliseconds) | 1000 | How often open files are checked for changes, 100 to 60,000 |
| Shortcuts | The command list | Built-in keys | [Change key bindings](#change-key-bindings) |
| Advanced | Stop a search after this many matches (0 for no limit) | 0 | Takes effect at the next start |
| Advanced | Keep file closed: open a log only while reading it | On (Windows), Off (Linux, macOS) | [Keep file closed](#keep-file-closed) |
| Folding | Entry start pattern, Continuation patterns | The built-in rules | [Change the fold rules](#change-the-fold-rules) |

### Change key bindings

1. Select **Tools > Preferences...**, then the **Shortcuts** tab.
2. Select a command. The filter narrows the list.
3. Click the key field and press the keys. While the field has the focus it
   takes every key, including a menu key such as `Ctrl+S`.
4. Click **Add**. **Clear**, **Remove**, **Default Keys** and
   **Restore All Defaults** change or reset the keys.
5. Click **OK** or **Apply**.

**Add** refuses keys another command holds and names that command, and says why
when it changes nothing otherwise. A command holds at most eight keys. A changed
command reads `(changed)`.

### Change the theme

Select **View > Theme**, then **Light**, **Dark** or **System**. Light and Dark
also apply to scroll bars, menus and other controls at once.

| System | Theme |
|---|---|
| Windows | System follows a change of the Windows setting. The title bar, menu bar, controls and dialogs turn dark. Each window is rebuilt for a switch, pausing it for a fraction of a second; tabs, searches, marks, tool windows and running work stay |
| Linux | Native controls turn dark only when the GTK theme has a dark variant; QLogg's own views change either way. System takes the desktop setting at start, and a change applies at the next start |
| macOS | Windows, dialogs and controls change at once, and System follows a change of the macOS setting. Menus from the menu bar follow the macOS setting |

On Windows, a window with a dialog open is rebuilt when the dialog closes. Its
title bar, text fields and log view scroll bars change at once, and open dialogs
change in place. Preferences reopens in place with its settings and tab, and
the menu bar changes once Preferences closes.

### Change the log view font

On the **View** tab of **Tools > Preferences...**, choose **Font** and
**Size** (4 to 72). **Bold** and **Force anti-aliasing** change how text is
drawn.

**View > Zoom In** (`Ctrl+=`, macOS: `Cmd+=`), **Zoom Out** (`Ctrl+-`, macOS:
`Cmd+-`) and `Ctrl`+wheel (macOS: `Cmd`+wheel) change the size of the log
views. **Reset Zoom** (`Ctrl+0`, macOS: `Cmd+0`) returns to the Preferences
size.

### Choose view colors

**View colors** on the **View** tab of **Tools > Preferences...** picks the
colors of the log views, gutter, overview bar and tab strips apart from the
theme. A change applies at once.

![View colors in Tools > Preferences, View](images/guide/options-view-colors.png)

- **Follow theme**, the default, uses the theme's light or dark colors.
- **Light** and **Dark** use those colors whatever the theme, so the log views
  can be dark in light controls and the reverse.
- A named scheme keeps its colors through every theme change, including a
  system appearance change. Menus, dialogs and other controls keep following
  the theme.
- On Windows under Dark, the toolbar, search row, quick find bar and status bar
  are the gray of the title bar under every scheme.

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
color, the match highlight and the default color labels. Each syntax color
reaches 4.5:1 on the view, the caret's line, context lines and filtered rows,
and line numbers reach 4.5:1 on the gutter and the view. QLogg does not check
the contrast of a scheme file you add.

### Create a color scheme file

1. Create a file named `<id>.properties` in the `colors` folder of the
   settings folder ([Find the settings folder](#find-the-settings-folder)).
   `<id>` is 1 to 64 letters, digits, `-` and `_`, and is not `follow`,
   `light`, `dark` or a bundled scheme's id.
2. In the file, set `dark=true` or `dark=false`, which picks the color label
   variants, an optional `name=` shown in the list, and each key in the first
   table below as `#rrggbb`. The keys in the second table are optional.
3. Restart QLogg, then choose the scheme in **View colors**.

QLogg reads the folder at start, at most 64 files in name order, and lists the
schemes after the bundled ones.

| Keys | Colors |
|---|---|
| `text`, `background`, `currentLine`, `contextRow`, `resultRow` | Line text, the view, the caret's line, context lines, filtered rows |
| `selection`, `selectionText` | Selected text |
| `match`, `mark`, `labelGray` | Search match, marked line, the gray color label |
| `gutter`, `lineNumbers`, `matchMarker`, `markMarker` | Gutter, its numbers and bullets; also the tab strip background |
| `overview`, `overviewFrame`, `spreadPause`, `spreadActivity` | Overview bar and its time spread |
| `newLinesDot`, `newMatchesDot`, `followStoppedDot` | Tab dots; `followStoppedDot` also marks time running backward |

Optional syntax color keys:

| Keys | Colors |
|---|---|
| `token.number` | Timestamps |
| `token.invalid`, `token.escape`, `token.type`, `token.keyword2`, `token.comment` | Error, warning, info, debug and trace levels; `token.comment` also stack frames, `token.escape` also a backslash escape in a quoted string |
| `token.keyword` | `Caused by`, `Suppressed`, `Traceback` and exception names |
| `token.delimiter`, `token.function` | `[thread]` groups, class names |
| `token.link`, `token.attribute`, `token.string` | Web addresses, the names in `key=value` pairs, quoted strings |

A missing or invalid optional key takes the Light or Dark scheme's color, by
`dark`; an invalid one also logs a warning. A file over 64 KiB, or with a
missing or invalid `dark` or required color key, is skipped, and the log records
one warning naming it.

## Settings folder

### Find the settings folder

Select **Help > Open Settings Folder** to open it in the file manager.
**Help > About QLogg** also names it. QLogg uses the first of these that
applies:

| Mode | When | Settings folder |
|---|---|---|
| Explicit | QLogg started with `--settings <dir>` | `<dir>` |
| Portable | `portable.txt` or `qlogg.conf` is in the QLogg folder, the parent of `lib` | The QLogg folder |
| Portable (Linux) | `portable.txt` or `qlogg.conf` is in `bin`, beside the `qlogg` script, and in neither place in the QLogg folder | `bin` |
| Per user | Otherwise | Windows: `%APPDATA%\QLogg`. Linux: `$XDG_CONFIG_HOME/qlogg`, by default `~/.config/qlogg`. macOS: `~/Library/Application Support/QLogg` |

Either file selects portable mode whatever it holds, so an empty `qlogg.conf`
does too. On macOS the app bundle is signed and cannot hold settings; use
`--settings` for a portable setup.

### Files in the settings folder

| File or folder | Contents |
|---|---|
| `qlogg.conf` | Settings, written the first time a setting is saved |
| `qlogg_session.conf` | The session: each window's tabs, position, size, maximized state and **Always on Top** |
| `positions.conf` | Position, forced encoding, timestamp and column choices of the last 500 files |
| `logs` | Debug log files and crash files ([Logs and troubleshooting](#logs-and-troubleshooting)) |
| `colors` | Color scheme files ([Create a color scheme file](#create-a-color-scheme-file)) |
| `cache` | Files QLogg recreates, such as this guide's copy |
| `qlogg.conf.invalid` and the like | The last copy of a file that could not be read, kept at the next save |

To back up your settings, copy `qlogg.conf` and `colors`. QLogg also keeps
lock files, `instance.endpoint` and, after an internal error,
`qlogg_error.flag` in the folder; do not delete them while QLogg runs.

In a portable copy or with `--settings` on Linux, QLogg also writes the
system's toolkit and graphics driver cache files into the settings folder.
Outside it, QLogg then writes only an empty `~/.config/ibus/bus`.

### Fix a settings folder that QLogg refuses

QLogg expects a settings folder that your account owns and no other account
can write to. On Linux and macOS, a group named like your account counts as
yours: Ubuntu and other systems give each account such a group, and folders
you create there are writable by it. QLogg trusts the group by its name and
does not check who belongs to it. On Linux and macOS, the check reads the
folder's owner and permission bits, not its access control lists (ACLs), so it
can miss an account that an ACL lets write to the folder. To see them, run
`getfacl <folder>` on Linux or `ls -led <folder>` on macOS.

When the check refuses the folder:

- The per-user folder: QLogg does not start, and prints `qlogg: <reason>`
  naming the account that owns the folder or who can write to it. Started
  from a shortcut, the app menu, a file manager or `qlogg.cmd`, QLogg also
  shows the reason in a message, unless the `CI` environment variable is set.
- A portable copy's folder or a `--settings` folder: QLogg starts and logs a
  warning with the same reason.

QLogg also checks the folders above the settings folder. When another account
can rename or replace one of them, QLogg starts with any kind of settings
folder and logs a warning naming that folder and the account. Folders and links
that your account or the administrator (root on Linux and macOS; `SYSTEM`,
`Administrators` or `TrustedInstaller` on Windows) owns pass, as does a shared
folder such as `/tmp` with the sticky bit set. The warning names only the
first folder that fails, counting from the top, so fixing it can bring up a
warning for the next one. To clear the warning, have the folder's owner remove
write permission for other accounts, or move the settings folder to a folder of
your own.

In the per-user folder, a folder inside it, such as `cache` or `logs`, that
another account owns or can write to is not used, and QLogg logs a warning or
shows a message naming the reason. A portable copy or `--settings` folder uses
its folders either way.

To fix the folder:

- Linux and macOS: run `chmod go-w <folder>`. If another account owns the
  folder, use a folder of your own instead.
- Windows: open the folder's **Properties > Security** and remove write
  permission for every account other than yours, `SYSTEM` and
  `Administrators`.

A file in the settings folder can be a symbolic link, such as a `qlogg.conf`
kept in a dotfiles folder. QLogg reads and saves through the link only when
your account owns the link and no other account can write to the folder that
holds it or the folder it points into. Otherwise QLogg logs a warning and does
not read or save that file. The debug log and this guide's copy never follow a
link.

### Move a portable installation

Close QLogg, then move or copy the QLogg folder. A portable copy, and a QLogg
started with `--settings`, saves paths inside its folder relative to it, so
open tabs, **Recent Files**, **Recently Closed**, favorites, the folder of
**File > Open...**, the **Search in Folder** folder and remembered file
positions follow the move. A path outside the folder is saved in full.

## Command line

### Command syntax

```text
qlogg [options] [[+line:N] file]...
java -jar qlogg.jar [options] [[+line:N] file]...
```

On Windows, `qlogg` is `qlogg.exe`. Options combine, as in `-mf`,
`--option=value` and `-d2`. A command-line error prints a message to standard
error. For example:

```text
qlogg -f +line:120 app.log server.log
```

**Help > Command-Line Options** shows the `--help` text. Exit statuses, the
Windows launchers and the JVM options file are in `docs/command-line.md` in the
QLogg source repository.

### Options

| Option | Effect |
|---|---|
| `-h`, `--help`, `--help-all` | Print usage and exit |
| `-v`, `--version` | Print `qlogg <version>` and exit |
| `-d`, `--debug <level>` | Log level on standard error: `1` INFO, `2` DEBUG, `3` or more TRACE, or `error`, `warn`, `info`, `debug`, `trace`; WARN by default. **Show Log** (INFO) and the `-l` file (DEBUG) take a finer level too. It applies to QLogg's own messages; the Java runtime's stay at INFO |
| `-l`, `--log` | Also write the log at DEBUG to `logs/qlogg.log` in the settings folder for this run; a QLogg that is not the running one (`-m`, or a failed handoff) writes `logs/qlogg-<pid>.log` |
| `-m`, `--multi` | Run as an independent QLogg: no handoff, and the saved session and window size stay as they are |
| `-s`, `--load-session` | Restore the last session |
| `-n`, `--new-session` | Start without the last session and leave it saved as it was |
| `-f`, `--follow` | Follow the files given |
| `--rotated` | Open each file with its rotated files (`app.log.1`, `app-2026-11-25.log`) as one tab, oldest first ([Open a log with its rotated files](#open-a-log-with-its-rotated-files)); without it a file opens alone |
| `--window-width <px>`, `--window-height <px>` | Window size in pixels, without the frame, for this run, each on its own, not saved; without them, the size at the last exit, else 1024 x 768 |
| `--window-x <px>`, `--window-y <px>` | Window position for this run; ignored on Wayland, where the compositor places windows, and under GTK 4 |
| `--settings <dir>` | Use this [settings folder](#settings-folder), created for your account only when missing. When another account owns the folder or can write to it, QLogg starts and logs a warning |
| `+line:N` | Open the next file at line N once indexing reaches it; a line past the end goes to the last line |
| `--gtk4` | Linux, `bin/qlogg` only: start with the experimental GTK 4 toolkit (linux-x86_64). Without the GTK 4 libraries QLogg starts on GTK 3 and logs a warning. `java -jar`, `qlogg.exe` and `qlogg.cmd` reject it; after `--` it is a file name |
| `--` | End of options; the remaining arguments are files |
| `file` | Files to open, a tab each; the last one is shown |

Without `-s` or `-n`, the session is restored when no file is given and
**Load the last session at startup** is on. A run that does not restore the
session does not save its tabs.

### Launch QLogg again while it runs

A launch without `-m` hands its files, with `-f`, `--rotated` and `+line:N`, to
the QLogg already running with the same settings folder, and exits. The files
open in the window used last, which comes to the front.

- A file a window already shows selects that tab, with `+line:N` and `-f`
  applied.
- Launches within 0.2 seconds of each other, such as **Open in QLogg** on
  several files or several files from the Finder, open together. Their tabs
  follow arrival order and the last file's tab shows. A launch's files open
  about 0.2 seconds after it arrives.
- A launch with a different `-f` setting opens apart from the launches before
  it.
- On macOS, files opened from the Finder or dropped on the Dock icon arrive the
  same way, also when **Open With** starts another copy of QLogg, such as one
  installed at another path.
- A running QLogg that has no rotated sets refuses `--rotated`, and the launch
  opens its own window.
- `-m` runs an independent QLogg that saves no window placement or session.
- One QLogg at a time keeps the session. A launch that cannot hand its files
  over while another QLogg keeps the session opens a window without the session
  and saves no session or window placement.

**Caution:** When the running QLogg's `instance.endpoint` file in the settings
folder is not owned by you or is open to other accounts, a launch opens its own
window and the log names the reason. Another account that can write to the
settings folder, as with a portable copy in a shared folder, can delete that
file and so make the next launch open its own window.

## Logs and troubleshooting

### Show the log

**Help > Show Log** shows QLogg's recent log lines and clears the **Warnings**
link in the status bar. **Help > Open Log Folder** opens the `logs` folder of
the settings folder.

### Write a debug log file

1. Select **Help > Debug Log File**. QLogg writes the log at DEBUG to
   `logs/qlogg.log` in the settings folder until you turn it off, and the
   notice `Writing the debug log in <folder>` shows.
2. Reproduce the problem.
3. Select **Help > Debug Log File** again to stop.

A QLogg started with `-m`, or one that could not reach the running QLogg,
writes `logs/qlogg-<pid>.log`. The running QLogg deletes those files older than
7 days when it starts with the debug log on. For one run only, start QLogg with
`-l`.

### Report an issue

**Help > About QLogg** shows the version, the Java runtime and the settings
folder. **Copy Details** copies them, and **Licenses** shows the license
notices.

Select **Help > Report an Issue...**. QLogg copies the About details to the
clipboard and opens the project's issue page in the browser. Paste the details
into the report, and attach the debug log or crash file if there is one.

### Troubleshooting

| Problem | Action |
|---|---|
| `Cannot open <name>: the path names a Windows device` | Rename the file; Windows reserves names such as `CON` and `nul.txt` |
| `Search stopped at <n> matches (memory limit); narrow the search or close files` | Narrow the search, close files, or raise the maximum heap with an `-Xmx` option in `qlogg.vmoptions`, described in `docs/command-line.md` |
| The status bar shows `Waiting to reopen` | The file could not be opened after a rotation. QLogg retries at each check and resumes when the file opens ([Rotation and deletion](#rotation-and-deletion)) |
| Another program cannot rename or delete a log open in QLogg on Windows | Turn on [Keep file closed](#keep-file-closed), then reload the file |
| **View > Always on Top** is disabled | Linux under Wayland or GTK 4: use the window manager's window menu (`Alt+Space`) |
| **Help > User Guide** shows only a notice naming a file | Open that file in a web browser |
| QLogg exits with `qlogg: <who> can write <folder>` or `qlogg: <folder> belongs to another account, <account>` | See [Fix a settings folder that QLogg refuses](#fix-a-settings-folder-that-qlogg-refuses) |
| A second launch opens its own window instead of a tab in the running QLogg | See the Caution in [Launch QLogg again while it runs](#launch-qlogg-again-while-it-runs). **Help > Show Log** names the reason. Make sure only your account can write to the settings folder |
| QLogg closed after an internal error | Restart it. Report the crash file named in the message ([After an internal error](#after-an-internal-error)) |
| Linux: `QLogg needs glibc 2.34 or later` | The system is older than Ubuntu 22.04, Debian 12 or RHEL 9. Upgrade the system, or run QLogg on a newer one |
| Windows: QLogg does not start from a folder | See [Known issues](#known-issues) |

### Known issues

- Windows: QLogg does not start from a folder whose path holds characters
  outside the Windows code page for non-Unicode programs, such as a profile
  folder with a Japanese user name on an English system. Setup refuses such a
  folder, and `qlogg.exe` started from one, such as an extracted zip, shows a
  message naming the folder and exits. Install or extract QLogg into a folder
  whose path the code page can represent.
- Windows: with **Keep file closed** on, the default, the folder that holds an
  open log can be renamed outside QLogg, but a folder above it cannot while
  **Use folder change notifications** is on; turn that off as well to rename
  any folder above it. With **Keep file closed** off, renaming either folder is
  refused while the file is open.
- macOS: menus and the menu bar follow the macOS appearance setting, not the
  QLogg theme.
- macOS: dragging only folders over the window shows the copy cursor; the drop
  opens nothing and the notice `Folders are not opened` shows.
- Linux: GTK 4 is an experimental option on linux-x86_64
  (`bin/qlogg --gtk4`).

## Uninstall QLogg

| Install | Uninstall |
|---|---|
| Windows setup | Open **Settings > Apps > Installed apps**, find **QLogg** (all users) or **QLogg (current user)**, and choose **Uninstall**. Each entry removes only its own install |
| Package repository or downloaded package | Debian and Ubuntu: `sudo apt remove qlogg`. Fedora and RHEL: `sudo dnf remove qlogg` |
| macOS disk image or zip | Delete `QLogg.app` from Applications, and the `/usr/local/bin/qlogg` link if you made one |
| Homebrew | `brew uninstall --cask qlogg` (or `qlogg@beta`). `brew uninstall --zap --cask qlogg` also deletes the settings |
| Portable copy | Delete the folder. If you ran `register-associations.cmd`, run `register-associations /u` first |

Uninstalling keeps the per-user settings folder. To delete your settings, delete
the folder after uninstalling:

- Windows: `%APPDATA%\QLogg`
- Linux: `~/.config/qlogg`
- macOS: `~/Library/Application Support/QLogg`

The Windows uninstaller and the Linux packages also leave a `qlogg.vmoptions`
you created in the install folder. To remove the package repository, see
`docs/installing.md`.

## Menus

Each menu in order. `;` separates the groups, and a submenu's items are in
parentheses.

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
| Window | (macOS: Minimize, Zoom;) New Window; Move to New Window; Next Tab, Previous Tab, Switch to File, Opened Files; Focus Next Region, Focus Previous Region |
| Help | User Guide, Keyboard Shortcuts, Command-Line Options; Show Log, Debug Log File, Open Log Folder, Open Settings Folder; Report an Issue, Check for Updates; About QLogg |

On macOS, About QLogg, Preferences and Exit (as Quit) are in the QLogg menu.

| Context menu | Items |
|---|---|
| Log view | Copy, Copy This Line, Copy with Line Numbers; Locate Source Line; Mark or Unmark, Edit Mark Comment; Find Selection Forward, Find Selection Backward; Add Selection to Search, Exclude Selection from Search, Replace Search with Selection, Search Limits (Set Search Start, Set Search End, Clear Search Limits); Set Selection Start, Set Selection End; Save Selection to File, Send Selection to Scratchpad, Replace Scratchpad with Selection; Columns; Open Path at Caret, Toggle Fold, Wrap Line, Scroll All Tabs to This Time; Time Sync; Highlighters, Color Label |
| Tab | Close, Close Others, Close to the Left, Close to the Right, Close All; Copy Full Path, Copy File Name, Open Containing Folder; Rename Tab, Reset Tab Name; Time Sync, Move to New Window |
| Path field | Copy Full Path, Copy File Name, Open Containing Folder; Copy; Select All |
| Search field | Save as Filter, Edit Search History, Clear Search History |
| Result tab | Close, Close Others, Close All; Keep Results, Filter to Tab |

Find Selection Forward, Find Selection Backward, Send Selection to Scratchpad
and Replace Scratchpad with Selection are only in the log view's context menu
and on their keys. Rename Tab and Reset Tab Name are only in a tab's context
menu.
