# qlogg-dist

Builds the universal jar and zip, the six per-target bundles, the Windows
installers, the macOS disk images, the Linux packages and the launchers. Packaging is
`src/build/dist.xml`, run by maven-antrun-plugin at `package` after the
dependency plugin stages the jars. Archives go to the top-level `dist/`, which no build step deletes.

`qlogg.exe`, the archives, disk images, installers and packages need an x86-64 Linux build
host; the `archive-host` profile (`os.name` Linux, `os.arch` amd64) turns them on. On
any other host, or with `-Dqlogg.archives.skip=true`, the module builds
`target/qlogg.jar` only, and `SmokeTest` runs against it.

---

## Universal jar

`target/qlogg.jar` holds the bootstrap classes at the root, the application
jars under `META-INF/qlogg/lib/`, the six SWT fragments unmodified under
`META-INF/qlogg/swt/<target>.jar`, a SHA-256 for every native,
`index.properties` (layout in `qlogg-bootstrap/README.md`), and `LICENSE`,
`NOTICE` and `THIRD-PARTY.txt` under `META-INF/`. The maven-shade
plugin cannot merge the fragments, which share class names.

`qlogg-<version>.zip`, for an installed Java 21, holds `qlogg/lib/qlogg.jar`,
`qlogg/bin/qlogg`, `qlogg/qlogg.cmd`, `LICENSE`, `NOTICE` and
`THIRD-PARTY.txt` (every bundled third-party component and its license text).
It carries no `qlogg.exe` and no `register-associations.cmd`: on Windows the
setup and the portable zip are the native installs.

## Bundles

Each bundle carries the same universal jar plus a runtime for its target, so
every target runs the jar that was tested.

| Target | Archive | Layout |
|---|---|---|
| Linux | `-portable.tar.gz` | `qlogg/bin/qlogg`, `qlogg/lib/qlogg.jar`, `qlogg/lib/swt/`, `qlogg/runtime/`, `qlogg/portable.txt` |
| Windows | `-portable.zip` | `qlogg/qlogg.exe`, `qlogg/qlogg.cmd`, `qlogg/register-associations.cmd`, `qlogg/lib/qlogg.jar`, `qlogg/lib/swt/`, `qlogg/runtime/`, `qlogg/portable.txt` |
| macOS | `.zip` | `QLogg.app/Contents/{Info.plist, MacOS/QLogg, app/QLogg.cfg, app/lib/qlogg.jar, runtime/, Resources/QLogg.icns, Resources/bin/qlogg, Resources/swt/}` |

`lib/swt/` holds the target's natives, `about.html` and `about_files/`,
unzipped from the same fragment the jar carries, so the bootstrap verifies
them against the jar's digests and never writes there. The macOS bundle has no
`lib/swt/`: rcodesign re-signs every Mach-O file in the bundle, which changes
the jnilib bytes, so the bootstrap extracts the natives from the jar into the
user cache on first start, with Eclipse's signatures intact. The SWT notices
are in `Resources/swt/`.

