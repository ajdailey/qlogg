#!/usr/bin/env bash
# Builds `clean package -Pall-targets -DskipTests` twice and compares the
# SHA-256 of every file in dist/ (archives, disk images, installers and
# packages), qlogg.jar, both qlogg.exe builds and every module jar. The
# second build runs under another time zone, umask and locale (C, against
# the caller's). Prints one line per
# file and exits 1 if any differs. Run from the repository root on an x86-64
# Linux host; extra arguments go to Maven.
set -euo pipefail

work="$PWD/dist/reproducible"
rm -rf "$work"
mkdir -p "$work"

build() {
  local n="$1"
  shift
  ./mvnw -B -q clean package -Pall-targets -DskipTests \
    -Dqlogg.dist.dir="$work/dist$n" "$@"
  {
    (cd "$work/dist$n" && sha256sum -- *) | sed 's|  |  dist/|'
    sha256sum -- */target/*.jar qlogg-dist/target/launcher/*/qlogg.exe
  } | LC_ALL=C sort -k 2 > "$work/sha256-$n.txt"
}

build 1 "$@"
(umask 002 && TZ=Pacific/Chatham LC_ALL=C build 2 "$@")

LC_ALL=C join -j 2 -a 1 -a 2 -e missing -o 0,1.1,2.1 \
  "$work/sha256-1.txt" "$work/sha256-2.txt" > "$work/joined.txt"
status=0
while read -r file first second; do
  if [ "$first" = "$second" ]; then
    echo "same      $file"
  else
    echo "DIFFERENT $file"
    status=1
  fi
done < "$work/joined.txt"
exit "$status"
