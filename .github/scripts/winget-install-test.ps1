# Installs the package from the local manifest directory $Manifest with winget for $Scope (user
# or machine) on the runner's architecture, checks the folder and the Installed apps key the
# manifest names, starts the installed qlogg.exe until its log shows the main window, then
# uninstalls with winget from the same manifest and checks that the folder and the key are gone.
# Needs an elevated caller with LocalManifestFiles enabled and no QLogg installed.
param(
  [Parameter(Mandatory)] [string] $Manifest,
  [Parameter(Mandatory)] [ValidateSet('user', 'machine')] [string] $Scope
)
$ErrorActionPreference = 'Stop'

$version = (Get-Content (Get-ChildItem $Manifest -Filter '*.installer.yaml').FullName |
  Where-Object { $_ -match '^PackageVersion: ' }) -replace '^PackageVersion: ', ''
$arch = if ($env:PROCESSOR_ARCHITECTURE -eq 'ARM64') { 'arm64' } else { 'x64' }
if ($Scope -eq 'machine') {
  $dir = Join-Path $env:ProgramFiles 'QLogg'
  $key = 'HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall\QLogg'
  $displayName = 'QLogg'
} else {
  $dir = Join-Path $env:LOCALAPPDATA 'Programs\QLogg'
  $key = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\QLogg.User'
  $displayName = 'QLogg (current user)'
}
if (Test-Path $dir) { throw "$dir exists before the install" }
if (Test-Path $key) { throw "$key exists before the install" }

. (Join-Path $PSScriptRoot 'winget-smartscreen.ps1')

# Runs winget with $Arguments in this console and throws on a nonzero exit, or after 300 s with
# the processes then running, since a setup blocked on a prompt never exits. An install that
# times out with SmartScreen running and no setup started ends this scope's test with a warning
# and exit 0 instead (signed x64 setups on windows-2025).
function Invoke-Winget([string[]] $Arguments) {
  Write-Output "> winget $Arguments"
  $process = Start-Process -FilePath winget -ArgumentList $Arguments -NoNewWindow -PassThru
  $null = $process.Handle
  if (-not $process.WaitForExit(300000)) {
    $running = @(Get-CimInstance Win32_Process)
    $started = @($running | Where-Object { $_.CreationDate -gt $process.StartTime })
    foreach ($item in $started) { Write-Output "running: $($item.ProcessId) $($item.Name) $($item.CommandLine)" }
    foreach ($item in $running) {
      if ($item.Name -eq 'CHXSmartScreen.exe' -and $item.CreationDate -le $process.StartTime) {
        Write-Output "running before winget: $($item.ProcessId) $($item.Name) $($item.CommandLine)"
      }
    }
    Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
    if ($Arguments[0] -eq 'install' -and (Test-SmartScreenBlock $running $started 'qlogg')) {
      Write-Output "::warning::SmartScreen held winget install for $Scope scope past 300 s with no setup started; $Scope install, run and uninstall not tested"
      exit 0
    }
    throw "winget $($Arguments[0]) did not exit within 300 s"
  }
  $code = $process.ExitCode
  if ($code -ne 0) { throw ('winget {0} exited {1} (0x{2:X8})' -f $Arguments[0], $code, $code) }
}

$common = @('--manifest', $Manifest, '--scope', $Scope, '--silent', '--disable-interactivity')
Invoke-Winget (@('install') + $common + @('--architecture', $arch, '--accept-package-agreements'))

if (-not (Test-Path (Join-Path $dir 'qlogg.exe'))) { throw "winget install wrote no $dir\qlogg.exe" }
$entry = Get-ItemProperty $key -ErrorAction SilentlyContinue
if (-not $entry) { throw "winget install wrote no $key" }
if ($entry.DisplayName -ne $displayName) { throw "$key DisplayName is $($entry.DisplayName), expected $displayName" }
if ($entry.DisplayVersion -ne $version) { throw "$key DisplayVersion is $($entry.DisplayVersion), expected $version" }
Write-Output "PASS: $Scope install wrote $dir and $key ($displayName $version)"

$work = Join-Path $env:RUNNER_TEMP "winget-$Scope"
New-Item -ItemType Directory -Force -Path $work | Out-Null
$settings = Join-Path $work 'settings'
$log = Join-Path $work 'app.log'
Set-Content -Path $log -Value 'mock line'
$launcher = Start-Process -FilePath (Join-Path $dir 'qlogg.exe') -ArgumentList @('-l', '--settings', "`"$settings`"", "`"$log`"") -PassThru
$appLog = Join-Path $settings 'logs\qlogg.log'
$text = ''
$deadline = (Get-Date).AddSeconds(60)
while ((Get-Date) -lt $deadline -and -not $text.Contains('Main window open')) {
  Start-Sleep -Milliseconds 500
  if (Test-Path $appLog) {
    $stream = [IO.File]::Open($appLog, 'Open', 'Read', 'ReadWrite,Delete')
    try { $text = (New-Object IO.StreamReader($stream)).ReadToEnd() } finally { $stream.Dispose() }
  }
}
Stop-Process -Id $launcher.Id -Force -ErrorAction SilentlyContinue
Write-Output "--- $Scope log"
Write-Output $text
Write-Output '---'
if (-not $text.Contains('Main window open')) { throw "the $Scope install opened no main window within 60 s" }
if ($text.Contains('Unhandled failure')) { throw "the $Scope install logged an unhandled failure" }
Write-Output "PASS: the $Scope install opened the main window"
# The uninstaller changes nothing while qlogg.exe is loaded.
Wait-Process -Id $launcher.Id -Timeout 60 -ErrorAction SilentlyContinue

Invoke-Winget (@('uninstall') + $common + @('--accept-source-agreements'))
$deadline = (Get-Date).AddSeconds(60)
while ((Get-Date) -lt $deadline -and ((Test-Path $key) -or (Test-Path (Join-Path $dir 'qlogg.exe')))) {
  Start-Sleep -Milliseconds 500
}
if (Test-Path $key) { throw "winget uninstall left $key" }
if (Test-Path $dir) { throw "winget uninstall left ${dir}: $((Get-ChildItem -Recurse $dir).FullName -join ', ')" }
Write-Output "PASS: winget uninstall removed $dir and $key"
