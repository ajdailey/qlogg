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

Each also holds `LICENSE`, `NOTICE` and `THIRD-PARTY.txt`, in `qlogg/` or
`Contents/Resources/`.

A Linux or Windows bundle's `lib/swt/` holds the target's natives and notices
from the fragment the jar carries, so the bootstrap verifies them against the
jar's digests and never writes there. The macOS bundle has no `lib/swt/`:
rcodesign re-signs every Mach-O file in the bundle, which changes the bytes the
digests cover, so the bootstrap extracts the natives from the jar into the user
cache.

`portable.txt` (from `src/dist/`, CRLF in the Windows zip) or `qlogg.conf` in
`qlogg/` selects portable mode on Linux and Windows; on Linux either in
`qlogg/bin/` also does, and `qlogg/` wins when both directories hold one
([Settings folder](../docs/user-guide.md#settings-folder)). Only the archives
hold the marker, not the setup's bundle tree or the packages. No archive holds
`qlogg.conf`, which QLogg writes at its first save, so unpacking a newer
archive over a portable folder keeps the settings.

The runtime is linked by the build JDK's `jlink` from the target JDK's jmods:
Temurin 21.0.13.1+2, and 21.0.12.1+1 for windows-aarch64, which has no
21.0.13.1+2 build, downloaded once into `qlogg.cache.dir` (default
`~/.cache/qlogg-build`) and verified by SHA-256. The `modules` property and the
`runtime` and `windows-bundle` macros in `dist.xml` hold the module list, the
files removed from the runtime and the reason for each.

## Installers and packages

Each is built from its target's bundle tree after the bundle archive, by the
`windows-installer`, `macos-dmg` and `linux-packages` macros. `InstallerArt.java`
renders the hicolor PNGs and the NSIS bitmaps from `src/icons/qlogg.svg` into
`target/installer/art`; the images hold no text, so host fonts do not change
them.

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
its release. The `.deb` depends on `libgtk-3-0t64 | libgtk-3-0` and `libc6 (>=
2.34)`, the `.rpm` on `gtk3` and `glibc >= 2.34`: the SWT 3.136 natives need
glibc 2.34. The package scripts are empty: the icon cache and desktop database
update through the distributions' file triggers.

In the desktop entry, `StartupWMClass=QLogg` is the main window's `WM_CLASS`
under GTK 3, which the GNOME dock needs to show the QLogg icon, and `MimeType`
lists `text/plain` and `text/x-log` for Open With.

### macOS disk images

`qlogg-<version>-macos-<arch>.dmg` is a zlib-compressed (UDZO) disk image
holding one HFS+ volume named `QLogg`, with no partition map: the bundle
tree's `QLogg.app`, an `Applications` link to `/Applications`, for drag
install, and `src/icons/QLogg.icns` as the volume icon. Finder opens it with
its default window: the image has no background picture or icon layout.

The writer is plain Java in `src/build/java`
(`io.github.ajdailey.qlogg.dist.dmg.DmgImage`), which `macos-dmg` compiles and
runs with the build JDK. Do not replace it with libdmg-hfsplus, which dates
catalog records with the current time and adds files in `readdir` order, so its
images differ between builds. Names must be printable ASCII without `:`, and
every mode is 755 or 644 from the owner-execute bit, so `macos-bundle` must set
the tree's modes to the zip's before signing.

## Reproducible output

Every archive entry, and every entry of `qlogg.jar`, is dated
`project.build.outputTimestamp` (parent POM; the release commit sets it to the
release date):

- Ant writes zip entry times in the host time zone, so `jar` and `zip` take
  `modificationtime` from `archive.time`, the instant's UTC wall time.
- GNU `tar` writes the `-portable.tar.gz` bundles, sorted by name, with one
  mtime, owner and group 0 and fixed modes; Ant's `tar` has no
  `modificationtime`.
- `qlogg.jar` is byte-identical across build hosts under one JDK.
- `nfpm` and `makensis` store file times, so the `date-tree` macro dates their
  input first.
- `/usr/bin/qlogg` has an explicit mode in `nfpm.yaml`: without it the `.deb`
  depends on whether the build host has QLogg installed.
- `DmgImage` derives the volume UUID and the UDIF segment ID from the volume's
  SHA-256.
- `qlogg.exe` is linked without a time stamp; `PeTimestamp.java` writes the
  build instant and the PE checksum.
- jlink runs under `LC_ALL=C.UTF-8` and `-J-Xshare:off`: under a non-UTF-8
  locale, or with another CDS archive in the build JDK, it writes a different
  `lib/modules`.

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
| `bin/qlogg` (POSIX sh) | Java from `<home>/runtime`, else `$JAVA_HOME`, else `PATH`, with `--enable-native-access=ALL-UNNAMED -XX:MaxRAMPercentage=50 -Xms64m -XX:GCTimeRatio=1`, plus `-XstartOnFirstThread` on Darwin, elsewhere the [JVM options file](docs/launchers.md#jvm-options-file). `--gtk4` before `--` sets `SWT_GTK4=1`; after `--` it is a file name. More [below](#binqlogg) |
| `qlogg.exe` (C, GUI subsystem) | Runs Java in its own process through `jvm.dll` ([qlogg.exe](docs/launchers.md#qloggexe)) |
| `qlogg.cmd` (cmd.exe) | Runs `lib\qlogg.jar` with `javaw.exe` ([qlogg.cmd](docs/launchers.md#qloggcmd)) |
| `register-associations.cmd` (cmd.exe) | `HKCU` only: the `QLogg.File` ProgID in the `OpenWithProgids` of `.log` and `.txt`, `Applications\qlogg.exe` and the `QLogg.Open` verb, all for the `qlogg.exe` beside it; `/u` removes them |
| `QLogg.app/Contents/MacOS/QLogg` | The `jpackageapplauncher` binary from the target JDK's `jdk.jpackage` module. It reads `Contents/app/QLogg.cfg` and starts `Contents/runtime` with `-XstartOnFirstThread`, `--enable-native-access=ALL-UNNAMED`, `-XX:MaxRAMPercentage=50`, `-Xms64m` and `-XX:GCTimeRatio=1` |
| `QLogg.app/Contents/Resources/bin/qlogg` (POSIX sh, from `src/macos/qlogg`) | Runs `Contents/MacOS/QLogg` by its path in the bundle, so a process started through a link (the Homebrew cask's `qlogg`) has the bundle's identity and preferences domain; a launcher started through a symlink has neither |

`qlogg.cmd` and `java -jar` do not start from an install path holding `;`,
which splits the class path.

`qlogg.exe`, `qlogg.cmd`, the JVM options file and file names outside the ANSI
code page are in [Launchers](docs/launchers.md).

### bin/qlogg

- Off Darwin, below glibc 2.34, it prints the message, shows it in the first
  dialog tool installed and exits 5, with the same rules as
  `LinuxSystemRequirements` in the bootstrap. Change both together.
- In explicit and portable mode it exports `MESA_SHADER_CACHE_DIR` and
  `__GL_SHADER_DISK_CACHE_PATH` as `<settings>/cache/shaders` unless already
  set, and creates that folder owner-only in an existing settings directory the
  user owns.
- It runs only `uname`, `readlink`, `mkdir`, `getconf` and the dialog tools
  besides Java. `readlink -f` is not used: older macOS lacks it.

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

`rcodesign` ad-hoc signs each `QLogg.app` on Linux with
`src/macos/qlogg.entitlements`, which the JVM needs under the hardened runtime.
rcodesign cannot sign a shell script as the main executable, so the macOS
launcher is the jpackage binary. Keep `Resources/bin/qlogg` outside
`Contents/MacOS`: codesign stores a script there as nested code with its
signature in extended attributes, and on the default case-insensitive volume
`MacOS/qlogg` is `MacOS/QLogg`.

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
