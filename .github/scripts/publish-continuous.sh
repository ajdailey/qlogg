#!/usr/bin/env bash
# Publishes every file in release/ as the pre-release $TAG (default
# continuous) for $GITHUB_SHA on $BRANCH (default main), replacing the
# previous one. Skips when $TAG holds a newer commit, unless $GITHUB_SHA is
# the branch head (a force push). Run from the repository root with GH_TOKEN
# allowed contents: write.
#
# Usage: publish-continuous.sh [finish]
#   finish  ends a replacement a cancel stopped, and does nothing otherwise.
#           Run it in a later step with if: always().
set -euo pipefail

tag="${TAG:-continuous}"
branch="${BRANCH:-main}"
repo="$GITHUB_REPOSITORY"
sha="$GITHUB_SHA"
run_url="$GITHUB_SERVER_URL/$repo/actions/runs/$GITHUB_RUN_ID"
draft="$tag-run-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT"
# Exists from the draft's last upload until the page is replaced.
ready="$RUNNER_TEMP/$draft"

page() {
  gh release view "$1" --repo "$repo" > /dev/null 2>&1
}

# Replaces the page by the complete draft and checks that the page is this
# run's. Each call goes on from where an earlier one stopped.
replace() {
  if page "$draft"; then
    if gh api "repos/$repo/git/ref/tags/$tag" > /dev/null 2>&1; then
      gh api -X PATCH "repos/$repo/git/refs/tags/$tag" -f sha="$sha" -F force=true > /dev/null || return 1
    else
      gh api -X POST "repos/$repo/git/refs" -f ref="refs/tags/$tag" -f sha="$sha" > /dev/null || return 1
    fi
    if page "$tag"; then
      gh release delete "$tag" --repo "$repo" --yes || return 1
    fi
    gh release edit "$draft" --repo "$repo" --tag "$tag" --draft=false --prerelease \
      --latest=false || return 1
  fi
  gh release view "$tag" --repo "$repo" --json body --jq .body | grep -qF "$run_url"
}

replace_page() {
  for attempt in 1 2 3; do
    if replace; then
      rm -f "$ready"
      echo "Published $tag at $sha"
      return
    fi
    sleep "$attempt"
  done
  echo "::error::$tag is not replaced; the draft $draft holds the build"
  exit 1
}

if [ "${1:-}" = finish ]; then
  if [ -e "$ready" ]; then
    replace_page
  fi
  exit 0
fi

sbom=$(ls release/*-sbom.cdx.json)
version=$(basename "$sbom" -sbom.cdx.json)
version="${version#qlogg-}"

old=$(gh api "repos/$repo/git/ref/tags/$tag" --jq .object.sha 2>/dev/null) || old=""
if [ -n "$old" ]; then
  status=$(gh api "repos/$repo/compare/$old...$sha" --jq .status)
  head=$(gh api "repos/$repo/commits/$branch" --jq .sha)
  if [ "$status" != ahead ] && [ "$status" != identical ] && [ "$sha" != "$head" ]; then
    echo "::notice::$tag holds $old; $sha is not ahead of it (compare: $status) and not the $branch head. Not published."
    exit 0
  fi
fi

# A canceled run leaves its draft behind.
gh release list --repo "$repo" --json tagName,isDraft \
  --jq ".[] | select(.isDraft and (.tagName | startswith(\"$tag-run-\"))) | .tagName" |
  while read -r stale; do
    gh release delete "$stale" --repo "$repo" --yes
  done

cat > notes.md <<EOF
Built from \`$branch\` at $sha by [CI run $GITHUB_RUN_ID]($run_url) on $(date -u +%Y-%m-%d). \`qlogg -v\` prints \`qlogg $version\`.

Every test and bundle job in that run passed; the build is not tested by hand. \`qlogg.exe\` and the setups are signed with Authenticode; \`QLogg.app\` and the disk images are Developer ID signed and notarized: see [First launch](https://github.com/$repo#first-launch). The next push to \`$branch\` that passes CI replaces this pre-release.
EOF

# Assets go up on a draft; the page is missing only between the delete and
# the publish, and finish closes that gap after a cancel.
gh release create "$draft" release/* --repo "$repo" --draft --prerelease \
  --latest=false --target "$sha" --title "Continuous build $version" \
  --notes-file notes.md
touch "$ready"
replace_page
