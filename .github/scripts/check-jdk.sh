#!/usr/bin/env bash
# Fails the job unless JAVA_HOME is setup-java's install ($JDK_PATH, its path
# output) and java -version reports 21: setup-java can end in success without
# installing a JDK.
set -uo pipefail

fail() {
  echo "::error::setup-java ended without installing Java 21; rerun the job ($1)"
  exit 1
}

[ -n "${JDK_PATH:-}" ] || fail "no path output"
[ "${JAVA_HOME:-}" = "$JDK_PATH" ] || fail "JAVA_HOME is '${JAVA_HOME:-}', not $JDK_PATH"
out=$(java -version 2>&1) || fail "java -version failed"
version=${out%%$'\n'*}
echo "$version" | grep -Eq 'version "21(\.|")' || fail "java -version reports: $version"
echo "$version at $JAVA_HOME"
