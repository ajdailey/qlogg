# qlogg-dist

Builds the universal jar and zip, the six per-target bundles, the Windows
installers, the macOS disk images, the Linux packages and the launchers. Packaging is
`src/build/dist.xml`, run by maven-antrun-plugin at `package` after the
dependency plugin stages the jars. Archives go to the top-level `dist/`, which no build step deletes.

`qlogg.exe`, the archives, disk images, installers and packages need an x86-64 Linux build
host; the `archive-host` profile (`os.name` Linux, `os.arch` amd64) turns them on. On
any other host, or with `-Dqlogg.archives.skip=true`, the module builds
`target/qlogg.jar` only, and `SmokeTest` runs against it.

## Universal jar

`target/qlogg.jar` holds the bootstrap classes at the root, the application
jars under `META-INF/qlogg/lib/`, the six SWT fragments unmodified under
`META-INF/qlogg/swt/<target>.jar`, a SHA-256 for every native,
`index.properties` (layout in `qlogg-bootstrap/README.md`), and `LICENSE`,
`NOTICE` and `THIRD-PARTY.txt` in `META-INF/`. The maven-shade
plugin cannot merge the fragments, which share class names.

`qlogg-<version>.zip`, for an installed Java 21, holds `qlogg/lib/qlogg.jar`,
the natives and notices of all six targets in `qlogg/lib/swt/<target>/`,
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

A bundle's `lib/swt/` holds the target's natives, `about.html` and `about_files/`,
unzipped from the same fragment the jar carries, so the bootstrap verifies
them against the jar's digests and never writes there. The macOS bundle has no
`lib/swt/`: rcodesign re-signs every Mach-O file in the bundle, which changes
the jnilib bytes, so the bootstrap extracts the natives from the jar into the
user cache on first start, with Eclipse's signatures intact. The SWT notices
are in `Resources/swt/`.

