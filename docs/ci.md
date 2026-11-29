# Continuous integration

`.github/workflows/ci.yml` runs on every push to `main`, every pull request and
every pushed `v*` tag, and on manual dispatch, with Temurin 21.0.13.1+2
(21.0.12.1+1 on `windows-11-arm`). Actions are pinned by commit SHA, and every
checkout sets `persist-credentials: false`. Linux jobs install Xvfb, GTK 3 and
the X11 utilities from the Ubuntu archive when the runner image lacks them, and
the Linux `test` jobs install WebKitGTK 4.1 so the user guide's `Browser` tests
run.

```text
test x6 ------------+----------------------> coverage-badge   push to main
                    |
package -> bundle x6 +--> release             v* tag; needs test, bundle
                    |     |
                    |     +--> winget x2      every run; needs bundle, and release on a v* tag
                    |
test-gtk4 ----------+--> continuous           push to main; needs test, test-gtk4, bundle
```

| Job | Runners | Does |
|---|---|---|
| `test` | `ubuntu-24.04`, `ubuntu-24.04-arm`, `windows-2025`, `windows-11-arm`, `macos-15-intel`, `macos-15` | `./mvnw -B verify` on each target natively, SWT tests included (Linux under `xvfb-run`); `linux-x86_64` adds `-Pcoverage` and uploads the report as `coverage-report` |
| `package` | `ubuntu-24.04` | `./mvnw -B package -Pall-targets,sbom -DskipTests org.cyclonedx:cyclonedx-maven-plugin:makeAggregateBom -Drevision=<version>`, unsigned, and uploads the `SHA256SUMS` of its 15 archives, disk images, installers and packages as `qlogg-unsigned-sha256`. A push to `main` or a `v*` tag then rebuilds signed ([Signing](#signing)) and checks that every file outside the Windows and macOS sets kept its hash. Then `sbom-components.sh`; uploads the seven archives, two macOS disk images, two Windows installers, four Linux packages and the SBOM as `qlogg-archives`. Both artifacts are kept 90 days for a tag and 14 otherwise |
| `bundle` | the six `test` runners | Unpacks the target's bundle, checks that a Linux or Windows archive holds `portable.txt` and no `qlogg.conf`, runs `codesign --verify --deep --strict` on a macOS bundle, checks the runtime's `os.arch`, and starts the bundle's launcher until the main window opens, failing when its log holds `Unhandled failure` or `UI task failed`; a second launch must hand that instance a file and exit 0, and the instance must log `Handoff of 1 files taken`. On Windows `check-signatures.ps1` checks the setup and both zips' `qlogg.exe`: Valid, signer `CN=Adam Dailey` and timestamped on a signed run, `NotSigned` otherwise; it then lists the signatures in the runtime's `bin`. It also finds the `javaw.exe` child running `qlogg.jar` and passes only when its image is the bundle's `runtime\bin\javaw.exe` with the target's PE machine type (`ARM64` on `windows-11-arm`) and its `-l` log shows the main window; then starts the universal zip's launcher with setup-java's JDK as `JAVA_HOME`. Each Windows launch repeats through `qlogg.cmd`, which also runs over a probe jar from folders whose names hold a space, `&` and `%` to check the Java it picks, the JVM options and each argument, then passes unquoted `&`, `^`, `!` and `%` names the way Explorer drops them, and escaped ones from a command prompt, and fails if any name changes or a command in one runs. A CJK file name beside a decoy then goes through both launchers, and the job fails if the decoy opens or the launch neither opens the name nor shows its message. Windows runners and `linux-x86_64` then run `check-container-args.ps1`: under `QLOGG_CONTAINER_DRYRUN=1`, `container.bat` or `container.sh` must print the `docker compose run` line with commas, `=`, quoted spaces, `%`, `!` and `^` unchanged, and the `--out` directory with a space; on Windows, `container.bat` run from PowerShell with output redirected, with and without arguments, or through `cmd /c` must exit without pausing, and a double-click run must pause. macOS runners then run `check-dmg.sh`: `hdiutil verify`, a read-only attach, the volume's name `QLogg`, type `hfs`, `fsck_hfs -n`, its entries `QLogg.app`, the `Applications` link to `/Applications` and `.VolumeIcon.icns` with the custom-icon flag on the volume, `QLogg.app` against the zip's copy by type, mode and SHA-256, and the same launch, `codesign` included, against the mounted `QLogg.app`; then `check-notarized.sh`, on a signed run only, checks the Developer ID signature, Gatekeeper's `Notarized Developer ID` verdict (`spctl -a -vv`) and the stapled ticket (`xcrun stapler validate`) of the zip's `QLogg.app` and the disk image, and other runs print the skip reason. Linux runners then install the `.deb` with `apt`, check its files, desktop entry and icons, run the same launch against `/opt/qlogg` through `/usr/bin/qlogg` with the main window's `WM_CLASS` checked against `StartupWMClass`, remove it, and install, verify (`rpm -V`), run `qlogg -v` and remove the `.rpm` in a Fedora 44 container. Windows runners walk the setup's pages and upload each as a PNG (`installer-screenshots-<target>`), check that the finish page starts QLogg through Explorer, then install silently for all users and for the current user, check the Installed apps entry, shortcut and Open With, run the same launch checks against the installed folder, check that each installed `uninstall.exe` is signed or not as the setup is, install over it, uninstall and check removal; then, as a standard local user, an unelevated per-user install and a refused silent `/MACHINE`; then a portable install, an install over it, and three refused folders; then `/NOEXPLORERMENU`, and `register-associations.cmd` from the zip, where Open in QLogg on two selected files must hand both to the running QLogg |
| `coverage-badge` | `ubuntu-24.04` | Pushes to `main` only, after every `test` job passes: `publish-badge.sh` runs `scripts/coverage-badge.py` over `coverage-report`'s `jacoco.xml` and commits `coverage.svg`, the line coverage rounded down to one decimal, as the only file on the `badges` branch, creating it as an orphan when missing; it skips a commit older than the one the branch measured unless it is the `main` head |
| `test-gtk4` | `ubuntu-24.04` | The SWT modules' and `qlogg-dist`'s tests with `SWT_GTK4=1`; a test that hits a known GTK 4 failure skips itself |
| `release` | `ubuntu-24.04` | `v*` tags only, after every `test` and `bundle` job passes: fails unless the tag is `v` plus `<revision>` without `-SNAPSHOT`, optionally followed by `-rc<N>`, runs `check-reproducible.sh` with the tag's `-Drevision`, checks the rebuild against `qlogg-unsigned-sha256`, writes `SHA256SUMS` over the `package` job's 15 signed archives, disk images, installers and packages, and creates a draft GitHub Release, marked pre-release when the tag has a suffix (`v0.2.0-rc1`) |
| `winget` | `windows-2025`, `windows-11-arm` | Calls `winget.yml` with the run's `qlogg-archives`: writes the WinGet manifests, runs `winget validate`, and, when the run signed the setups (push to `main` or a `v*` tag), installs, starts and uninstalls from them in both scopes ([WinGet](#winget)) |
| `continuous` | `ubuntu-24.04` | Pushes to `main` only, after every `test`, `test-gtk4` and `bundle` job passes: writes `SHA256SUMS` over the `package` job's archives and runs `publish-continuous.sh`, which replaces the `continuous` pre-release with them, the SBOM and `SHA256SUMS` and moves the `continuous` tag to the commit |
| `analyze` (`codeql.yml`) | `ubuntu-24.04`, one job per language | CodeQL code scanning of `java-kotlin` and `actions` ([Code scanning](#code-scanning)) |

CI keeps the JDK archives, `rcodesign`, `nfpm` and NSIS in
`~/.cache/qlogg-build`, cached by the `package` and `release` jobs and keyed
on `qlogg-dist/src/build/dist.xml`. The Maven cache (`~/.m2/repository` and
`~/.m2/wrapper`, no JDK) has one entry per OS and architecture, keyed on every
`pom.xml` and `maven-wrapper.properties`; a key miss restores the newest entry
with the same OS and architecture, so a pom change downloads only what changed.
Only the full `test` jobs save it, and `test linux-x86_64` also resolves the
CycloneDX plugin for `package`. `package`, `release` and `test-gtk4` only
restore it: a cache saved by a job that skips `verify` or builds part of the
reactor would lack plugins and send every later job to Maven Central for them.
Maven logs each download, so a job log shows what came from Central.

## Signing

A push to `main` or a `v*` tag signs every Windows executable with
Authenticode through Azure Artifact Signing, and each `QLogg.app` and disk
image with an Apple Developer ID certificate ([macOS signing](#macos-signing));
pull requests, other branches and manual runs stay unsigned, with the macOS
bundles ad-hoc signed. The `package` job's `environment` key is an
expression that names `signing` only on those refs and is empty, meaning no
environment, on every other run, so no other run can obtain the Azure token
or the Apple secrets.
`.github/scripts/sign.sh login` fetches jsign 7.6, checks its SHA-256 and logs
in; `sign.sh <file>` signs a file in place. The jar comes from
`~/.cache/jsign`, restored by `actions/cache` under the key `sign.sh
cache-key` prints (`jsign-<version>-<sha256>`), and is downloaded only on a
miss: from Maven Central, or from jsign's GitHub release (`ebourg/jsign`) when
Central fails, as it does with HTTP 429. Both sources serve the same bytes
(verified for 7.6), so `sign.sh` pins one SHA-256 and checks it on every use,
cache hit included.
`-Dqlogg.sign=<command>` turns signing on in `qlogg-dist/src/build/dist.xml`:

```text
package job on main or v*
 1. unsigned build ------------------------> qlogg-unsigned-sha256
 2. sign.sh login
 3. macsign.sh setup
 4. clean build with -Dqlogg.sign=sign.sh -Dqlogg.macsign=macsign.sh
      launch4j -> PeTimestamp -> sign qlogg.exe
      universal zip, Windows portable zips      take the signed qlogg.exe
      makensis, each Windows target:
        !uninstfinalize -> sign the uninstaller  stored in the setup
        !finalize       -> sign <target>-setup.exe
      each macOS target:
        ad-hoc sign -> macsign.sh QLogg.app      sign, notarize, staple
        macOS zip, DmgImage                      take the stapled QLogg.app
        macsign.sh <target>.dmg                  sign, notarize, staple
 5. remove the Apple signing files (always)
 6. files outside the Windows and macOS sets match step 1
 7. dist/ ---------------------------------> qlogg-archives
```

`qlogg.cmd` cannot carry an Authenticode signature. The runtime's `java.exe`,
`javaw.exe` and DLLs keep Temurin's signatures (Eclipse Foundation, and
Microsoft on the Visual C++ runtime DLLs): jlink copies them byte for byte
from the jmods, and QLogg does not sign them again. `check-signatures.ps1`
lists their signature status in the `bundle` job log.

Every signature carries an RFC 3161 timestamp from
`http://timestamp.acs.microsoft.com`. Artifact Signing certificates are
short-lived (the certificate of the first signed `qlogg.exe` was valid three
days); the timestamp keeps a signature valid after its certificate expires.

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
certificate of team `66629G7K4U`.
`macsign.sh setup` writes the certificate, its password and the App Store
Connect API key from the `signing` environment's secrets into
`$RUNNER_TEMP/macsign`, which an `always()` step deletes. `macsign.sh <path>`
runs `rcodesign sign --for-notarization` (hardened runtime, Apple timestamp,
and on a `QLogg.app` the bundle's entitlements), then `rcodesign notary-submit
--staple`, which uploads the file to Apple's notary service, waits for the
verdict and staples the ticket; a rejection fails the build. A run makes four
submissions: each `QLogg.app`, then each disk image.

| Secret | Holds |
|---|---|
| `MACOS_SIGNING_P12` | The certificate and its key as a `.p12`, base64 |
| `MACOS_SIGNING_P12_PASSWORD` | The `.p12` password |
| `MACOS_NOTARY_KEY` | The App Store Connect API key, the `.p8` PEM text |
| `MACOS_NOTARY_KEY_ID` | The API key's ID |
| `MACOS_NOTARY_ISSUER_ID` | The API key's issuer ID |

The certificate is valid to 2027-12-29 and lasts about a year. Renew it, and
the Apple Developer Program membership, every year before expiry, then
replace `MACOS_SIGNING_P12` and `MACOS_SIGNING_P12_PASSWORD`. Signatures and
tickets issued while the certificate was valid stay valid after it expires.
The API key does not expire; replace the `MACOS_NOTARY_*` secrets if it is
revoked.

### Rebuild and compare

Signing changes only `qlogg.exe`, the uninstallers, the setups and the macOS
zips and disk images, so the unsigned output of a commit is reproducible
anywhere. A local or container `package` with the same `-Drevision` must
match `qlogg-unsigned-sha256`:

```sh
./mvnw -B clean package -Pall-targets -DskipTests "-Drevision=<revision>+<short commit>"
gh run download <run-id> -n qlogg-unsigned-sha256 -D unsigned
(cd dist && sha256sum -c ../unsigned/SHA256SUMS)
```

The container build takes the same Maven arguments. The `release` job runs
the same comparison on its reproducibility rebuild.

### Signing setup

| Piece | Value | Recreate |
|---|---|---|
| Artifact Signing account | `ajdailey-signing`, endpoint `https://eus.codesigning.azure.net/` | Azure portal, Artifact Signing accounts; the endpoint follows the account's region |
| Certificate profile | `public-trust`, Public Trust, subject `CN=Adam Dailey` | A new Public Trust profile in the account; it needs a validated identity |
| Entra app | `ci-signing`, single tenant | Entra ID, App registrations, New registration; no secret or certificate |
| Federated credential | `qlogg-signing`: issuer `https://token.actions.githubusercontent.com`, subject `repo:ajdailey@31244497/qlogg@1442174811:environment:signing`, audience `api://AzureADTokenExchange` | On the app, Certificates & secrets, Federated credentials, scenario GitHub Actions, entity type Environment `signing`, with the subject in the form below. QCaret has its own, `qcaret-signing` |
| Role | Artifact Signing Certificate Profile Signer, for `ci-signing`, on the account | The account's Access control (IAM), Add role assignment |
| GitHub environment | `signing`: no reviewers, deployment refs branch `main` and tag `v*` | Repository Settings, Environments. Entra matches the subject exactly, so a credential cannot name `v*`; the environment's ref rule limits it instead |
| Environment variables | `AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID`, `SIGNING_ENDPOINT`, `SIGNING_ACCOUNT`, `SIGNING_PROFILE` | Variables, not secrets, on the `signing` environment: the app's client and tenant IDs, the subscription, and the endpoint, account and profile names |

The repository's OIDC subject uses GitHub's immutable owner and repository
IDs: `gh api repos/ajdailey/qlogg/actions/oidc/customization/sub` shows
`use_immutable_subject: true` and the `sub_claim_prefix`; the credential
subject is that prefix plus `:environment:signing`. On a mismatch Entra
refuses the login with "No matching federated identity record found for
presented assertion subject", naming the subject the token carried.

## Releases

The draft Release carries the archives, installers and packages the `bundle`
jobs ran, `SHA256SUMS` and `qlogg-<version>-sbom.cdx.json`, with GitHub's generated
release notes. A tag with a suffix (`v0.2.0-rc1`) drafts a pre-release, which
never becomes the repository's latest release. Only the `release`,
`continuous` and `coverage-badge` jobs have `contents: write`.

The [`continuous`](https://github.com/ajdailey/qlogg/releases/tag/continuous)
pre-release holds the build of the newest `main` commit whose CI run passed,
never marked Latest; its body names the commit, the run and the date.
Publishes run one at a time, and `publish-continuous.sh` skips a commit older
than the one `continuous` holds unless it is the `main` head (a force push), so
a re-run of an older run never replaces a newer build.

Every module's version is `${revision}`, set once in the parent POM
(`<revision>0.2.0-SNAPSHOT</revision>`); flatten-maven-plugin writes the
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
   move the pins if a fixed build exists.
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
   --draft=false`. Publishing starts the [package repository](#package-repository)
   and [Homebrew tap](#homebrew-tap) updates and, for a final tag, the
   [WinGet](#winget) pull request.

To fix a bad draft, delete the draft and the tag
(`gh release delete v<version> --cleanup-tag`) and tag again.

## Package repository

`ajdailey/packages` serves the signed apt and yum repository on GitHub Pages
for the apps listed in its `apps.txt`; its README covers the layout, the workflow, pruning and
the install checks. `.github/workflows/packages.yml` runs when a `v*` release
is published and sends `repository_dispatch` to `ajdailey/packages`:

| Field | Value |
|---|---|
| `event_type` | `publish-packages` |
| `client_payload.app` | `ajdailey/qlogg` |
| `client_payload.tag` | The release tag |
| `client_payload.channel` | `testing` for a `-rc<N>` tag, `stable` for a tag without a suffix; other suffixes send nothing |

Its job `dispatch`, step `Dispatch publish-packages`, reads the token from the
`PACKAGES_DISPATCH_TOKEN` repository secret and ends with a notice, passing,
when the secret is missing. The `continuous` pre-release never reaches it:
`publish-continuous.sh` publishes with `GITHUB_TOKEN`, which starts no
workflow, and the job runs only for `v*` tags. A release published before the
secret existed, or a run that failed, is sent again from `ajdailey/packages`:

```sh
gh workflow run publish.yml --repo ajdailey/packages -f app=ajdailey/qlogg -f tag=v<version> -f channel=<testing|stable>
```

`-f operation=clear` instead removes every QLogg package from the channel.

### Dispatch token

`PACKAGES_DISPATCH_TOKEN` is a fine-grained personal access token of
`ajdailey`, repository access `ajdailey/packages` only, with Contents and
Actions read and write. To recreate it: GitHub Settings, Developer settings,
Fine-grained tokens, Generate new token with those permissions and no expiry;
then `gh secret set PACKAGES_DISPATCH_TOKEN --repo ajdailey/qlogg`, and the
same in `ajdailey/qcaret`, which uses the same token. Replace it only if it
leaks. A revoked token fails the step with HTTP 401.

### Signing key

The repository's GPG key is RSA 4096, fingerprint
`CDFE1E1FA4D163623C3FDEAEF9EF0192786877D9`, expiring 2036-11-26. After expiry
apt and dnf refuse the repository's indexes. Before then, extend the
key or create a new one and replace the public key and the secret, as the
`ajdailey/packages` README describes; a new key means every user downloads the
repository file again.

## Homebrew tap

`ajdailey/homebrew-tap` holds the apps' casks in `Casks/` and formulae in
`Formula/`. The `homebrew-tap` job in `.github/workflows/packages.yml` runs
`.github/scripts/homebrew-tap.sh <tag>` when a `v*` release is published:

| Tag | Writes |
|---|---|
| Final (`v0.2.0`) | `Casks/qlogg.rb` and `Casks/qlogg@beta.rb` |
| `-rc<N>` (`v0.2.0-rc1`) | `Casks/qlogg@beta.rb` |
| Other suffix | Nothing, with a notice |

Each cask installs `QLogg.app` from the release's `.dmg` for the Mac's
architecture, takes the two SHA-256s from the release's `SHA256SUMS`, links a
shim that runs `QLogg.app/Contents/MacOS/QLogg` onto the PATH as `qlogg`,
conflicts with its sibling, and zaps `~/Library/Application Support/QLogg`,
`~/Library/Caches/io.github.ajdailey.qlogg` and AppKit's preferences and saved
state for `io.github.ajdailey.qlogg`. The cask writes the shim, a `sh` script
that `exec`s the launcher, because a launcher started through a symlink has no
bundle identity and keeps its preferences in a separate `qlogg` domain.
`qlogg` follows GitHub's latest release;
`qlogg@beta` follows every release tag, pre-releases included. A cask already
at a later version is left as it is, so publishing an older release never
downgrades either. The script clones the tap, writes only QLogg's two files,
commits as Adam Dailey with a one-line subject (`Update qlogg and qlogg@beta to
0.2.0`) and pushes to `main`; an unchanged cask pushes nothing, and a push that
loses a race with another app's push rebases and retries.

Step `Push the casks` reads the `HOMEBREW_TAP_TOKEN` repository secret and ends
with a notice, passing, when it is missing. A release published before the
secret existed, or a failed run, is pushed again by re-running the
`homebrew-tap` job.

To render without pushing, from the repository root:

```sh
.github/scripts/homebrew-tap.sh --dry-run v<version>
```

`--dry-run` clones the tap anonymously and prints the diff; `--sums <file>`
reads the hashes from a local `SHA256SUMS` in place of the release's.

### Tap token

`HOMEBREW_TAP_TOKEN` is the fine-grained personal access token
`homebrew-tap-publish` of `ajdailey`, repository access
`ajdailey/homebrew-tap` only, with Contents read and write; `ajdailey/qcaret`
and `ajdailey/qconvoy` hold the same token. To replace it: Generate new token
with those permissions and no expiry, then `gh secret set HOMEBREW_TAP_TOKEN
--repo ajdailey/qlogg` and the same in the other two repositories.

## WinGet

`.github/workflows/winget.yml` writes the WinGet manifests of package
`AdamDailey.QLogg` for a release's two Windows setups, validates them, and
installs from them; a final release also opens the pull request that adds them
to `microsoft/winget-pkgs`. Release candidates are tested and never submitted;
`winget install AdamDailey.QLogg` works once that pull request merges.

| Started by | Setups from | winget installs from | Pull request |
|---|---|---|---|
| `ci.yml` job `winget`, every run | The run's `qlogg-archives` | An HTTP server on the runner (`winget-local-url.ps1`), signed runs only | Never |
| A published `v*` release | The release, checked against its `SHA256SUMS` | The release's asset URLs | Final tags |
| Manual run, input `tag` (default `continuous`) | The release, checked against its `SHA256SUMS` | The release's asset URLs | Final tags, with input `submit`; `dry_run` submits nothing |

A `v*` tag's CI run waits for the draft release, and its manifests name the
asset URLs that release gets when published. A draft's assets download only
with a token, and winget sends none, so that run serves the same setup files
over HTTP and installs from a copy of the manifests whose `InstallerUrl`
points there. The URL names the address of the runner's default route; the
script exempts winget from loopback isolation (`CheckNetIsolation
LoopbackExempt`) and sets its `network.downloader` to `wininet`. With the
default downloader, or from `127.0.0.1` or `localhost`, the download fails
with `0x80072EFD` (measured on `windows-2025`). Other CI runs name the
`continuous` release.

`.github/scripts/winget-manifests.sh <setup dir> <tag> <out dir>` writes
schema 1.28.0 manifests in the `winget-pkgs` layout: `AdamDailey.QLogg.yaml`,
`AdamDailey.QLogg.installer.yaml` and `AdamDailey.QLogg.locale.en-US.yaml`,
with the version the setup file names. The installer manifest has four
`nullsoft` installers:

| Architecture | Scope | Switches | `ProductCode` | Installed apps name |
|---|---|---|---|---|
| `x64`, `arm64` | `user` | `/S /USER` | `QLogg.User` | QLogg (current user) |
| `x64`, `arm64` | `machine` | `/S /MACHINE` | `QLogg` | QLogg |

`ProductCode` and `AppsAndFeaturesEntries` name the setup's Installed apps
keys, so winget finds an install made by setup or by winget. Machine scope
carries `ElevationRequirement: elevationRequired`: silent `/MACHINE` from an
unelevated caller exits 5 instead of asking for elevation. The locale manifest
names Adam Dailey as publisher and Apache-2.0 as license;
`AppsAndFeaturesEntries` carry Publisher `QLogg`, the value setup writes.

Job `test` runs on `windows-2025` and `windows-11-arm`:

1. `Manifests`: `winget-manifests.sh`; the x64 job uploads them as
   `winget-manifests`.
2. `winget`: `winget-setup.ps1` installs WinGet 1.29.380, SHA-256 checked,
   when the image has none or one older than 1.28, and enables
   `LocalManifestFiles`.
3. `Validate`: `winget validate --manifest`.
4. `Install, run and uninstall`: `winget-install-test.ps1` once per scope,
   user then machine: `winget install --manifest` for the runner's
   architecture, checks the folder and the Installed apps key, name and
   version, starts `qlogg.exe` until its log shows the main window, then
   `winget uninstall --manifest` and checks that the folder and key are gone.
   A winget command that runs past 300 s fails the step and lists the
   processes started after it.

The install test runs only on signed setups: a `ci.yml` run passes input
`signed` true on a push to `main` or a `v*` tag, the rule `EXPECT_SIGNED`
follows, and `winget.yml`'s own release and manual runs take release assets,
which signed builds produce. Any other run (pull requests, other branches,
manual `ci.yml` runs) validates only and skips the install with a notice
(step `Unsigned setups`). On `windows-2025`, winget installing an unsigned
setup stops after `Starting package install...` and never exits; the cause is
not found. The same unsigned setup installed on `windows-11-arm`, and signed
setups install on both runners.

Job `submit` runs on `windows-2025` and submits the manifests the `test`
job's `Manifests` step wrote, from the `winget-manifests` artifact:

1. `wingetcreate`: `wingetcreate-setup.ps1` downloads `wingetcreate.exe`
   1.28.1.0 from the `microsoft/winget-create` release, checks its SHA-256,
   and writes its settings: telemetry off, no browser after a pull request,
   target `microsoft/winget-pkgs`. 1.28.1.0 is the first release on manifest
   schema 1.28.0.
2. `Open the winget-pkgs pull request`: `winget-submit.ps1` ends with a
   notice, passing, when the `WINGET_PAT` secret is missing, when the tag is
   not final (`v` and digits and dots only), when `winget-pkgs` holds the
   version, or when an open pull request's title names the package and
   version. Otherwise it runs `wingetcreate submit --prtitle <title> --no-open
   --token <WINGET_PAT>`, which forks `winget-pkgs` to the token user's
   account when needed and opens the pull request. The title is `New package:
   AdamDailey.QLogg version <version>` for the first version and `New
   version:` after. The token reaches `wingetcreate` from the step's
   environment, so the step log holds only the masked secret.

A manual run with `dry_run` runs both steps, reports every check, and prints
the `wingetcreate submit` command instead of running it. A release published
before the secret existed, or a failed run, is submitted again with:

```sh
gh workflow run winget.yml -f tag=v<version> -f submit=true
```

### WinGet token

`WINGET_PAT` is a personal access token (classic) of `ajdailey` with the
`public_repo` scope. GitHub lists contributing to a public repository the user
is not a member of, such as `microsoft/winget-pkgs`, among the fine-grained
token's limitations ("Managing your personal access tokens"), and
`wingetcreate`'s `doc/token.md` asks for a classic token with `public_repo`
and states that fine-grained tokens are not supported. `public_repo` grants write access to every public repository of
the account; the token has no expiry, so revoke and replace it if it leaks.

1. Optional: fork `microsoft/winget-pkgs` to `ajdailey/winget-pkgs`
   (`gh repo fork microsoft/winget-pkgs --clone=false --default-branch-only`);
   the first submission creates the fork otherwise.
2. GitHub Settings, Developer settings, Personal access tokens, Tokens
   (classic), Generate new token (classic): note `winget-pkgs submit`, scope
   `public_repo` only, no expiry.
3. `gh secret set WINGET_PAT --repo ajdailey/qlogg`, and the same in
   `ajdailey/qcaret`, which uses the same token.
4. On the first pull request, sign the Microsoft Contributor License Agreement
   when its bot asks.

A revoked token fails the `Open the winget-pkgs pull request` step:
`wingetcreate` prints "Token was invalid" (wording from its 1.28.1.0
resources, not observed). To rotate, use Regenerate token on the token's page,
which keeps the scope, and set the secret again in each repository.

## Code scanning

`.github/workflows/codeql.yml` runs GitHub CodeQL on every push to `main`,
every pull request to `main`, weekly and on manual dispatch. Job `analyze`
runs once per language: `java-kotlin` with `build-mode: none`, which compiles
nothing, and `actions`, which checks the workflows.
`.github/codeql/codeql-config.yml`, passed to `init` as `config-file`, selects
the `security-extended` query suite and skips `**/src/test/**` and
`qlogg-bench/**`, because test and bench code is not shipped. Alerts appear on
the repository's Security tab under Code scanning, for the ref the run
analyzed. CodeQL runs only in CI, so the container build has no counterpart.

For the Java dependency graph, CodeQL runs its own Maven plugin from the file
repository `codeql-depgraph-plugin-repo`. The `analyze` step admits that
repository through `MAVEN_ARGS`
(`-Daether.remoteRepositoryFilter.groupId.noInputOutcome.codeql-depgraph-plugin-repo=true`);
without it the central-only filter in `.mvn/maven.config` fails the plugin, and
CodeQL guesses dependencies from package names.

## Dependencies

- `package -Psbom org.cyclonedx:cyclonedx-maven-plugin:makeAggregateBom` writes the CycloneDX SBOM to
  `dist/`: the shipped modules and every compile and runtime dependency, plus
  the six SWT fragments `qlogg.jar` carries. It leaves out build-only tools
  and `qlogg-bench`.
  `.github/scripts/sbom-components.sh`, run by the `package` job, adds the
  Temurin releases `dist.xml` downloads and launch4j's header.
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
  the NVD API key from the `NVD_API_KEY` repository secret and reviewed false
  positives from `config/dependency-check-suppressions.xml`.
- Dependabot proposes Maven, Actions and build image updates.

