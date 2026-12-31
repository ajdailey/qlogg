# Runs scripts/container.bat (Windows, from cmd.exe as typed at a prompt) or scripts/container.sh
# (Linux) with QLOGG_CONTAINER_DRYRUN=1, and fails unless each case prints the expected output
# directory and docker compose run line: named commands, check -Pcoverage, --out with a space,
# docs/building.md's GTK 4 route with its commas, -Dx=a,b, a quoted path with a space, and % ! ^ in
# arguments. On Windows it then checks that container.bat pauses before exit only when
# double-clicked, not when run from PowerShell with output redirected or from cmd /c, and, with a
# stand-in docker.exe, that it exits with the status of docker compose run, and with 1 when the
# image build fails.
$ErrorActionPreference = 'Stop'

$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$work = if ($env:RUNNER_TEMP) { $env:RUNNER_TEMP } else { [IO.Path]::GetTempPath().TrimEnd('\', '/') }
$out = Join-Path $work 'out dir'
$dist = Join-Path $repo 'dist'
$gtk4 = 'env SWT_GTK4=1 xvfb-run -a ./mvnw -B verify -pl qlogg-ui-swt,qlogg-launcher,qlogg-dist -am'
$failures = 0

function Assert-Output([string] $Case, [string] $Got, [string[]] $Want) {
  $lines = @($Got -split "`r?`n" | ForEach-Object { $_.TrimEnd() } | Where-Object { $_ -ne '' })
  if (($lines -join "`n") -cne ($Want -join "`n")) {
    Write-Output "FAIL: $Case printed`n$($lines -join "`n")`nexpected`n$($Want -join "`n")"
    $script:failures++
  } else {
    Write-Output "PASS: $Case"
  }
}

if ($IsWindows -or $env:OS -eq 'Windows_NT') {
  $bat = Join-Path $repo 'scripts\container.bat'
  $run = 'docker compose run --rm build'
  $check = 'timeout 90m xvfb-run -a -s "-screen 0 1280x1024x24" ./mvnw -B clean verify'
  $tail = "$gtk4 -Dx=a,b `"-Dpath=C:\a b`" `"-Dp=100%`" `"-Db=a!b`" `"-Dc=x^y`""
  # Each case: the argument text typed after container.bat, then the expected lines.
  $cases = @(
    @("--out `"$out`" $tail", @("QLOGG_OUT=$out", "$run $tail")),
    @('check', @("QLOGG_OUT=$dist", "$run $check")),
    @('check -Pcoverage', @("QLOGG_OUT=$dist", "$run $check -Pcoverage")),
    @("--rebuild --out=`"$out`" build", @("QLOGG_OUT=$out", $run)),
    @('', @("QLOGG_OUT=$dist", $run))
  )
  foreach ($case in $cases) {
    $info = New-Object System.Diagnostics.ProcessStartInfo $env:ComSpec
    $info.Arguments = "/d /s /c `"`"$bat`" $($case[0])`""
    $info.UseShellExecute = $false
    $info.RedirectStandardInput = $true
    $info.RedirectStandardOutput = $true
    $info.Environment['QLOGG_CONTAINER_DRYRUN'] = '1'
    $process = [System.Diagnostics.Process]::Start($info)
    $process.StandardInput.Close()
    $stdout = $process.StandardOutput.ReadToEnd()
    if (-not $process.WaitForExit(60000)) { throw "container.bat $($case[0]) did not exit within 60 s" }
    if ($process.ExitCode -ne 0) { Write-Output "FAIL: container.bat $($case[0]) exited $($process.ExitCode)"; $failures++; continue }
    Assert-Output "container.bat $($case[0])" $stdout $case[1]
  }

  # Pause cases run without the dry run, with PATH a folder holding only where.exe, so
  # each fails before docker; windows-2025 finds docker with PATH System32 alone. stdin is closed:
  # a pause prints its prompt and returns instead of waiting.
  Write-Output "docker on this runner: $((Get-Command docker -ErrorAction SilentlyContinue).Source)"
  $noDocker = Join-Path $work 'path-without-docker'
  New-Item -ItemType Directory -Force -Path $noDocker | Out-Null
  Copy-Item -Force (Join-Path $env:SystemRoot 'System32\where.exe') $noDocker
  $pwsh = (Get-Process -Id $PID).Path
  $log = Join-Path $work 'container-pause.log'
  $batQ = $bat -replace "'", "''"
  $logQ = $log -replace "'", "''"
  # Each case: name, program, arguments, expected message, whether it must pause.
  # PowerShell runs a .bat as cmd /c "<path> args", so cmdcmdline names the script;
  # the last case is Explorer's double-click line.
  $pauseCases = @(
    @('PowerShell, redirected: container.bat --out', $pwsh,
      "-NoProfile -NonInteractive -Command `"& '$batQ' --out > '$logQ' 2>&1; exit `$LASTEXITCODE`"",
      '--out needs a directory', $false),
    @('PowerShell, redirected: container.bat check', $pwsh,
      "-NoProfile -NonInteractive -Command `"& '$batQ' check > '$logQ' 2>&1; exit `$LASTEXITCODE`"",
      'Docker is required', $false),
    @('PowerShell, redirected: container.bat', $pwsh,
      "-NoProfile -NonInteractive -Command `"& '$batQ' > '$logQ' 2>&1; exit `$LASTEXITCODE`"",
      'Docker is required', $false),
    @('cmd /c: container.bat', $env:ComSpec, "/d /c `"`"$bat`"`"", 'Docker is required', $false),
    @('double-click: container.bat', $env:ComSpec, "/d /c `"`"$bat`" `"", 'Docker is required', $true)
  )
  foreach ($case in $pauseCases) {
    Remove-Item -LiteralPath $log -ErrorAction SilentlyContinue
    $info = New-Object System.Diagnostics.ProcessStartInfo $case[1]
    $info.Arguments = $case[2]
    $info.UseShellExecute = $false
    $info.RedirectStandardInput = $true
    $info.RedirectStandardOutput = $true
    $info.Environment['PATH'] = $noDocker
    $info.Environment.Remove('QLOGG_CONTAINER_DRYRUN') | Out-Null
    $process = [System.Diagnostics.Process]::Start($info)
    $process.StandardInput.Close()
    $read = $process.StandardOutput.ReadToEndAsync()
    if (-not $process.WaitForExit(60000)) {
      $process.Kill($true)
      Write-Output "FAIL: $($case[0]) did not exit within 60 s"; $failures++; continue
    }
    $got = $read.Result
    if (Test-Path -LiteralPath $log) { $got += Get-Content -Raw -LiteralPath $log }
    $paused = $got.Contains('Press any key')
    if ($process.ExitCode -ne 1 -or -not $got.Contains($case[3]) -or $paused -ne $case[4]) {
      Write-Output "FAIL: $($case[0]) exited $($process.ExitCode), paused $paused, printed`n$got"
      $failures++
    } else {
      Write-Output "PASS: $($case[0])"
    }
  }

  # Windows PowerShell compiles the stand-in: PowerShell 7 cannot write an exe, and container.bat
  # runs docker without call, so a docker.cmd would never return to it.
  $fake = Join-Path $work 'path-with-stand-in-docker'
  New-Item -ItemType Directory -Force -Path $fake | Out-Null
  $exe = Join-Path $fake 'docker.exe'
  Remove-Item -LiteralPath $exe -ErrorAction SilentlyContinue
  $env:STAND_IN_EXE = $exe
  $env:STAND_IN_SOURCE = @'
public static class Docker {
  public static int Main(string[] args) {
    if (args.Length < 2 || args[0] != "compose") { return 0; }
    string status = System.Environment.GetEnvironmentVariable("STAND_IN_" + args[1].ToUpperInvariant());
    return status == null ? 0 : int.Parse(status);
  }
}
'@
  & "$env:SystemRoot\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -NonInteractive -Command 'Add-Type -TypeDefinition $env:STAND_IN_SOURCE -OutputAssembly $env:STAND_IN_EXE -OutputType ConsoleApplication'
  if (-not (Test-Path -LiteralPath $exe)) { throw 'the stand-in docker.exe did not compile' }
  # Each case: the arguments, the statuses of docker compose build and run, the expected exit.
  $statusCases = @(
    @('check', 0, 0, 0),
    @('check', 0, 1, 1),
    @('check', 0, 124, 124),
    @('--rebuild check', 17, 0, 1)
  )
  foreach ($case in $statusCases) {
    $name = "container.bat $($case[0]), build $($case[1]), run $($case[2])"
    $info = New-Object System.Diagnostics.ProcessStartInfo $env:ComSpec
    $info.Arguments = "/d /s /c `"`"$bat`" $($case[0])`""
    $info.UseShellExecute = $false
    $info.RedirectStandardInput = $true
    $info.RedirectStandardOutput = $true
    $info.Environment['PATH'] = "$fake;$env:SystemRoot\System32"
    $info.Environment['STAND_IN_BUILD'] = "$($case[1])"
    $info.Environment['STAND_IN_RUN'] = "$($case[2])"
    $info.Environment.Remove('QLOGG_CONTAINER_DRYRUN') | Out-Null
    $process = [System.Diagnostics.Process]::Start($info)
    $process.StandardInput.Close()
    $read = $process.StandardOutput.ReadToEndAsync()
    if (-not $process.WaitForExit(60000)) {
      $process.Kill($true)
      Write-Output "FAIL: $name did not exit within 60 s"; $failures++; continue
    }
    if ($process.ExitCode -ne $case[3]) {
      Write-Output "FAIL: $name exited $($process.ExitCode), expected $($case[3]), printed`n$($read.Result)"
      $failures++
    } else {
      Write-Output "PASS: $name exited $($case[3])"
    }
  }
} else {
  $sh = Join-Path $repo 'scripts/container.sh'
  $run = 'docker compose run --rm -T build'
  $env:QLOGG_CONTAINER_DRYRUN = '1'
  $env:QLOGG_CONTAINER_ENGINE = 'docker'
  $tailArgs = @($gtk4 -split ' ') + @('-Dx=a,b', '-Dpath=/tmp/a b', '-Dp=100%', '-Db=a!b', '-Dc=x^y')
  # printf %q quoting, as container.sh prints the line.
  $check = 'timeout 90m xvfb-run -a -s -screen\ 0\ 1280x1024x24 ./mvnw -B clean verify'
  $tail = '{0} -Dx=a\,b -Dpath=/tmp/a\ b -Dp=100% -Db=a\!b -Dc=x\^y' -f ($gtk4 -replace ',', '\,')
  $cases = @(
    @((@('--out', $out) + $tailArgs), @("QLOGG_OUT=$out", "$run $tail")),
    @(@('check'), @("QLOGG_OUT=$dist", "$run $check")),
    @(@('check', '-Pcoverage'), @("QLOGG_OUT=$dist", "$run $check -Pcoverage")),
    @(@('--rebuild', "--out=$out", 'build'), @("QLOGG_OUT=$out", $run)),
    @(@(), @("QLOGG_OUT=$dist", $run))
  )
  foreach ($case in $cases) {
    $stdout = (& bash $sh @($case[0]) | Out-String)
    if ($LASTEXITCODE -ne 0) { Write-Output "FAIL: container.sh $($case[0]) exited $LASTEXITCODE"; $failures++; continue }
    Assert-Output "container.sh $($case[0] -join ' ')" $stdout $case[1]
  }
}

if ($failures -gt 0) { throw "$failures container argument case(s) failed" }
