#!/usr/bin/env bash
# Checks the Developer ID signature and stapled notarization ticket of the
# $TARGET zip's QLogg.app and disk image from dist/: codesign, Gatekeeper
# (spctl) and stapler. Runs only where EXPECT_SIGNED is true (main and v*);
# other runs carry the ad-hoc signature that check-bundle.sh verifies. macOS
# only.
set -euo pipefail

if [ "${EXPECT_SIGNED:-}" != true ]; then
  echo "SKIP: $GITHUB_REF is not main or a v* tag, so the bundle is ad-hoc signed and not notarized"
  exit 0
fi

work="$PWD/notarized-run"
rm -rf "$work"
mkdir -p "$work"
unzip -q dist/qlogg-*-"$TARGET".zip -d "$work"
app="$work/QLogg.app"
dmg="$(ls dist/qlogg-*-"$TARGET".dmg)"

# spctl prints its verdict on stderr; the source must be Notarized Developer ID.
# The log omits spctl's origin line, which names the certificate subject.
assess() {
  local status=0
  spctl -a -vv "$@" >"$work/spctl.txt" 2>&1 || status=$?
  grep -v '^origin=' "$work/spctl.txt" || true
  [ "$status" -eq 0 ] && grep -q '^source=Notarized Developer ID$' "$work/spctl.txt" \
    || { echo "FAIL: spctl $* did not accept a notarized Developer ID signature" >&2; exit 1; }
}

codesign --verify --deep --strict --verbose=2 "$app"
codesign -dvv "$app" >"$work/codesign.txt" 2>&1
grep -E '^(TeamIdentifier|Timestamp|CodeDirectory)' "$work/codesign.txt"
grep -Eq '^Authority=Developer ID Application: .* \(66629G7K4U\)$' "$work/codesign.txt" \
  || { echo "FAIL: QLogg.app is not signed by the Developer ID identity" >&2; exit 1; }
assess -t exec "$app"
xcrun stapler validate "$app"

codesign --verify --strict --verbose=2 "$dmg"
assess -t open --context context:primary-signature "$dmg"
xcrun stapler validate "$dmg"
echo "PASS: $app and $dmg are Developer ID signed, notarized and stapled"