`portable.txt` (from `src/dist/`, CRLF in the Windows zip) or `qlogg.conf`
selects portable mode; where either goes is in [Settings
directory](../qlogg-app/docs/settings.md#settings-directory). Only the
archives hold the marker: `posix-bundle` adds it to the tree for `tar` and
deletes it before the packages are built, and the Windows zip adds it from
outside the tree, which the setup lists whole. No archive holds `qlogg.conf`,
which QLogg writes at its first save, so unpacking a newer archive over a
portable folder keeps the settings.

The runtime is linked by the build JDK's `jlink` from the target JDK's jmods
(Temurin 21.0.13.1+2, and 21.0.12.1+1 for windows-aarch64, which has no
21.0.13.1+2 build; downloaded and verified by SHA-256) with
`java.base,java.logging,java.management,java.naming,jdk.charsets,jdk.unsupported,jdk.zipfs`,
`--strip-java-debug-attributes`, `--no-header-files` and `--no-man-pages`.
`jdk.charsets` carries the Encoding menu's CJK charsets, which `java.base`
lacks on Windows and macOS. `java.management` lets `LauncherProbe` read the JVM
options `qlogg.cmd` passes to the bundle's runtime. `jdeps` reports
`java.desktop` too, used only by `SWT_AWT`, so it is left out. `--strip-debug` is not used: it runs the host
`objcopy` on target binaries and fails across targets.

The `runtime` macro deletes `keytool` (`keytool.exe` on Windows) from
`runtime/bin/` on every target, before the macOS bundle is signed. QLogg does
not run it.

The `windows-bundle` macro deletes `ucrtbase.dll` and every `api-ms-win-*.dll`
from `runtime/bin/` on both Windows targets: Windows 10 and later load the
system Universal C Runtime even when an app-local copy exists. The bundle keeps
`msvcp140.dll`, `vcruntime140.dll` and, on windows-x86_64, `vcruntime140_1.dll`.

jlink on Linux writes the `legal/<module>/` notices as symlinks into
`legal/java.base/`. The build replaces them with copies before signing,
because Ant's `zip` stores a link as a regular file and the macOS seal must
match what unzips.

## Installers and packages

Each is built from its target's bundle tree after the bundle archive, by the
`windows-installer`, `macos-dmg` and `linux-packages` macros. `InstallerArt.java`, run with
jsvg at build time, renders the hicolor PNGs (16 to 512 px) and the NSIS
bitmaps from `src/icons/qlogg.svg` into `target/installer/art`; the images
hold no text, so host fonts do not change them. The NSIS bitmaps are
`welcome-<scale>.bmp` (164 x 314 at 100%) and `header-<scale>.bmp` (150 x 57
at 100%) at 100, 125, 150, 175, 200, 250 and 300%, each dimension `(size *
scale + 50) / 100`, plus `art.nsh`, which defines the scale list, the 100%
widths and the background colors for `qlogg.nsi`.

| Output | Tool | Contents |
|---|---|---|
| `qlogg-<version>-windows-<arch>-setup.exe` | `makensis` 3.09 from Ubuntu 24.04's `nsis` and `nsis-common` packages, unpacked with `dpkg-deb`; `src/windows/qlogg.nsi` | The bundle tree, installed per machine, per user or portable |
| `qlogg-<version>-linux-<arch>.deb`, `.rpm` | `nfpm` 2.48.0; `src/linux/nfpm.yaml` | `/opt/qlogg` (the bundle tree), `/usr/bin/qlogg` linking to `/opt/qlogg/bin/qlogg`, `/usr/share/applications/qlogg.desktop`, `/usr/share/icons/hicolor/*/apps/qlogg.png` and `scalable/apps/qlogg.svg` |

### Windows setup

`qlogg.nsi` builds an `amd64-unicode` installer for both Windows targets; on
arm64 it runs under x64 emulation and installs the arm64 runtime.

Setup and its uninstaller run unelevated (`RequestExecutionLevel user`,
manifest `asInvoker`); per-user and portable installs never raise UAC. When
setup is not elevated, Next on the type page with All users selected starts
setup again through `ExecShell` with the `runas` verb, which raises UAC, and
exits. The new instance gets `/MACHINE /ELEVATED`, plus `/DESKTOP`,
`/NOEXPLORERMENU` and `/D=<folder>` when given or chosen, and `/ELEVATED`
skips the welcome, license and type pages: it opens on the components page
with Back disabled. A declined prompt keeps the type page and says so.
`ExecShell` is stock NSIS, so setup needs no UAC plugin. An all-users
uninstaller started unelevated starts `uninstall.exe` again the same way.
A silent all-users install (`/MACHINE`) or uninstall from an unelevated
caller exits 5 and writes the reason to standard error (the inherited handle, else the
calling console). Without elevation the default choice is an existing
per-user install, then an existing all-users one (not for `/S`), then the
current user; elevated, an existing all-users install, then a per-user one,
then all users (the current user for `/S`).

| Choice | Folder | Writes |
|---|---|---|
| All users (`/MACHINE`) | `$PROGRAMFILES64\QLogg` | `uninstall.exe`; `HKLM` Installed apps entry `...\Uninstall\QLogg`, DisplayName "QLogg" (`DisplayIcon` `qlogg.exe`, publisher, version, size), Start menu `QLogg.lnk` for all users, `QLogg.File` ProgID listed in `.log` and `.txt` `OpenWithProgids`, `Applications\qlogg.exe`, and the Explorer menu verb |
| Current user (`/USER`) | `$LOCALAPPDATA\Programs\QLogg` | The same under `HKCU` and the user's Start menu, except the Installed apps entry: `...\Uninstall\QLogg.User`, DisplayName "QLogg (current user)" (the `UserEntryName` string) |
| Portable (`/PORTABLE`) | `$DOCUMENTS\QLogg` by default | `portable.txt`, the archives' marker, unless one exists; nothing else |

- The license page has a Next button and asks for no acceptance; the line
  above the text reads "Press Page Down to see the rest of the license."
- The finish page has Run QLogg, checked, and Create a desktop shortcut,
  unchecked and hidden for portable; `/DESKTOP` selects the shortcut in a
  silent install. The shortcut goes on the common desktop for all users and on
  the user's desktop for the current user. Setup never removes one; the
  uninstaller does, retrying each shortcut for up to 10 s while another
  process holds it open. Run QLogg executes `explorer.exe <folder>\qlogg.exe`:
  Explorer hands the file to the running shell, which starts it with the
  signed-in user's unelevated token, so an all-users install started as
  administrator does not run QLogg elevated. A silent install starts nothing.
- An existing install sets the default folder and the default choice. A
  regular install in another folder of the same scope is uninstalled first.
  Each scope reads only its own key (`UNINSTKEY`, `USER_UNINSTKEY`), and so
  does the uninstaller, which takes its scope from whether `HKLM` `QLogg`
  names its folder. Windows merges two Installed apps entries with the same
  key name, DisplayName and version into one, which then runs only the
  all-users uninstaller. A per-user install also reads the `HKCU` `QLogg` key
  that earlier versions wrote, and deletes it.
- A per-user install needs `$LOCALAPPDATA`, which NSIS reads from the shell
  and which is empty when the profile variables name another user's profile
  (measured on the CI standard-user run). The type page refuses For me only
  with a message; silent setup exits 3 and writes the reason to standard
  error. `/D` does not lift the refusal.
- When `lib\qlogg.jar` exists, setup deletes `lib\` and `runtime\` before
  copying, so an upgrade leaves no file of the older version. Settings,
  `logs\`, `portable.txt` and `qlogg.conf` in a portable folder stay.
- Before changing anything, setup checks the install folder and the folder of
  an install it replaces, and the uninstaller its own folder, for a running
  QLogg (`IsRunning`): opening `qlogg.exe` or `runtime\bin\server\jvm.dll` for
  write fails with `ERROR_SHARING_VIOLATION` while a process has it loaded,
  whatever the sharing mode, so either launcher counts and a scanner's handle
  does not. `CloseRunning` then asks the user to close QLogg, with Retry and
  Cancel; Cancel exits 1 and changes nothing. A silent run exits 7 instead and
  writes `QLogg setup: QLogg is running from <folder>. Close QLogg and run
  setup again.`, or the `QLogg uninstall:` line, to standard error. An
  uninstaller started without `_?=<folder>` runs from a copy in `%TEMP%` and
  returns at once, so only `uninstall.exe /S _?=<folder>` returns the code.
  The WinGet manifests map setup's exit 7 to `packageInUse` and exit 8 to
  `fileInUse` ([docs/ci.md](../docs/ci.md)); a winget uninstall gets no code.
- After the running check, `CloseHeld` checks the same folders, in every
  scope, for a file another program holds open: `HeldFile` opens the file
  through `CreateFileW` with full sharing and treats `ERROR_SHARING_VIOLATION`
  as held. The uninstaller requests `DELETE` for each file it deletes
  (`QLOGG_FIND_HELD` in `files.nsh`); setup requests `GENERIC_WRITE` and
  `DELETE` for each file it writes and, on an upgrade, every file under `lib\`
  and `runtime\`. The prompt and Cancel are as for a running QLogg; a silent
  run exits 8 and writes `QLogg setup: another program has <file> open in
  <folder>. Close that program and run setup again.`, or the `QLogg uninstall:`
  line. Without the check a silent run exits 0 and leaves the file: NSIS skips
  a `File` it cannot write (silent default Ignore), and an unelevated
  uninstaller cannot schedule a restart delete.
- The directory page refuses a regular install into a folder holding
  `portable.txt` or `qlogg.conf`, which would run portable, and a portable
  copy into a folder holding `uninstall.exe`, under `$PROGRAMFILES64`,
  `$PROGRAMFILES32` or `$WINDIR`, or one it cannot write. Silent setup exits 2 instead.
- `CheckCodePage` refuses, for every choice, a folder whose path does not
  convert to the system ANSI code page: `WideCharToMultiByte(CP_ACP,
  WC_NO_BEST_FIT_CHARS)` through the `System` plugin sets the used-default
  flag. Java 21 and SWT cannot start from such a folder (the `qlogg.exe` row
  under [Launchers](#launchers)). Under ANSI code page 65001 every path
  passes. The check runs before anything is written: Next on the directory
  page shows a message suggesting all users or another folder, also for the
  per-user default under a profile folder with such a name; silent setup exits
  6 and writes the reason to standard error.
- Open With covers `.log` and `.txt` and never a script type: a ProgID in the
  `OpenWithProgids` of `.cmd` or `.bat` stops ShellExecute running batch files.
- The components page holds one choice, "Add to Explorer right-click menu"
  (the `ExplorerMenu` string), checked; portable skips the page, and
  `/NOEXPLORERMENU` clears it in a silent install. It writes the static verb
  `Software\Classes\*\shell\QLogg.Open` (`MUIVerb` "Open in QLogg", `Icon`
  `"<folder>\qlogg.exe",0`, `command` `"<folder>\qlogg.exe" "%1"`). Every
  regular install deletes the key before the section runs, so clearing the
  choice on an upgrade removes it, and the uninstaller always deletes it.
  Either then deletes `*\shell` and `*` when they hold no value or subkey
  (`DeleteRegKey /ifempty`). A verb
  under `*` is no type's default verb, so double-click and ShellExecute's
  `open` keep each type's handler. Explorer starts `qlogg.exe` once per
  selected file, and each launch hands its file to the running instance.
- `NsisFiles.java` writes `files.nsh`: a `File` per bundle file, a
  `Delete /REBOOTOK` and `RMDir /REBOOTOK` per file and folder for the
  uninstaller, and a `Push`/`Call` per file for the held-file check, sorted by
  name. The uninstaller removes exactly those,
  `uninstall.exe`, the shortcuts and then the registry keys; the settings under
  `%APPDATA%\QLogg` stay. Deleting `uninstall.exe` and the install folder
  retries for up to 10 s, as shortcuts do; the folder retry stops at once when
  the folder holds an entry the install did not write, such as
  `qlogg.vmoptions`, which stays. A file held open after the held-file check,
  or a held folder, which the check does not cover, is deleted at the next
  restart (`PendingFileRenameOperations`, which needs an elevated uninstaller;
  an unelevated one leaves it). Run in
  place (`_?=`), as setup runs the uninstaller of an install it replaces, the
  uninstaller leaves `uninstall.exe` and the folder to its caller.
- The file properties carry the version, `QLogg` as company and the
  copyright. The installer and uninstaller use `qlogg.ico`.
- Bitmaps: setup is DPI-aware (`ManifestDPIAware`), so the welcome and finish
  image control (109 x 193 dialog units) and the header image control (1046)
  grow with the display scale, and MUI stretches its bitmap to fit
  (`LoadImage` at the control size), which blurs a 100% bitmap.
  `SetWelcomeArt` and `SetHeaderArt` (`SCALED_ART`), called from the welcome
  and finish show functions and from `HeaderArtGuiInit` (the GUI init of setup
  and the uninstaller), replace it with the scale whose bitmap width is nearest
  the control's client width, a tie taking the larger, loaded at its own size.
  They set `SS_CENTERIMAGE`, so the control keeps its size and centers the
  bitmap, clipping a larger one, and set the control's background to the
  bitmap's, so a smaller one leaves a margin of the same color. Each extracts
  only the chosen bitmap to `$PLUGINSDIR`. The scales add 145 KB to setup.
- Signing: with `-Dqlogg.sign=<cmd>`, dist.xml passes the command as
  `-DSIGN_UNINSTALLER` and `-DSIGN_INSTALLER`, which turn on
  `!uninstfinalize` and `!finalize`: makensis runs it on the uninstaller
  before storing it in the setup, then on the finished setup. Without the
  property neither is defined and the setup is unsigned.

### Linux packages

The package version is the project version with `-` replaced by `~`
(`0.2.0-rc1` as `0.2.0~rc1`, release `1`), so a release candidate sorts before
its release. The `.deb` depends on `libgtk-3-0t64 | libgtk-3-0`, the `.rpm`
on `gtk3`. The desktop entry sets `StartupWMClass=QLogg`, the main window's
`WM_CLASS` under GTK 3 (measured with `xprop`, and checked by CI), so the
GNOME dock shows the QLogg icon. Its `MimeType` lists `text/plain` and
`text/x-log` for Open With. The package scripts are empty: the icon cache and
desktop database update through the distributions' file triggers.

### macOS disk images

`qlogg-<version>-macos-<arch>.dmg` is a zlib-compressed (UDZO) disk image
holding one HFS+ volume named `QLogg`, with no partition map: the bundle
tree's `QLogg.app`, an `Applications` link to `/Applications`, for drag
install, and `src/icons/QLogg.icns` as `.VolumeIcon.icns`, Finder-invisible,
with the root folder's custom-icon flag set. The writer is plain Java in
`src/build/java` (package `io.github.ajdailey.qlogg.dist.dmg`): `DmgImage`
(entry point and tree walk), `HfsPlusVolume` (layout, volume header, catalog
records), `BTree` (catalog and extents B-tree nodes) and `Udif` (chunks, the
`blkx` table, the property list and the `koly` trailer). `macos-dmg` compiles
it once per build with the build JDK's `javac` and runs it. It uses no
`hdiutil`, `mkfs.hfsplus` or libdmg-hfsplus: libdmg-hfsplus dates every catalog
record with the current time and adds files in `readdir` order, so its images
differ between builds. The volume has no journal and no extended attributes;
names must be printable ASCII without `:`. Every owner is 99, which macOS maps
to the user viewing the volume, and every mode is 755 or 644 from the tree's
owner-execute bit, so `macos-bundle` sets the tree's modes to the zip's before
signing. The image has no background picture or icon layout (`.DS_Store`), so
Finder opens it with its default window.

The unit tests are in `src/test/java/io/github/ajdailey/qlogg/dist/dmg/`;
`build-helper` adds `src/build/java` to the test sources, and the module's
`verify` runs them on every host, untagged, so the headless gate half takes
them. `HfsPlusVolumeTest` checks the volume header fields, the allocation
bitmap, the catalog's key order, thread records, node and index record layout,
file and link records and the volume icon flags; `UdifTest` the `koly` fields
and checksums and the chunk table, with a zlib and a raw chunk inflated or
compared against the device; `DmgImageTest` that the same tree, listed in any
order, gives the same bytes. `HfsReader` is their parser. On macOS CI,
`check-dmg.sh` checks the mounted image (below).

## Reproducible output

Every archive entry, and every entry of `qlogg.jar`, is dated
`project.build.outputTimestamp` (parent POM; the release commit sets it to the
release date):

- `jar` and `zip` take `modificationtime` from `archive.time`, the instant's
  UTC wall time. Ant writes DOS entry times in the host time zone, so every
  host then writes the same fields.
- The `-portable.tar.gz` bundles are written by GNU `tar` with entries sorted
  by name, one mtime, owner and group 0, and modes set by `chmod` beforehand,
  then compressed by Ant's `gzip`. Ant's `tar` has no `modificationtime`.
- `qlogg.jar` is byte-identical across build hosts under one JDK: `dist.xml`
  rewrites the native digests to LF and sorts the `index.properties` lists by
  name, case-sensitive.
- The installers and packages store file times. Before `nfpm` and `makensis`
  run, the `date-tree` macro dates the bundle tree and the installer bitmaps
  `project.build.outputTimestamp`; `nfpm.yaml` sets that time and umask 022
  for the files outside the tree. `NsisFiles` sorts the installer's file
  list, and `nfpm` sorts its own. `nfpm.yaml` gives the `/usr/bin/qlogg`
  symlink mode `0777`: without it the `.deb` entry takes the mode of
  `/opt/qlogg/bin/qlogg` on the build host, so a host with QLogg installed
  writes a different `.deb`.
- `DmgImage` sorts the volume's entries by name, dates every record and the
  volume `project.build.outputTimestamp`, and derives the HFS+ volume UUID and
  the UDIF segment ID from the SHA-256 of the volume.
- `qlogg.exe` is linked with `--no-insert-timestamp`, which leaves the COFF
  time stamp zero. `PeTimestamp.java` then writes the build instant and the
  PE checksum. The objects carry no source path, so the build directory does
  not change the bytes.

The jlink runtimes and the ad-hoc rcodesign signature hold no build time.
jlink runs under `LC_ALL=C.UTF-8` and `-J-Xshare:off`: under a non-UTF-8 locale,
or with another CDS archive in the build JDK, it writes a different
`lib/modules`. The CDS archive decides whether the classes jlink generates
carry a `SourceFile` attribute, and the Temurin container image's
`classes.jsa` differs from the release archive's. `.github/scripts/check-reproducible.sh` builds twice,
the second time under another time zone, umask and locale, and compares the SHA-256 of every file in
`dist/`, both `qlogg.exe` builds and every module jar. The version is part of the output: two builds
compare equal only with the same `-Drevision`, so the `release` job passes the
tag's.

## Release artifacts

`package -Psbom org.cyclonedx:cyclonedx-maven-plugin:makeAggregateBom` writes
`dist/qlogg-<version>-sbom.cdx.json`, a CycloneDX aggregate SBOM of the modules
and their compile and runtime dependencies (`qlogg-bench` excluded). The goal
runs once, in the parent, after every module has packaged, and reads the module
jars from the reactor. Do not bind it to `package`: the parent's `package` runs
before the modules build, so the goal requests their jars from Maven Central. The
`sbom` profile here adds the six SWT fragments as dependencies so the SBOM
lists them; `stage-lib` excludes `org.eclipse.platform`, so the archives are
unchanged. In CI, `.github/scripts/sbom-components.sh` adds the Temurin
releases `dist.xml` downloads, the llvm-mingw release whose mingw-w64 runtime
`qlogg.exe` links, and NSIS.

The archive and SBOM names carry the version `-Drevision` sets. The CI
values, the draft Release, `continuous` and the release steps are in
[docs/ci.md](../docs/ci.md#releases).

## Coverage report

With `-Pcoverage` this module's `verify` runs JaCoCo's `report-aggregate`
over the shipped modules' `target/jacoco.exec` files and writes
`target/site/jacoco-aggregate/` (HTML and `jacoco.xml`). The goal reads only
direct dependencies, so the `coverage` profile here declares `qlogg-core`,
`qlogg-app` and `qlogg-ui-swt`, which `qlogg-launcher` already brings in; the
resolved set and the archives are unchanged. A module missing from that list
drops out of the report without an error. Running the profile is in
[Coverage](../docs/building.md#coverage).

## Launchers

| Launcher | Behavior |
|---|---|
| `bin/qlogg` (POSIX sh) | Java from `<home>/runtime`, else `$JAVA_HOME`, else `PATH`; `--enable-native-access=ALL-UNNAMED -XX:MaxRAMPercentage=50 -Xms64m -XX:GCTimeRatio=1`, plus `-XstartOnFirstThread` on Darwin; elsewhere then the options of `<home>/qlogg.vmoptions` and the per-user `qlogg.vmoptions` ([JVM options file](#jvm-options-file)). Follows `$0` symlinks with plain `readlink`. `--gtk4` before `--` sets `SWT_GTK4=1` and is not passed to Java. Runs only `uname` and `readlink` besides Java |
| `qlogg.exe` (C, `src/windows/launcher/qlogg.c`, GUI subsystem) | One build per Windows target, compiled by the pinned llvm-mingw (`dist.xml` target `exe`), shipped in that target's portable zip and setup. Loads `jvm.dll` from the first Java 21 or later of its own architecture in `runtime`, `%JAVA_HOME%`, then each `%PATH%` folder holding `javaw.exe`, and runs `lib\qlogg.jar` in its own process, so Task Manager shows `qlogg.exe` with QLogg's icon and description. A `jvm.dll` of another architecture fails to load, and `JNI_GetDefaultJavaVMInitArgs` rejects `JNI_VERSION_21` below Java 21. JVM options `--enable-native-access=ALL-UNNAMED -XX:MaxRAMPercentage=50 -Xms64m -XX:GCTimeRatio=1` and `-Djava.class.path=<system directory>\qlogg-none.jar`, a missing file, so the application class loader never searches the current directory; then the options of `qlogg.vmoptions` beside the exe ([JVM options file](#jvm-options-file)). The bootstrap's `Main` loads through a `URLClassLoader` over `lib\qlogg.jar`, whose path reaches Java as UTF-16, with no 8.3 form; the platform class loader is its parent and it is the thread's context class loader. Before it reads `qlogg.vmoptions` or looks for Java, `qlogg.exe` refuses a folder whose path does not convert to the system ANSI code page (`WideCharToMultiByte(CP_ACP, WC_NO_BEST_FIT_CHARS)` sets the used-default flag; ANSI code page 65001 passes): a dialog `<folder> holds characters that Windows cannot represent in the system code page, and QLogg cannot start from such a folder. Move QLogg to a folder without those characters.`, the same line in UTF-8 on a redirected standard error, exit 1. The text matches the setup's `CheckCodePage`. Java 21 converts its paths to that code page: with `runtime` in such a folder HotSpot exits with `Failed setting boot class path.`, and with Java elsewhere SWT's `System.load` receives the path with `?` and fails. A short name does not help: `javaw.exe -jar` with the runtime and jar named by their 8.3 paths stops with `A JNI error has occurred` (both measured on CI). The arguments are the C runtime's split of `GetCommandLineW`, passed to `main` as Java strings with no ANSI step and no wildcard expansion. `main` runs on the first thread; the exit status is Java's, or 1 when `main` throws. With no Java found, a dialog: `QLogg needs an <x64\|ARM64> Java 21 or later. None was found in the runtime folder beside qlogg.exe, in JAVA_HOME or on PATH.` With Java found, a missing `lib\qlogg.jar` shows `QLogg cannot find <jar>.` and a jar the bootstrap's `main` does not load from shows `QLogg could not load <jar>.`, each naming the full path and exiting 1. A batch file that runs `qlogg.exe` waits until QLogg exits, unless the launch hands its files to a running instance; `start ""` returns at once. `qlogg.rc` adds the icon, the version resource and `qlogg.manifest` (`asInvoker`, the DPI awareness of Temurin's `javaw.exe`); `jni.h` comes from the build JDK and `jni_md.h` from the launcher source |
| `qlogg.cmd` (cmd.exe) | Runs `lib\qlogg.jar` with `runtime\bin\javaw.exe`, else `%JAVA_HOME%\bin\javaw.exe`, else `javaw.exe` on `PATH`, with no version or 64-bit check; `--enable-native-access=ALL-UNNAMED -XX:MaxRAMPercentage=50 -Xms64m -XX:GCTimeRatio=1 -Dqlogg.launcher=cmd`, with the arguments in `QLOGG_CMDLINE`. Started as `cmd.exe /c ""<qlogg.cmd>" ..."` (Explorer, a shortcut, PowerShell, another program), it takes the arguments from `%cmdcmdline%` as the caller wrote them, before that cmd.exe's parse, and ends that cmd.exe with `exit`, so a command after an unquoted `&` never runs. From a command prompt or a batch file it reads `%*` back from an echoed `rem` line through a file in `%TEMP%`; where that fails, as under `cmd /q`, it runs nothing and prints `qlogg.cmd could not read its arguments through "<file>".` with exit 1. A name outside the ANSI code page arrives intact this way under console code page 65001 (measured on CI). Either way the script sets `QLOGG_CMDLINE` to the argument text through delayed expansion, which follows parsing, and starts Java with `-Dqlogg.launcher=cmd` and no arguments; the bootstrap splits the variable by the C runtime rules (`qlogg-bootstrap`). Java reads the environment in UTF-16, so a name outside the ANSI code page arrives intact and the Java launcher expands no wildcard. The calling cmd.exe acts on an unquoted `\|`, `<` or `>` before the script runs; no file name holds one. Every line starts with `@`: a calling batch keeps its echo state, and the prompt path restores echo on after its read-back. `start "" /b` returns at once and gives Java the console's output: `-v`, `-h` and errors print when it is redirected or piped, and not in an interactive console, as with `qlogg.exe` (measured on Windows 11 26H2). Once its window opens QLogg closes both handles (`CmdStreams`), so a caller reading a pipe reaches its end while QLogg runs. A double-clicked `qlogg.cmd` leaves no console open (same host). Without Java it prints a message, pauses and exits 1. Neither launcher starts from an install path holding `;`, which splits the class path |
| `register-associations.cmd` (cmd.exe) | `HKCU` only: the `QLogg.File` ProgID in the `OpenWithProgids` of `.log` and `.txt`, `Applications\qlogg.exe` and the `QLogg.Open` verb, all for the `qlogg.exe` beside it; `/u` removes them, then `*\shell` and `*` when `reg query` lists nothing under them (`reg` has no `/ifempty`). The path expands after cmd splits the line, so a folder name holding `&`, `(` or `^` stays literal |
| `QLogg.app/Contents/MacOS/QLogg` | The `jpackageapplauncher` binary from the target JDK's `jdk.jpackage` module. It reads `Contents/app/QLogg.cfg` and starts `Contents/runtime` with `-XstartOnFirstThread`, `--enable-native-access=ALL-UNNAMED`, `-XX:MaxRAMPercentage=50`, `-Xms64m` and `-XX:GCTimeRatio=1`; the layout copies jpackage's |
| `QLogg.app/Contents/Resources/bin/qlogg` (POSIX sh, from `src/macos/qlogg`) | Follows `$0` symlinks with plain `readlink`, then `exec`s `Contents/MacOS/QLogg` by its path in the bundle with the arguments unchanged, so a process started through a link (the Homebrew cask's `qlogg`) has the bundle's identity and preferences domain. Same bytes in both macOS bundles. `MacCommandLineScriptTest` runs it against a stub `MacOS/QLogg` through an absolute link, a relative link chain and a linked folder |

### JVM options file

`qlogg.exe` and, outside Darwin, `bin/qlogg` append the options of
`qlogg.vmoptions` to their own. File locations, format and bounds are in the
user guide's [JVM options file](../docs/user-guide.md#jvm-options-file).

| | `qlogg.exe` | `bin/qlogg` |
|---|---|---|
| Files | `<exe folder>\qlogg.vmoptions` | `<home>/qlogg.vmoptions`, then `${XDG_CONFIG_HOME:-$HOME/.config}/qlogg/qlogg.vmoptions` (an `XDG_CONFIG_HOME` that is not absolute takes the default), skipped when `portable.txt` or `qlogg.conf` is in `<home>` or `<home>/bin`, as `SettingsLocation` marks portable mode |
| Parser | `vmoptions_parse` and `vmoptions_check` in `src/windows/launcher/vmoptions.c`, plain C11 with no Windows header; `read_vmoptions` in `qlogg.c` reads the file with `CreateFileW` and converts each option to the ANSI code page, in which HotSpot reads an option string (`WC_NO_BEST_FIT_CHARS`; a character outside it refuses the line) | Shell functions `read_vmoptions` and `vmoptions_memory`, builtins only; lengths are bytes under `LC_ALL=C`, which the script restores before Java starts; UTF-8 is not validated and an option passes as its bytes |
| Physical memory | `GlobalMemoryStatusEx` `ullTotalPhys` | `MemTotal` in `/proc/meminfo` |
| Fault | Dialog `QLogg cannot read <file>[, line <n>]: <reason>.`, exit 1, Java not loaded | The same text on stderr, exit 1, Java not started |
| Option Java rejects | `JNI_CreateJavaVM` fails: dialog `QLogg could not start Java with the options in <file>.`, exit 1 | Java's message and exit status |

The options are passed to `JNI_CreateJavaVM` or `exec` only after the whole of
each file is read and checked, so a fault passes none of them. HotSpot ends the
process itself, with its message on stderr and exit 1 and no dialog, for an
option it refuses after parsing (`vm_exit_during_initialization`; measured in
QCaret on Linux with JDK 21.0.13 for `-Xmx1k`, which the 128m bound refuses
first); `JNI_CreateJavaVM` returns an error for an unknown option, a malformed
size and an out-of-range flag (measured the same way). The jpackage launcher of
`QLogg.app` ignores `JDK_JAVA_OPTIONS`, so the macOS app reads no options file
(measured in QCaret on a Linux app image from the same JDK's `jdk.jpackage`;
`JAVA_TOOL_OPTIONS` took effect there). The `.deb` and `.rpm` do not list the
file, so a package removal leaves it.

### Names outside the ANSI code page

`qlogg.exe` passes a name outside the ANSI code page to QLogg unchanged, and
so does `qlogg.cmd` unless the name is typed at a prompt under a console code
page other than 65001. The Java launcher (`java -jar`, `javaw -jar`) reads its arguments in
the ANSI code page. Measured on `windows-2025` and `windows-11-arm`, ANSI code
page 1252, with a CJK name and a fullwidth `a` (U+FF41) beside the decoys
`zz.txt` and `a.txt`; CI's bundle check repeats the `qlogg.exe` and
`qlogg.cmd` cases. Explorer's drop and ShellExecute pass the long name,
unquoted unless it holds a space.

| Launch | `qlogg.exe`, `qlogg.cmd` | `javaw -jar qlogg.jar` |
|---|---|---|
| Drop or ShellExecute, CJK | Opens the name | Java receives `??.txt` and expands it to every matching file; QLogg opens no file named at that launch and shows a message naming the pattern |
| Quoted, CJK | Opens the name | Not opened; the message names `??.txt` |
| Any form, U+FF41 | Opens the name | Java receives `?.txt`, as in the CJK rows |
| Typed at a prompt under console code page 437, CJK | `qlogg.exe` opens the name; `qlogg.cmd` reads `%*` back in that code page, so QLogg receives `??.txt` and opens nothing (65001 opens it) | Not measured |

### Signing

`-Dqlogg.sign=<command>` signs the Windows executables: the `exe` target runs
the command on each `qlogg.exe` after `PeTimestamp` and before any archive or setup
takes it, and makensis runs it on each uninstaller and setup. The command
takes the file as its only argument and signs it in place. CI passes
`.github/scripts/sign.sh`, which signs with Authenticode through Azure
Artifact Signing with an RFC 3161 timestamp, on a push to `main` or a `v*` tag
only ([docs/ci.md](../docs/ci.md#signing)). Without the property nothing is
signed, so local and container builds match the CI build's unsigned hashes.
`qlogg.cmd` cannot carry a signature. The runtime keeps Temurin's signatures
([docs/ci.md](../docs/ci.md#signing)).

`rcodesign` 0.29.0 ad-hoc signs each `QLogg.app` on Linux with
`src/macos/qlogg.entitlements` (`allow-jit`,
`allow-unsigned-executable-memory`, `disable-library-validation`), which the
JVM needs under the hardened runtime. rcodesign cannot sign a shell script as
the main executable, so the macOS launcher is the jpackage binary.
`Resources/bin/qlogg` sits outside `Contents/MacOS`, so the seal records it as
a resource hash: codesign stores a script under `Contents/MacOS` as nested code
with its signature in extended attributes, and on the default case-insensitive
volume `MacOS/qlogg` is `MacOS/QLogg`.
`-Dqlogg.macsign=<command>` runs the command on each `QLogg.app` after the
ad-hoc signature, before the zip and disk image take it, and on each disk
image, with `RCODESIGN` set to the rcodesign binary; unset, nothing more is
signed. CI passes `.github/scripts/macsign.sh`, which signs with the Developer
ID certificate, the hardened runtime and an Apple timestamp, then notarizes
and staples, on a push to `main` or a `v*` tag only
([docs/ci.md](../docs/ci.md#macos-signing)).

### CI bundle check

The CI `bundle` job runs each archive on its own runner through
`.github/scripts/check-bundle.sh` (Linux, macOS) or `check-bundle.ps1`
(Windows). A Linux or Windows archive must hold `portable.txt` and no
`qlogg.conf`. For the target's bundle and then the universal zip, with
setup-java's JDK as `JAVA_HOME`:

| Check | Linux, macOS | Windows |
|---|---|---|
| Runtime | `os.arch`, `jdk.charsets`, no `bin/keytool`; on a macOS bundle `codesign --verify --deep --strict`, and `Resources/bin/qlogg` executable and equal to `src/macos/qlogg`, both launches starting through a link to it | The same, with no `keytool.exe`. `qlogg.exe`: its PE machine, `java.home` in its log (the bundle's `runtime`), a main window owned by the `qlogg.exe` process and no child process. `qlogg.cmd`: the `javaw.exe` child's image (the bundle's `runtime\bin\javaw.exe`, or the JDK's) and PE machine |
| Log read | `-d 1` on stderr | `-l`, `logs\qlogg.log`: neither launcher's output is captured |
| Started | `Main window open`, no `Unhandled failure` or `UI task failed` | The same, through `qlogg.exe` and `qlogg.cmd` |
| Handoff | A second `bin/qlogg`, or on macOS the link to `Resources/bin/qlogg`, exits 0; the primary logs `Handoff of 1 files taken` | The same; for `qlogg.cmd` the second launch goes through `javaw.exe`, because `qlogg.cmd` returns before Java ends |
| Native access | Neither launch prints `WARNING: A restricted` | The second `qlogg.exe` prints no `restricted method` warning on stderr; the `qlogg.cmd` child's command line holds `--enable-native-access=ALL-UNNAMED`. Two more handoffs through `java.exe`: with the flag, no warning; without it, the warning, at the foreground grant's first link |
| `qlogg.cmd` | None | In the bundle, over `LauncherProbe`: from folders named `with space` and `amp & pct 100%`, the folder's `runtime`, its `lib\qlogg.jar`, `--enable-native-access=ALL-UNNAMED -XX:MaxRAMPercentage=50 -Xms64m -XX:GCTimeRatio=1`, `-Dqlogg.launcher=cmd` and 11 quoted arguments holding a space, `&`, `^`, `%`, `!`, `(`, `)`, `'` or nothing; through ShellExecute, as Explorer drops them, unquoted `<folder>\a&mark`, `c^d.txt`, `e!f.txt`, `g%h%.txt` with `h` defined, `(p).txt`, a name holding U+00E9 and a quoted `"x y&mark.txt"`; at a command prompt (`cmd /d` reading standard input), `a^&mark`, `c^^d.txt`, `e!f.txt`, `g%q9z%.txt`, `i^\|mark`, `k^>l.txt`, `"x&y.txt"`, `(p).txt` and the 11 quoted arguments. Each name arrives unchanged and `mark.cmd`, which writes `marker.txt` when run, never runs; without `runtime`, `JAVA_HOME` before `PATH`, and exit 1 without either; `-v` prints the version |
| Names outside the ANSI code page | None | A CJK name beside a decoy `zz.txt` and a U+FF41 name beside `a.txt`, through `qlogg.exe` and `qlogg.cmd`, unquoted and quoted, by ShellExecute and from a console batch file under code page 65001, with `-l -d 2`: the log shows `Command-line file: <the name>` and names no decoy. With an instance running, an unquoted `qlogg.exe` launch of the CJK name exits 0, the instance takes the handoff and its title names the file. The CJK name typed after each launcher in a new console under its OEM code page (`cmd /k` running the line given in UTF-16) is recorded, not checked |
| Non-ANSI folder | None | The bundle in `C:\gate\<CJK>\qlogg`, with the short names on that path removed (`fsutil file setshortname`; the volume setting is unchanged): `qlogg.exe` with the runtime in the folder, then with it moved aside and `JAVA_HOME` naming the bundle's runtime, shows the dialog naming the folder and exits 1 once it closes; the second start's redirected standard error holds the same line in UTF-8. Recorded, not checked: a window start through the short paths before the removal and the runtime's `java.exe -version` |
| JVM options file | None | `qlogg.vmoptions` beside the bundle's `qlogg.exe`, UTF-8 with a BOM and CRLF, holding a comment, a blank line, an indented `-Xmx1280m` and `-XX:+PrintFlagsFinal`: `qlogg.exe -v` prints `MaxHeapSize` 1342177280 and then the version. A line over 4096 bytes, `-Xmx64m` and an unknown `-XX` option each show the dialog naming the file, and closing it exits 1. A `qlogg.vmoptions` in the current directory is not read |
| No Java | None | The bundle's `qlogg.exe` alone in a folder, with no `JAVA_HOME` and only `System32` on `PATH`: the dialog names its architecture and the places searched |
| No jar | None | The bundle's `qlogg.exe` alone in a folder, with `JAVA_HOME` naming the bundle's runtime: `QLogg cannot find <jar>.`; with a `lib\qlogg.jar` holding text, `QLogg could not load <jar>.`; closing either exits 1 |
| `call qlogg.cmd` | None | Batch files with echo on and with echo off call `qlogg.cmd` with output captured through a pipe: echo keeps its state after the call, and the pipe ends while QLogg runs |

A failed handoff opens its own window and does not exit, so each script bounds
the second launch at 60 s.

The same job then checks the installers, disk images and packages on that
runner:

| Script | Checks |
|---|---|
| `check-dmg.sh` | `hdiutil verify`, then `hdiutil attach -readonly -nobrowse`: the volume is named `QLogg`, is `hfs` and passes `fsck_hfs -n`, and holds only `QLogg.app`, `Applications`, a link to `/Applications`, and `.VolumeIcon.icns`, identical to `QLogg.app`'s `QLogg.icns`; Finder flags (`xattr -px com.apple.FinderInfo`) `0x4000` (invisible) on `.VolumeIcon.icns` and `0x0400` (custom icon) on the root folder. Every entry of `QLogg.app` has the zip's type, mode and link target (`stat`) and every file its SHA-256. Runs `check-bundle.sh` with `QLOGG_HOME` set to the mounted `QLogg.app`, then detaches |
| `check-linux-packages.sh` | Installs the `.deb` with `apt`: version, `/usr/bin/qlogg` link, no `qlogg.conf` or `portable.txt`, `desktop-file-validate`, `StartupWMClass=QLogg`, every icon. Runs `check-bundle.sh` with `QLOGG_HOME=/opt/qlogg` through `/usr/bin/qlogg`, which also requires a main window with `WM_CLASS` `"QLogg", "QLogg"`. Removes the package and checks the files are gone. Then, in `fedora:44` pinned by digest: `dnf install` of the `.rpm`, `rpm -V`, `qlogg -v`, no `qlogg.conf` or `portable.txt`, `dnf remove` |
| `check-notarized.sh` | On a push to `main` or a `v*` tag, the zip's `QLogg.app`: `codesign --verify --deep --strict`, authority a Developer ID Application certificate of team `66629G7K4U`, `spctl -a -vv -t exec` with source `Notarized Developer ID`, `xcrun stapler validate`; the disk image: `codesign --verify --strict`, `spctl -a -vv -t open --context context:primary-signature` with the same source, `xcrun stapler validate`. Other runs print the skip reason |
| `check-signatures.ps1` | The setup and the portable zip's `qlogg.exe`: on a push to `main` or a `v*` tag Valid, signed by the expected signer and timestamped; otherwise `NotSigned`. Lists the signatures of the runtime's `bin` files without failing |
| `installer-screenshots.ps1` | Walks the setup's pages by window message (all-users install with the desktop shortcut ticked, its uninstaller, a portable install, then `/MACHINE /ELEVATED /NOEXPLORERMENU`, which must open on the components page with Back disabled and write no verb) and saves each with `PrintWindow` to `installer-screenshots\`, uploaded as `installer-screenshots-<target>`. After each install an `explorer.exe` must have started `qlogg.exe`, and QLogg must have the shell's token elevation (0 for an unelevated shell; the hosted runners' shell is elevated); the all-users walk must write the common desktop shortcut and the `HKLM` `QLogg.Open` verb and its uninstaller remove both, and the portable walk writes no shortcut. Every page must show a bitmap control, each with `SS_CENTERIMAGE`; the log gives each control's client size and the window DPI |
| `check-installer.ps1` | 7-Zip extracts `welcome-<scale>.bmp` and `header-<scale>.bmp` from the setup: one of each per scale, with the sizes `InstallerArt` renders. The setup and each installed `uninstall.exe` request `asInvoker`, and each installed `uninstall.exe` is Valid and timestamped on a signed run, else `NotSigned`. For `/MACHINE` and then `/USER`: the Installed apps entry, the shortcut target, no desktop shortcut, `QLogg.File` in both `OpenWithProgids` with the default handler unchanged, no `qlogg.conf` or `portable.txt`, ShellExecute runs a `.cmd`, no QLogg process from the folder 5 s after setup exits; `check-bundle.ps1` with `QLOGG_HOME` set to the installed folder; an install over it with `/DESKTOP` removes a stale runtime file, adds no `qlogg.conf`, and writes the shortcut to that scope's desktop only; with `qlogg.exe` started from the folder, `setup /S` with the scope's switch and `uninstall.exe /S _?=<folder>` each exit 7 with its message on standard error and leave the folder's files, the entry, `QLogg.File` and both shortcuts unchanged; with `LICENSE` held open (share Read) both exit 8 the same way; once QLogg is stopped and its images released, a silent uninstall removes the folder, shortcuts and keys, keeps `%APPDATA%\QLogg`, and a `.cmd` still runs. Each entry has its scope's key and DisplayName and no other scope's key. Then both scopes side by side, the per-user install over a seeded `HKCU` `QLogg` key: that key is deleted, `HKLM` `QLogg` and `HKCU` `QLogg.User` hold their names and folders, and each uninstaller removes only its own folder and key. A standard local user then runs `/S /USER` with the caller's profile variables, which must exit 3 with its message and write no entry or `\Programs\QLogg`; `/S /USER` with its own, which must run at medium integrity unelevated and install, `uninstall.exe /S _?=<folder>` with `LICENSE` held, which must exit 8 with its message and keep `qlogg.exe`, the entry, the verb and the Start menu shortcut, `/S /MACHINE`, which must exit 5 with its message on standard error and write nothing to Program Files, and the uninstaller, then again around a `qlogg.vmoptions` of its own, which must stay with no 10 s wait for the folder. Then `/PORTABLE /DESKTOP`: a one-line `portable.txt` and no `qlogg.conf`, no registry entry, no Start menu or desktop shortcut, no QLogg started, QLogg writes its `-l` log in the folder, and an install over it keeps `portable.txt`, `qlogg.conf` and `logs\`. Exit 2 for `/USER` into the portable folder, into a folder holding only `qlogg.conf`, and for `/PORTABLE` under Program Files. Exit 6 with the message on standard error for `C:\gate\<CJK>\qlogg` with no choice, `/USER`, `/MACHINE` and `/PORTABLE`, with no folder or Installed apps entry written; `/USER` into `C:\gate\ascii\qlogg` installs. Each regular install and uninstall checks the `QLogg.Open` key, its `Icon` and `command`, and that the default verb of `.log` and `.txt` (`AssocQueryString` `ASSOCSTR_COMMAND`) is no QLogg command and, after an uninstall, the one read before any install; while installed it may also be `OpenWith.exe`: a type with no user choice whose `OpenWithProgids` gains `QLogg.File` resolves to the Windows app picker (measured for `.log` on `windows-2025`). `/NOEXPLORERMENU` over a per-user install removes the key, keeps Open With, and leaves both default verbs as they read with the key. Then `register-associations.cmd` from the portable zip, unpacked into `Q & Logg (zip)`: its keys under `HKCU` and no `HKLM` verb, no QLogg default verb, a `.cmd` still runs, Open in QLogg in the context menu of a `.log`, the verb on a two-file selection (`FolderItems.InvokeVerbEx`) hands both files to the running QLogg, and `/u` removes every key. No uninstall, `/NOEXPLORERMENU` install or `/u` leaves a `Software\Classes\*` or `*\shell` key absent before the first install |

## Icons

`src/icons/qlogg.svg` is the OS-facing icon (window, taskbar, Dock, `.exe`,
`.icns`); `qlogg-light.svg` is for in-app use with the light palette.
`tools/icons.sh` renders `qlogg.ico`, `QLogg.icns` and the PNGs in
`qlogg-ui-swt` from them; the build uses the committed outputs. The package
icons and installer bitmaps are rendered at build time
([Installers and packages](#installers-and-packages)).

## Testing

`SmokeTest` (tag `swt`) runs at `integration-test` against the built jar and,
on linux-x86_64, the extracted bundle. Each run ends by destroying the
process's descendants, then the process, so the macOS relaunched child does not
outlive the build:

| Case | Checks |
|---|---|
| `java -jar qlogg.jar -v` | Prints the manifest version as its first line |
| `-v` through `ExeLoaderProbe` | Started as `qlogg.exe` starts it, through a `URLClassLoader` over a copy of the jar in a folder with a CJK name, prints the same line; skipped where file names cannot hold CJK |
| Jar content | LF native digests and `natives.<target>` lists sorted by name, so a Windows build writes the same jar |
| Jar notices | `META-INF/` holds `LICENSE`, `NOTICE` and `THIRD-PARTY.txt` |
| `java -jar qlogg.jar` | Opens a 900 x 600 window at 50,40 and writes no `logs` folder |
| Linux bundle with `-l`, `PATH` holding only `uname` and `readlink` | Reports its own `runtime/` as `java.home`, opens the same window, and after SIGTERM leaves one `qlogg-<pid>.log` holding the shutdown hook's line and no other file in `logs` |
| Linux bundle `bin/qlogg --gtk4`, stub `runtime/bin/java` | Exports `SWT_GTK4=1`, drops `--gtk4` before `--` and passes one after it as a file name |
| Linux bundle runtime | Has `jdk.charsets` and no `keytool`, and supports every charset the Encoding menu lists (`CharsetProbe`) |

`NsisFilesTest`, untagged, runs `src/build/NsisFiles.java` with the source
launcher on a mock bundle tree and checks the `QLOGG_OWNED_NAME` macro, one
test per top-level entry, and `QLOGG_FIND_HELD`, one call per file by relative
path; both sorted by name, `$` written `$$`.

`VmOptionsTest` (Linux, macOS), untagged, compiles `vmoptions.c` with
`src/test/c/vmoptions_probe.c` by the host `cc` under AddressSanitizer and
UndefinedBehaviorSanitizer, and runs it on generated files: order, comments,
blank lines, trimming, BOM, CRLF, UTF-8 to UTF-16, the three limits at and over
each, invalid UTF-8 in an option and a comment, and each memory bound with
16 GiB and with unknown physical memory, with the exact reason text.

`LauncherScriptVmOptionsTest` (Linux), untagged, runs `src/bin/qlogg` under
`/bin/sh`, `dash` and `bash`, each where installed, against a stub
`runtime/bin/java` printing `LC_ALL` and its arguments: both files and their
order, `XDG_CONFIG_HOME` unset or relative, the portable markers, quotes, `$`,
backquotes and backslashes passed as written, byte lengths under a UTF-8
`LC_ALL`, which reaches Java unchanged, the limits, an unreadable file, and the
memory bounds against the host's `MemTotal`; a fault prints one line and Java
does not run.

`MacCommandLineScriptTest`, untagged, runs `src/macos/qlogg` against a stub
`Contents/MacOS/QLogg` through an absolute link inside a linked folder, a
relative link chain and directly, and checks that the stub runs by its real
path in the bundle with the arguments unchanged.

`LauncherProbe` is not a test: `check-bundle.ps1` runs it as `lib\qlogg.jar`
under `qlogg.cmd`, and it writes `java.home`, the class path, the JVM options
and the arguments, as the bundle's `CmdArguments` reads them, to the file
`QLOGG_PROBE_OUT` names.
