# Fails the job unless JAVA_HOME is setup-java's install ($env:JDK_PATH, its path output) and
# java -version reports 21: setup-java can end in success without installing a JDK.
function Fail([string]$Why) {
  Write-Output "::error::setup-java ended without installing Java 21; rerun the job ($Why)"
  exit 1
}

if (-not $env:JDK_PATH) { Fail 'no path output' }
if ($env:JAVA_HOME -ne $env:JDK_PATH) { Fail "JAVA_HOME is '$env:JAVA_HOME', not $env:JDK_PATH" }
try {
  $version = "$(& java -version 2>&1 | Select-Object -First 1)"
} catch {
  Fail 'java -version failed'
}
if ($version -notmatch 'version "21(\.|")') { Fail "java -version reports: $version" }
Write-Output "$version at $env:JAVA_HOME"
exit 0
