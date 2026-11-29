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

QLogg is a cross-platform viewer for large and growing log files, written in
Java 21 with SWT. It has no telemetry or account, never checks for updates on
its own (Help > Check for Updates opens the releases page in the browser), and
needs no network to run; its only socket is a loopback endpoint that passes
files from a second launch to the running instance.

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
repository, amd64 or arm64, and upgrade with the system's updates.

Releases, Debian and Ubuntu:

```sh
sudo curl -fsSLo /etc/apt/sources.list.d/ajdailey.sources https://ajdailey.github.io/packages/ajdailey.sources && sudo apt update && sudo apt install qlogg
```

Releases, Fedora and RHEL:

```sh
sudo curl -fsSLo /etc/yum.repos.d/ajdailey.repo https://ajdailey.github.io/packages/ajdailey.repo && sudo dnf install qlogg
```

Release candidates and releases, Debian and Ubuntu:

```sh
sudo curl -fsSLo /etc/apt/sources.list.d/ajdailey.sources https://ajdailey.github.io/packages/ajdailey-testing.sources && sudo apt update && sudo apt install qlogg
```

Release candidates and releases, Fedora and RHEL:

```sh
sudo curl -fsSLo /etc/yum.repos.d/ajdailey.repo https://ajdailey.github.io/packages/ajdailey-testing.repo && sudo dnf install qlogg
```

Each testing file is saved under the release file's local name, so running
one command replaces the other's repository. After a switch back to
releases, an installed release candidate stays until the next release
upgrades it. To remove the repository, remove `qlogg`,
then delete `/etc/apt/sources.list.d/ajdailey.sources` or
`/etc/yum.repos.d/ajdailey.repo`.

