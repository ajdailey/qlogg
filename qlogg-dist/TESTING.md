# qlogg-dist testing

Tests of the [qlogg-dist](README.md) jar, bundles, launchers and installers,
and the CI checks of each archive.

`SmokeTest` (tag `swt`) runs at `integration-test` against the built jar and,
on linux-x86_64, the extracted bundle. Each child runs under `ChildRun`, which
reads its merged output on a thread:

- A wait that ends because the output ended returns only after the thread has
  queued every line, so a child that exits at once keeps its output.
- Each failure message gives the exit code, the time since the start and the
  output read.
- Each run ends by destroying the process's descendants, then the process, so
  the macOS relaunched child does not outlive the build.


| Case | Checks |
|---|---|
| `java -jar qlogg.jar -v` | Prints the manifest version as its first line |
| `-v` through `ExeLoaderProbe` | Started as `qlogg.exe` starts it, through a `URLClassLoader` over a copy of the jar in a folder with a CJK name, prints the same line; skipped where file names cannot hold CJK |
| The jar alone in a folder, `--settings <dir> -v` | Leaves no `cache` in `<dir>`; on Linux the natives are under `XDG_CACHE_HOME` |
| Universal zip, `--settings <dir> -v` with a file in place of the per-user cache | Holds `lib/swt/<target>` for all six targets and starts, so it unpacks nothing; on a linux-x86_64 host, which builds the archives |
| Jar content | Digests hold no CR and each `natives.` list is in name order, so a Windows build writes the same jar |
| Jar notices | `META-INF/` holds `LICENSE`, `NOTICE` and `THIRD-PARTY.txt` |
| `java -jar qlogg.jar` | Opens a 900 x 600 window at 50,40 (the location not checked under GTK 4, which cannot move a window) and writes no `logs` folder |
| Linux bundle marker | A one-line `portable.txt` and no `qlogg.conf` |
| Linux bundle with `-l`, `PATH` holding only `uname`, `readlink`, `mkdir` and, where installed, `bwrap` | Reports its own `runtime/` as `java.home`, opens the same window, and after SIGTERM leaves one `qlogg-<pid>.log` holding the shutdown hook's line and no other file in `logs` |
| Linux bundle runtime | Has `jdk.charsets` and no `keytool`, and supports every charset the Encoding menu lists (`CharsetProbe`) |
| Linux bundle `bin/qlogg`, stub `runtime/bin/java` | `qlogg -m --gtk4 -- --gtk4` passes `SWT_GTK4=1`, the JVM options, `-jar <home>/lib/qlogg.jar`, `-m`, `--`, `--gtk4` |

The module's other test classes and probes:

