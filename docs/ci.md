# Continuous integration

`.github/workflows/ci.yml` runs on every push to `main`, every pull request,
every pushed `v*` tag and on demand, with Temurin 21.0.13.1+2 (21.0.12.1+1 on
`windows-11-arm`).

- A newer run on the same ref cancels the running one; `coverage-badge` and
  `continuous` run one at a time, and a newer run waits for the running one.
- Actions are pinned by commit SHA, and every checkout sets
  `persist-credentials: false`.
- Linux jobs install Xvfb, GTK 3 and the X11 utilities from the Ubuntu
  archive when the runner image lacks them.
- No job calls the Adoptium API. Before each `setup-java` step,
  `.github/scripts/fetch-jdk.sh <target>` downloads the target's Temurin
  archive from the `adoptium/temurin21-binaries` GitHub release named by the
  `jdk.*` pins in `qlogg-dist/src/build/dist.xml` and fails the job unless
  its SHA-256 matches the pin; `setup-java` installs that file
  (`distribution: jdkfile`) under the version in the release tag.
- Every `setup-java` step, here and in `dependency-check.yml`, is followed by
  `.github/scripts/check-jdk.sh` (`check-jdk.ps1` on Windows): the job fails
  with "setup-java ended without installing Java 21; rerun the job" unless
  `JAVA_HOME` is the step's `path` output and `java -version` reports 21.
  `setup-java` can end in success without installing a JDK, and the job would
  otherwise fail later with an unrelated error.

```text
test x6 ------------+----------------------> coverage-badge   push to main; needs test
                    |
package -> bundle x6 +--> release             v* tag; needs test, bundle
                    |
test-gtk4 ----------+--> continuous           push to main; needs test, test-gtk4, bundle
```

