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
lines up several files by timestamp. It runs locally, needs no account and
has no telemetry.

QLogg is written in Java 21 with SWT. It makes no network calls on its own:
**Help > Check for Updates...** opens the releases page in the browser, and a
second launch passes its files to the running QLogg over a connection that
stays on the computer.

QLogg is not an editor or a log collector, and it runs no macros, scripts or
plugins.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/qlogg-dark.png">
  <img src="docs/images/qlogg-light.png" alt="QLogg main window with highlighters, search results in the filtered view and the overview bar" width="880">
</picture>

## Features

| Area | Summary | Guide |
|---|---|---|
| Large files | Any size and line count; content stays on disk while indexing runs in the background, and the first lines show at once | [Opening files](docs/user-guide.md#open-files) |
| Opening | Command line, **File > Open...**, Recent Files and Recently Closed with Open All, Reopen Closed Tab, Favorites, drop on the window, clipboard text (up to 16 MiB, in memory); reload keeps marks and labels | [Opening files](docs/user-guide.md#open-files), [Recent files](docs/user-guide.md#reopen-recent-and-closed-files) |
| Following | Follow a growing file; reopen by name after truncation, replacement, rotation or a retargeted link, with retries; Keep file closed, on by default on Windows, for writers that rename over the file | [Follow a growing file](docs/user-guide.md#follow-a-growing-file) |
| Rotated files | A log and its rotated files (`app.log.1`, dated names) as one tab that follows the log through rotation, from **File > Include Rotated Files** or `--rotated` | [Rotated files](docs/user-guide.md#open-a-log-with-its-rotated-files) |
| Encodings | Detection (BOM, UTF-16, UTF-8, windows-1252 fallback) and a forced charset per file | [Choose the encoding](docs/user-guide.md#choose-the-encoding) |
| Search | Regex or literal, match case, whole word, inverse, combined expressions, in selection, start and end lines, auto-refresh, history, predefined filters, search with the selection, quick find, search all open files, search the files of a folder without opening them (exclude patterns, ten kept result sets with pin, `F4` steps) | [Search](docs/user-guide.md#search-and-the-filtered-view) |
| Filtered view | Matches, marks or both, with source line numbers, kept result tabs, context lines and range filters; an overview bar of matches and marks | [Search](docs/user-guide.md#search-and-the-filtered-view) |
| Filter tabs | A search's results as a tab that grows with the file, can be searched again, and goes back to its source line; kept in the session | [Filter tabs](docs/user-guide.md#open-results-in-a-filter-tab) |
| Highlighting | Highlighter sets (regex or text, line or match, capture groups, opacity, variance), automatic set selection, color labels, match highlight, keyword triggers on appended lines; syntax colors for timestamps, levels, stack traces, class names, URLs, keys and strings | [Highlighters](docs/user-guide.md#highlighters-and-color-labels), [Syntax colors](docs/user-guide.md#syntax-colors) |
| Column view | CSV, TSV, Apache access log, Serilog CLEF and log4j XML detected, or any of them or the timestamp split chosen from **View > Columns**, and shown in cells under a resizable header, with frozen columns, widths kept per format, multi-line records as one row, column-restricted search (`level:"ERROR"` and a Column drop-down), filters and highlighters, copy and save as tab-separated cells or original lines, and Show Record | [Column view](docs/user-guide.md#column-view) |
| Marks | Marks and mark comments, gutter bullets, Marks List | [Marks](docs/user-guide.md#marks-and-quick-find) |
| Timestamps | Format detection and user formats, time zones, caret and selection times, offsets, Go to Time, Scroll All Tabs and Time Sync groups, time spread on the overview bar | [Timestamps](docs/user-guide.md#timestamps) |
| Viewing | Line numbers, go to line and `+line:N`, Go Back and Go Forward over jumps, block selection, copy with line numbers, save of a selection or the filtered view, text wrap, whitespace and line-end markers, control characters as boxed hex codes, hidden ANSI colors, folding of multi-line entries, font zoom, light, dark and system themes, view color schemes apart from the theme (Light, Dark, nine bundled and user scheme files) | [Move around](docs/user-guide.md#move-around-a-file), [Copy and save](docs/user-guide.md#copy-and-save-lines), [Folding](docs/user-guide.md#fold-multi-line-entries), [View options](docs/user-guide.md#view-options), [View colors](docs/user-guide.md#choose-view-colors) |
| Multiple files and windows | Movable, renamable tabs with a dot for new lines or matches, a tab menu, Open, tab list (with the hidden count) and Close buttons beside the tabs, Switch to File, options to close the window with its last tab and to show the last used tab after a close; several main windows, tabs moved between them as they are, Always on Top and Full Screen per window | [Tabs and windows](docs/user-guide.md#tabs-and-windows) |
| Sessions and settings | Session restore of tabs, filter tabs, marks, offsets and sync groups; remembered position, encoding and time format per file; remembered window state; **Tools > Preferences...** with a shortcut editor | [Sessions](docs/user-guide.md#sessions-and-recent-files), [Customize QLogg](docs/user-guide.md#customize-qlogg) |
| Portable settings | Settings beside the installation, or on Linux beside `bin/qlogg`, when `portable.txt` or `qlogg.conf` is there, or in `--settings <dir>` | [Settings folder](#settings-folder) |
| Single instance | A second launch hands its files to the running QLogg over an authenticated loopback connection, or to the next one while it quits; any other failure opens a window of its own, which keeps the session only when no other QLogg does. Ending the process saves settings and the session | [Launch QLogg again](docs/user-guide.md#launch-qlogg-again-while-it-runs) |
| Tools and Help | Command palette; scratchpad transforms; path commands, Open in Editor and Open Path at Caret; Keyboard Shortcuts, Show Log with a warning marker, debug log file, Report an Issue, Check for Updates (opens the releases page), and the user guide in its own browser window (on Linux in portable and `--settings` mode, the system's HTML application); macOS application menu | [Command palette](docs/user-guide.md#find-a-command-or-key), [Scratchpad](docs/user-guide.md#scratchpad), [Logs and troubleshooting](docs/user-guide.md#logs-and-troubleshooting) |

The guide's [Menus](docs/user-guide.md#menus) section lists every menu item,
and **Help > Keyboard Shortcuts** lists every key binding.

## Installing

Each release offers a Windows setup, portable zip and tar.gz archives,
`.deb` and `.rpm` packages, a macOS disk image and zip, and a universal zip
for an installed Java 21. Every downloaded file installs without a network
connection. The [user guide](docs/user-guide.md#install-qlogg) has the install
steps for each; [docs/installing.md](docs/installing.md) has the install
folders, silent setup and its exit codes, the package repository channels and
the Homebrew casks.

On Linux, QLogg needs glibc 2.34 or later: Ubuntu 22.04, Debian 12, RHEL 9,
Fedora 35 or newer. On Debian and Ubuntu, or Fedora and RHEL, install from the
signed package repository, amd64 or arm64, and upgrade with the system's
updates.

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

### First launch

Releases, release candidates and the `continuous` build are signed: the
Windows executables and setups with Authenticode, the macOS apps and disk
images with Developer ID and notarized by Apple, and the Linux packages
through the signed package repository. A downloaded copy can show these
prompts at first launch:

| Platform | First launch |
|---|---|
| Windows | A new release can show SmartScreen's "Windows protected your PC"; choose **More info**, then **Run anyway**. `qlogg.cmd` cannot be signed: from a zip extracted without unblocking it first (**Properties**, **Unblock**), choose **Run** at "The publisher could not be verified". |
| macOS | macOS asks once whether to open an app downloaded from the Internet; choose **Open**. |

A local or container build is not signed. On Windows, choose **More info**,
then **Run anyway** at SmartScreen; on macOS, choose **Open Anyway** in
**System Settings > Privacy & Security**, or run
`xattr -dr com.apple.quarantine QLogg.app` before the first launch. Signing detail is in [docs/ci.md](docs/ci.md); each release
lists the SHA-256 of every archive in `SHA256SUMS`.

## Building

Build with JDK 21 and the Maven wrapper. On Linux the GUI tests need GTK 3
and a display; `xvfb-run` gives them one, at the screen size CI uses:

```sh
xvfb-run -a -s "-screen 0 1280x1024x24" ./mvnw clean verify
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
  six targets under an installed Java 21, their SWT libraries in `lib/swt`, and
  the scripts `bin/qlogg` and `qlogg.cmd`. On Windows the native installs are the setup and the portable
  zip.
- Each bundle adds a Java runtime for its target, so it needs no installed
  Java. The Linux and Windows bundles hold `portable.txt` and run in
  [portable mode](#settings-folder); the universal zip and the macOS
  bundles hold no marker.
- Linux targets need the system GTK 3 libraries. GTK 4 is an experimental
  opt-in on linux-x86_64: start QLogg with `bin/qlogg --gtk4` or
  `SWT_GTK4=1`; without the GTK 4 libraries it starts on GTK 3 and logs a
  warning. Open SWT GTK 4 defects affect scrolling and painting in the log
  view. Under GTK 4 Help > User Guide shows no guide window; a notice names the
  guide's file instead.
- On Windows, `qlogg.exe` runs QLogg in its own process, one build per
  architecture, and passes file names as given, also names outside the
  Windows code page for non-Unicode programs. `qlogg.cmd` beside it does the
  same where Windows blocks the `.exe`; rules and limits are in
  [Windows launchers](docs/command-line.md#windows-launchers).
- Releases, release candidates and `continuous` sign `qlogg.exe` and the
  setups with Authenticode; `qlogg.cmd` and local builds carry no signature.
  See [First launch](#first-launch).
- File associations: on Windows the portable zip's `register-associations.cmd`,
  per user; the macOS bundle declares its document types; the installers and
  packages register them. On Windows the script and the setup also add Open in
  QLogg to the Explorer right-click menu. Details are in
  [qlogg-dist](qlogg-dist/README.md#launchers).

## Command line

```text
qlogg [options] [[+line:N] file]...
java -jar qlogg.jar [options] [[+line:N] file]...
```

| Option | Effect |
|---|---|
| `-f`, `--follow` | Follow the files given |
| `-m`, `--multi` | Open in a separate QLogg; without it, the files go to the running QLogg as tabs |
| `-s`, `--load-session` / `-n`, `--new-session` | Restore the last session's tabs / start without them |
| `-d`, `--debug <level>`, `-l`, `--log` | Log level on standard error; also write the debug log file |
| `--window-width <px>`, `--window-height <px>` | Window size in pixels, without the frame; without them, the size at the last exit, else 1024 x 768 |
| `--settings <dir>` | Settings folder |
| `+line:N` | Open the next file at line N |

- `qlogg --help` prints every option; the user guide's
  [Command line](docs/user-guide.md#command-line) has the full table.
- [docs/command-line.md](docs/command-line.md) has the exit statuses, the
  Windows launchers' rules and the JVM options file.
- To raise the maximum heap on Windows or Linux, put an option such as
  `-Xmx8g` in `qlogg.vmoptions` beside `qlogg.exe` or in the install folder
  ([JVM options file](docs/command-line.md#jvm-options-file)).

## Settings folder

QLogg keeps its settings, session, logs and cache in one folder:

- Per user: Windows `%APPDATA%\QLogg`; Linux `$XDG_CONFIG_HOME/qlogg`, by
  default `~/.config/qlogg`; macOS `~/Library/Application Support/QLogg`.
- Portable: the installation folder, or on Linux `bin`, when `portable.txt` or
  `qlogg.conf` is there.
- The folder given with `--settings <dir>`.

QLogg does not start when another account owns the per-user folder or can
write to it; a portable or `--settings` folder in that state starts with a
warning. When another account can rename or replace a folder above the
settings folder, QLogg starts with a warning for every kind of folder.

**Help > Open Settings Folder** opens it. The user guide's
[Settings folder](docs/user-guide.md#settings-folder) has the rules and the
files.

## Layout

| Path | Contents |
|---|---|
| `qlogg-bootstrap/` | Entry point of `qlogg.jar`: Java version check, target selection, SWT natives, nested-jar class loader |
| `qlogg-core/` | Threads, memory budget, file access, encoding, line index, documents and viewport; no SWT, no logging dependency |
| `qlogg-app/` | Command line, key bindings, controllers, view contracts, settings, search history and filters, About facts; no SWT |
| `qlogg-ui-swt/` | SWT views: main window, log views, search and quick find bars, dialogs; the toolbar and menu icon set (`src/icons/*.svg`), rendered to PNG at build time |
| `qlogg-launcher/` | Composition, logging configuration, architecture rules (`qlogg-launcher/docs/architecture-rules.md`) |
| `qlogg-dist/` | Universal jar, launchers, runtimes, archives, Windows installers and Linux packages; icons |
| `qlogg-bench/` | Benchmark harness, JMH probes and comparison scripts; not shipped |
| `config/` | Checkstyle, SpotBugs, find-sec-bugs and dependency-check configuration |
| `docker/`, `compose.yaml`, `scripts/` | Container build |
| `.github/` | The `ci`, `codeql`, `dependency-check`, `packages` and `sign-check` workflows, the scripts their steps run, the CodeQL configuration, Dependabot configuration |
| `tools/icons.sh` | Renders the application icon from `qlogg-dist/src/icons/*.svg` |
| `docs/installing.md` | Downloads, Windows setup, silent setup |
| `docs/building.md`, `docs/ci.md`, `docs/distribution.md` | Building, CI, releases, package repository, Homebrew tap |
| `docs/user-guide.md`, `docs/images/guide/` | The user guide and its screenshots; the build converts it to the page Help > User Guide shows |
| `docs/command-line.md` | Exit statuses, Windows launchers, JVM options file |
| `tools/screenshots.sh`, `docs/images/` | Writes the light and dark screenshots and the user guide's images under Xvfb from generated mock logs (Linux) |

## Documents

| Document | Covers |
|---|---|
| `<module>/README.md` | The module's packages, contracts and links to its topic documents under `<module>/docs/` |
| [`qlogg-core/TESTING.md`](qlogg-core/TESTING.md), [`qlogg-app/TESTING.md`](qlogg-app/TESTING.md), [`qlogg-ui-swt/TESTING.md`](qlogg-ui-swt/TESTING.md), [`qlogg-launcher/TESTING.md`](qlogg-launcher/TESTING.md), [`qlogg-dist/TESTING.md`](qlogg-dist/TESTING.md) | Test strategy and coverage by class |
| [`docs/user-guide.md`](docs/user-guide.md) | The user guide |
| [`docs/command-line.md`](docs/command-line.md) | Usage lines, exit statuses, Windows launchers, JVM options file |
| [`docs/installing.md`](docs/installing.md) | Each download, Windows setup choices, silent setup and exit codes, Homebrew trust, switching package repositories |
| [`docs/building.md`](docs/building.md) | Build commands, GUI tests, split gate, coverage, archives, container build, screenshots |
| [`docs/ci.md`](docs/ci.md) | CI jobs, signing and its setup, releases, code scanning, dependency checks |
| [`docs/distribution.md`](docs/distribution.md) | Package repository, Homebrew tap |
| [`qlogg-dist/docs/windows-setup.md`](qlogg-dist/docs/windows-setup.md) | The NSIS setup and uninstaller |
| [`qlogg-launcher/docs/architecture-rules.md`](qlogg-launcher/docs/architecture-rules.md) | ArchUnit rules, their reasons and fixtures |
| [`qlogg-dist/docs/launchers.md`](qlogg-dist/docs/launchers.md) | `qlogg.exe`, `qlogg.cmd`, the JVM options file, names outside the ANSI code page |
| [`SECURITY.md`](SECURITY.md) | Reporting a vulnerability privately, supported versions |
| [`LICENSE`](LICENSE) | The Apache License 2.0 |
| [`NOTICE`](NOTICE), [`qlogg-dist/src/dist/THIRD-PARTY.txt`](qlogg-dist/src/dist/THIRD-PARTY.txt) | Licenses of shipped components |
