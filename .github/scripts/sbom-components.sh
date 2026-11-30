#!/usr/bin/env bash
# Adds the components the Maven SBOM cannot see to dist/*-sbom.cdx.json: each
# Temurin JDK release dist.xml downloads (bundle runtimes and the macOS
# jpackage launcher), the llvm-mingw release whose mingw-w64 runtime is linked
# into qlogg.exe, and the NSIS stubs in the Windows setup. Versions come from
# qlogg-dist/src/build/dist.xml. Run from the repository
# root after `package -Psbom org.cyclonedx:cyclonedx-maven-plugin:makeAggregateBom`.
set -euo pipefail

sbom=$(ls dist/*-sbom.cdx.json)
dist_xml=qlogg-dist/src/build/dist.xml

releases=$(grep -o 'temurin21-binaries/releases/download/jdk-[^"]*' "$dist_xml" |
  sed -e 's|.*/download/jdk-||' -e 's|%2B|+|' | LC_ALL=C sort -u)
llvm_mingw=$(sed -n 's/.*name="llvm-mingw.archive" value="llvm-mingw-\([0-9]*\)-.*/\1/p' "$dist_xml")
nsis=$(sed -n 's/.*name="nsis.deb" value="nsis_\([0-9.]*\)-.*/\1/p' "$dist_xml")
if [ -z "$releases" ] || [ -z "$llvm_mingw" ] || [ -z "$nsis" ]; then
  echo "sbom-components.sh: no Temurin release, llvm-mingw release or NSIS version in $dist_xml" >&2
  exit 1
fi

components=$(
  for r in $releases; do
    jq -n --arg v "$r" '{
      type: "platform", name: "eclipse-temurin-jdk", version: $v,
      "bom-ref": ("pkg:generic/adoptium/temurin-jdk@" + ($v | @uri)),
      purl: ("pkg:generic/adoptium/temurin-jdk@" + ($v | @uri)),
      licenses: [{expression: "GPL-2.0-only WITH Classpath-exception-2.0"}],
      description: "Bundle runtime (jlink image) and macOS jpackage launcher"
    }'
  done
  jq -n --arg v "$llvm_mingw" '{
    type: "library", name: "llvm-mingw", version: $v,
    "bom-ref": ("pkg:generic/mstorsjo/llvm-mingw@" + $v),
    purl: ("pkg:generic/mstorsjo/llvm-mingw@" + $v),
    licenses: [{license: {name: "MinGW-w64 runtime license"}}],
    description: "mingw-w64 runtime startup code statically linked into qlogg.exe"
  }'
  jq -n --arg v "$nsis" '{
    type: "application", name: "nsis", version: $v,
    "bom-ref": ("pkg:generic/nsis/nsis@" + $v),
    purl: ("pkg:generic/nsis/nsis@" + $v),
    licenses: [{license: {id: "Zlib"}}],
    description: "Installer and uninstaller stubs and plugins in the Windows setup"
  }'
)

jq --argjson extra "$(jq -s . <<<"$components")" '.components += $extra' "$sbom" > "$sbom.tmp"
mv "$sbom.tmp" "$sbom"
jq -r '.components[] | select(.purl | startswith("pkg:generic/")) | .purl' "$sbom"