| Class | Covers |
|---|---|
| `MacCommandLineScriptTest` (Linux, macOS) | `src/macos/qlogg` run against a stub `Contents/MacOS/QLogg` through an absolute link inside a linked folder, a relative link chain and directly runs the stub by its real path in the bundle with the arguments unchanged |
| `VmOptionsTest` (Linux, macOS) | Compiles `vmoptions.c` with `src/test/c/vmoptions_probe.c` by the host `cc` under AddressSanitizer and UndefinedBehaviorSanitizer, and runs it on generated files: order, comments, blank lines, trimming, BOM, CRLF, UTF-8 to UTF-16, the three limits at and over each, invalid UTF-8 in an option and a comment, and each memory bound with 16 GiB and with unknown physical memory, with the exact reason text |
| `LauncherScriptGlibcTest` (Linux) | `src/bin/qlogg` under `/bin/sh`, `dash` and `bash`, each where installed, with a PATH of stubs (`getconf` printing a set value, dialog tools recording their arguments, a `runtime/bin/java` printing `java`): glibc 2.31 and 1.99 print the message and exit 5; the dialog is `zenity`, else `kdialog`, else `xmessage`, and none without `DISPLAY` or `WAYLAND_DISPLAY`; 2.34, 2.39, 2.100 and 3.0 start Java; no `getconf`, empty, musl and malformed output start Java |
| `LauncherScriptShaderCacheTest` (Linux) | `src/bin/qlogg` under `/bin/sh`, `dash` and `bash`, each where installed, against a stub `runtime/bin/java` printing `MESA_SHADER_CACHE_DIR` and `__GL_SHADER_DISK_CACHE_PATH`: both unset in per-user mode and for a `--settings` after `--`; both `<settings>/cache/shaders` for each portable marker, and for `--settings <dir>` and a relative `--settings=<dir>`, which win over a portable marker; `cache/shaders` created owner-only, and not for a missing `--settings` directory; a variable already set, even empty, kept |
| `LauncherScriptVmOptionsTest` (Linux) | `src/bin/qlogg` under `/bin/sh`, `dash` and `bash`, each where installed, against a stub `runtime/bin/java` printing `LC_ALL` and its arguments: both files and their order, `XDG_CONFIG_HOME` unset or relative, the portable markers, quotes, `$`, backquotes and backslashes passed as written, byte lengths under a UTF-8 `LC_ALL`, which reaches Java unchanged, the limits, an unreadable file, and the memory bounds against the host's `MemTotal`; a fault prints one line and Java does not run |
| `NsisFilesTest` | Runs `src/build/NsisFiles.java` with the source launcher on a mock bundle tree and checks the `QLOGG_OWNED_NAME` macro, one test per top-level entry; `QLOGG_UNINSTALL_FILES`, a `Delete /REBOOTOK` per file then an `RMDir /REBOOTOK` per folder, deepest first; and `QLOGG_FIND_HELD`, one call per file by relative path; each sorted by name, `$` written `$$` |
| `NsisScriptTest` | `src/windows/qlogg.nsi`: `CheckDir` calls `CheckProgramFiles` for `$Mode == machine`, the install section calls it before any write, and `OUTSIDE_PROGRAM_FILES_EXIT` equals `check-installer.ps1`'s `$outsideProgramFilesExit` |
| `ChildRunTest` | `CharsetProbe`, which prints and exits at once, run to its exit first: a wait for a line it never prints returns with `done` read, and the exit code is 0 |
| `CharsetProbe` | Run by the bundle's `java`; fails unless every charset the Encoding menu lists is supported |
| `LauncherProbe` | Run as `lib\qlogg.jar` under `qlogg.cmd` by `check-bundle.ps1`; writes `java.home`, the class path, the JVM options and the arguments, as the bundle's `CmdArguments` reads them, to the file `QLOGG_PROBE_OUT` names |

The classes above other than `SmokeTest` are untagged and run in the headless
gate half.

## CI bundle check

The CI `bundle` job runs each archive on its own runner through
`.github/scripts/check-bundle.sh` (Linux, macOS) or `check-bundle.ps1`
(Windows). A Linux or Windows archive must hold `portable.txt` and no
`qlogg.conf`. For the target's bundle and then the universal zip, which runs
on setup-java's JDK (on Windows through `qlogg.cmd`, whose `javaw.exe` child
must be that JDK's) and must unpack no SWT library into an empty per-user cache:

