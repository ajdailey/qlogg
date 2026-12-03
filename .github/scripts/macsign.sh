#!/usr/bin/env bash
# Developer ID signing and notarization of each QLogg.app and disk image, in
# the package job with the signing environment.
#
#   macsign.sh setup   Writes the certificate, its password and the notary API
#                      key into $MACSIGN_DIR, from MACOS_SIGNING_P12 (base64),
#                      MACOS_SIGNING_P12_PASSWORD, MACOS_NOTARY_KEY,
#                      MACOS_NOTARY_KEY_ID and MACOS_NOTARY_ISSUER_ID.
#   macsign.sh <path>  Signs a QLogg.app or a .dmg in place with the hardened
#                      runtime, the bundle's entitlements and an Apple
#                      timestamp, submits it to Apple's notary service and
#                      staples the ticket. Needs MACSIGN_DIR and RCODESIGN;
#                      dist.xml calls this form and sets RCODESIGN.
set -euo pipefail

dir="${MACSIGN_DIR:?}"

if [ "${1:-}" = setup ]; then
  mkdir -p "$dir"
  chmod 700 "$dir"
  umask 077
  printf '%s' "$MACOS_SIGNING_P12" | base64 -d > "$dir/developer-id.p12"
  printf '%s' "$MACOS_SIGNING_P12_PASSWORD" > "$dir/p12-password"
  # rcodesign's key file holds the PKCS#8 key as bare base64, no PEM lines.
  der="$(printf '%s\n' "$MACOS_NOTARY_KEY" | sed '/^-----/d' | tr -d ' \r\n')"
  jq -n --arg issuer "$MACOS_NOTARY_ISSUER_ID" --arg key "$MACOS_NOTARY_KEY_ID" \
    --arg der "$der" \
    '{issuer_id: $issuer, key_id: $key, private_key: $der}' > "$dir/notary-key.json"
  exit 0
fi

rcodesign="${RCODESIGN:?}"
entitlements="$(cd "$(dirname "$0")/../.." && pwd)/qlogg-dist/src/macos/qlogg.entitlements"
for path in "$@"; do
  args=(sign --for-notarization --p12-file "$dir/developer-id.p12"
    --p12-password-file "$dir/p12-password")
  if [ -d "$path" ]; then
    args+=(--entitlements-xml-file "$entitlements")
  fi
  # rcodesign names the certificate subject on each file; the log keeps only
  # the team ID.
  "$rcodesign" "${args[@]}" "$path" 2>&1 \
    | sed -E 's/with certificate .*\((66629G7K4U)\)$/with the Developer ID certificate of team \1/'
  # Apple can hold a submission well past rcodesign's 600 s default.
  "$rcodesign" notary-submit --api-key-file "$dir/notary-key.json" \
    --max-wait-seconds 3600 --staple "$path"
  echo "Signed, notarized and stapled $path"
done
