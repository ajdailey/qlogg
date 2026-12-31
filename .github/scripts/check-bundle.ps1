# Unpacks the $env:TARGET bundle from dist\, checks that it holds portable.txt and no qlogg.conf
# and that its runtime reports os.arch $env:EXPECTED_ARCH, has jdk.charsets and no keytool.exe.
# qlogg.exe must run QLogg in its own process: image PE machine $env:EXPECTED_MACHINE, java.home
# the bundle's runtime, the main window open and owned by that process, no child process. An
# ARM64 image cannot run under emulation, so ARM64 proves a native arm64 JVM. A second qlogg.exe
# launch must hand it a file and exit 0 with no restricted-method warning on stderr. Two more
# handoffs through java.exe: with --enable-native-access, no warning; without it, the warning, so
# the grant links. Without a runtime, JAVA_HOME or Java on PATH, qlogg.exe shows a dialog naming
# its architecture and the places searched. qlogg.cmd then runs the launch check through the
# javaw.exe it starts, whose command line must hold the flag; it also runs LauncherProbe in place
# of qlogg.jar to check the Java it picks, the JVM options and the arguments it passes, unquoted
# names as Explorer drops them and escaped ones typed at a prompt, none of which may run a
# command, and its -v must print the version. A CJK name and a fullwidth a (U+FF41) beside the
# decoys their lossy forms match go through both launchers, quoted and unquoted, by ShellExecute
# and from a console: QLogg opens the named file and no decoy, also when qlogg.exe hands the name
# to a running instance. A batch file calls qlogg.cmd: its echo state holds and its pipe ends
# while QLogg runs. The CJK name typed after each launcher under the OEM console code page is
# recorded. For the zip only: qlogg.exe copied to a folder outside the ANSI code page with no
# short name must show a dialog naming the folder, write it to a redirected stderr and exit 1;
# what Java does there is recorded. The universal zip, which has
# no runtime and no qlogg.exe, then runs the qlogg.cmd launch check with $env:JAVA_HOME.
$ErrorActionPreference = 'Stop'

Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;

public static class WindowText {
  delegate bool EnumProc(IntPtr window, IntPtr data);
  [DllImport("user32.dll")] static extern bool EnumWindows(EnumProc proc, IntPtr data);
  [DllImport("user32.dll")] static extern bool EnumChildWindows(IntPtr parent, EnumProc proc, IntPtr data);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr window, out int pid);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr window);
  [DllImport("user32.dll", CharSet = CharSet.Unicode)]
  static extern IntPtr SendMessageTimeout(IntPtr window, uint message, IntPtr wParam, StringBuilder lParam, uint flags, uint timeout, out IntPtr result);

  static string Text(IntPtr window) {
    StringBuilder text = new StringBuilder(4096);
    IntPtr result;
    // WM_GETTEXT, SMTO_ABORTIFHUNG
    SendMessageTimeout(window, 0x000D, (IntPtr) 4096, text, 2, 2000, out result);
    return text.ToString();
  }

  // The texts of process pid's visible top-level windows and their children.
  public static string Of(int pid) {
    List<string> texts = new List<string>();
    EnumWindows(delegate(IntPtr window, IntPtr data) {
      int owner;
      GetWindowThreadProcessId(window, out owner);
      if (owner == pid && IsWindowVisible(window)) {
        texts.Add(Text(window));
        EnumChildWindows(window, delegate(IntPtr child, IntPtr unused) {
          texts.Add(Text(child));
          return true;
        }, IntPtr.Zero);
      }
      return true;
    }, IntPtr.Zero);
    return string.Join(" | ", texts);
  }
}

public static class ShortPath {
  [DllImport("kernel32.dll", CharSet = CharSet.Unicode)]
  static extern uint GetShortPathNameW(string path, StringBuilder shortPath, uint size);

  // The 8.3 form of path, or path itself where a component has no short name.
  public static string Of(string path) {
    StringBuilder text = new StringBuilder(32768);
    uint n = GetShortPathNameW(path, text, (uint) text.Capacity);
    return n == 0 ? null : text.ToString();
  }
}
'@

function Get-PeMachine([string] $Path) {
  $stream = [System.IO.File]::OpenRead($Path)
  try {
    $reader = New-Object System.IO.BinaryReader($stream)
    [void] $stream.Seek(0x3C, 'Begin')
    $peOffset = $reader.ReadInt32()
    [void] $stream.Seek($peOffset + 4, 'Begin')
    $machine = $reader.ReadUInt16()
  } finally {
    $stream.Dispose()
  }
  switch ($machine) {
    0x014C { 'x86' }
    0x8664 { 'x64' }
    0xAA64 { 'ARM64' }
    default { '0x{0:X4}' -f $machine }
  }
}

# Reads $Path, shared with the process still writing it; empty when missing.
function Read-Log([string] $Path) {
  if (-not (Test-Path $Path)) { return '' }
  $stream = [System.IO.File]::Open($Path, 'Open', 'Read', 'ReadWrite,Delete')
  try {
    $reader = New-Object System.IO.StreamReader($stream)
    return $reader.ReadToEnd()
  } finally {
    $stream.Dispose()
  }
}

# Waits up to 60 s for $Text in the log file $Path.
function Wait-LogLine([string] $Path, [string] $Text) {
  $deadline = (Get-Date).AddSeconds(60)
  while ((Get-Date) -lt $deadline) {
    if ((Read-Log $Path).Contains($Text)) { return }
    Start-Sleep -Milliseconds 200
  }
}

# Waits up to 60 s for process $Id to own a main window; returns its title, or '' when none.
function Wait-MainWindow([int] $Id) {
  $deadline = (Get-Date).AddSeconds(60)
  while ((Get-Date) -lt $deadline) {
    $process = Get-Process -Id $Id -ErrorAction SilentlyContinue
    if (-not $process) { return '' }
    if ($process.MainWindowHandle -ne [IntPtr]::Zero) { return $process.MainWindowTitle }
    Start-Sleep -Milliseconds 200
  }
  ''
}

