#!/usr/bin/env bash
# Usage: fetch-jdk.sh <target>, for example linux-x86_64 or macos-aarch64.
# Downloads the target's Temurin archive named by the jdk.* properties in
# $dist, checks it against the pinned SHA-256 and writes the step outputs
# "file" (its path) and "version" (from the release tag) for setup-java's
# jdkfile distribution. Writes to $RUNNER_TEMP/jdk, or $TMPDIR/jdk outside a
# runner. Exits non-zero on an unknown target, a download error or a checksum
# mismatch.
set -euo pipefail

# The JDK pins, relative to the repository root.
dist=qlogg-dist/src/build/dist.xml

target=${1:?usage: fetch-jdk.sh <target>}
dist="$(dirname "$0")/../../$dist"

fail() {
  echo "::error::fetch-jdk $target: $1"
  exit 1
}

# A pin can span lines; join them before matching.
xml=$(tr -s ' \t\r\n' ' ' < "$dist")
prop() {
  printf '%s' "$xml" | grep -o "<property name=\"${1//./\\.}\" value=\"[^\"]*\"" |
    sed 's/.*value="//; s/"$//' || true
}

name=$(prop "jdk.$target")
sha=$(prop "jdk.$target.sha256")
url=$(prop "jdk.$target.url")
[ -n "$url" ] || url=$(prop jdk.url)
if [ -z "$name" ] || [ -z "$sha" ] || [ -z "$url" ]; then
  fail "no jdk.$target pin in $dist"
fi
# The release tag, jdk-21.0.13.1%2B2, gives the version 21.0.13.1+2.
version=${url##*/jdk-}
version=${version//%2B/+}

sha256() {
  if command -v sha256sum > /dev/null; then
    sha256sum < "$1" | cut -d ' ' -f 1
  else
    shasum -a 256 < "$1" | cut -d ' ' -f 1
  fi
}

dir="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/jdk"
file="$dir/$name"
mkdir -p "$dir"
if [ ! -f "$file" ] || [ "$(sha256 "$file")" != "$sha" ]; then
  rm -f "$file.part"
  curl -fsSL --proto '=https' --retry 5 --retry-all-errors --retry-delay 5 \
    -o "$file.part" "$url/$name" || fail "download of $url/$name failed"
  actual=$(sha256 "$file.part")
  if [ "$actual" != "$sha" ]; then
    rm -f "$file.part"
    fail "$name has SHA-256 $actual, expected $sha"
  fi
  mv -f "$file.part" "$file"
fi
echo "$name: SHA-256 $sha"
{
  echo "file=$file"
  echo "version=$version"
} >> "${GITHUB_OUTPUT:-/dev/null}"