| Job | Runners | Does |
|---|---|---|
| `test` | `ubuntu-24.04`, `ubuntu-24.04-arm`, `windows-2025`, `windows-11-arm`, `macos-15-intel`, `macos-15` | `./mvnw -B verify` on each target natively, SWT tests included (Linux under `xvfb-run` at 1280x1024); `linux-x86_64` adds `-Pcoverage` and uploads the report as `coverage-report` |
| `test-gtk4` | `ubuntu-24.04` | `verify` of `qlogg-ui-swt`, `qlogg-launcher`, `qlogg-dist` and the modules they need, with `SWT_GTK4=1`; a test that hits a known GTK 4 defect skips itself |
| `coverage-badge` | `ubuntu-24.04` | Pushes to `main` only, after every `test` job passes: `publish-badge.sh` commits `coverage.svg` to the `badges` branch |
| `package` | `ubuntu-24.04` | Builds unsigned with `-Pall-targets,sbom -Drevision=<version>` and uploads the `SHA256SUMS` of its 15 files as `qlogg-unsigned-sha256`; a push to `main` or a `v*` tag then rebuilds signed ([Signing](#signing)). `sbom-components.sh` adds the generic components to the SBOM and checks it. Uploads the 15 files and the SBOM as `qlogg-archives` |
| `bundle` | the six `test` runners | Runs the target's bundle, the universal zip, and its setups, disk image or packages; checks the launchers, signatures, notarization and install, upgrade and uninstall ([qlogg-dist testing](../qlogg-dist/TESTING.md#ci-bundle-check)), and the container scripts |
| `release` | `ubuntu-24.04` | `v*` tags only, after every `test` and `bundle` job passes: checks the tag, runs `check-reproducible.sh`, checks the rebuild against `qlogg-unsigned-sha256`, writes `SHA256SUMS` over the 15 signed files, checks the SBOM and creates a draft GitHub Release ([Releases](#releases)) |
| `continuous` | `ubuntu-24.04` | Pushes to `main` only, after every `test`, `test-gtk4` and `bundle` job passes: checks the SBOM, then `publish-continuous.sh` replaces the `continuous` pre-release with the `package` job's files, the SBOM and `SHA256SUMS`, and moves the `continuous` tag to the commit |
| `analyze` (`codeql.yml`) | `ubuntu-24.04`, one job per language | CodeQL code scanning of `java-kotlin` and `actions` ([Code scanning](#code-scanning)) |

- `test`: Linux installs `libwebkit2gtk-4.1-0` for the user guide's
  `Browser` tests.
- `test` and `bundle` on `windows-11-arm` run
  `.github/scripts/clear-privacy-screen.ps1` first. The runner image opens
  Windows' first-run privacy screen over the desktop at logon, and a covered
  window can print an earlier frame. The script sets the
  `DisablePrivacyExperience` policy, stops the `wwahost.exe` that draws the
  screen and presses Esc on the Start menu that opens next; it fails when
  either stays up. `windows-2025` shows no such screen.
- Both jobs on `windows-11-arm` then run
  `.github/scripts/block-wsl-popup.ps1`. The runner's provisioning agent
  (`provjobd.exe`) starts `wsl.exe` every 30 seconds, and about every third
  start opens a Windows Terminal window that takes the foreground from the
  test windows and covers them for up to a minute. The script:
  - sets an Image File Execution Options `Debugger` for `wsl.exe`, so Windows
    starts a windowless program that exits with 1 in its place, and the agent
    opens no terminal for the rest of the job;
  - ends a `wsl.exe` or Windows Terminal already running;
  - hides the agent's console and the image's "System Properties" dialog, which
    come to the front when a test window closes;
  - fails when `wsl.exe` still runs or one of those windows stays up.
- `coverage-badge`: `coverage.svg` holds the line coverage of
  `coverage-report` rounded down to one decimal and is the only file on
  `badges`; the job creates the branch as an orphan when missing, and skips a
  commit older than the one the branch measured unless it is the `main` head.
- `package`: the 15 files are seven archives, two disk images, two setups and
  four packages. Both artifacts are kept 90 days for a tag, 14 otherwise.
- `bundle`: each launch must open the main window with no
  `Unhandled failure`, `UI task failed` or native-access warning and take a
  handoff.
- `bundle` runs `check-container-args.ps1` on the Windows runners and
  `linux-x86_64`: under `QLOGG_CONTAINER_DRYRUN=1`, `container.bat` or
  `container.sh` must print the `docker compose run` line with commas, `=`,
  quoted spaces, `%`, `!` and `^` unchanged, and an `--out` directory with a
  space. On Windows, `container.bat` must pause before exit only when
  double-clicked.
- `release` fails unless the tag is `v` plus `<revision>` without
  `-SNAPSHOT`, optionally followed by `-rc<N>`.

Caches:

- The `package` and `release` jobs cache the JDK archives, llvm-mingw,
  `rcodesign`, `nfpm` and NSIS under `~/.cache/qlogg-build`, keyed on
  `qlogg-dist/src/build/dist.xml`. `test linux-x86_64` and `test-gtk4`, which
  build the linux-x86_64 bundle, only restore it, taking the newest entry on
  a key miss.
- The Maven cache (`~/.m2/repository` and `~/.m2/wrapper`) has one entry per
  OS and architecture, keyed on every `pom.xml` and
  `maven-wrapper.properties`; a key miss restores the newest entry for the OS
  and architecture.
- Only the `test` jobs save the Maven cache, and `test linux-x86_64` also
  resolves the CycloneDX plugin for `package`. Every other job only restores
  it: a job that skips `verify` or builds part of the reactor would save a
  cache lacking plugins, and every later job would fetch them from Maven
  Central.

## Signing

A push to `main` or a `v*` tag signs every Windows executable with
Authenticode through Azure Artifact Signing, and each `QLogg.app` and disk
image with an Apple Developer ID certificate ([macOS signing](#macos-signing));
pull requests, other branches and manual runs stay unsigned, with the macOS
bundles ad-hoc signed. The `package` job's `environment` expression names
`signing` only on those refs and no environment on any other run, so no other
run can obtain the Azure token or the Apple secrets.

`.github/scripts/sign.sh login` fetches jsign 7.6 and logs in; `sign.sh
<file>` signs a file in place. The jar is cached in `~/.cache/jsign` under the
key `sign.sh cache-key` prints, and on a miss is downloaded from Maven Central,
or from jsign's GitHub release when Central fails (HTTP 429). Both sources
serve the same bytes; `sign.sh` checks the pinned SHA-256 on every use, cache
hit included.

`-Dqlogg.sign=<command>` turns signing on in `qlogg-dist/src/build/dist.xml`:

```text
package job on main or v*
 1. unsigned build ------------------------> qlogg-unsigned-sha256
 2. sign.sh login
 3. macsign.sh setup
 4. clean build with -Dqlogg.sign=sign.sh -Dqlogg.macsign=macsign.sh
      each Windows target: llvm-mingw -> PeTimestamp -> sign qlogg.exe
      Windows portable zips                     take the signed qlogg.exe
      makensis, each Windows target:
        !uninstfinalize -> sign the uninstaller  stored in the setup
        !finalize       -> sign <target>-setup.exe
      each macOS target: ad-hoc sign QLogg.app
      macsign.sh with both QLogg.app             sign, notarize at once, staple
      each macOS target: zip, DmgImage           take the stapled QLogg.app
      macsign.sh with both disk images           sign, notarize at once, staple
 5. remove the Apple signing files (always)
 6. files other than the Windows and macOS archives match step 1
 7. dist/ ---------------------------------> qlogg-archives
```

`qlogg.cmd` cannot carry an Authenticode signature. The runtime's `java.exe`,
`javaw.exe` and DLLs keep Temurin's signatures (Eclipse Foundation, and
Microsoft on the Visual C++ runtime DLLs): jlink copies them byte for byte
from the jmods, and QLogg does not sign them again. `check-signatures.ps1`
lists their signature status in the `bundle` job log.

Every signature carries an RFC 3161 timestamp from
`http://timestamp.acs.microsoft.com`, which keeps a signature valid after its
short-lived Artifact Signing certificate expires.

The login uses no stored secret:

```text
package job (environment signing, id-token: write)
  |  ACTIONS_ID_TOKEN_REQUEST_URL, audience api://AzureADTokenExchange
  v
GitHub OIDC token, sub repo:ajdailey@31244497/qlogg@1442174811:environment:signing
  |  client_credentials grant, the OIDC token as client_assertion
  v
Entra ID (AZURE_TENANT_ID): app ci-signing, federated credential qlogg-signing
  |  access token, scope https://codesigning.azure.net/.default
  v
jsign --storetype TRUSTEDSIGNING -> SIGNING_ENDPOINT
  |  account SIGNING_ACCOUNT, certificate profile SIGNING_PROFILE
  v
signed file, timestamped by timestamp.acs.microsoft.com
```

`.github/workflows/sign-check.yml`, run by hand from `main`, signs `qlogg.exe`
from the `continuous` Windows x86_64 zip with `sign.sh` and checks the
signature on a Windows runner; it publishes nothing.

### macOS signing

`.github/scripts/macsign.sh` signs with the Developer ID Application
certificate (team `66629G7K4U`):

- `macsign.sh setup` writes the certificate, its password and the App Store
  Connect API key from the `signing` environment's secrets into
  `$RUNNER_TEMP/macsign`, which an `always()` step deletes.
- `macsign.sh <path>...` runs `rcodesign sign --for-notarization` on each
  file (hardened runtime, Apple timestamp, and on a `QLogg.app` the bundle's
  entitlements), then `rcodesign notary-submit --max-wait-seconds 3600
  --staple` on every file in parallel, each waiting up to an hour for Apple's
  verdict and stapling the ticket.
- When a poll fails after the submission is created, `macsign.sh` resumes the
  wait on the submission ID with `rcodesign notary-wait`, up to three times,
  then staples.
- A rejection, the hour passing, or a failure with no submission ID fails the
  build.
- The sign output passes through `sed`, so the log names the team ID and not
  the certificate subject.
- `dist.xml` notarizes in two rounds: both `QLogg.app` bundles, then both
  disk images.

Apple took 32 to 55 minutes per submission (measured 2026-12-03); the
`package` job allows 180 minutes.

| Secret | Holds |
|---|---|
| `MACOS_SIGNING_P12` | The certificate and its key as a `.p12`, base64 |
| `MACOS_SIGNING_P12_PASSWORD` | The `.p12` password |
| `MACOS_NOTARY_KEY` | The App Store Connect API key, the `.p8` PEM text |
| `MACOS_NOTARY_KEY_ID` | The API key's ID |
| `MACOS_NOTARY_ISSUER_ID` | The API key's issuer ID |

The certificate is valid to 2027-12-29. Renew it and the Apple Developer
Program membership before expiry, then replace `MACOS_SIGNING_P12` and
`MACOS_SIGNING_P12_PASSWORD`; signatures and tickets already issued stay valid.
The API key does not expire; replace the `MACOS_NOTARY_*` secrets if it is
revoked.

### Rebuild and compare

Signing changes only the Windows and macOS files, so a local or container
`package` with the same `-Drevision` must match the run's
`qlogg-unsigned-sha256`:

```sh
./mvnw -B clean package -Pall-targets -DskipTests "-Drevision=<revision>+<short commit>"
gh run download <run-id> -n qlogg-unsigned-sha256 -D unsigned
(cd dist && sha256sum -c ../unsigned/SHA256SUMS)
```

In the container, prefix the build with `scripts/container.sh`
([building.md](building.md#container-build)). The `release` job runs the same
comparison on its reproducibility rebuild.

### Signing setup

| Piece | Value | Recreate |
|---|---|---|
| Artifact Signing account | `ajdailey-signing`, endpoint `https://eus.codesigning.azure.net/` | Azure portal, Artifact Signing accounts; the endpoint follows the account's region |
| Certificate profile | `public-trust`, Public Trust, subject the validated identity's name, which `check-signatures.ps1` matches | A new Public Trust profile in the account; it needs a validated identity |
| Entra app | `ci-signing`, single tenant | Entra ID, App registrations, New registration; no secret or certificate |
| Federated credential | `qlogg-signing`: issuer `https://token.actions.githubusercontent.com`, subject `repo:ajdailey@31244497/qlogg@1442174811:environment:signing`, audience `api://AzureADTokenExchange` | On the app, Certificates & secrets, Federated credentials, scenario GitHub Actions, entity type Environment `signing`, with the subject in the form below. QCaret has its own, `qcaret-signing` |
| Role | Artifact Signing Certificate Profile Signer, for `ci-signing`, on the account | The account's Access control (IAM), Add role assignment |
| GitHub environment | `signing`: no reviewers, deployment refs branch `main` and tag `v*` | Repository Settings, Environments. Entra matches the subject exactly, so a credential cannot name `v*`; the environment's ref rule limits it instead |
| Environment variables | `AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID`, `SIGNING_ENDPOINT`, `SIGNING_ACCOUNT`, `SIGNING_PROFILE` | Variables, not secrets, on the `signing` environment: the app's client and tenant IDs, the subscription, and the endpoint, account and profile names |

The OIDC subject uses GitHub's immutable owner and repository IDs: the
credential subject is the `sub_claim_prefix` that `gh api
repos/ajdailey/qlogg/actions/oidc/customization/sub` shows, plus
`:environment:signing`. On a mismatch Entra fails the login with "No matching federated identity record found for
presented assertion subject", naming the subject the token carried.

## Releases

The draft Release carries the archives, disk images, installers and packages
the `bundle` jobs ran, `SHA256SUMS` and `qlogg-<version>-sbom.cdx.json`, with
GitHub's generated release notes. A tag with a suffix (`v0.2.0-rc1`) drafts a pre-release, which
never becomes the repository's latest release. Only the `release`,
`continuous` and `coverage-badge` jobs have `contents: write`.

The [`continuous`](https://github.com/ajdailey/qlogg/releases/tag/continuous)
pre-release holds the build of the newest `main` commit whose CI run passed,
never marked Latest; its body names the commit, the run and the date.
`publish-continuous.sh` skips a commit older than the one `continuous` holds
unless it is the `main` head (a force push), so a re-run of an older run never
replaces a newer build.

Every module's version is `${revision}`, set once in the parent POM
(`<revision>0.2.6-SNAPSHOT</revision>`); flatten-maven-plugin writes the
resolved POM into each jar. The `package` job builds with `-Drevision`: the
tag's version for a `v*` tag, otherwise `<revision>+<short commit>` (for
example `0.2.0-SNAPSHOT+60d8d67`), which the archive names,
`Implementation-Version`, `qlogg.exe`'s version text and `-v` carry. A local
build without `-Drevision` uses `<revision>`.

To release:

1. Set `project.build.outputTimestamp` to the release date and commit; the tag
   goes on that commit, whose `<revision>` stays `<version>-SNAPSHOT`. After
   the release, set `<revision>` to the next `-SNAPSHOT` version.
2. Check the bundled Temurin build (`jdk.*` in `qlogg-dist/src/build/dist.xml`)
   against the latest Oracle Critical Patch Update and the OpenJDK advisories;
   move the pins if a fixed build exists. The pins are CI's JDK too, version
   included (`fetch-jdk.sh` reads it from the release tag); set the
   `docker/Dockerfile` base image and the version at the top of this file to
   match.
3. Push an annotated tag. A release candidate adds `-rc<N>` to the tag
   (`v0.2.0-rc1`) on the same `-SNAPSHOT` commit; its archives carry the
   tag's version.

   ```sh
   git tag -a v<version> -m "QLogg <version>" && git push origin v<version>
   ```

4. Review the draft on the repository's Releases page.
5. Replace the generated notes with the hand-written release notes:

   ```sh
   gh release edit v<version> --notes-file <notes>.md
   ```

6. Publish the draft on the Releases page, or with `gh release edit v<version>
   --draft=false`. Publishing starts the [package
   repository](distribution.md#package-repository) and [Homebrew
   tap](distribution.md#homebrew-tap) updates.
7. Copy the user guide's Windows setup pages from the tag's CI run, whose
   footer shows the version, and commit them with the next `-SNAPSHOT`:

   ```sh
   tools/screenshots.sh installer <run-id>
   ```

To fix a bad draft, delete the draft and the tag
(`gh release delete v<version> --cleanup-tag`) and tag again.

The package repository and Homebrew tap workflows and their tokens are
in [distribution.md](distribution.md).

## Code scanning

`.github/workflows/codeql.yml` runs GitHub CodeQL on every push to `main`,
every pull request to `main`, weekly and on manual dispatch. Job `analyze`
runs once per language: `java-kotlin` with `build-mode: none`, which compiles
nothing, and `actions`, which checks the workflows.

- `.github/codeql/codeql-config.yml`, passed to `init` as `config-file`,
  selects the `security-extended` query suite and skips `**/src/test/**` and
  `qlogg-bench/**`, because test and bench code is not shipped.
- Alerts appear on the repository's Security tab under Code scanning, for the
  ref the run analyzed.
- CodeQL runs only in CI, so the container build has no counterpart.
- For the Java dependency graph, CodeQL runs its own Maven plugin from the
  file repository `codeql-depgraph-plugin-repo`. The `analyze` step admits
  that repository through `MAVEN_ARGS`
  (`-Daether.remoteRepositoryFilter.groupId.noInputOutcome.codeql-depgraph-plugin-repo=true`);
  without it the central-only filter in `.mvn/maven.config` fails the plugin,
  and CodeQL guesses dependencies from package names.

## Dependencies

- `package -Psbom org.cyclonedx:cyclonedx-maven-plugin:makeAggregateBom`
  writes the CycloneDX SBOM to `dist/`: the shipped modules and every compile
  and runtime dependency, plus the six SWT fragments `qlogg.jar` carries. It
  leaves out build-only tools and `qlogg-bench`. The `package` job's
  `sbom-components.sh` adds the Temurin, llvm-mingw and NSIS releases and
  checks the result; `release` and `continuous` repeat the check before
  publishing ([qlogg-dist](../qlogg-dist/README.md#release-artifacts)).
  Name the goal by its plugin coordinates: a `cyclonedx:` prefix makes Maven
  look the prefix up on Central.
- `.mvn/maven.config` sets `--strict-checksums` and a resolver filter that
  admits only the `central` repository, so a repository a third-party POM
  declares is never contacted. A settings mirror replaces `central` with its
  own id; a build through one adds
  `-Daether.remoteRepositoryFilter.groupId.noInputOutcome.<mirror-id>=true`.
  It also retries an HTTP 429 or 503 from the repository 8 times, starting 10
  seconds apart: Maven Central rate-limits GitHub runners.
- The `bannedDependencies` enforcer rule fails the build when the SWT host
  artifact `org.eclipse.platform:org.eclipse.swt` reaches a module: its
  OS-activated profiles add the build host's fragment, a second SWT on the
  class path.
- `.github/workflows/dependency-check.yml` scans the dependencies for known
  vulnerabilities weekly and on demand, failing on CVSS 7 or higher. It reads
  the NVD API key from the optional `NVD_API_KEY` repository secret and reviewed false
  positives from `config/dependency-check-suppressions.xml`.
- Dependabot proposes Maven, Actions and build image updates.

