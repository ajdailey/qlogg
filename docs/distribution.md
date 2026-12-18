# Distribution

The package repository and the Homebrew tap, which publish a
release after it leaves draft ([releases](ci.md#releases)).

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

The repository's public key is `ajdailey-packages.asc` on the repository
site: the apt sources name it as `Signed-By:
/etc/apt/keyrings/ajdailey-packages.asc` and the yum `.repo` files as their
`gpgkey`. The install commands are in the [README](../README.md#installing).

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
`ajdailey/packages` README describes. Users then download
`ajdailey-packages.asc` to `/etc/apt/keyrings/` again (apt) or import it with
`rpm --import` (dnf).

## Homebrew tap

`ajdailey/homebrew-tap` holds the apps' casks in `Casks/` and formulae in
`Formula/`. The `homebrew-tap` job in `.github/workflows/packages.yml` runs
`.github/scripts/homebrew-tap.sh <tag>` when a `v*` release is published:

| Tag | Writes |
|---|---|
| Final (`v0.2.0`) | `Casks/qlogg.rb` and `Casks/qlogg@beta.rb` |
| `-rc<N>` (`v0.2.0-rc1`) | `Casks/qlogg@beta.rb` |
| Other suffix | Nothing, with a notice |

Each cask:

- installs `QLogg.app` from the release's `.dmg` for the Mac's architecture,
  with the two SHA-256s from the release's `SHA256SUMS`;
- links `QLogg.app/Contents/Resources/bin/qlogg` onto the PATH as `qlogg`
  (`binary`; the script, not the launcher, so the app keeps its bundle
  identity: [qlogg-dist](../qlogg-dist/README.md#launchers));
- conflicts with its sibling;
- zaps `~/Library/Application Support/QLogg`,
  `~/Library/Caches/io.github.ajdailey.qlogg` and AppKit's preferences and
  saved state for `io.github.ajdailey.qlogg`.

`qlogg` follows GitHub's latest release; `qlogg@beta` follows every release
tag, pre-releases included. A cask already at a later version is left as it
is, so publishing an older release never downgrades either. The script clones
the tap, writes only QLogg's two files, commits as Adam Dailey with a one-line
subject (`Update qlogg and qlogg@beta to 0.2.0`) and pushes to `main`; an
unchanged cask pushes nothing, and a push that loses a race with another
app's push rebases and retries.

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