`portable.txt` (from `src/dist/`, CRLF in the Windows zip) or `qlogg.conf` in
`qlogg/` selects portable mode on Linux and Windows; on Linux either in
`qlogg/bin/` also does, and `qlogg/` wins when both directories hold one
([Settings folder](../docs/user-guide.md#settings-folder)). Only the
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
jlink on a POSIX host writes the `legal/<module>/` notices as links into
`legal/java.base/`; the `runtime` macro replaces them with copies for every
target before signing, because Ant's `zip` stores a link as a regular file and
the macOS seal must match what unzips. The copies also keep the notices for an
extractor that drops links.
`jdk.charsets` carries the Encoding menu's CJK charsets, which `java.base`
lacks on Windows and macOS. `java.management` lets `LauncherProbe` read the JVM
options `qlogg.cmd` passes to the bundle's runtime. `jdeps` reports
`java.desktop` too, used only by `SWT_AWT`, so it is left out. `--strip-debug` is not used: it runs the host
`objcopy` on target binaries and fails across targets.

The `runtime` macro deletes `bin/keytool` (`keytool.exe` on Windows), which
`java.base` adds and QLogg never runs, on every target and before the macOS
bundle is signed.

The `windows-bundle` macro deletes `ucrtbase.dll` and every `api-ms-win-*.dll`
from `runtime/bin/` on both Windows targets: Windows 10 and later load the
system Universal C Runtime even when an app-local copy exists. The bundle keeps
`msvcp140.dll`, `vcruntime140.dll` and, on windows-x86_64, `vcruntime140_1.dll`.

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
| `qlogg-<version>-linux-<arch>.deb`, `.rpm` | `nfpm` 2.49.2; `src/linux/nfpm.yaml` | `/opt/qlogg` (the bundle tree), `/usr/bin/qlogg` linking to `/opt/qlogg/bin/qlogg`, `/usr/share/applications/qlogg.desktop`, `/usr/share/icons/hicolor/*/apps/qlogg.png` and `scalable/apps/qlogg.svg` |

### Windows setup

`qlogg.nsi` builds one setup for both Windows targets, with three choices:
all users (`/MACHINE`, `$PROGRAMFILES64\QLogg`, `HKLM`), the current user
(`/USER`, `$LOCALAPPDATA\Programs\QLogg`, `HKCU`) and portable (`/PORTABLE`,
`portable.txt` only). Elevation, upgrades, refusals and exit codes, the
Explorer verb, uninstall and the bitmaps are in [Windows
setup](docs/windows-setup.md).

### Linux packages

The package version is the project version with `-` replaced by `~`
(`0.2.0-rc1` as `0.2.0~rc1`, release `1`), so a release candidate sorts before
its release. The `.deb` depends on `libgtk-3-0t64 | libgtk-3-0` and
`libc6 (>= 2.34)`, the `.rpm` on `gtk3` and `glibc >= 2.34`: the SWT 3.136
natives need glibc 2.34. The desktop entry sets `StartupWMClass=QLogg`, the main window's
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
`check-dmg.sh` checks the mounted image ([CI bundle check](TESTING.md#ci-bundle-check)).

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
`classes.jsa` differs from the release archive's.
`.github/scripts/check-reproducible.sh` builds twice, the second time under
another time zone, umask and locale, and compares the SHA-256 of every file in
`dist/` (archives, disk images, installers and packages), both `qlogg.exe`
builds and every module jar. The version is part of the output: two builds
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
unchanged.

`.github/scripts/sbom-components.sh` runs after the goal in CI's `package`
job, the container build and the local command in
[building](../docs/building.md#sbom):

- It adds the Temurin releases `dist.xml` downloads, the llvm-mingw release
  whose mingw-w64 runtime `qlogg.exe` links, and NSIS, with versions read
  from `dist.xml`.
- It exits 1 when the SBOM lacks one of them or the root component
  (`qlogg-parent`), or a purl holds a build-host path (`/home`, `/tmp`,
  `/Users`, `/runner`).
- `sbom-components.sh check FILE` runs only the check; the `release` and
  `continuous` jobs run it on the downloaded SBOM before publishing.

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
| `bin/qlogg` (POSIX sh) | Java from `<home>/runtime`, else `$JAVA_HOME`, else `PATH`; `--enable-native-access=ALL-UNNAMED -XX:MaxRAMPercentage=50 -Xms64m -XX:GCTimeRatio=1`, plus `-XstartOnFirstThread` on Darwin, elsewhere the [JVM options file](docs/launchers.md#jvm-options-file). Follows `$0` symlinks with plain `readlink`. `--gtk4` before `--` exports `SWT_GTK4=1` and is dropped; after `--` it is a file name. In explicit and portable mode (`--settings` before `--`, the portable markers, as `SettingsLocation` reads them) exports `MESA_SHADER_CACHE_DIR` and `__GL_SHADER_DISK_CACHE_PATH` as `<settings>/cache/shaders` unless already set, and creates that folder owner-only in an existing settings directory the user owns. Off Darwin, below glibc 2.34 (`getconf GNU_LIBC_VERSION`; no `getconf` or other output skips the check) prints the message, starts the first of `zenity`, `kdialog` and `xmessage` installed in the background when `DISPLAY` or `WAYLAND_DISPLAY` is set, and exits 5, as `LinuxSystemRequirements` in the bootstrap does. Runs only `uname`, `readlink`, `mkdir`, `getconf` and those dialog tools besides Java |
| `qlogg.exe` (C, GUI subsystem) | Runs Java in its own process through `jvm.dll` ([qlogg.exe](docs/launchers.md#qloggexe)) |
| `qlogg.cmd` (cmd.exe) | Runs `lib\qlogg.jar` with `javaw.exe` ([qlogg.cmd](docs/launchers.md#qloggcmd)) |
| `register-associations.cmd` (cmd.exe) | `HKCU` only: the `QLogg.File` ProgID in the `OpenWithProgids` of `.log` and `.txt`, `Applications\qlogg.exe` and the `QLogg.Open` verb, all for the `qlogg.exe` beside it; `/u` removes them, then `*\shell` and `*` when `reg query` lists nothing under them (`reg` has no `/ifempty`). The path expands after cmd splits the line, so a folder name holding `&`, `(` or `^` stays literal |
| `QLogg.app/Contents/MacOS/QLogg` | The `jpackageapplauncher` binary from the target JDK's `jdk.jpackage` module. It reads `Contents/app/QLogg.cfg` and starts `Contents/runtime` with `-XstartOnFirstThread`, `--enable-native-access=ALL-UNNAMED`, `-XX:MaxRAMPercentage=50`, `-Xms64m` and `-XX:GCTimeRatio=1`; the layout copies jpackage's |
| `QLogg.app/Contents/Resources/bin/qlogg` (POSIX sh, from `src/macos/qlogg`) | Follows `$0` symlinks with plain `readlink`, then `exec`s `Contents/MacOS/QLogg` by its path in the bundle with the arguments unchanged, so a process started through a link (the Homebrew cask's `qlogg`) has the bundle's identity and preferences domain; a launcher started through a symlink has neither. Same bytes in both macOS bundles |

`qlogg.cmd` and `java -jar` do not start from an install path holding `;`,
which splits the class path.

`qlogg.exe`, `qlogg.cmd`, the JVM options file and file names outside the ANSI
code page are in [Launchers](docs/launchers.md).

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
`-Dqlogg.macsign=<command>` runs the command once with every `QLogg.app` as
arguments, after the ad-hoc signature and before the zips and disk images take
them, and once with every disk image, with `RCODESIGN` set to the rcodesign
binary; unset, nothing more is signed. CI passes `.github/scripts/macsign.sh`,
which signs with the Developer ID certificate, the hardened runtime and an
Apple timestamp, then notarizes the files at once and staples, on a push to
`main` or a `v*` tag only
([docs/ci.md](../docs/ci.md#macos-signing)).

## Icons

`src/icons/qlogg.svg` is the OS-facing icon (window, taskbar, Dock, `.exe`,
`.icns`); `qlogg-light.svg` is for in-app use with the light palette.
`tools/icons.sh` renders `qlogg.ico`, `QLogg.icns` and the PNGs in
`qlogg-ui-swt` from them; the build uses the committed outputs. The package
icons and installer bitmaps are rendered at build time
([Installers and packages](#installers-and-packages)).

## Testing

`SmokeTest` runs the built jar and bundle, and the CI `bundle` job runs each
archive, setup, disk image and package on its own runner
([TESTING.md](TESTING.md)).
