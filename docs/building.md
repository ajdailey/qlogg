# Building

QLogg builds with JDK 21 and the Maven wrapper. CI jobs, signing and
releases are in [ci.md](ci.md).

- `verify` runs Spotless, Checkstyle, SpotBugs with find-sec-bugs, the
  ArchUnit rules and every test, and builds the universal jar and the bundle
  for the build host.
- `./mvnw spotless:apply` fixes formatting.
- On Linux and macOS the tests also need a C compiler as `cc` with
  AddressSanitizer (`gcc` and `libc6-dev` on Debian and Ubuntu), for
  `VmOptionsTest`.

## Build commands

Archives and bundles are built on Linux x86_64 only; on any other host each
command builds and smoke-tests `qlogg.jar` ([Archives](#archives)).

| Command | Builds |
|---|---|
| `./mvnw clean verify` | Universal zip and the host target's bundle |
| `./mvnw clean verify -Dqlogg.target=<target>` | Universal zip and that target's bundle; compiles the UI against that target's SWT fragment and skips the `swt` tests |
| `./mvnw clean verify -Pall-targets` | Universal zip and all six bundles |
| `./mvnw clean verify -Dqlogg.archives.skip=true` | `qlogg.jar` only, on any host, with no packaging toolchain |

## GUI tests

Tests tagged `swt` open windows or need the host's SWT fragment.

| Host | `swt` tests |
|---|---|
| Linux | Run when `DISPLAY` is set, skipped otherwise. Surefire sets `GDK_BACKEND=x11`, so under `xvfb-run` the windows go to Xvfb even in a Wayland session, and `GTK_IM_MODULE=gtk-im-context-simple`, so keys do not pass through the session's `ibus-daemon` |
| Windows | Always run |
| macOS | Always run, with `-XstartOnFirstThread` |

CI runs them on a 1280x1024 screen (`xvfb-run -a -s "-screen 0 1280x1024x24"`).

## Split gate

`-Dqlogg.gate` splits `verify` into a half that needs no display and a half
that needs one, so builds sharing one Xvfb host serialize only the second.
Run the halves in this order in one tree; together they run every test and
check of a plain `verify` (`-Dqlogg.gate=all`, the default). Any other value
fails at `validate`.

| Command | Runs |
|---|---|
| `./mvnw -B clean verify -Dqlogg.gate=headless` | Spotless, Checkstyle, SpotBugs, the ArchUnit rules and every test not tagged `swt`; builds the jar and bundle |
| `xvfb-run -a -s "-screen 0 1280x1024x24" ./mvnw -B verify -Dqlogg.gate=gui` | Only the `swt` tests, including the `qlogg-dist` smoke test, over the headless half's build |

## Coverage

`-Pcoverage` runs every test under the JaCoCo agent and writes the line and
branch coverage of the shipped modules (`qlogg-core`, `qlogg-app`,
`qlogg-ui-swt`, `qlogg-launcher`, `qlogg-bootstrap`) to
`qlogg-dist/target/site/jacoco-aggregate/` (`index.html`, `jacoco.xml`); the
report's module list is in
[qlogg-dist](../qlogg-dist/README.md#coverage-report).

- `qlogg-bench` is left out.
- A run on Linux leaves the Windows and macOS classes partly uncovered.
- The profile's `prepare-agent` sets `qlogg.test.agent`, which every surefire
  `argLine` reads as `@{qlogg.test.agent}`; an execution whose `argLine`
  drops it runs unmeasured.
- Each module's tests append to its `target/jacoco.exec`, so both halves of
  the split gate take the profile and the gui half's report covers both:

```sh
./mvnw -B clean verify -Pcoverage -Dqlogg.gate=headless
xvfb-run -a -s "-screen 0 1280x1024x24" ./mvnw -B verify -Pcoverage -Dqlogg.gate=gui
```

## Archives

Archives, disk images, installers and packages are written to `dist/`, which
no build step deletes.

- Packaging runs on Linux x86_64 only, because it runs `tar` (with `xz` for
  the llvm-mingw archive), `jlink`, `jmod`, the llvm-mingw toolchain that
  compiles `qlogg.exe` for x64 and arm64, `rcodesign`, `nfpm`, and `makensis`
  unpacked from Ubuntu's `nsis` packages with `dpkg-deb`. On any other host,
  or with `-Dqlogg.archives.skip=true`, `qlogg-dist` builds and smoke-tests
  `qlogg.jar`, writes no archive and needs no toolchain.
- The Temurin JDK archives, llvm-mingw, `rcodesign`, `nfpm` and the `nsis`
  packages are downloaded once into `~/.cache/qlogg-build/`
  (`-Dqlogg.cache.dir` overrides it) and checked against pinned SHA-256
  digests. Each download gets up to 3 attempts, 10 s apart.
- llvm-mingw (84 MB) is unpacked once, to 621 MB, into
  `llvm-mingw-<version>-<sha256>/` in the same folder; later builds reuse it
  while it holds `.complete`, the file the unpack writes last.
- With the same JDK (CI's Temurin 21.0.13.1+2), two builds of one commit write
  byte-identical jars, both `qlogg.exe` builds, archives, disk images,
  installers and packages. The container build writes the same 15 files as
  CI's unsigned `package` build for the same `-Drevision`.

How each format is made reproducible is in
[qlogg-dist](../qlogg-dist/README.md#reproducible-output); checking a build
against a CI run's hashes is in [ci.md](ci.md#rebuild-and-compare).

## SBOM

The SBOM needs the full package, then `sbom-components.sh` (which needs
`jq`), as in CI's `package` job and the container build:

```sh
./mvnw clean package -Pall-targets,sbom org.cyclonedx:cyclonedx-maven-plugin:makeAggregateBom
.github/scripts/sbom-components.sh
```

The script adds the components Maven cannot see to
`dist/qlogg-<version>-sbom.cdx.json` and fails when one is missing. It needs
exactly one SBOM in `dist/`, which `clean` does not empty. Contents and the
check are in [qlogg-dist](../qlogg-dist/README.md#release-artifacts).

## Container build

A host with Docker (or Podman with compose) and no JDK builds in the image
`docker/Dockerfile` defines: Temurin 21, git, jq, Xvfb, the X11 utilities,
GTK 3 and 4, WebKitGTK 4.1 and Python 3, which the GUI tests that click
through XTest need. `compose.yaml` holds the mounts and environment
and runs the same `./mvnw`. The default command runs CI's `package` job, and
`check` its Linux `test` job.

```sh
scripts/container.sh               # clean package -Pall-targets,sbom: archives, installers, packages, SBOM into dist/
scripts/container.sh check         # xvfb-run ./mvnw clean verify at 1280x1024, SWT and user guide tests included
scripts/container.sh check -Pcoverage  # the same, plus the coverage report
scripts/container.sh clean         # ./mvnw clean, and empty dist/
scripts/container.sh shell         # a shell in the build image
scripts/container.sh --rebuild     # rebuild the build image first
scripts/container.sh --out DIR     # write the archives to DIR
scripts/container.sh ./mvnw -B spotless:check
scripts/container.sh env SWT_GTK4=1 xvfb-run -a ./mvnw -B verify -pl qlogg-ui-swt,qlogg-launcher,qlogg-dist -am
```

- Any other command runs verbatim in the image at the repository root.
- `check` stops after 90 minutes with exit status 124. A browser that a GUI
  test starts and that keeps the build's output open otherwise holds Maven
  after the tests end.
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
  report but publishes no badge; the `coverage-badge` job does
  ([ci.md](ci.md)).
- On Linux the container runs as the calling user, so files in `dist/` and
  `target/` belong to that user. `container.sh` first runs
  `chmod -R a+rwX` as root on both volumes, so a volume that a root run or an
  older image left root-owned stays writable.
- The service is `linux/amd64`, because packaging runs the x86-64 Linux
  llvm-mingw toolchain; an arm64 host runs it under its engine's emulation.

## Screenshots

- `tools/screenshots.sh` writes the light and dark screenshots and the user
  guide's images under Xvfb from generated mock logs (Linux).
- `tools/screenshots.sh installer [<run-id>]` runs separately: it needs `gh`
  and network, and copies the user guide's Windows setup pages from the
  `installer-screenshots-windows-x86_64` artifact of a CI run, by default the
  latest successful one on `main`.
