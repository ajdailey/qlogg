#!/usr/bin/env bash
# Verifies the $TARGET disk image from dist/ (hdiutil verify), attaches it
# read-only, and checks the volume: named QLogg, HFS+ that fsck_hfs passes,
# holding only QLogg.app, an Applications link to /Applications and
# .VolumeIcon.icns (the app's QLogg.icns, Finder-invisible, with the root
# folder's custom-icon flag set), with QLogg.app matching the macOS zip's copy
# in names, types, modes and SHA-256.
# Then runs check-bundle.sh against the mounted QLogg.app and detaches. macOS
# only.
set -euo pipefail

work="$PWD/dmg-run"
rm -rf "$work"
mkdir -p "$work/zip" "$work/volume"
unzip -q dist/qlogg-*-"$TARGET".zip -d "$work/zip"
dmg="$(ls dist/qlogg-*-"$TARGET".dmg)"

hdiutil verify "$dmg"
hdiutil imageinfo "$dmg" | grep -E '^(Format|Format Description|Checksum Type):'
hdiutil attach -readonly -nobrowse -mountpoint "$work/volume" "$dmg"
trap 'hdiutil detach "$work/volume" || hdiutil detach -force "$work/volume"' EXIT
diskutil info "$work/volume" >"$work/info.txt"
device="$(sed -n 's/^ *Device Node: *//p' "$work/info.txt")"
name="$(sed -n 's/^ *Volume Name: *//p' "$work/info.txt")"
type="$(sed -n 's/^ *Type (Bundle): *//p' "$work/info.txt")"
echo "volume $name, type $type, device $device"
[ "$name" = QLogg ] || { echo "FAIL: volume name is $name, expected QLogg" >&2; exit 1; }
[ "$type" = hfs ] || { echo "FAIL: volume type is $type, expected hfs" >&2; exit 1; }
fsck_hfs -n -f "$device"

entries="$(ls -A "$work/volume" | LC_ALL=C sort | tr '\n' ' ')"
[ "$entries" = ".VolumeIcon.icns Applications QLogg.app " ] \
  || { echo "FAIL: volume holds $entries, expected .VolumeIcon.icns Applications QLogg.app" >&2; exit 1; }
link="$(readlink "$work/volume/Applications")"
[ "$link" = /Applications ] \
  || { echo "FAIL: Applications links to $link, expected /Applications" >&2; exit 1; }

# Finder flags: bytes 8 and 9 of the 32-byte FinderInfo, as hex digits 17-20.
finder_flags() {
  xattr -px com.apple.FinderInfo "$1" | tr -d ' \n' | cut -c17-20
}
cmp "$work/volume/.VolumeIcon.icns" "$work/zip/QLogg.app/Contents/Resources/QLogg.icns" \
  || { echo "FAIL: .VolumeIcon.icns is not QLogg.app's QLogg.icns" >&2; exit 1; }
root_flags="$(finder_flags "$work/volume")"
icon_flags="$(finder_flags "$work/volume/.VolumeIcon.icns")"
echo "Finder flags: root $root_flags, .VolumeIcon.icns $icon_flags"
[ "$root_flags" = 0400 ] \
  || { echo "FAIL: root Finder flags $root_flags, expected 0400 (custom icon)" >&2; exit 1; }
[ "$icon_flags" = 4000 ] \
  || { echo "FAIL: .VolumeIcon.icns Finder flags $icon_flags, expected 4000 (invisible)" >&2; exit 1; }

# Type, mode and link target of every entry, then the SHA-256 of every file.
listing() {
  (cd "$1" && find . -print0 | LC_ALL=C sort -z | xargs -0 stat -f '%Sp %N%SY')
}
hashes() {
  (cd "$1" && find . -type f -print0 | LC_ALL=C sort -z | xargs -0 shasum -a 256)
}
listing "$work/zip/QLogg.app" >"$work/zip.txt"
listing "$work/volume/QLogg.app" >"$work/volume.txt"
diff "$work/zip.txt" "$work/volume.txt" \
  || { echo "FAIL: QLogg.app entries differ from the zip's" >&2; exit 1; }
hashes "$work/zip/QLogg.app" >"$work/zip.sha256"
hashes "$work/volume/QLogg.app" >"$work/volume.sha256"
diff "$work/zip.sha256" "$work/volume.sha256" \
  || { echo "FAIL: QLogg.app contents differ from the zip's" >&2; exit 1; }
echo "PASS: $dmg holds the zip's QLogg.app ($(wc -l <"$work/zip.txt" | tr -d ' ') entries), Applications -> /Applications and the volume icon"

QLOGG_HOME="$work/volume/QLogg.app" .github/scripts/check-bundle.sh
