#!/usr/bin/env bash
# Writes this app's casks in ajdailey/homebrew-tap for the release <tag> and pushes them.
# A final tag (v0.2.0) writes Casks/<app>.rb and Casks/<app>@beta.rb, an -rc<N> tag
# (v0.2.0-rc1) only Casks/<app>@beta.rb; a cask already at a later version is left as it is.
# The two disk image hashes come from the release's SHA256SUMS, or from --sums <file>.
# Writes only this app's files and pushes nothing when they are unchanged. Publishing needs
# HOMEBREW_TAP_TOKEN (contents: write on the tap); --dry-run clones the tap anonymously and
# prints the diff instead. HOMEBREW_TAP_URL replaces the tap's clone URL (a local test).
set -euo pipefail

# Per app.
app=qlogg
name=QLogg
desc="Cross-platform desktop viewer and analyzer for large and growing log files"
bundle_id=io.github.ajdailey.qlogg
settings_dir=QLogg

repo="${GITHUB_REPOSITORY:-ajdailey/$app}"
tap=ajdailey/homebrew-tap
tap_url="${HOMEBREW_TAP_URL:-https://github.com/$tap.git}"

usage() {
  echo "usage: $0 [--dry-run] [--sums <SHA256SUMS>] <tag>" >&2
  exit 2
}

dry_run=false
sums=""
while [ $# -gt 1 ]; do
  case "$1" in
    --dry-run) dry_run=true ;;
    --sums) sums="$2"; shift ;;
    *) usage ;;
  esac
  shift
done
[ $# -eq 1 ] || usage
tag="$1"

if [[ ! "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+(-rc[0-9]+)?$ ]]; then
  echo "::notice::$tag is neither a final nor an -rc<N> tag; no cask written"
  exit 0
fi
version="${tag#v}"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
if [ -z "$sums" ]; then
  sums="$work/SHA256SUMS"
  curl -fsSL -o "$sums" "https://github.com/$repo/releases/download/$tag/SHA256SUMS"
fi

dmg_sha() {
  local file="$app-$version-macos-$1.dmg" sha
  sha=$(awk -v f="$file" '$2 == f || $2 == "*" f { print $1 }' "$sums")
  if [[ ! "$sha" =~ ^[0-9a-f]{64}$ ]]; then
    echo "::error::SHA256SUMS has no single entry for $file" >&2
    exit 1
  fi
  echo "$sha"
}
sha_arm=$(dmg_sha aarch64)
sha_intel=$(dmg_sha x86_64)

# Sort key of a version: 0.2.0-rc1 -> 000000.000002.000000.000001; a final sorts after its
# release candidates.
version_key() {
  local v="$1" rc=999999
  if [[ "$v" == *-rc* ]]; then
    rc="${v##*-rc}"
    v="${v%-rc*}"
  fi
  IFS=. read -r major minor patch <<<"$v"
  printf '%06d.%06d.%06d.%06d' "$major" "$minor" "$patch" "$rc"
}

# Prints the cask <token>: the final cask, or the beta cask for a <token> ending in @beta.
cask() {
  local token="$1" sibling livecheck
  if [[ "$token" == *@beta ]]; then
    sibling="$app"
    livecheck=$(cat <<'EOF'
  livecheck do
    url :url
    regex(/^v?(\d+(?:\.\d+)+(?:-rc\d+)?)$/i)
    strategy :github_releases do |json, regex|
      json.map do |release|
        next if release["draft"]

        match = release["tag_name"]&.match(regex)
        next if match.blank?

        match[1]
      end
    end
  end
EOF
)
  else
    sibling="$app@beta"
    livecheck=$(cat <<'EOF'
  livecheck do
    url :url
    strategy :github_latest
  end
EOF
)
  fi
  cat <<EOF
cask "$token" do
  arch arm: "aarch64", intel: "x86_64"

  version "$version"
  sha256 arm:   "$sha_arm",
         intel: "$sha_intel"

  url "https://github.com/$repo/releases/download/v#{version}/$app-#{version}-macos-#{arch}.dmg"
  name "$name"
  desc "$desc"
  homepage "https://github.com/$repo"

$livecheck

  conflicts_with cask: "$sibling"
  depends_on :macos

  # Started through a symlink, the launcher has no bundle identity; the shim runs it from the app.
  shim = "#{staged_path}/$app.wrapper.sh"
  app "$name.app"
  binary shim, target: "$app"

  preflight do
    File.write shim, <<~SH
      #!/bin/sh
      exec "#{appdir}/$name.app/Contents/MacOS/$name" "\$@"
    SH
  end

  zap trash: [
    "~/Library/Application Support/$settings_dir",
    "~/Library/Caches/$bundle_id",
    "~/Library/Preferences/$bundle_id.plist",
    "~/Library/Saved Application State/$bundle_id.savedState",
  ]
end
EOF
}

clone="$work/tap"
auth=()
if [ "$dry_run" = false ]; then
  if [ -z "${HOMEBREW_TAP_TOKEN:-}" ]; then
    echo "::error::HOMEBREW_TAP_TOKEN is not set" >&2
    exit 1
  fi
  basic=$(printf 'x-access-token:%s' "$HOMEBREW_TAP_TOKEN" | base64 -w0)
  echo "::add-mask::$basic"
  auth=(-c "http.https://github.com/.extraheader=AUTHORIZATION: basic $basic")
fi
git "${auth[@]}" clone -q --depth 1 "$tap_url" "$clone"

tokens=("$app@beta")
if [[ "$version" != *-rc* ]]; then
  tokens=("$app" "$app@beta")
fi
files=()
for token in "${tokens[@]}"; do
  file="Casks/$token.rb"
  current=$(sed -n 's/^  version "\(.*\)"$/\1/p' "$clone/$file" 2>/dev/null || true)
  if [ -n "$current" ] && [[ "$(version_key "$current")" > "$(version_key "$version")" ]]; then
    echo "$file is at $current, later than $version; left as it is"
    continue
  fi
  mkdir -p "$clone/Casks"
  cask "$token" >"$clone/$file"
  files+=("$file")
done

cd "$clone"
if [ ${#files[@]} -eq 0 ] || [ -z "$(git status --porcelain -- "${files[@]}")" ]; then
  echo "No cask changed for $tag"
  exit 0
fi
git add -- "${files[@]}"
if [ "$dry_run" = true ]; then
  git diff --cached
  exit 0
fi

updated=()
for file in "${files[@]}"; do
  if ! git diff --cached --quiet -- "$file"; then
    updated+=("$(basename "$file" .rb)")
  fi
done
subject="Update ${updated[0]}"
if [ ${#updated[@]} -eq 2 ]; then
  subject="$subject and ${updated[1]}"
fi
subject="$subject to $version"
git -c user.name="Adam Dailey" -c user.email=ajdailey@gmail.com commit -q -m "$subject"
# Another app's push between the clone and this one touches other files, so a rebase is clean.
for _ in 1 2 3; do
  if git "${auth[@]}" push -q origin HEAD:main; then
    echo "Pushed: $subject"
    exit 0
  fi
  git "${auth[@]}" pull -q --rebase origin main
done
echo "::error::Cannot push to $tap" >&2
exit 1