| Download | Installs |
|---|---|
| `.deb` (Debian, Ubuntu), `.rpm` (Fedora, RHEL) | `/opt/qlogg`, `/usr/bin/qlogg`, a desktop entry with the icon at every size, and Open With for text and log files. Needs GTK 3: `libgtk-3-0t64` or `libgtk-3-0`, or `gtk3`. Removing the package removes them and keeps the settings in `~/.config/qlogg` |
| `-setup.exe`, for all users | `C:\Program Files\QLogg`; Windows asks for administrator approval when Next leaves the type page |
| `-setup.exe`, for me only | `%LOCALAPPDATA%\Programs\QLogg` |
| `-setup.exe`, portable | A folder you choose and can write to, outside Program Files and Windows, with `portable.txt`, so the settings stay in that folder. Nothing is registered with Windows; delete the folder to remove it |
| `.dmg` (macOS) | Open it and drag `QLogg.app` onto the `Applications` link beside it. Delete `/Applications/QLogg.app` to remove it; the settings stay in `~/Library/Application Support/QLogg` |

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
`portable.txt` or `qlogg.conf`. Setup starts without administrator rights, and
per-user and portable installs never ask for them. The finish page starts
QLogg as the signed-in user, without administrator rights. The pages are shown
in the
[user guide](docs/user-guide.md#installing).

Silent setup takes `/S` with `/MACHINE`, `/USER` or `/PORTABLE`, `/DESKTOP`
for the desktop shortcut (ignored for portable), `/NOEXPLORERMENU` to leave out
Open in QLogg, and `/D=<folder>` last and
unquoted; `/S` alone installs for the current user. It never starts QLogg. It
exits 2 when the folder is refused, and 3 for the current user when Windows
gives the account no `%LOCALAPPDATA%`. `/MACHINE` needs an elevated caller, such
as an administrator command prompt; otherwise setup exits 5 and writes the
reason to standard error, without a UAC prompt. `"<folder>\uninstall.exe" /S`
uninstalls silently, with the same rule for an all-users install.

The Windows zips hold `register-associations.cmd`: it adds Open With for
`.log` and `.txt` and Open in QLogg for the current user (`HKCU` only), and
`register-associations /u` removes them, with the `*\shell` and `*` keys when
nothing else is under them.

Package versions replace `-` with `~`, so `0.2.0-rc1` is `0.2.0~rc1` and sorts
before `0.2.0`.

### First launch

Releases, release candidates and the `continuous` build (every push to
`main`) sign `qlogg.exe`, the uninstaller and the setup with Authenticode,
publisher Adam Dailey, and sign `QLogg.app` and the disk image with Developer
ID, notarized by Apple with the ticket stapled. A
local, container or probe-branch build signs no Windows file and ad-hoc signs
`QLogg.app`. A downloaded copy shows these prompts:

| Platform | First launch |
|---|---|
| Windows, signed | `qlogg.exe` and the setup open with no SmartScreen prompt (measured on one host, Windows 11 build 26300). `qlogg.cmd` carries no signature: "Open File - Security Warning", "The publisher could not be verified"; choose Run. |
| Windows, local build | `qlogg.exe` and the setup: SmartScreen shows "Windows protected your PC" with Unknown publisher; choose More info, then Run anyway. `qlogg.cmd` as above. |
| macOS, signed | `QLogg.app` from the zip or the disk image: macOS asks once whether to open an app downloaded from the Internet; choose Open. No Open Anyway step (measured on one host, macOS 27.2.1 on Apple Silicon). |
| macOS, local build | macOS refuses the first open. Open System Settings > Privacy & Security and choose Open Anyway for QLogg, or run `xattr -dr com.apple.quarantine /Applications/QLogg.app` (or the extracted `QLogg.app`) before the first launch. A `QLogg.app` copied from the disk image keeps the disk image's download mark. |

On Windows, unblock the downloaded zip before extracting it (Properties,
Unblock, or `Unblock-File`): nothing extracted from it then carries the
internet mark, and neither launcher prompts. Neither leaves a console window
open. Measured on Windows 11 26H2 with SmartScreen at its default and Smart App
Control off.

The prompt follows the download mark (the Windows Mark of the Web, the macOS
quarantine attribute), so a copy without it, such as one from removable media,
shows none. The universal jar needs none:
`java -jar lib/qlogg.jar` runs under an installed, signed Java 21. Each release
lists the SHA-256 of every archive in `SHA256SUMS`.

## Building

Build with JDK 21 and the Maven wrapper:

```sh
xvfb-run -a ./mvnw clean verify
```

`verify` runs Spotless, Checkstyle, SpotBugs with find-sec-bugs, the ArchUnit
rules and every test, and builds the universal jar and the bundle for the build
host. Fix formatting with `./mvnw spotless:apply`.

| Command | Builds |
|---|---|
| `./mvnw clean verify` | Universal zip and the host target's bundle |
| `./mvnw clean verify -Dqlogg.target=<target>` | Universal zip and that target's bundle; compiles the UI against that target's SWT fragment and skips the `swt` tests |
| `./mvnw clean verify -Pall-targets` | Universal zip and all six bundles |

### GUI tests

Tests tagged `swt` open windows.

| Host | `swt` tests |
|---|---|
| Linux | Run when `DISPLAY` is set, skipped otherwise. Surefire sets `GDK_BACKEND=x11`, so under `xvfb-run` the windows go to Xvfb even in a Wayland session |
| Windows | Always run |
| macOS | Always run, with `-XstartOnFirstThread` |

### Split gate

`-Dqlogg.gate` splits `verify` into a half that needs no display and a half
that needs one, so builds sharing one Xvfb host serialize only the second.
Run the halves in this order in one tree; together they run every test and
check of a plain `verify` (`-Dqlogg.gate=all`, the default).

| Command | Runs |
|---|---|
| `./mvnw -B clean verify -Dqlogg.gate=headless` | Spotless, Checkstyle, SpotBugs, the ArchUnit rules and every test not tagged `swt`; builds the jar and bundle |
| `xvfb-run -a ./mvnw -B verify -Dqlogg.gate=gui` | Only the `swt` tests, including the `qlogg-dist` smoke test, over the headless half's build |

### Coverage

`-Pcoverage` runs every test under the JaCoCo agent and writes the line and
branch coverage of the shipped modules (`qlogg-core`, `qlogg-app`,
`qlogg-ui-swt`, `qlogg-launcher`, `qlogg-bootstrap`) to
`qlogg-dist/target/site/jacoco-aggregate/` (`index.html`, `jacoco.xml`).
`qlogg-bench` is left out. Each module's tests append to its
`target/jacoco.exec`, so the split gate's halves both take the profile and the
gui half's report covers both:

```sh
./mvnw -B clean verify -Pcoverage -Dqlogg.gate=headless
xvfb-run -a ./mvnw -B verify -Pcoverage -Dqlogg.gate=gui
```

A run on Linux leaves the Windows and macOS classes partly uncovered. The
profile's `prepare-agent` sets `qlogg.test.agent`, which every surefire
`argLine` reads as `@{qlogg.test.agent}`; an execution whose `argLine` drops it
runs unmeasured.

### Archives

Archives, disk images, installers and packages are written to `dist/`, which no build step
deletes. They are built on Linux x86_64 only, because packaging runs `tar`,
`jlink`, `jmod`, launch4j's x86-64 Linux linker, `rcodesign`, `nfpm`, and
`makensis` unpacked from Ubuntu's `nsis` packages with `dpkg-deb`. On any other
host `qlogg-dist` builds and smoke-tests `qlogg.jar` and writes no archive.

The Temurin JDK archives, `rcodesign`, `nfpm` and the `nsis` packages are
downloaded once into `~/.cache/qlogg-build/`, outside the Maven cache and the
app's own `~/.cache/qlogg` (`-Dqlogg.cache.dir` overrides it), and checked
against pinned SHA-256 digests.

Builds are reproducible: with the same JDK (CI's Temurin 21.0.13.1+2), two
builds of one commit write byte-identical jars, `qlogg.exe`, archives, disk
images, installers and packages, every entry dated
`project.build.outputTimestamp` from the parent POM. The container build writes
the same 15 files as CI's
`package` job for the same `-Drevision`. `.github/scripts/check-reproducible.sh` builds twice and
compares SHA-256.

### Container build

A host with Docker (or Podman with compose) and no JDK builds in the image
`docker/Dockerfile` defines: Temurin 21, git, jq, Xvfb, the X11 utilities,
GTK 3 and 4 and WebKitGTK 4.1. `compose.yaml` holds the mounts and environment
and runs the same `./mvnw`. The default command runs CI's `package` job, and
`check` its Linux `test` job.

```sh
scripts/container.sh               # clean package -Pall-targets,sbom: archives, installers, packages, SBOM into dist/
scripts/container.sh check         # xvfb-run ./mvnw clean verify, SWT and user guide tests included
scripts/container.sh check -Pcoverage  # the same, plus the coverage report
scripts/container.sh clean         # ./mvnw clean, and empty dist/
scripts/container.sh shell         # a shell in the build image
scripts/container.sh --rebuild     # rebuild the build image first
scripts/container.sh --out DIR     # write the archives to DIR
scripts/container.sh ./mvnw -B spotless:check
scripts/container.sh env SWT_GTK4=1 xvfb-run -a ./mvnw -B verify -pl qlogg-ui-swt,qlogg-launcher,qlogg-dist -am
```

- Any other command runs verbatim in the image at the repository root.
- Windows uses `scripts\container.bat` with the same arguments, from cmd or
  PowerShell; commas, `=` and quoted arguments reach the image as typed. WSL
  uses the Linux script. A double-clicked `container.bat` waits for a key
  before its window closes; a run from cmd or PowerShell never waits.
  `container.bat` turns `%Q` inside an argument into `1` and drops a `!` from
  an `--out` path.
- `QLOGG_CONTAINER_DRYRUN=1` prints the output directory and the
  `docker compose run` line, and runs nothing.
- Both scripts stamp the image's `io.github.ajdailey.qlogg.dockerfile-sha256`
  label with the SHA-256 of `docker/Dockerfile` when they build it, and print
  a note when the label differs or is missing, as on an image a plain
  `docker compose build` made. `--rebuild` refreshes it; nothing rebuilds on
  its own.
- The output directory is bind-mounted over `dist/`, so `clean` empties it and
  never removes it.
- The Maven repository and the wrapper's Maven live in the named volume
  `qlogg-maven-repo`; the JDK archives and tools `dist.xml` downloads live in
  `qlogg-build-tools`.
- The `env SWT_GTK4=1` line runs CI's `test-gtk4` job on the experimental
  GTK 4 backend. Its tests use `target/test-home-gtk4` as `user.home`, apart
  from GTK 3's `target/test-home`: SWT caches shell trims there, and GTK 3's
  values misplace GTK 4 shells.
- `check` passes its arguments to `mvnw`. The container builds the coverage
  report but publishes no badge: publishing needs the workflow's
  `contents: write` token.
- On Linux the container runs as the calling user, so files in `dist/` and
  `target/` belong to that user. `container.sh` first runs
  `chmod -R a+rwX` as root on both volumes, so a volume that a root run or an
  older image left root-owned stays writable.
- The service is `linux/amd64`, because packaging runs launch4j's x86-64
  linker; an arm64 host runs it under its engine's emulation.

### Continuous integration

CI builds and tests every push, pull request and `v*` tag on all six targets,
then runs each archive, installer and package on its own target. A push to
`main` or a `v*` tag signs the Windows executables and setups and signs,
notarizes and staples the macOS bundles and disk images; a pushed `v*`
tag drafts a GitHub Release, and publishing it adds the Linux packages to the
package repository. CodeQL scans the Java sources and the workflows on every
push to `main`, every pull request and weekly; it runs only in CI. Jobs,
signing, releases, the package repository, code scanning and dependency checks
are in [docs/ci.md](docs/ci.md).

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
  six targets under an installed Java 21, with `bin/qlogg`, `qlogg.exe` and
  `qlogg.cmd`.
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
- On Windows, `qlogg.cmd` is a second launcher beside `qlogg.exe`. It passes
  file names dropped on it or typed after it to QLogg as given, `&`, `^`, `%`
  and `!` included, and runs nothing in them. It also passes names outside the
  Windows code page for non-Unicode programs, which `qlogg.exe` delivers with
  `?` or a look-alike character; limits are in
  [qlogg-dist](qlogg-dist/README.md#launchers).
- Releases, release candidates and `continuous` sign `qlogg.exe` and the
  setups with publisher Adam Dailey; `qlogg.cmd` and local builds carry no
  publisher signature. See [First launch](#first-launch).

## Command line

```text
qlogg [options] [[+line:N] file]...
java -jar qlogg.jar [options] [[+line:N] file]...
```

| Option | Effect |
|---|---|
| `-h`, `--help`, `--help-all` | Print usage and exit 0 |
| `-v`, `--version` | Print `qlogg <version>` and exit 0 |
| `-d`, `--debug <level>` | stderr log level: `1` INFO, `2` DEBUG, `3` and above TRACE, or `error`, `warn`, `info`, `debug`, `trace`; WARN when absent. Show Log (INFO) and the `-l` file (DEBUG) take it when finer. It applies to QLogg's own loggers; the Java runtime's stay at INFO |
| `-l`, `--log` | Also write the log at DEBUG to `logs/qlogg.log` in the settings directory, for this run; a process that is not the running instance (`-m`, or a failed handoff) writes `logs/qlogg-<pid>.log` |
| `-m`, `--multi` | Run as an independent instance: no handoff, and it never replaces the saved session |
| `-s`, `--load-session` / `-n`, `--new-session` | Restore the last session's tabs / start without them. Without either, the session is restored when no file is given and `session.loadLast` is on. A run that does not restore the session does not save its tabs |
| `-f`, `--follow` | Follow the files given |
| `--rotated` | Open each file with its rotated files (`app.log.1`, `app-2026-11-25.log`) as one tab, oldest first; without it a file opens alone |
| `--window-width <px>`, `--window-height <px>` | Client-area size, each independently; without them, the size at the last exit, else 1024 x 768 |
| `--window-x <px>`, `--window-y <px>` | Window position; ignored on Wayland, where the compositor places windows, and under GTK 4, which cannot move a window |
| `--settings <dir>` | Settings directory, created owner-only when missing; holds `qlogg.conf` and QLogg's SWT native cache |
| `+line:N` | Open the next file at line N, once indexing reaches it; a line past the end goes to the last line |
| `--gtk4` | `bin/qlogg` only: sets `SWT_GTK4=1` for the experimental GTK 4 backend and is not passed to Java, so `qlogg.jar`, `qlogg.exe` and `qlogg.cmd` reject it |
| `--` | End of options |
| `file` | Files to open, a tab each; the last one is shown. Without `-m`, they go to the running instance for the same settings directory, with `-f`, `--rotated` and `+line:N`; a running instance without rotated sets refuses `--rotated`, and the launch opens its own window |

Options combine: `-mf`, `--opt=value`, `-d2`. A command-line error prints a
message to stderr. Exit statuses:

| Status | Meaning |
|---|---|
| `0` | Normal exit, or the files went to the running instance |
| `1` | Command-line error: unknown option, bad value, `-s` with `-n`, `+line:N` without a file, unusable `--settings` |
| `2` | Unsupported platform or Java, not started from `qlogg.jar`, or the macOS main-thread relaunch failed |
| `3` | The SWT natives could not be prepared or the display could not start, for example without the GTK libraries |
| `4` | A Java `Error` on the UI thread, or more than 10 runtime exceptions there within 1 s, ended the run; the session is saved unless that quit failed too |

## Settings directory

QLogg keeps its files in the first directory that applies:

| Mode | When | Directory |
|---|---|---|
| Explicit | `--settings <dir>` | `<dir>` |
| Portable | `portable.txt` or `qlogg.conf` exists in the installation directory, the parent of `lib/` | The installation directory |
| Portable (Linux) | `portable.txt` or `qlogg.conf` exists beside the `bin/qlogg` script, and neither in the installation directory | `bin/` |
| Per-user | Otherwise | Linux `$XDG_CONFIG_HOME/qlogg` (default `~/.config/qlogg`), Windows `%APPDATA%\QLogg`, macOS `~/Library/Application Support/QLogg` |

Either file selects portable mode whatever it holds, so an empty `qlogg.conf`
does too. QLogg writes `qlogg.conf` at its first save; an archive never holds
one, so unpacking a newer archive over a portable folder keeps the settings.
In a macOS bundle the installation directory is `QLogg.app/Contents/app`,
inside the signed bundle; portable use there goes through `--settings`.

| File | Contents |
|---|---|
| `qlogg.conf` | Settings (Java properties, `version=1`); the keys are in [qlogg-app settings](qlogg-app/docs/settings.md#keys) |
| `qlogg_session.conf` | The session: each window's tabs, position, size, maximized state and Always on Top |
| `positions.conf` | Position, encoding override, timestamp and column choices of the last 500 files |
| `qlogg_error.flag` | Present after a run quit for UI-thread failures, until the next session restore skips the tabs; holds `noticeShown` once a launch showed the notice |
| `instance.lock`, `instance.endpoint` | Single-instance lock and handoff endpoint |
| `logs/` | Debug log files |
| `colors/` | User color schemes, `<id>.properties` ([format](qlogg-app/docs/settings.md#color-scheme-files)) |
| `cache/` | The user guide's copy; the universal jar's SWT natives in `cache/swt` (explicit and portable mode); on Windows, the guide browser's data in `cache\webview2` |
| `qlogg.conf.invalid` and the like | A malformed file's last copy, kept at the next save |

- In explicit and portable mode on Linux, `user.home` is the settings
  directory, so GTK's `.swt/trims.prefs` lands there too.
- On Linux and macOS a launch hands its files over only when the settings
  directory belongs to the current user and no one else can write it; otherwise
  every launch opens its own window.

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
| `.github/` | CI, CodeQL and dependency-check workflows, the scripts their steps run, the CodeQL configuration, Dependabot configuration |
| `tools/icons.sh` | Renders the application icon from `qlogg-dist/src/icons/*.svg` |
| `docs/user-guide.md`, `docs/images/guide/` | The user guide Help > User Guide shows, and its screenshots |
| `tools/screenshots.sh`, `docs/images/` | Writes the light and dark screenshots and the user guide's images under Xvfb from generated mock logs (Linux). `tools/screenshots.sh installer [<run-id>]` runs separately: it needs `gh` and network, and copies the user guide's Windows setup pages from the `installer-screenshots-windows-x86_64` artifact of a CI run, by default the latest successful one on `main` |

## Documents

| Document | Covers |
|---|---|
| `<module>/README.md` | The module's packages, contracts and links to its topic documents under `<module>/docs/` |
| `qlogg-core/TESTING.md`, `qlogg-app/TESTING.md`, `qlogg-ui-swt/TESTING.md` | Test strategy and coverage by class |
| `docs/user-guide.md` | The user guide |
| `docs/ci.md` | CI jobs, signing and its setup, releases, dependency checks |
| `NOTICE`, `qlogg-dist/src/dist/THIRD-PARTY.txt` | Licenses of shipped components |
