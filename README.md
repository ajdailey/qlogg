<picture>
  <source media="(prefers-color-scheme: dark)" srcset="qlogg-dist/src/icons/qlogg.svg">
  <img src="qlogg-dist/src/icons/qlogg-light.svg" alt="QLogg logo" width="96" height="96">
</picture>

# QLogg

[![CI](https://github.com/ajdailey/qlogg/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/ajdailey/qlogg/actions/workflows/ci.yml)
[![Coverage](https://raw.githubusercontent.com/ajdailey/qlogg/badges/coverage.svg)](https://github.com/ajdailey/qlogg/actions/workflows/ci.yml?query=branch%3Amain)
[![CodeQL](https://github.com/ajdailey/qlogg/actions/workflows/codeql.yml/badge.svg?branch=main)](https://github.com/ajdailey/qlogg/security/code-scanning)
[![Release](https://img.shields.io/github/v/release/ajdailey/qlogg)](https://github.com/ajdailey/qlogg/releases/latest)
[![License](https://img.shields.io/github/license/ajdailey/qlogg)](LICENSE)
[![Continuous build](https://img.shields.io/github/release-date-pre/ajdailey/qlogg?label=continuous)](https://github.com/ajdailey/qlogg/releases/tag/continuous)

QLogg is a free, open-source log viewer for Windows, macOS and Linux. It opens
multi-gigabyte files without loading them into memory, follows growing files
through rotation, and searches with regular and boolean expressions into
filtered views. It splits CSV, TSV, Apache access, Serilog CLEF and log4j XML
logs into columns, highlights lines by rule, folds multi-line entries, and
lines up several files by timestamp. It runs locally, with no account, no
telemetry and no automatic network calls.

QLogg is written in Java 21 with SWT. Help > Check for Updates opens the
releases page in the browser, and the only socket is a loopback endpoint that
passes files from a second launch to the running instance.

QLogg is not an editor or a log collector, and it runs no macros, scripts or
plugins.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/qlogg-dark.png">
  <img src="docs/images/qlogg-light.png" alt="QLogg main window with highlighters, search results in the filtered view and the overview bar" width="880">
</picture>

## Features

| Area | Summary | Guide |
|---|---|---|
| Large files | Any size and line count; content stays on disk while indexing runs in the background, and the first lines show at once | [Opening files](docs/user-guide.md#opening-files) |
| Opening | Command line, File > Open, Recent Files and Recently Closed with Open All, Reopen Closed Tab, Favorites, drop on the window, clipboard text (up to 16 MiB, in memory); reload keeps marks and labels | [Opening files](docs/user-guide.md#opening-files), [Recent files](docs/user-guide.md#sessions-recent-files-and-favorites) |
| Following | Follow a growing file; reopen by name after truncation, replacement, rotation or a retargeted link, with retries; Keep file closed, on by default on Windows, for writers that rename over the file | [Following a growing file](docs/user-guide.md#following-a-growing-file) |
| Rotated files | A log and its rotated files (`app.log.1`, dated names) as one tab that follows the log through rotation, from File > Include Rotated Files or `--rotated` | [Rotated files](docs/user-guide.md#rotated-files) |
| Encodings | Detection (BOM, UTF-16, UTF-8, windows-1252 fallback) and a forced charset per file | [Opening files](docs/user-guide.md#opening-files) |
| Search | Regex or literal, match case, whole word, inverse, combined expressions, in selection, start and end lines, auto-refresh, history, predefined filters, search with the selection, quick find, search all open files, search the files of a folder without opening them (exclude globs, ten kept result sets with pin, `F4` steps) | [Search](docs/user-guide.md#search-and-the-filtered-view) |
| Filtered view | Matches, marks or both, with source line numbers, kept result tabs, context lines and range filters; an overview bar of matches and marks | [Search](docs/user-guide.md#search-and-the-filtered-view) |
| Filter tabs | A search's results as a tab that grows with the file, can be searched again, and goes back to its source line; kept in the session | [Filter tabs](docs/user-guide.md#filter-tabs) |
| Highlighting | Highlighter sets (regex or text, line or match, capture groups, opacity, variance), automatic set selection, color labels, match highlight, keyword triggers on appended lines; syntax colors for timestamps, levels, stack traces, class names, URLs, keys and strings | [Highlighters](docs/user-guide.md#highlighters-and-color-labels), [Syntax colors](docs/user-guide.md#syntax-colors) |
| Column view | CSV, TSV, Apache access log, Serilog CLEF and log4j XML detected, or any of them or the timestamp split chosen from View > Columns, and shown in cells under a resizable header, with frozen columns, widths kept per format, multi-line records as one row, column-restricted search (`level:"ERROR"` and a Column drop-down), filters and highlighters, copy and save as tab-separated cells or original lines, and Show Record | [Column view](docs/user-guide.md#column-view) |
| Marks | Marks and mark comments, gutter bullets, Marks List | [Marks](docs/user-guide.md#marks-and-quick-find) |
| Timestamps | Format detection and user formats, time zones, caret and selection times, offsets, Go to Time, Scroll All Tabs and Time Sync groups, time spread on the overview bar | [Timestamps](docs/user-guide.md#timestamps) |
| Viewing | Line numbers, go to line and `+line:N`, Go Back and Go Forward over jumps, block selection, copy with line numbers, save of a selection or the filtered view, text wrap, whitespace and line-end markers, control characters as boxed hex codes, hidden ANSI colors, folding of multi-line entries, font zoom, light, dark and system themes, view color schemes apart from the theme (Light, Dark, nine bundled and user scheme files) | [Moving around](docs/user-guide.md#moving-around), [Selecting](docs/user-guide.md#selecting-copying-and-saving), [Folding](docs/user-guide.md#folding-multi-line-entries), [View options](docs/user-guide.md#view-options), [View colors](docs/user-guide.md#view-colors) |
| Multiple files and windows | Movable, renamable tabs with a dot for new lines or matches, a tab menu, Open, tab list (with the hidden count) and Close buttons beside the tabs, Switch to File, options to close the window with its last tab and to show the last used tab after a close; several main windows, tabs moved between them as they are, Always on Top and Full Screen per window | [Windows](docs/user-guide.md#windows-and-the-running-instance) |
| Sessions and settings | Session restore of tabs, filter tabs, marks, offsets and sync groups; remembered position, encoding and time format per file; remembered window state; Tools > Preferences with a shortcut editor | [Sessions](docs/user-guide.md#sessions-recent-files-and-favorites), [Preferences](docs/user-guide.md#preferences) |
| Portable settings | Settings beside the installation, or on Linux beside `bin/qlogg`, when `portable.txt` or `qlogg.conf` is there, or in `--settings <dir>` | [Settings directory](#settings-directory) |
| Single instance | A second launch hands its files to the running QLogg over an authenticated loopback connection; any failure opens a window of its own. Ending the process saves settings and the session | [Windows](docs/user-guide.md#windows-and-the-running-instance) |
| Tools and Help | Command palette; scratchpad transforms; path commands, Open in Editor and Open Path at Caret; Keyboard Shortcuts, Show Log with a warning marker, debug log file, Report an Issue, Check for Updates (opens the releases page), and the user guide in its own browser window (on Linux in portable and `--settings` mode, the system browser); macOS application menu | [Command palette](docs/user-guide.md#moving-around), [Scratchpad](docs/user-guide.md#scratchpad), [Help](docs/user-guide.md#help-menu-and-logs) |

The guide's [Menus](docs/user-guide.md#menus) section lists every menu item,
and Help > Keyboard Shortcuts every key binding.

## Installing

The installers, packages and disk images hold the same tree as the target's
bundle ([Targets](#targets)).

On Debian and Ubuntu, or Fedora and RHEL, install from the signed package
repository, amd64 or arm64, and upgrade with the system's updates. apt needs
version 2.0 or later (Ubuntu 20.04, Debian 11).

Releases, Debian and Ubuntu:

```sh
sudo mkdir -p /etc/apt/keyrings
sudo curl -fsSLo /etc/apt/keyrings/ajdailey-packages.asc https://ajdailey.github.io/packages/ajdailey-packages.asc
sudo curl -fsSLo /etc/apt/sources.list.d/ajdailey.sources https://ajdailey.github.io/packages/ajdailey.sources
sudo apt update && sudo apt install qlogg
```

Releases, Fedora and RHEL:

```sh
sudo curl -fsSLo /etc/yum.repos.d/ajdailey.repo https://ajdailey.github.io/packages/ajdailey.repo && sudo dnf install qlogg
```

Release candidates and releases, Debian and Ubuntu:

```sh
sudo mkdir -p /etc/apt/keyrings
sudo curl -fsSLo /etc/apt/keyrings/ajdailey-packages.asc https://ajdailey.github.io/packages/ajdailey-packages.asc
sudo curl -fsSLo /etc/apt/sources.list.d/ajdailey.sources https://ajdailey.github.io/packages/ajdailey-testing.sources
sudo apt update && sudo apt install qlogg
```

Release candidates and releases, Fedora and RHEL:

```sh
sudo curl -fsSLo /etc/yum.repos.d/ajdailey.repo https://ajdailey.github.io/packages/ajdailey-testing.repo && sudo dnf install qlogg
```

Each testing file is saved under the release file's local name, so running
one command replaces the other's repository. After a switch back to
releases, an installed release candidate stays until the next release
upgrades it. To remove the repository, remove `qlogg`,
then delete `/etc/apt/sources.list.d/ajdailey.sources` and
`/etc/apt/keyrings/ajdailey-packages.asc`, or `/etc/yum.repos.d/ajdailey.repo`.

Homebrew 7 loads a cask from a tap outside Homebrew only once it is trusted:
`brew install --cask` with the full name trusts that one cask, and `brew trust
ajdailey/tap` trusts every cask in the tap.

Releases, macOS:

```sh
brew tap ajdailey/tap && brew trust ajdailey/tap
brew install --cask ajdailey/tap/qlogg
```

Release candidates and releases, macOS:

```sh
brew tap ajdailey/tap && brew trust ajdailey/tap
brew install --cask ajdailey/tap/qlogg@beta
```

Each cask links `qlogg` on the path to `QLogg.app/Contents/Resources/bin/qlogg`,
a script that runs the app. The two casks conflict, and `brew uninstall --zap
--cask qlogg` (or `qlogg@beta`) removes the app and its settings.

| Download | Installs |
|---|---|
| `.deb` (Debian, Ubuntu), `.rpm` (Fedora, RHEL) | `/opt/qlogg`, `/usr/bin/qlogg`, a desktop entry with the icon at every size, and Open With for text and log files. Needs GTK 3: `libgtk-3-0t64` or `libgtk-3-0`, or `gtk3`. Removing the package removes them and keeps the settings in `~/.config/qlogg` |
| `-setup.exe`, for all users | `C:\Program Files\QLogg`; Windows asks for administrator approval when Next leaves the type page |
| `-setup.exe`, for me only | `%LOCALAPPDATA%\Programs\QLogg` |
| `-setup.exe`, portable | A folder you choose and can write to, outside Program Files and Windows, with `portable.txt`, so the settings stay in that folder. Nothing is registered with Windows; delete the folder to remove it |
| `.dmg` (macOS) | Open it and drag `QLogg.app` onto the `Applications` link beside it. Delete `/Applications/QLogg.app` to remove it; the settings stay in `~/Library/Application Support/QLogg`. For `qlogg` on the command line: `sudo ln -s /Applications/QLogg.app/Contents/Resources/bin/qlogg /usr/local/bin/qlogg` |

The all-users and current-user installs add a Start menu shortcut, Open With
for `.log` and `.txt` (never the default program) and an Installed apps entry,
Open in QLogg on the Explorer right-click menu of every file unless the
components page clears it (on Windows 11 under Show more options), and a
desktop shortcut when chosen on the finish page. Installed apps lists an
all-users install as QLogg and a current-user install as QLogg (current
user). Uninstalling removes them and keeps the settings in `%APPDATA%\QLogg`.
Running setup again upgrades
in place, release candidates included; over a portable folder it keeps
`portable.txt` and the settings. A regular install refuses a folder holding
`portable.txt` or `qlogg.conf`. Every choice refuses a folder whose path holds
characters outside the Windows code page for non-Unicode programs, such as a
profile folder with a Japanese user name on an English system, because QLogg
cannot start from it. Setup starts without administrator rights, and per-user
and portable installs never ask for them. The finish page starts QLogg as the
signed-in user, without administrator rights. The pages are shown in the
[user guide](docs/user-guide.md#installing).

Silent setup takes `/S` with `/MACHINE`, `/USER` or `/PORTABLE`, `/DESKTOP`
for the desktop shortcut (ignored for portable), `/NOEXPLORERMENU` to leave out
Open in QLogg, and `/D=<folder>` last and
unquoted. `/S` alone installs for the current user, or upgrades the all-users
install when the caller is elevated and one exists. It never starts QLogg. It
exits 2 when the folder is refused, 3 for the current user when Windows gives
the account no `%LOCALAPPDATA%`, and 6 with the reason on standard error for a
folder outside the code page. `/MACHINE` needs an elevated caller, such as an
administrator command prompt; otherwise setup exits 5 and writes the
reason to standard error, without a UAC prompt. `"<folder>\uninstall.exe" /S`
uninstalls silently, with the same rule for an all-users install. While QLogg
runs from the folder, setup and the uninstaller change nothing: silent, they
exit 7 with the reason on standard error. While another program holds a file
they would change open, they exit 8 the same way. `uninstall.exe` returns
either code only when run as `"<folder>\uninstall.exe" /S _?=<folder>`.

The Windows zips hold `register-associations.cmd`: it adds Open With for
`.log` and `.txt` and Open in QLogg for the current user (`HKCU` only), and
`register-associations /u` removes them, with the `*\shell` and `*` keys when
nothing else is under them.

Package versions replace `-` with `~`, so `0.2.0-rc1` is `0.2.0~rc1` and sorts
before `0.2.0`.

### First launch

Releases, release candidates and the `continuous` build are signed: the
Windows executables and setups with Authenticode, the macOS apps and disk
images with Developer ID and notarized by Apple, and the Linux packages
through the signed package repository. A downloaded copy opens with at most
the system's standard prompt:

| Platform | First launch |
|---|---|
| Windows | No SmartScreen prompt. `qlogg.cmd` cannot be signed: from a zip extracted without unblocking it first (Properties, Unblock), choose Run at "The publisher could not be verified". |
| macOS | macOS asks once whether to open an app downloaded from the Internet; choose Open. |

A local or container build is not signed. On Windows, choose More info, then
Run anyway at SmartScreen; on macOS, choose Open Anyway in System Settings >
Privacy & Security, or run `xattr -dr com.apple.quarantine QLogg.app` before
the first launch. Signing detail is in [docs/ci.md](docs/ci.md); each release
lists the SHA-256 of every archive in `SHA256SUMS`.

## Building

Build with JDK 21 and the Maven wrapper. On Linux the GUI tests need GTK 3
and a display; `xvfb-run` gives them one:

```sh
xvfb-run -a ./mvnw clean verify
```

[docs/building.md](docs/building.md) covers target builds, the GUI tests,
the split gate, coverage, archives and the container build;
[docs/ci.md](docs/ci.md) covers CI, signing, releases and dependency checks.

## Targets

| Target | SWT fragment | Bundle | Installer, package or disk image |
|---|---|---|---|
| linux-x86_64 | `gtk.linux.x86_64` | `qlogg-<version>-linux-x86_64-portable.tar.gz` | `qlogg-<version>-linux-x86_64.deb`, `.rpm` |
| linux-aarch64 | `gtk.linux.aarch64` | `qlogg-<version>-linux-aarch64-portable.tar.gz` | `qlogg-<version>-linux-aarch64.deb`, `.rpm` |
| windows-x86_64 | `win32.win32.x86_64` | `qlogg-<version>-windows-x86_64-portable.zip` | `qlogg-<version>-windows-x86_64-setup.exe` |
| windows-aarch64 | `win32.win32.aarch64` | `qlogg-<version>-windows-aarch64-portable.zip` | `qlogg-<version>-windows-aarch64-setup.exe` |
| macos-x86_64 | `cocoa.macosx.x86_64` | `qlogg-<version>-macos-x86_64.zip` (`QLogg.app`) | `qlogg-<version>-macos-x86_64.dmg` |
| macos-aarch64 | `cocoa.macosx.aarch64` | `qlogg-<version>-macos-aarch64.zip` (`QLogg.app`) | `qlogg-<version>-macos-aarch64.dmg` |

- `qlogg-<version>.zip` holds the universal `lib/qlogg.jar`, which runs on all
  six targets under an installed Java 21, with the scripts `bin/qlogg` and
  `qlogg.cmd`. On Windows the native installs are the setup and the portable
  zip.
- Each bundle adds a Java runtime for its target, so it needs no installed
  Java. The Linux and Windows bundles hold `portable.txt` and run in
  [portable mode](#settings-directory); the universal zip and the macOS
  bundles hold no marker.
- Linux targets need the system GTK 3 libraries. GTK 4 is an experimental
  opt-in on linux-x86_64: start QLogg with `bin/qlogg --gtk4` or `SWT_GTK4=1`
  (GTK 4 libraries required; without them QLogg runs on GTK 3 and logs a
  WARN). Open SWT GTK 4 defects affect scrolling and painting in the log view.
  Under GTK 4 Help > User Guide shows no guide window; a notice names the
  guide's file instead.
- On Windows, `qlogg.exe` runs QLogg in its own process, one build per
  architecture, and passes file
  names as given, also names outside the Windows code page for non-Unicode
  programs. `qlogg.cmd` beside it does the same where Windows blocks the
  `.exe`; rules and limits are in the user guide's
  [Command line](docs/user-guide.md#command-line).
- Releases, release candidates and `continuous` sign `qlogg.exe` and the
  setups with Authenticode; `qlogg.cmd` and local builds carry no signature.
  See [First launch](#first-launch).

## Command line

```text
qlogg [options] [[+line:N] file]...
java -jar qlogg.jar [options] [[+line:N] file]...
```

| Option | Effect |
|---|---|
| `-f`, `--follow` | Follow the files given |
| `-m`, `--multi` | Run as an independent instance; without it, the files go to the running QLogg as tabs |
| `-s`, `--load-session` / `-n`, `--new-session` | Restore the last session's tabs / start without them |
| `-d`, `--debug <level>`, `-l`, `--log` | Log level on stderr; also write the debug log file |
| `--window-width <px>`, `--window-height <px>` | Client-area size; without them, the size at the last exit, else 1024 x 768 |
| `--settings <dir>` | Settings directory |
| `+line:N` | Open the next file at line N |

`qlogg --help` prints every option. The user guide's
[Command line](docs/user-guide.md#command-line) has the full table, the exit
statuses and the Windows launchers' rules. To raise the maximum heap on Windows
or Linux, put an option such as `-Xmx8g` in `qlogg.vmoptions` beside
`qlogg.exe` or in the install folder
([JVM options file](docs/user-guide.md#jvm-options-file)).

## Settings directory

QLogg keeps its settings, session, logs and cache per user (Linux
`~/.config/qlogg`, Windows `%APPDATA%\QLogg`, macOS
`~/Library/Application Support/QLogg`), in the installation directory or on
Linux beside `bin/qlogg` when `portable.txt` or `qlogg.conf` is there, or in
`--settings <dir>`. The user guide's
[Settings directory](docs/user-guide.md#settings-directory) has the rules and
the files.

## Layout

| Path | Contents |
|---|---|
| `qlogg-bootstrap/` | Entry point of `qlogg.jar`: Java version check, target selection, SWT natives, nested-jar class loader |
| `qlogg-core/` | Threads, memory budget, file access, encoding, line index, documents and viewport; no SWT, no logging dependency |
| `qlogg-app/` | Command line, key bindings, controllers, view contracts, settings, search history and filters, About facts; no SWT |
| `qlogg-ui-swt/` | SWT views: main window, log views, search and quick find bars, dialogs; the toolbar and menu icon set (`src/icons/*.svg`), rendered to PNG at build time |
| `qlogg-launcher/` | Composition, logging configuration, architecture rules |
| `qlogg-dist/` | Universal jar, launchers, runtimes, archives, Windows installers and Linux packages; icons |
| `qlogg-bench/` | Benchmark harness, JMH probes and comparison scripts; not shipped |
| `config/` | Checkstyle, SpotBugs, find-sec-bugs and dependency-check configuration |
| `docker/`, `compose.yaml`, `scripts/` | Container build |
| `.github/` | The `ci`, `codeql`, `dependency-check`, `packages`, `sign-check` and `winget` workflows, the scripts their steps run, the CodeQL configuration, Dependabot configuration |
| `tools/icons.sh` | Renders the application icon from `qlogg-dist/src/icons/*.svg` |
| `docs/building.md`, `docs/ci.md` | Building, CI and releases |
| `docs/user-guide.md`, `docs/images/guide/` | The user guide Help > User Guide shows, and its screenshots |
| `tools/screenshots.sh`, `docs/images/` | Writes the light and dark screenshots and the user guide's images under Xvfb from generated mock logs (Linux). `tools/screenshots.sh installer [<run-id>]` runs separately: it needs `gh` and network, and copies the user guide's Windows setup pages from the `installer-screenshots-windows-x86_64` artifact of a CI run, by default the latest successful one on `main` |

## Documents

| Document | Covers |
|---|---|
| `<module>/README.md` | The module's packages, contracts and links to its topic documents under `<module>/docs/` |
| `qlogg-core/TESTING.md`, `qlogg-app/TESTING.md`, `qlogg-ui-swt/TESTING.md` | Test strategy and coverage by class |
| `docs/user-guide.md` | The user guide |
| `docs/building.md` | Build commands, GUI tests, split gate, coverage, archives, container build |
| `docs/ci.md` | CI jobs, signing and its setup, releases, package repository, Homebrew tap, WinGet, code scanning, dependency checks |
| `NOTICE`, `qlogg-dist/src/dist/THIRD-PARTY.txt` | Licenses of shipped components |