| Check | Linux, macOS | Windows |
|---|---|---|
| Runtime | `os.arch`, `jdk.charsets`, no `bin/keytool`; on a macOS bundle `codesign --verify --deep --strict`, and `Resources/bin/qlogg` executable and equal to `src/macos/qlogg`, both launches starting through a link to it | The same, with no `keytool.exe`. `qlogg.exe`: its PE machine, `java.home` in its log (the bundle's `runtime`), a main window owned by the `qlogg.exe` process and no child process. `qlogg.cmd`: the `javaw.exe` child's image (the bundle's `runtime\bin\javaw.exe`, or the JDK's) and PE machine |
| Log read | `-d 1` on stderr | `-l`, `logs\qlogg.log`: neither launcher's output is captured |
| Started | `Main window open`, no `Unhandled failure` or `UI task failed` | The same, through `qlogg.exe` and `qlogg.cmd` |
| Handoff | A second `bin/qlogg`, or on macOS the link to `Resources/bin/qlogg`, exits 0; the primary logs `Handoff of 1 files taken` | The same; for `qlogg.cmd` the second launch goes through `javaw.exe`, because `qlogg.cmd` returns before Java ends |
| Native access | Neither launch prints `WARNING: A restricted` | The second `qlogg.exe` prints no `restricted method` warning on stderr; the `qlogg.cmd` child's command line holds `--enable-native-access=ALL-UNNAMED`. Two more handoffs through `java.exe`: with the flag, no warning; without it, the warning, at the foreground grant's first link |
| `qlogg.cmd` | None | Started and Handoff through `qlogg.cmd`, and the argument cases below the table |
| Names outside the ANSI code page | None | A CJK name beside a decoy `zz.txt` and a U+FF41 name beside `a.txt`, through `qlogg.exe` and `qlogg.cmd`, unquoted and quoted, by ShellExecute and from a console batch file under code page 65001, with `-l -d 2`: the log shows `Command-line file: <the name>` and names no decoy. With an instance running, an unquoted `qlogg.exe` launch of the CJK name exits 0, the instance takes the handoff and its title names the file. The CJK name typed after each launcher in a new console under its OEM code page (`cmd /k` running the line given in UTF-16) is recorded, not checked |
| Non-ANSI folder | None | The bundle in `C:\gate\<CJK>\qlogg`, with the short names on that path removed (`fsutil file setshortname`; the volume setting is unchanged): `qlogg.exe` with the runtime in the folder, then with it moved aside and `JAVA_HOME` naming the bundle's runtime, shows the dialog naming the folder and exits 1 once it closes; the second start's redirected standard error holds the same line in UTF-8. Recorded, not checked: a window start through the short paths before the removal and the runtime's `java.exe -version` |
| JVM options file | None | `qlogg.vmoptions` beside the bundle's `qlogg.exe`, UTF-8 with a BOM and CRLF, holding a comment, a blank line, an indented `-Xmx1280m` and `-XX:+PrintFlagsFinal`: `qlogg.exe -v` prints `MaxHeapSize` 1342177280 and then the version. A line over 4096 bytes, `-Xmx64m` and an unknown `-XX` option each show the dialog naming the file, and closing it exits 1. A `qlogg.vmoptions` in the current directory is not read |
| No Java | None | The bundle's `qlogg.exe` alone in a folder, with no `JAVA_HOME` and only `System32` on `PATH`: the dialog names its architecture and the places searched |
| No jar | None | The bundle's `qlogg.exe` alone in a folder, with `JAVA_HOME` naming the bundle's runtime: `QLogg cannot find <jar>.`; with a `lib\qlogg.jar` holding text, `QLogg could not load <jar>.`; closing either exits 1 |
| `call qlogg.cmd` | None | Batch files with echo on and with echo off call `qlogg.cmd` with output captured through a pipe: echo keeps its state after the call, and the pipe ends while QLogg runs |

`qlogg.cmd` argument cases, each name arriving unchanged and `mark.cmd`, which
writes `marker.txt` when run, never running:

- In the bundle, over `LauncherProbe`, from folders named `with space` and
  `amp & pct 100%`: the folder's `runtime` and `lib\qlogg.jar`,
  `--enable-native-access=ALL-UNNAMED -XX:MaxRAMPercentage=50 -Xms64m
  -XX:GCTimeRatio=1`, `-Dqlogg.launcher=cmd`, `-Dqlogg.terminal=false` and 11
  quoted arguments holding a space, `&`, `^`, `%`, `!`, `(`, `)`, `'` or nothing.
- Through ShellExecute, as Explorer drops them: unquoted `<folder>\a&mark`,
  `c^d.txt`, `e!f.txt`, `g%h%.txt` with `h` defined, `(p).txt`, a name
  holding U+00E9, and a quoted `"x y&mark.txt"`.
- At a command prompt (`cmd /d` reading standard input): `a^&mark`,
  `c^^d.txt`, `e!f.txt`, `g%q9z%.txt`, `i^|mark`, `k^>l.txt`, `"x&y.txt"`,
  `(p).txt` and the 11 quoted arguments.
- Without `runtime`, `JAVA_HOME` before `PATH`, and exit 1 without either;
  `-v` prints the version.

A failed handoff opens its own window and does not exit, so each script bounds
the second launch at 60 s.

The same job then checks the installers, disk images and packages on that
runner:

| Script | Checks |
|---|---|
| `check-dmg.sh` | `hdiutil verify`, then `hdiutil attach -readonly -nobrowse`: the volume is named `QLogg`, is `hfs` and passes `fsck_hfs -n`, and holds only `QLogg.app`, `Applications`, a link to `/Applications`, and `.VolumeIcon.icns`, identical to `QLogg.app`'s `QLogg.icns`; Finder flags (`xattr -px com.apple.FinderInfo`) `0x4000` (invisible) on `.VolumeIcon.icns` and `0x0400` (custom icon) on the root folder. Every entry of `QLogg.app` has the zip's type, mode and link target (`stat`) and every file its SHA-256. Runs `check-bundle.sh` with `QLOGG_HOME` set to the mounted `QLogg.app`, then detaches |
| `check-linux-packages.sh` | Installs the `.deb` with `apt`: version, `/usr/bin/qlogg` link, no `qlogg.conf` or `portable.txt`, `desktop-file-validate`, `StartupWMClass=QLogg`, every icon. Runs `check-bundle.sh` with `QLOGG_HOME=/opt/qlogg` through `/usr/bin/qlogg`, which also requires a main window with `WM_CLASS` `"QLogg", "QLogg"`. Removes the package and checks the files are gone. Then, in `fedora:44` pinned by digest: `dnf install` of the `.rpm`, `rpm -V`, `qlogg -v`, no `qlogg.conf` or `portable.txt`, `dnf remove` |
| `check-notarized.sh` | On a push to `main` or a `v*` tag, the zip's `QLogg.app`: `codesign --verify --deep --strict`, authority a Developer ID Application certificate of team `66629G7K4U`, `spctl -a -vv -t exec` with source `Notarized Developer ID`, `xcrun stapler validate`; the disk image: `codesign --verify --strict`, `spctl -a -vv -t open --context context:primary-signature` with the same source, `xcrun stapler validate`. Other runs print the skip reason |
| `check-signatures.ps1` | The setup and the portable zip's `qlogg.exe`: on a push to `main` or a `v*` tag Valid, signed by the certificate profile's subject ([Signing setup](../docs/ci.md#signing-setup)), timestamped; otherwise `NotSigned`. Lists the signatures of the runtime's `bin` files without failing |
| `installer-screenshots.ps1` | Walks the setup's pages by window message (all-users install with the desktop shortcut ticked, its uninstaller, a portable install, then `/MACHINE /ELEVATED /NOEXPLORERMENU`, which must open on the components page with Back disabled and write no verb) and saves each with `PrintWindow` to `installer-screenshots\`, uploaded as `installer-screenshots-<target>`. After each install an `explorer.exe` must have started `qlogg.exe`, and QLogg must have the shell's token elevation (0 for an unelevated shell; the hosted runners' shell is elevated), and every process from the install folder is stopped and its images released before the walk goes on; the all-users walk must write the common desktop shortcut and the `HKLM` `QLogg.Open` verb and its uninstaller remove both, and the portable walk writes no shortcut. Every page must show a bitmap control, each with `SS_CENTERIMAGE`; the log gives each control's client size and the window DPI. A setup or uninstaller box for a held file or a running QLogg gets Retry after 2 s, up to 10 times, each logged with the file and time and the first saved as `diag-held.png`; a page that does not settle within 180 s logs every top-level window of the setup or uninstaller process and its child processes, with each control's class, id and text, and saves each as `diag-window-<n>.png` |
| `check-installer.ps1` | The setup's bitmaps and manifests, install, upgrade and uninstall in each scope, the refusals and their exit codes, and the file associations ([below](#check-installerps1)) |

### check-installer.ps1

- Art and manifests: 7-Zip extracts one `welcome-<scale>.bmp` and one
  `header-<scale>.bmp` per scale from the setup, at the sizes `InstallerArt`
  renders. The setup and each installed `uninstall.exe` request `asInvoker`;
  each installed `uninstall.exe` is Valid and timestamped on a signed run,
  else `NotSigned`.
- Each scope, `/MACHINE` then `/USER`: the Installed apps entry with its
  scope's key and DisplayName and no other scope's key, the shortcut target,
  no desktop shortcut, `QLogg.File` in the `OpenWithProgids` of `.log` and
  `.txt` with each default handler unchanged, a `.cmd` that ShellExecute still
  runs, no `qlogg.conf` or `portable.txt`, no QLogg process from the folder
  5 s after setup exits, and `check-bundle.ps1` against the installed folder.
  An install over it with `/DESKTOP` removes a stale runtime file, adds no
  `qlogg.conf` and writes the shortcut to that scope's desktop only.
- Running QLogg: with `qlogg.exe` started from the folder, `setup /S` with the
  scope's switch and `uninstall.exe /S _?=<folder>` each exit 7 with the
  message on standard error and leave the folder's files, the entry,
  `QLogg.File` and both shortcuts unchanged.
- Held file: with `LICENSE` held open (share Read), both exit 8 the same way.
- Uninstall: once every QLogg from the folder is stopped and its images
  released, `uninstall.exe /S _?=<folder>` exits 0, leaves only
  `uninstall.exe` in the folder, removes the shortcuts and keys, keeps
  `%APPDATA%\QLogg`, and a `.cmd` still runs. The test then deletes the folder.
- Side by side: the per-user install over a seeded `HKCU` `QLogg` key deletes
  that key; `HKLM` `QLogg` and `HKCU` `QLogg.User` hold their names and
  folders, and each uninstaller, run the same way, removes only its own files
  and key.
- Standard user: `/S /USER` with the caller's profile variables exits 3 with
  its message and writes no entry or `\Programs\QLogg`; with its own it
  installs at medium integrity, unelevated. `uninstall.exe /S _?=<folder>`
  with `LICENSE` held exits 8 with its message and keeps `qlogg.exe`, the
  entry, the verb and the Start menu shortcut. `/S /MACHINE` exits 5 with the
  message on standard error and writes nothing to Program Files. The
  uninstall around a `qlogg.vmoptions` of its own keeps that file with no
  10 s wait for the folder.
- Portable, `/PORTABLE /DESKTOP`: a one-line `portable.txt`, no `qlogg.conf`,
  registry entry, shortcut or started QLogg; QLogg writes its `-l` log in the
  folder, and an install over it keeps `portable.txt`, `qlogg.conf` and
  `logs\`.
- Refusals: exit 2 for `/USER` into the portable folder or a folder holding
  only `qlogg.conf`, and for `/PORTABLE` under Program Files. Exit 2 with the
  message on standard error, no folder, file or `HKLM` entry written, for
  `/MACHINE` into a temporary folder, `<Program Files>\..\<temporary
  folder>`, `C:\Program Files2\QLogg` and the Program Files root, which logs
  the `$PROGRAMFILES64` the message names and checks it is
  `%ProgramFiles%`; and for `/MACHINE`, with and without `/D=` under Program
  Files, over a seeded `HKLM` entry naming a folder outside it, whose
  `uninstall.exe` stays. Exit 6 with the
  message on standard error for `C:\gate\<CJK>\qlogg` with no choice,
  `/USER`, `/MACHINE` and `/PORTABLE`, writing no folder or entry; `/USER`
  into `C:\gate\ascii\qlogg` installs.
- Explorer verb: each regular install and uninstall checks the `QLogg.Open`
  key, its `Icon` and `command`, and that the default verb of `.log` and
  `.txt` (`AssocQueryString` `ASSOCSTR_COMMAND`) is no QLogg command and,
  after an uninstall, the one read before any install. While installed it may
  also be `OpenWith.exe`: a type with no user choice whose `OpenWithProgids`
  gains `QLogg.File` resolves to the Windows app picker. `/NOEXPLORERMENU`
  over a per-user install removes the key, keeps Open With and leaves both
  default verbs as they read with the key.
- `register-associations.cmd` from the portable zip, unpacked into
  `Q & Logg (zip)`: its keys under `HKCU` and no `HKLM` verb, no QLogg default
  verb, a `.cmd` still runs, Open in QLogg in the context menu of a `.log`,
  the verb on a two-file selection (`FolderItems.InvokeVerbEx`) hands both
  files to the running QLogg, and `/u` removes every key.
- No uninstall, `/NOEXPLORERMENU` install or `/u` leaves a
  `Software\Classes\*` or `*\shell` key absent before the first install.
