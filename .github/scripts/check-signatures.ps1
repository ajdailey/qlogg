# Checks the Authenticode signature of the $env:TARGET setup from dist\ and of qlogg.exe in the
# portable zip and the universal zip. With $env:EXPECT_SIGNED true each must be Valid, signed by
# CN=Adam Dailey and timestamped; otherwise each must be NotSigned. check-installer.ps1 checks
# the installed uninstall.exe the same way. Then lists the signature of every .exe and .dll in
# the bundle's runtime\bin, which jlink copies from the Temurin jmods; that list fails nothing.
# Run from the repository root.
$ErrorActionPreference = 'Stop'

$signed = $env:EXPECT_SIGNED -eq 'true'
$work = Join-Path $env:RUNNER_TEMP 'signatures'
if (Test-Path $work) { Remove-Item -Recurse -Force $work }
New-Item -ItemType Directory -Path $work | Out-Null

function Assert-Signature([string] $Path, [string] $What) {
  $s = Get-AuthenticodeSignature -LiteralPath $Path
  if ($signed) {
    if ($s.Status -ne 'Valid') { throw "$What signature is $($s.Status): $($s.StatusMessage)" }
    if ($s.SignerCertificate.Subject -notlike '*CN=Adam Dailey*') { throw "$What signer is $($s.SignerCertificate.Subject)" }
    if ($null -eq $s.TimeStamperCertificate) { throw "$What signature has no timestamp" }
    Write-Output "PASS: $What Valid, $($s.SignerCertificate.Subject), timestamped by $($s.TimeStamperCertificate.Subject)"
  } else {
    if ($s.Status -ne 'NotSigned') { throw "$What signature is $($s.Status), expected NotSigned" }
    Write-Output "PASS: $What NotSigned"
  }
}

Assert-Signature (Get-Item "dist\qlogg-*-$env:TARGET-setup.exe").FullName 'setup'
$portable = Join-Path $work 'portable'
Expand-Archive -LiteralPath (Get-Item "dist\qlogg-*-$env:TARGET-portable.zip").FullName -DestinationPath $portable
Assert-Signature (Join-Path $portable 'qlogg\qlogg.exe') 'portable zip qlogg.exe'
$universal = Get-ChildItem dist -Filter 'qlogg-*.zip' |
  Where-Object { $_.Name -notmatch '-(windows|linux|macos)-' } | Select-Object -First 1
$universalDir = Join-Path $work 'universal'
Expand-Archive -LiteralPath $universal.FullName -DestinationPath $universalDir
Assert-Signature (Join-Path $universalDir 'qlogg\qlogg.exe') 'universal zip qlogg.exe'

$runtime = Join-Path $portable 'qlogg\runtime\bin'
Get-ChildItem -LiteralPath $runtime -File | Where-Object { $_.Extension -in '.exe', '.dll' } |
  Sort-Object Name | ForEach-Object {
    $s = Get-AuthenticodeSignature -LiteralPath $_.FullName
    [pscustomobject] @{
      File = $_.Name
      Status = $s.Status
      Signer = if ($s.SignerCertificate) { $s.SignerCertificate.Subject -replace ',.*', '' } else { '' }
      Timestamped = $null -ne $s.TimeStamperCertificate
    }
  } | Format-Table -AutoSize | Out-String -Width 200 | Write-Output