# Starts qlogg.exe on the mock log and checks that QLogg runs in that process: the image's PE
# machine is $Machine, its log (-l) names $JavaHome as java.home and shows the main window and no
# unhandled or UI task failure, and the process owns that window and has no child. A second
# qlogg.exe launch must hand over a file and exit 0 with no restricted-method warning on stderr.
# $Name names the run's settings directory.
function Test-Exe([string] $Exe, [string] $JavaHome, [string] $Machine, [string] $Name) {
  $settings = Join-Path $work "settings-$Name"
  $jar = Join-Path (Split-Path $Exe) 'lib\qlogg.jar'
  $java = Join-Path $JavaHome 'bin\java.exe'
  $image = Get-PeMachine $Exe
  Write-Output "$Name qlogg.exe image: $image, expected $Machine"
  $firstErr = Join-Path $work "$Name-first.err"
  $process = Start-Process -FilePath $Exe -ArgumentList @('-l', '--settings', "`"$settings`"", "`"$log`"") -RedirectStandardError $firstErr -PassThru
  $logFile = Join-Path $settings 'logs\qlogg.log'
  $secondErr = Join-Path $work "$Name-second.err"
  try {
    Wait-LogLine $logFile 'Main window open'
    $title = Wait-MainWindow $process.Id
    if (-not $title) {
      Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
      $process.WaitForExit(10000) | Out-Null
      throw "$Name qlogg.exe opened no main window within 60 s; stderr:`n$([IO.File]::ReadAllText($firstErr))`nlog:`n$(Read-Log $logFile)"
    }
    # A process that started before qlogg.exe names a parent ID Windows reused, not qlogg.exe.
    $started = (Get-CimInstance Win32_Process -Filter "ProcessId = $($process.Id)").CreationDate
    $children = @(Get-CimInstance Win32_Process -Filter "ParentProcessId = $($process.Id)" | Where-Object { $_.CreationDate -ge $started })
    $second = Start-Process -FilePath $Exe -ArgumentList @('--settings', "`"$settings`"", "`"$handed`"") -RedirectStandardError $secondErr -PassThru
    # ExitCode reads null unless the handle was taken while the process ran.
    $null = $second.Handle
    $ended = $second.WaitForExit(60000)
    if (-not $ended) { Stop-Process -Id $second.Id -Force -ErrorAction SilentlyContinue }
    Wait-LogLine $logFile 'Handoff of 1 files'
    $flagged = Invoke-Handoff $java @('--enable-native-access=ALL-UNNAMED') $jar $settings (Join-Path $work "$Name-flagged.err")
    $control = Invoke-Handoff $java @() $jar $settings (Join-Path $work "$Name-control.err")
    $running = -not $process.HasExited
    $text = Read-Log $logFile
  } finally {
    Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
  }
  $stderr = if (Test-Path -LiteralPath $secondErr) { [IO.File]::ReadAllText($secondErr) } else { '' }
  Write-Output "--- $Name log"
  Write-Output $text
  Write-Output '---'

  if ($image -ne $Machine) { throw "$Name qlogg.exe image machine is $image" }
  if (-not $text.Contains('Main window open')) { throw "$Name opened no main window within 60 s" }
  if ($text.IndexOf(" from $JavaHome", [StringComparison]::OrdinalIgnoreCase) -lt 0) { throw "$Name log names no java.home $JavaHome" }
  if (-not $running) { throw "$Name qlogg.exe exited while its window was open" }
  if (-not $title) { throw "$Name qlogg.exe pid $($process.Id) owns no main window" }
  if ($children.Count -gt 0) { throw "$Name qlogg.exe started $(($children | ForEach-Object { "$($_.Name) $($_.ProcessId)" }) -join ', ')" }
  if (-not $ended) { throw "$Name second launch did not exit within 60 s" }
  if ($second.ExitCode -ne 0) { throw "$Name second launch exited $($second.ExitCode)" }
  if ($stderr.Contains('restricted method')) { throw "$Name second qlogg.exe printed a restricted-method warning:`n$stderr" }
  foreach ($launch in @($flagged, $control)) {
    if (-not $launch.Ended) { throw "$Name $($launch.Label) launch did not exit within 60 s" }
    if ($launch.ExitCode -ne 0) { throw "$Name $($launch.Label) launch exited $($launch.ExitCode)" }
  }
  if ($flagged.Stderr.Contains('restricted method')) { throw "$Name handoff with the flag printed a restricted-method warning:`n$($flagged.Stderr)" }
  if (-not $control.Stderr.Contains('restricted method')) { throw "$Name handoff without the flag printed no restricted-method warning, so the grant did not link:`n$($control.Stderr)" }
  if (-not $text.Contains('Handoff of 1 files taken')) { throw "$Name primary took no handoff" }
  if ($text.Contains('Unhandled failure')) { throw "$Name logged an unhandled failure" }
  if ($text.Contains('UI task failed')) { throw "$Name logged a UI task failure" }
  Write-Output "PASS: $Name qlogg.exe ($image) ran Java from $JavaHome in its own process with window [$title] and no child, and took three handoffs, a restricted-method warning only without the flag"
}

# A copy of $Exe alone in a folder, started with no JAVA_HOME and only System32 on PATH, shows the
# error dialog naming its architecture $Machine and the places searched.
function Test-NoJava([string] $Exe, [string] $Machine, [string] $Name) {
  $folder = Join-Path $work "no-java-$Name"
  New-Item -ItemType Directory -Path $folder -Force | Out-Null
  Copy-Item -LiteralPath $Exe -Destination $folder
  $want = "QLogg needs an $Machine Java 21 or later. None was found in the runtime folder beside qlogg.exe, in JAVA_HOME or on PATH."
  $savedHome = $env:JAVA_HOME
  $savedPath = $env:PATH
  try {
    Remove-Item Env:JAVA_HOME -ErrorAction SilentlyContinue
    $env:PATH = Join-Path $env:SystemRoot 'System32'
    $process = Start-Process -FilePath (Join-Path $folder 'qlogg.exe') -PassThru
  } finally {
    $env:JAVA_HOME = $savedHome
    $env:PATH = $savedPath
  }
  $texts = ''
  try {
    $deadline = (Get-Date).AddSeconds(30)
    while (-not $texts.Contains($want) -and -not $process.HasExited -and (Get-Date) -lt $deadline) {
      Start-Sleep -Milliseconds 200
      $texts = [WindowText]::Of($process.Id)
    }
  } finally {
    Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
  }
  if (-not $texts.Contains($want)) { throw "$Name qlogg.exe without Java showed [$texts], expected [$want]" }
  Write-Output "PASS: $Name qlogg.exe without Java showed [$texts]"
}

# A copy of $Exe alone in a folder, started with JAVA_HOME naming $JavaHome, shows a dialog naming
# the missing lib\qlogg.jar and exits 1; with a lib\qlogg.jar that is no jar, a dialog that it
# could not load it, exit 1.
function Test-LoneExe([string] $Exe, [string] $JavaHome) {
  $folder = Join-Path $work 'lone-exe'
  New-Item -ItemType Directory -Path $folder -Force | Out-Null
  Copy-Item -LiteralPath $Exe -Destination $folder
  $lone = Join-Path $folder 'qlogg.exe'
  $jar = Join-Path $folder 'lib\qlogg.jar'
  $cases = @(
    @{ Label = 'with no jar'; Want = "QLogg cannot find $jar." },
    @{ Label = 'with a mock jar'; Want = "QLogg could not load $jar." })
  $savedHome = $env:JAVA_HOME
  try {
    $env:JAVA_HOME = $JavaHome
    foreach ($case in $cases) {
      if ($case.Label -eq 'with a mock jar') {
        New-Item -ItemType Directory -Path (Split-Path $jar) -Force | Out-Null
        Set-Content -LiteralPath $jar -Value 'mock'
      }
      $dialog = Get-ExeDialog $lone $case.Want
      if ($dialog.Texts.IndexOf($case.Want, [StringComparison]::OrdinalIgnoreCase) -lt 0) { throw "lone qlogg.exe $($case.Label) showed [$($dialog.Texts)], expected [$($case.Want)]" }
      if (-not $dialog.Ended -or $dialog.ExitCode -ne 1) { throw "lone qlogg.exe $($case.Label) ended $($dialog.Ended), exit $($dialog.ExitCode) after its dialog closed" }
      Write-Output "PASS: lone qlogg.exe $($case.Label) and Java in JAVA_HOME showed [$($dialog.Texts)] and exited 1"
    }
  } finally {
    $env:JAVA_HOME = $savedHome
  }
}

# Starts qlogg.cmd on the mock log and checks the javaw.exe child of its cmd.exe: its image must
# be $Javaw with PE machine $env:EXPECTED_MACHINE and --enable-native-access=ALL-UNNAMED on its
# command line, and its log (-l) must show the main window and no unhandled or UI task failure. A
# second launch through $Javaw must hand over a file and exit 0; $Javaw rather than qlogg.cmd,
# which returns before Java ends. $Name names the run's settings directory.
function Test-CmdLauncher([string] $Exe, [string] $Javaw, [string] $Name) {
  $settings = Join-Path $work "settings-$Name"
  $jar = Join-Path (Split-Path $Exe) 'lib\qlogg.jar'
  $java = Join-Path (Split-Path $Javaw) 'java.exe'
  $exeName = Split-Path -Leaf $Exe
  $launcher = Start-Process -FilePath $Exe -ArgumentList @('-l', '--settings', "`"$settings`"", "`"$log`"") -PassThru

  $child = $null
  $deadline = (Get-Date).AddSeconds(60)
  while (-not $child -and (Get-Date) -lt $deadline) {
    $child = Get-CimInstance Win32_Process -Filter "ParentProcessId = $($launcher.Id) AND Name = 'javaw.exe'" |
      # While the child starts, WMI lists it with no ExecutablePath or with ntdll.dll's; poll until
      # it has its own.
      Where-Object { $_.CommandLine -like '*qlogg.jar*' -and $_.ExecutablePath -like '*\javaw.exe' } |
      Select-Object -First 1
    if (-not $child) { Start-Sleep -Milliseconds 100 }
  }
  if (-not $child) { throw "$Name $exeName (pid $($launcher.Id)) started no javaw.exe running qlogg.jar within 60 s" }

  $path = $child.ExecutablePath
  $machine = Get-PeMachine $path
  Write-Output "$Name child pid $($child.ProcessId) of $exeName pid $($launcher.Id)"
  Write-Output "$Name child image: $path"
  Write-Output "$Name child image machine: $machine, expected $env:EXPECTED_MACHINE"
  Write-Output "$Name child command line: $($child.CommandLine)"

  $logFile = Join-Path $settings 'logs\qlogg.log'
  try {
    Wait-LogLine $logFile 'Main window open'

    $second = Start-Process -FilePath $Javaw -ArgumentList @('-jar', "`"$jar`"", '--settings', "`"$settings`"", "`"$handed`"") -PassThru
    # ExitCode reads null unless the handle was taken while the process ran.
    $null = $second.Handle
    # A failed handoff opens its own window and never exits, so the wait is bounded.
    $ended = $second.WaitForExit(60000)
    if (-not $ended) { Stop-Process -Id $second.Id -Force -ErrorAction SilentlyContinue }
    Wait-LogLine $logFile 'Handoff of 1 files'
    $flagged = Invoke-Handoff $java @('--enable-native-access=ALL-UNNAMED') $jar $settings (Join-Path $work "$Name-flagged.err")
    # Without the flag, the foreground grant's first link prints the restricted-method warning.
    $control = Invoke-Handoff $java @() $jar $settings (Join-Path $work "$Name-control.err")
    $text = Read-Log $logFile
  } finally {
    Stop-Process -Id $child.ProcessId -Force -ErrorAction SilentlyContinue
  }
  Write-Output "--- $Name log"
  Write-Output $text
  Write-Output '---'

  if ($path -ine $Javaw) { throw "$Name child image is $path, expected $Javaw" }
  if ($machine -ne $env:EXPECTED_MACHINE) { throw "$Name child image machine is $machine" }
  if (-not $text.Contains('Main window open')) { throw "$Name opened no main window within 60 s" }
  if (-not $child.CommandLine.Contains('--enable-native-access=ALL-UNNAMED')) { throw "$Name $exeName started Java without --enable-native-access=ALL-UNNAMED" }
  if (-not $ended) { throw "$Name second launch did not exit within 60 s" }
  if ($second.ExitCode -ne 0) { throw "$Name second launch exited $($second.ExitCode)" }
  foreach ($launch in @($flagged, $control)) {
    if (-not $launch.Ended) { throw "$Name $($launch.Label) launch did not exit within 60 s" }
    if ($launch.ExitCode -ne 0) { throw "$Name $($launch.Label) launch exited $($launch.ExitCode)" }
  }
  if ($flagged.Stderr.Contains('restricted method')) { throw "$Name handoff with the flag printed a restricted-method warning:`n$($flagged.Stderr)" }
  if (-not $control.Stderr.Contains('restricted method')) { throw "$Name handoff without the flag printed no restricted-method warning, so the grant did not link:`n$($control.Stderr)" }
  if (-not $text.Contains('Handoff of 1 files taken')) { throw "$Name primary took no handoff" }
  if ($text.Contains('Unhandled failure')) { throw "$Name logged an unhandled failure" }
  if ($text.Contains('UI task failed')) { throw "$Name logged a UI task failure" }
  Write-Output "PASS: $Name $exeName started the $machine runtime $path with native access, opened the main window and took three handoffs, a restricted-method warning only without the flag"
}

# Hands $handed to the instance using $Settings through $Java with $Options and returns whether it
# exited within 60 s, its exit code and its stderr. A failed handoff opens its own window and never
# exits, so the wait is bounded.
function Invoke-Handoff([string] $Java, [string[]] $Options, [string] $Jar, [string] $Settings, [string] $ErrFile) {
  $arguments = $Options + @('-jar', "`"$Jar`"", '--settings', "`"$Settings`"", "`"$handed`"")
  $launch = Start-Process -FilePath $Java -ArgumentList $arguments -RedirectStandardError $ErrFile -NoNewWindow -PassThru
  # ExitCode reads null unless the handle was taken while the process ran.
  $null = $launch.Handle
  $ended = $launch.WaitForExit(60000)
  if (-not $ended) { Stop-Process -Id $launch.Id -Force -ErrorAction SilentlyContinue }
  $stderr = if (Test-Path -LiteralPath $ErrFile) { [IO.File]::ReadAllText($ErrFile) } else { '' }
  $label = if ($Options.Count -gt 0) { 'flagged' } else { 'control' }
  Write-Output "$label handoff stderr: $stderr" | Out-Host
  [pscustomobject] @{ Label = $label; Ended = $ended; ExitCode = $launch.ExitCode; Stderr = $stderr }
}

# Runs cmd.exe /d /s /c "$Line" with $Line passed as given, standard input closed and each
# $Environment entry set, or removed when its value is $null. Returns the exit code, stdout and
# stderr, which close only when every process holding them ends, Java's included.
function Invoke-Cmd([string] $Line, [hashtable] $Environment) {
  $info = New-Object System.Diagnostics.ProcessStartInfo $env:ComSpec
  $info.Arguments = "/d /s /c `"$Line`""
  $info.UseShellExecute = $false
  $info.RedirectStandardInput = $true
  $info.RedirectStandardOutput = $true
  $info.RedirectStandardError = $true
  foreach ($key in $Environment.Keys) {
    if ($null -eq $Environment[$key]) { [void] $info.Environment.Remove($key) }
    else { $info.Environment[$key] = $Environment[$key] }
  }
  $process = [System.Diagnostics.Process]::Start($info)
  $process.StandardInput.Close()
  $stdout = $process.StandardOutput.ReadToEndAsync()
  $stderr = $process.StandardError.ReadToEndAsync()
  if (-not $process.WaitForExit(60000)) {
    Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
    throw "cmd.exe /c $Line did not exit within 60 s"
  }
  # javaw.exe shows a launcher error, such as an unreadable jar, in a dialog and holds the output.
  if (-not ($stdout.Wait(60000) -and $stderr.Wait(60000))) { throw "cmd.exe /c $Line started a Java that has not ended within 60 s" }
  [pscustomobject] @{ ExitCode = $process.ExitCode; Stdout = $stdout.Result; Stderr = $stderr.Result }
}

# Copies $Bundle's qlogg.cmd, with LauncherProbe as lib\qlogg.jar, into $Folder\qlogg, and
# $Bundle's runtime unless $NoRuntime. Returns the copy's qlogg folder.
function New-ProbeTree([string] $Bundle, [string] $Folder, [switch] $NoRuntime) {
  $tree = Join-Path $Folder 'qlogg'
  New-Item -ItemType Directory -Path (Join-Path $tree 'lib') -Force | Out-Null
  Copy-Item -LiteralPath (Join-Path $Bundle 'qlogg.cmd') -Destination $tree
  Copy-Item -LiteralPath $probeJar -Destination (Join-Path $tree 'lib\qlogg.jar')
  if (-not $NoRuntime) { Copy-Item -LiteralPath (Join-Path $Bundle 'runtime') -Destination (Join-Path $tree 'runtime') -Recurse }
  $tree
}

# Runs $Tree\qlogg.cmd with the raw argument text $Arguments and returns LauncherProbe's lines.
function Invoke-Probe([string] $Tree, [string] $Arguments, [hashtable] $Environment) {
  $out = Join-Path $work "probe-$([guid]::NewGuid()).txt"
  $Environment['QLOGG_PROBE_OUT'] = $out
  $result = Invoke-Cmd "`"$(Join-Path $Tree 'qlogg.cmd')`" $Arguments" $Environment
  if ($result.ExitCode -ne 0) { throw "qlogg.cmd in $Tree exited $($result.ExitCode): $($result.Stderr)" }
  # qlogg.cmd returns once javaw starts; the probe writes its file after.
  $deadline = (Get-Date).AddSeconds(60)
  while (-not (Test-Path -LiteralPath $out) -and (Get-Date) -lt $deadline) { Start-Sleep -Milliseconds 100 }
  if (-not (Test-Path -LiteralPath $out)) { throw "LauncherProbe under $Tree wrote no $out within 60 s" }
  Get-Content -LiteralPath $out -Encoding utf8
}

# Fails unless $Lines name $JavaHome, $Tree\lib\qlogg.jar, the JVM options of qlogg.exe plus
# -Dqlogg.launcher=cmd and -Dqlogg.terminal=false, and exactly $Expected as the arguments the bootstrap reads.
function Assert-Probe([string[]] $Lines, [string] $Tree, [string] $JavaHome, [string[]] $Expected) {
  $want = @("home=$JavaHome", "jar=$(Join-Path $Tree 'lib\qlogg.jar')", 'opt=--enable-native-access=ALL-UNNAMED', 'opt=-XX:MaxRAMPercentage=50', 'opt=-Xms64m', 'opt=-XX:GCTimeRatio=1', 'opt=-Dqlogg.launcher=cmd', 'opt=-Dqlogg.terminal=false')
  foreach ($arg in $Expected) { $want += "arg=$arg" }
  $got = $Lines -join "`n"
  if ($got -cne ($want -join "`n")) { throw "qlogg.cmd in $Tree passed`n$got`nexpected`n$($want -join "`n")" }
}

$cmdArguments = @('-m', '+3:2', 'a b.txt', 'x&y.txt', 'c^d.txt', '100%.txt', '5%x%.txt', 'bang!.txt', '(p).txt', "it's.txt", '')
# Each argument quoted, as typed at a command prompt.
$cmdLine = ($cmdArguments | ForEach-Object { "`"$_`"" }) -join ' '

# qlogg.cmd from a folder named $FolderName passes the arguments unchanged to the runtime beside
# it, ahead of JAVA_HOME.
function Test-CmdArguments([string] $Bundle, [string] $FolderName) {
  $tree = New-ProbeTree $Bundle (Join-Path $work "cmd\$FolderName")
  $lines = Invoke-Probe $tree $cmdLine @{ JAVA_HOME = $jdk }
  Assert-Probe $lines $tree (Join-Path $tree 'runtime') $cmdArguments
  Write-Output "PASS: qlogg.cmd in '$FolderName' passed $($cmdArguments.Count) arguments to its runtime"
}

# Without a runtime folder qlogg.cmd takes JAVA_HOME, else javaw.exe on PATH, else exits 1.
function Test-CmdJavaOrder([string] $Bundle) {
  $tree = New-ProbeTree $Bundle (Join-Path $work 'cmd\no runtime') -NoRuntime
  $system = Join-Path $env:SystemRoot 'System32'
  $empty = New-Item -ItemType Directory -Path (Join-Path $work 'cmd\empty') -Force
  $lines = Invoke-Probe $tree '"a b.txt"' @{ JAVA_HOME = $jdk; PATH = $system }
  Assert-Probe $lines $tree $jdk @('a b.txt')
  $lines = Invoke-Probe $tree '"a b.txt"' @{ JAVA_HOME = $empty.FullName; PATH = "$jdk\bin;$system" }
  Assert-Probe $lines $tree $jdk @('a b.txt')
  $result = Invoke-Cmd "`"$(Join-Path $tree 'qlogg.cmd')`"" @{ JAVA_HOME = $null; PATH = $system }
  if ($result.ExitCode -ne 1) { throw "qlogg.cmd without Java exited $($result.ExitCode)" }
  if (-not $result.Stderr.Contains('QLogg needs Java 21')) { throw "qlogg.cmd without Java wrote: $($result.Stderr)" }
  Write-Output 'PASS: qlogg.cmd took JAVA_HOME, then PATH, and exited 1 without Java'
}

# qlogg.cmd -v prints the bundle's version to this console as its first line.
function Test-CmdVersion([string] $Bundle) {
  $result = Invoke-Cmd "`"$(Join-Path $Bundle 'qlogg.cmd')`" -v" @{}
  $want = "qlogg $version"
  $first = ($result.Stdout -split "`r?`n")[0]
  if ($first -cne $want) { throw "qlogg.cmd -v printed [$($result.Stdout)] [$($result.Stderr)], expected $want" }
  Write-Output "PASS: qlogg.cmd -v printed $want"
}

# Returns LauncherProbe's lines from $Out, written after qlogg.cmd returns.
function Wait-Probe([string] $Out) {
  $deadline = (Get-Date).AddSeconds(60)
  while (-not (Test-Path -LiteralPath $Out) -and (Get-Date) -lt $deadline) { Start-Sleep -Milliseconds 100 }
  if (-not (Test-Path -LiteralPath $Out)) { throw "LauncherProbe wrote no $Out within 60 s" }
  Get-Content -LiteralPath $Out -Encoding utf8
}

# A folder holding mark.cmd, which writes marker.txt beside itself when run. An argument
# `a&mark` runs it if any cmd.exe acts on the &.
function New-MarkFolder([string] $Folder) {
  New-Item -ItemType Directory -Path $Folder -Force | Out-Null
  Set-Content -LiteralPath (Join-Path $Folder 'mark.cmd') -Value "@>`"%~dp0marker.txt`" echo ran`r`n" -NoNewline
  $Folder
}

# Fails when $Folder holds marker.txt or l.txt, which a cmd.exe acting on & | > creates.
function Assert-NoMarker([string] $Folder, [string] $Case) {
  # A command after & runs once the script returns; give it time.
  Start-Sleep -Seconds 2
  foreach ($name in @('marker.txt', 'l.txt')) {
    if (Test-Path -LiteralPath (Join-Path $Folder $name)) { throw "$Case ran a command: $name exists" }
  }
}

# Explorer passes a dropped path without quotes unless it holds a space, through ShellExecute,
# which starts cmd.exe /c ""<qlogg.cmd>" <arguments>". qlogg.cmd must pass each name intact,
# and no command after an & may run.
function Test-CmdExplorer([string] $Bundle) {
  $folder = New-MarkFolder (Join-Path $work 'cmd\explorer')
  $tree = New-ProbeTree $Bundle $folder
  $out = Join-Path $work "probe-$([guid]::NewGuid()).txt"
  $env:QLOGG_PROBE_OUT = $out
  # Defined, so a cmd.exe that expands g%h%.txt changes the name.
  $env:h = 'expanded'
  try {
    $e = [char] 0xe9
    $text = "$folder\a&mark c^d.txt e!f.txt g%h%.txt (p).txt caf$e.txt `"x y&mark.txt`""
    $launch = Start-Process -FilePath (Join-Path $tree 'qlogg.cmd') -ArgumentList $text -WorkingDirectory $folder -WindowStyle Hidden -PassThru
    if (-not $launch.WaitForExit(60000)) { throw "qlogg.cmd through ShellExecute did not exit within 60 s" }
    $lines = Wait-Probe $out
  } finally {
    Remove-Item Env:QLOGG_PROBE_OUT, Env:h -ErrorAction SilentlyContinue
  }
  Assert-NoMarker $folder 'qlogg.cmd through ShellExecute'
  Assert-Probe $lines $tree (Join-Path $tree 'runtime') @("$folder\a&mark", 'c^d.txt', 'e!f.txt', 'g%h%.txt', '(p).txt', "caf$e.txt", 'x y&mark.txt')
  Write-Output 'PASS: qlogg.cmd through ShellExecute passed unquoted & ^ ! % names intact and ran no command'
}

# Runs $Text as a line typed at a command prompt in $Folder: cmd.exe without /c reads it from
# standard input. Returns LauncherProbe's lines.
function Invoke-Prompt([string] $Folder, [string] $Text) {
  $out = Join-Path $work "probe-$([guid]::NewGuid()).txt"
  $info = New-Object System.Diagnostics.ProcessStartInfo $env:ComSpec
  # Without /q: under /q, echo on has no effect and qlogg.cmd refuses to run.
  $info.Arguments = '/d'
  $info.UseShellExecute = $false
  $info.WorkingDirectory = $Folder
  $info.RedirectStandardInput = $true
  $info.RedirectStandardOutput = $true
  $info.RedirectStandardError = $true
  $info.Environment['QLOGG_PROBE_OUT'] = $out
  $process = [System.Diagnostics.Process]::Start($info)
  $stdout = $process.StandardOutput.ReadToEndAsync()
  $stderr = $process.StandardError.ReadToEndAsync()
  $process.StandardInput.Write("$Text`r`nexit`r`n")
  $process.StandardInput.Close()
  if (-not $process.WaitForExit(60000)) {
    Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
    throw "cmd.exe reading $Text did not exit within 60 s"
  }
  if (-not ($stdout.Wait(60000) -and $stderr.Wait(60000))) { throw "cmd.exe reading $Text started a Java that has not ended within 60 s" }
  if ($stderr.Result) { Write-Output "prompt stderr: $($stderr.Result)" }
  Wait-Probe $out
}

# At a command prompt, escaped and quoted arguments reach Java as cmd.exe passed them to
# qlogg.cmd, and nothing in them runs.
function Test-CmdPrompt([string] $Bundle) {
  $folder = New-MarkFolder (Join-Path $work 'cmd\prompt & 100%')
  $tree = New-ProbeTree $Bundle $folder
  $script = "`"$(Join-Path $tree 'qlogg.cmd')`""
  $lines = Invoke-Prompt $folder "$script a^&mark c^^d.txt e!f.txt g%q9z%.txt i^|mark k^>l.txt `"x&y.txt`" (p).txt"
  Assert-NoMarker $folder 'qlogg.cmd at a prompt'
  Assert-Probe $lines $tree (Join-Path $tree 'runtime') @('a&mark', 'c^d.txt', 'e!f.txt', 'g%q9z%.txt', 'i|mark', 'k>l.txt', 'x&y.txt', '(p).txt')
  $lines = Invoke-Prompt $folder "$script $cmdLine"
  Assert-Probe $lines $tree (Join-Path $tree 'runtime') $cmdArguments
  Write-Output 'PASS: qlogg.cmd at a prompt passed escaped & ^ | > and quoted arguments intact and ran no command'
}

# Returns the javaw.exe running qlogg.jar that is not in $Before, waiting up to 60 s.
function Wait-NewJavaw([int[]] $Before) {
  $deadline = (Get-Date).AddSeconds(60)
  while ((Get-Date) -lt $deadline) {
    $new = Get-CimInstance Win32_Process -Filter "Name = 'javaw.exe'" |
      Where-Object { $_.CommandLine -like '*qlogg.jar*' -and $_.ExecutablePath -like '*\javaw.exe' -and $Before -notcontains [int] $_.ProcessId } |
      Select-Object -First 1
    if ($new) { return $new }
    Start-Sleep -Milliseconds 100
  }
  throw 'no new javaw.exe running qlogg.jar within 60 s'
}

function Get-JavawIds { @(Get-CimInstance Win32_Process -Filter "Name = 'javaw.exe'" | ForEach-Object { [int] $_.ProcessId }) }

# Stops each qlogg.exe and javaw.exe whose command line holds $Text, or that is $Javaw.
function Stop-QLogg([string] $Text, $Javaw) {
  if ($Javaw) { Stop-Process -Id $Javaw.ProcessId -Force -ErrorAction SilentlyContinue }
  Get-CimInstance Win32_Process -Filter "Name = 'qlogg.exe' OR Name = 'javaw.exe'" |
    Where-Object { $_.CommandLine -and $_.CommandLine.Contains($Text) } |
    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
}

# Names outside the ANSI code page beside the decoys their lossy forms match: a CJK name beside
# zz.txt, which ??.txt matches as a wildcard, and a fullwidth a (U+FF41) beside a.txt, its
# best-fit form. Each goes through each launcher unquoted, as a drop passes it, and quoted, by
# ShellExecute and from a console (a UTF-8 batch file under code page 65001), with -l -d 2:
# QLogg logs the named file as a command-line file and no log names a decoy.
function Test-UnicodeNames([string] $Bundle) {
  $folder = Join-Path $work 'unicode'
  New-Item -ItemType Directory -Path $folder -Force | Out-Null
  $names = @("$([char]0x65E5)$([char]0x672C).txt", "$([char]0xFF41).txt")
  foreach ($file in ($names + @('zz.txt', 'a.txt'))) { Set-Content -LiteralPath (Join-Path $folder $file) -Value 'mock line' }
  $decoys = @((Join-Path $folder 'zz.txt'), (Join-Path $folder 'a.txt'))
  $n = 0
  foreach ($exeName in @('qlogg.exe', 'qlogg.cmd')) {
    foreach ($name in $names) {
      $path = Join-Path $folder $name
      foreach ($arg in @($name, "`"$path`"")) {
        foreach ($via in @('ShellExecute', 'console')) {
          $n++
          $settings = Join-Path $env:LOCALAPPDATA "qlogg-ci\unicode-$n"
          if (Test-Path $settings) { Remove-Item -Recurse -Force $settings }
          $logFile = Join-Path $settings 'logs\qlogg.log'
          $exe = Join-Path $Bundle $exeName
          $line = "-l -d 2 --settings `"$settings`" $arg"
          $before = Get-JavawIds
          $console = $null
          $javaw = $null
          if ($via -eq 'ShellExecute') {
            Start-Process -FilePath $exe -ArgumentList $line -WorkingDirectory $folder | Out-Null
          } else {
            $bat = Join-Path $work "unicode-$n.cmd"
            [System.IO.File]::WriteAllText($bat, "@chcp 65001 >nul`r`n@`"$exe`" $line`r`n", (New-Object System.Text.UTF8Encoding $false))
            # Not -Wait: it waits for every descendant. A batch waits for qlogg.exe until it ends.
            $console = Start-Process -FilePath $env:ComSpec -ArgumentList @('/d', '/c', "`"$bat`"") -WorkingDirectory $folder -NoNewWindow -PassThru
          }
          try {
            if ($exeName -eq 'qlogg.cmd') { $javaw = Wait-NewJavaw $before }
            Wait-LogLine $logFile 'Main window open'
            Wait-LogLine $logFile "Command-line file: $path"
            $text = Read-Log $logFile
          } finally {
            Stop-QLogg $settings $javaw
          }
          if ($console -and -not $console.WaitForExit(60000)) { throw "unicode-$n.cmd did not exit within 60 s" }
          $label = "$exeName $via $arg"
          if (-not $text.Contains("Command-line file: $path")) { throw "$label`: the log lacks [Command-line file: $path]:`n$text" }
          foreach ($decoy in $decoys) {
            if ($text.Contains($decoy)) { throw "$label named the decoy ${decoy}:`n$text" }
          }
          Write-Output "PASS: $label`: Command-line file: $path"
        }
      }
    }
  }
}

# A qlogg.exe launch with an unquoted CJK name while an instance runs hands the name over: the
# launch exits 0, the running instance takes one file, and its window title then names the file.
function Test-UnicodeHandoff([string] $Bundle) {
  $folder = Join-Path $work 'unicode'
  $name = "$([char]0x65E5)$([char]0x672C).txt"
  $settings = Join-Path $env:LOCALAPPDATA 'qlogg-ci\unicode-handoff'
  if (Test-Path $settings) { Remove-Item -Recurse -Force $settings }
  $logFile = Join-Path $settings 'logs\qlogg.log'
  $exe = Join-Path $Bundle 'qlogg.exe'
  $primary = Start-Process -FilePath $exe -ArgumentList "-l --settings `"$settings`"" -PassThru
  $title = ''
  try {
    Wait-LogLine $logFile 'Main window open'
    $second = Start-Process -FilePath $exe -ArgumentList "--settings `"$settings`" $name" -WorkingDirectory $folder -PassThru
    $null = $second.Handle
    $ended = $second.WaitForExit(60000)
    if (-not $ended) { Stop-Process -Id $second.Id -Force -ErrorAction SilentlyContinue }
    Wait-LogLine $logFile 'Handoff of 1 files'
    $deadline = (Get-Date).AddSeconds(30)
    while (-not $title.Contains($name) -and (Get-Date) -lt $deadline) {
      Start-Sleep -Milliseconds 200
      $title = (Get-Process -Id $primary.Id).MainWindowTitle
    }
    $text = Read-Log $logFile
  } finally {
    Stop-Process -Id $primary.Id -Force -ErrorAction SilentlyContinue
  }
  if (-not $ended) { throw 'the second launch did not exit within 60 s' }
  if ($second.ExitCode -ne 0) { throw "the second launch exited $($second.ExitCode)" }
  if (-not $text.Contains('Handoff of 1 files taken')) { throw "the running instance took no handoff:`n$text" }
  if (-not $title.Contains($name)) { throw "the running instance's title is [$title], not naming $name" }
  Write-Output "PASS: a qlogg.exe launch with an unquoted CJK name handed it to the running instance, titled [$title], and exited 0"
}

# Removes the 8.3 short name of $Path and of each folder above it that has one, leaving the
# volume's 8dot3name setting as it is.
function Remove-ShortNames([string] $Path) {
  Write-Output "C: 8dot3name: $((Invoke-Cmd 'fsutil 8dot3name query C:' @{}).Stdout.Trim())"
  $item = Get-Item -LiteralPath $Path
  while ($item.Parent) {
    $short = Split-Path -Leaf ([ShortPath]::Of($item.FullName))
    if ($short -ne $item.Name) {
      $result = Invoke-Cmd "fsutil file setshortname `"$($item.FullName)`" `"`"" @{}
      if ($result.ExitCode -ne 0) { throw "fsutil file setshortname $($item.FullName) exited $($result.ExitCode): $($result.Stdout)" }
      Write-Output "Removed short name $short of $($item.FullName)"
    }
    $item = $item.Parent
  }
}

# Runs $Exe -v with its output redirected. Returns whether it exited within 60 s, its exit code,
# its output and the text of the windows it showed.
function Invoke-ExeVersion([string] $Exe, [string] $Name) {
  $out = Join-Path $work "$Name-v.out"
  $err = Join-Path $work "$Name-v.err"
  $process = Start-Process -FilePath $Exe -ArgumentList '-v' -RedirectStandardOutput $out -RedirectStandardError $err -PassThru
  # ExitCode reads null unless the handle was taken while the process ran.
  $null = $process.Handle
  $ended = $process.WaitForExit(60000)
  $texts = ''
  if (-not $ended) {
    $texts = [WindowText]::Of($process.Id)
    Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
  }
  [pscustomobject] @{ Ended = $ended; ExitCode = $process.ExitCode; Stdout = [IO.File]::ReadAllText($out).Trim(); Stderr = [IO.File]::ReadAllText($err).Trim(); Windows = $texts }
}

# Starts $Exe (qlogg.exe, or javaw.exe with $Arguments ahead of QLogg's) on the mock log with
# settings $Name and records whether QLogg's main window opens within 60 s, with QLogg's stderr
# and log when it does not.
function Measure-Window([string] $Exe, [string[]] $Arguments, [string] $Name) {
  $settings = Join-Path $work "settings-$Name"
  $err = Join-Path $work "$Name.err"
  $process = Start-Process -FilePath $Exe -ArgumentList ($Arguments + @('-l', '--settings', "`"$settings`"", "`"$log`"")) -RedirectStandardError $err -PassThru
  $null = $process.Handle
  $logFile = Join-Path $settings 'logs\qlogg.log'
  try {
    Wait-LogLine $logFile 'Main window open'
    $text = Read-Log $logFile
    $texts = if ($process.HasExited) { "exited $($process.ExitCode)" } else { [WindowText]::Of($process.Id) }
  } finally {
    Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
    $process.WaitForExit(10000) | Out-Null
  }
  $opened = $text.Contains('Main window open')
  $detail = if ($opened) { '' } else { "`nwindows or exit: $texts`nstderr: $([IO.File]::ReadAllText($err).Trim())`nlog:`n$text" }
  Write-Output "MEASURED: $Name main window opened $opened$detail"
}

# The bundle copied to C:\gate\<CJK>\qlogg. First, with the folder's 8.3 short name, javaw.exe
# runs the jar with the runtime and jar both named by their short paths. Then, with the short names
# on that path removed so no form of it is in the ANSI code page, the runtime's java.exe -version
# is recorded, and qlogg.exe started with the runtime in the folder, then with the runtime moved
# aside, JAVA_HOME naming $Bundle's runtime and stderr redirected, must show the dialog naming the
# folder and exit 1 once it closes; the redirected stderr must hold the message as UTF-8.
function Test-NonAnsiFolder([string] $Bundle) {
  $gate = 'C:\gate'
  $tree = Join-Path $gate "$([char]0x65E5)$([char]0x672C)\qlogg"
  if (Test-Path -LiteralPath $gate) { Remove-Item -LiteralPath $gate -Recurse -Force }
  New-Item -ItemType Directory -Path $tree | Out-Null
  try {
    Get-ChildItem -LiteralPath $Bundle | ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination $tree -Recurse }
    $exe = Join-Path $tree 'qlogg.exe'
    $runtime = Join-Path $tree 'runtime'
    $short = [ShortPath]::Of($tree)
    Write-Output "Short form of $tree`: $short"
    if ($short -ne $tree) {
      Measure-Window (Join-Path $short 'runtime\bin\javaw.exe') @('-jar', "`"$short\lib\qlogg.jar`"") 'non-ansi-short-path'
    }

    Remove-ShortNames $tree
    $short = [ShortPath]::Of((Join-Path $tree 'lib\qlogg.jar'))
    if (-not $short.Contains($tree)) { throw "$tree\lib\qlogg.jar keeps the short form $short" }
    $java = & (Join-Path $runtime 'bin\java.exe') -version 2>&1 | ForEach-Object { "$_" }
    Write-Output "MEASURED: java.exe -version from the runtime in $tree exited $LASTEXITCODE`n$($java -join "`n")"
    # The step's exit status is the last native command's.
    $global:LASTEXITCODE = 0
    $want = "$tree holds characters that Windows cannot represent in the system code page, and QLogg cannot start from such a folder. Move QLogg to a folder without those characters."
    $dialog = Get-ExeDialog $exe $want
    if ($dialog.Texts.IndexOf($want, [StringComparison]::OrdinalIgnoreCase) -lt 0) { throw "qlogg.exe with the runtime in $tree showed [$($dialog.Texts)], expected [$want]" }
    if (-not $dialog.Ended -or $dialog.ExitCode -ne 1) { throw "qlogg.exe with the runtime in $tree ended $($dialog.Ended), exit $($dialog.ExitCode) after its dialog closed" }

    Move-Item -LiteralPath $runtime -Destination (Join-Path $tree 'runtime-aside')
    $err = Join-Path $work 'non-ansi.err'
    $savedHome = $env:JAVA_HOME
    $env:JAVA_HOME = Join-Path $Bundle 'runtime'
    try { $dialog = Get-ExeDialog $exe $want $err }
    finally { $env:JAVA_HOME = $savedHome }
    $stderr = [IO.File]::ReadAllText($err, [Text.Encoding]::UTF8).Trim()
    if ($dialog.Texts.IndexOf($want, [StringComparison]::OrdinalIgnoreCase) -lt 0) { throw "qlogg.exe in $tree with JAVA_HOME showed [$($dialog.Texts)], expected [$want]" }
    if (-not $dialog.Ended -or $dialog.ExitCode -ne 1) { throw "qlogg.exe in $tree with JAVA_HOME ended $($dialog.Ended), exit $($dialog.ExitCode) after its dialog closed" }
    if ($stderr -ne $want) { throw "qlogg.exe in $tree wrote [$stderr] to stderr, expected [$want]" }
    Write-Output "PASS: qlogg.exe in $tree, which has no short name, showed [$want] with the runtime in the folder and through JAVA_HOME, wrote it to stderr and exited 1"
  } finally {
    Remove-Item -LiteralPath $gate -Recurse -Force -ErrorAction SilentlyContinue
  }
}

# Starts $Exe with no arguments, standard error redirected to $ErrFile when given, and returns
# the text of its windows once they hold $Want, waiting up to 30 s. Closes the dialog and returns
# its exit code, or kills the process when it stays.
function Get-ExeDialog([string] $Exe, [string] $Want, [string] $ErrFile) {
  $process = if ($ErrFile) { Start-Process -FilePath $Exe -RedirectStandardError $ErrFile -PassThru } else { Start-Process -FilePath $Exe -PassThru }
  $null = $process.Handle
  $texts = ''
  try {
    $deadline = (Get-Date).AddSeconds(30)
    while ($texts.IndexOf($Want, [StringComparison]::OrdinalIgnoreCase) -lt 0 -and -not $process.HasExited -and (Get-Date) -lt $deadline) {
      Start-Sleep -Milliseconds 200
      $texts = [WindowText]::Of($process.Id)
    }
    $null = $process.CloseMainWindow()
    $ended = $process.WaitForExit(10000)
  } finally {
    Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
  }
  [pscustomobject] @{ Texts = $texts; Ended = $ended; ExitCode = $process.ExitCode }
}

# qlogg.vmoptions beside $Bundle's qlogg.exe, written UTF-8 with a BOM and CRLF: a comment, a
# blank line, an indented -Xmx1280m and -XX:+PrintFlagsFinal; -v must print MaxHeapSize
# 1342177280, so the file's -Xmx wins over the built-in -XX:MaxRAMPercentage=50, then the version.
# A line over 4096 bytes, -Xmx64m (under the 128m bound) and an option HotSpot rejects each show a
# dialog naming the file and exit 1. A qlogg.vmoptions in the current directory is not read.
function Test-VmOptions([string] $Bundle) {
  $exe = Join-Path $Bundle 'qlogg.exe'
  $file = Join-Path $Bundle 'qlogg.vmoptions'
  $bom = New-Object System.Text.UTF8Encoding $true
  try {
    [IO.File]::WriteAllText($file, "# mock heap`r`n`r`n  -Xmx1280m  `r`n-XX:+PrintFlagsFinal`r`n", $bom)
    $v = Invoke-ExeVersion $exe 'vmoptions'
    $heap = ($v.Stdout -split "`r?`n" | Where-Object { $_ -match '\bMaxHeapSize\b' }) -join ' '
    $last = ($v.Stdout -split "`r?`n")[-1]
    if (-not $v.Ended -or $v.ExitCode -ne 0) { throw "qlogg.exe -v with $file ended $($v.Ended), exit $($v.ExitCode), stderr [$($v.Stderr)], windows [$($v.Windows)]" }
    if ($heap -notmatch 'MaxHeapSize\s+=\s+1342177280\s') { throw "qlogg.exe -v with -Xmx1280m in $file printed MaxHeapSize [$heap]" }
    if ($last -cne "qlogg $version") { throw "qlogg.exe -v with $file ended its output with [$last]" }

    [IO.File]::WriteAllText($file, "# mock`r`n-D$('x' * 5000)`r`n", $bom)
    $want = "QLogg cannot read $file, line 2: the line is over 4096 bytes."
    $dialog = Get-ExeDialog $exe $want
    if ($dialog.Texts.IndexOf($want, [StringComparison]::OrdinalIgnoreCase) -lt 0) { throw "qlogg.exe with a long line showed [$($dialog.Texts)], expected [$want]" }
    if (-not $dialog.Ended -or $dialog.ExitCode -ne 1) { throw "qlogg.exe with a long line ended $($dialog.Ended), exit $($dialog.ExitCode) after its dialog closed" }

    [IO.File]::WriteAllText($file, "-Xmx64m`r`n", $bom)
    $ram = [math]::Floor((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory / 1MB)
    $want = "QLogg cannot read $file, line 1: -Xmx64m is out of range: 128m to "
    $dialog = Get-ExeDialog $exe $want
    if ($dialog.Texts.IndexOf($want, [StringComparison]::OrdinalIgnoreCase) -lt 0) { throw "qlogg.exe with -Xmx64m showed [$($dialog.Texts)], expected [$want<n>m.]" }
    Write-Output "MEASURED: qlogg.exe with -Xmx64m showed [$($dialog.Texts)]; Win32_ComputerSystem TotalPhysicalMemory $ram MiB"
    if (-not $dialog.Ended -or $dialog.ExitCode -ne 1) { throw "qlogg.exe with -Xmx64m ended $($dialog.Ended), exit $($dialog.ExitCode) after its dialog closed" }

    [IO.File]::WriteAllText($file, "-XX:+QLoggMockOption`r`n", $bom)
    $want = "QLogg could not start Java with the options in $file."
    $dialog = Get-ExeDialog $exe $want
    if ($dialog.Texts.IndexOf($want, [StringComparison]::OrdinalIgnoreCase) -lt 0) { throw "qlogg.exe with an unknown option showed [$($dialog.Texts)], expected [$want]" }
    if (-not $dialog.Ended -or $dialog.ExitCode -ne 1) { throw "qlogg.exe with an unknown option ended $($dialog.Ended), exit $($dialog.ExitCode) after its dialog closed" }
  } finally {
    Remove-Item -LiteralPath $file -Force -ErrorAction SilentlyContinue
  }

  $folder = Join-Path $work 'vmoptions-cwd'
  New-Item -ItemType Directory -Path $folder -Force | Out-Null
  [IO.File]::WriteAllText((Join-Path $folder 'qlogg.vmoptions'), "-XX:+QLoggMockOption`r`n", $bom)
  Push-Location $folder
  try { $v = Invoke-ExeVersion $exe 'vmoptions-cwd' }
  finally { Pop-Location }
  if ($v.Stdout -cne "qlogg $version") { throw "qlogg.exe -v from $folder printed [$($v.Stdout)] [$($v.Stderr)], windows [$($v.Windows)]" }
  Write-Output "PASS: qlogg.vmoptions set MaxHeapSize 1342177280 through -v, a long line, -Xmx64m and an unknown option each showed a dialog naming the file and exited 1, and the file in the current directory was not read"
}

# A CJK name typed after each launcher at a command prompt in a new console, which has the
# system's OEM code page (no chcp 65001): cmd.exe /k runs a line given in UTF-16 as it runs a
# typed one. The result is recorded.
function Test-TypedName([string] $Bundle) {
  $folder = Join-Path $work 'unicode'
  $name = "$([char]0x65E5)$([char]0x672C).txt"
  $path = Join-Path $folder $name
  foreach ($exeName in @('qlogg.exe', 'qlogg.cmd')) {
    $kind = $exeName.Substring(6)
    $settings = Join-Path $env:LOCALAPPDATA "qlogg-ci\typed-$kind"
    if (Test-Path $settings) { Remove-Item -Recurse -Force $settings }
    $logFile = Join-Path $settings 'logs\qlogg.log'
    $cpFile = Join-Path $work "typed-$kind-cp.txt"
    $exe = Join-Path $Bundle $exeName
    $before = Get-JavawIds
    $javaw = $null
    $line = "/d /k `"chcp >`"$cpFile`" & `"$exe`" -l -d 2 --settings `"$settings`" $name & exit`""
    $console = Start-Process -FilePath $env:ComSpec -ArgumentList $line -WorkingDirectory $folder -PassThru
    try {
      if ($exeName -eq 'qlogg.cmd') { $javaw = Wait-NewJavaw $before }
      Wait-LogLine $logFile 'Main window open'
      Wait-LogLine $logFile "Command-line file: $path"
      $text = Read-Log $logFile
    } finally {
      Stop-QLogg $settings $javaw
    }
    if (-not $console.WaitForExit(60000)) { throw "the $exeName console did not exit within 60 s" }
    $codePage = (Get-Content -LiteralPath $cpFile -Raw).Trim()
    if ($codePage.Contains('65001')) { throw "the new console has code page 65001: $codePage" }
    $opened = $text.Contains("Command-line file: $path")
    $lines = ($text -split "`r?`n" | Where-Object { $_ -match 'Command-line|argument|not opened|unopened' }) -join "`n"
    Write-Output "MEASURED: $exeName typed under [$codePage]: opened $opened`n$lines"
  }
}

# A batch file calls qlogg.cmd with its output captured through a pipe. The caller's echo state
# holds after the call, and the pipe ends once QLogg's window is open, with QLogg still running.
function Test-CmdCall([string] $Bundle) {
  $folder = Join-Path $work 'call'
  New-Item -ItemType Directory -Path $folder -Force | Out-Null
  foreach ($echo in @('on', 'off')) {
    $settings = Join-Path $env:LOCALAPPDATA "qlogg-ci\call-$echo"
    if (Test-Path $settings) { Remove-Item -Recurse -Force $settings }
    $bat = Join-Path $folder "call-$echo.bat"
    $text = ''
    if ($echo -eq 'off') { $text += "@echo off`r`n" }
    $text += "call `"$(Join-Path $Bundle 'qlogg.cmd')`" -l --settings `"$settings`" `"$log`"`r`nrem after-marker`r`necho`r`n"
    [System.IO.File]::WriteAllText($bat, $text, (New-Object System.Text.ASCIIEncoding))
    $info = New-Object System.Diagnostics.ProcessStartInfo $env:ComSpec
    $info.Arguments = "/d /c `"$bat`""
    $info.WorkingDirectory = $folder
    $info.UseShellExecute = $false
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $before = Get-JavawIds
    $process = [System.Diagnostics.Process]::Start($info)
    $stdout = $process.StandardOutput.ReadToEndAsync()
    $stderr = $process.StandardError.ReadToEndAsync()
    $child = Wait-NewJavaw $before
    try {
      if (-not $process.WaitForExit(60000)) { throw "call-$echo.bat did not exit within 60 s" }
      $ended = $stdout.Wait(60000) -and $stderr.Wait(60000)
      $running = -not (Get-Process -Id $child.ProcessId -ErrorAction SilentlyContinue).HasExited
      # The handles close in the turn that opens the window; the log line follows on a later turn.
      Wait-LogLine (Join-Path $settings 'logs\qlogg.log') 'Main window open'
      $appLog = Read-Log (Join-Path $settings 'logs\qlogg.log')
    } finally {
      Stop-Process -Id $child.ProcessId -Force -ErrorAction SilentlyContinue
    }
    if (-not $ended) { throw "call-$echo.bat: the pipe did not end within 60 s of the call" }
    if (-not $running) { throw "call-$echo.bat: QLogg exited before the pipe ended:`n$appLog" }
    if (-not $appLog.Contains('Main window open')) { throw "call-$echo.bat: QLogg opened no window:`n$appLog" }
    $out = $stdout.Result
    $echoed = $out.Contains('>rem after-marker')
    if (($echo -eq 'on') -ne $echoed) { throw "call-$echo.bat: echo is not $echo after the call:`n$out" }
    Write-Output "PASS: call from a batch with echo $echo kept it $echo, and the pipe ended while QLogg ran"
  }
}

$work = Join-Path $PWD 'bundle-run'
if (Test-Path $work) { Remove-Item -Recurse -Force $work }
$archive = Get-Item "dist\qlogg-*-$env:TARGET-portable.zip"
$version = $archive.Name.Substring(6, $archive.Name.Length - 6 - "-$env:TARGET-portable.zip".Length)
# QLOGG_HOME names an installed tree to check in place of the zip; the universal zip is then skipped.
if ($env:QLOGG_HOME) {
  New-Item -ItemType Directory -Path $work | Out-Null
  $bundle = (Resolve-Path $env:QLOGG_HOME).Path
} else {
  Expand-Archive -Path $archive.FullName -DestinationPath $work
  $bundle = (Resolve-Path (Join-Path $work 'qlogg')).Path
  if (-not (Test-Path -PathType Leaf (Join-Path $bundle 'portable.txt'))) { throw 'the zip lacks portable.txt' }
  if (Test-Path (Join-Path $bundle 'qlogg.conf')) { throw 'the zip holds qlogg.conf' }
}

$arch = & (Join-Path $bundle 'runtime\bin\java.exe') -XshowSettings:properties -version 2>&1 |
  ForEach-Object { "$_" } |
  Where-Object { $_ -match '^\s*os\.arch = ' } |
  ForEach-Object { ($_ -split '=', 2)[1].Trim() }
Write-Output "runtime os.arch=$arch, expected $env:EXPECTED_ARCH"
if ($arch -ne $env:EXPECTED_ARCH) { throw "runtime os.arch is $arch" }
$modules = & (Join-Path $bundle 'runtime\bin\java.exe') --list-modules
if (-not ($modules -match '^jdk\.charsets@')) { throw 'runtime lacks jdk.charsets' }
if (Test-Path (Join-Path $bundle 'runtime\bin\keytool.exe')) { throw 'runtime has keytool.exe' }

$log = Join-Path $work 'app.log'
Set-Content -Path $log -Value 'mock line'
$handed = Join-Path $work 'handed.log'
Set-Content -Path $handed -Value 'mock line'
Test-Exe (Join-Path $bundle 'qlogg.exe') (Join-Path $bundle 'runtime') $env:EXPECTED_MACHINE 'bundle'
Test-NoJava (Join-Path $bundle 'qlogg.exe') $env:EXPECTED_MACHINE 'bundle'
Test-LoneExe (Join-Path $bundle 'qlogg.exe') (Join-Path $bundle 'runtime')
Test-CmdLauncher (Join-Path $bundle 'qlogg.cmd') (Join-Path $bundle 'runtime\bin\javaw.exe') 'bundle-cmd'

$jdk = (Resolve-Path $env:JAVA_HOME).Path
$probeClasses = Join-Path $work 'probe-classes'
$bundleJar = Join-Path $bundle 'lib\qlogg.jar'
& (Join-Path $jdk 'bin\javac.exe') -cp $bundleJar -d $probeClasses 'qlogg-dist\src\test\java\io\github\ajdailey\qlogg\dist\LauncherProbe.java'
if ($LASTEXITCODE -ne 0) { throw "javac exited $LASTEXITCODE" }
# The probe reads the arguments through the bundle's own CmdArguments.
Push-Location $probeClasses
try { & (Join-Path $jdk 'bin\jar.exe') --extract --file $bundleJar 'io/github/ajdailey/qlogg/bootstrap/CmdArguments.class' }
finally { Pop-Location }
if ($LASTEXITCODE -ne 0) { throw "jar --extract exited $LASTEXITCODE" }
$probeJar = Join-Path $work 'probe.jar'
& (Join-Path $jdk 'bin\jar.exe') --create --file $probeJar --main-class io.github.ajdailey.qlogg.dist.LauncherProbe -C $probeClasses .
if ($LASTEXITCODE -ne 0) { throw "jar exited $LASTEXITCODE" }
Test-CmdArguments $bundle 'with space'
Test-CmdArguments $bundle 'amp & pct 100%'
Test-CmdJavaOrder $bundle
Test-CmdVersion $bundle
Test-CmdExplorer $bundle
Test-CmdPrompt $bundle
Test-UnicodeNames $bundle
Test-UnicodeHandoff $bundle
Test-CmdCall $bundle
Test-TypedName $bundle
if ($env:QLOGG_HOME) { return }
Test-NonAnsiFolder $bundle
Test-VmOptions $bundle

$universal = Get-ChildItem dist -Filter 'qlogg-*.zip' |
  Where-Object { $_.Name -notmatch '-(linux|macos|windows)-' } |
  Select-Object -First 1
if (-not $universal) { throw 'no universal zip in dist' }
$universalDir = Join-Path $work 'universal'
Expand-Archive -Path $universal.FullName -DestinationPath $universalDir
foreach ($name in @('qlogg.exe', 'register-associations.cmd')) {
  if (Test-Path (Join-Path $universalDir "qlogg\$name")) { throw "the universal zip holds $name" }
}
# The zip carries every target's SWT libraries, so its start unpacks none into
# the per-user cache, moved here to an empty folder.
$noCache = Join-Path $work 'no-cache'
New-Item -ItemType Directory -Path $noCache | Out-Null
$localAppData = $env:LOCALAPPDATA
$env:LOCALAPPDATA = $noCache
try {
  Test-CmdLauncher (Join-Path $universalDir 'qlogg\qlogg.cmd') (Join-Path $jdk 'bin\javaw.exe') 'universal-cmd'
} finally {
  $env:LOCALAPPDATA = $localAppData
}
if (Get-ChildItem $noCache -Recurse -Filter 'swt*.dll') { throw 'the universal zip unpacked SWT libraries' }
