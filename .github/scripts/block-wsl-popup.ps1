# Keeps the windows of the runner's agent and image off the windows-11-arm
# desktop for the rest of the job: one that opens takes the foreground from the
# test windows and covers them.
# - The runner's provisioning agent (provjobd.exe) starts wsl.exe every 30
#   seconds. About every third start opens a Windows Terminal window for up to
#   a minute. An Image File Execution Options entry makes Windows start a
#   windowless program in place of every wsl.exe; it exits with 1, as wsl.exe
#   does on this image.
# - The agent's console and the "System Properties" dialog the image leaves
#   open come to the front when a test window closes. They are hidden once.
# Fails when wsl.exe still runs or a covering window stays up.
$ErrorActionPreference = 'Stop'

$folder = Join-Path $env:ProgramData 'no-wsl'
$program = Join-Path $folder 'no-wsl.exe'
New-Item -ItemType Directory -Path $folder -Force | Out-Null
Add-Type -OutputType WindowsApplication -OutputAssembly $program -TypeDefinition @'
public static class NoWsl {
  public static int Main() { return 1; }
}
'@

$key = 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Image File Execution Options\wsl.exe'
New-Item -Path $key -Force | Out-Null
Set-ItemProperty -Path $key -Name Debugger -Value "`"$program`""

# A popup already open.
Get-Process -Name wsl, WindowsTerminal -ErrorAction SilentlyContinue |
  Stop-Process -Force -ErrorAction SilentlyContinue

$check = Start-Process wsl.exe -PassThru
$null = $check.Handle
if (-not $check.WaitForExit(30000) -or $check.ExitCode -ne 1 -or
    (Get-Process -Name wsl -ErrorAction SilentlyContinue)) {
  Write-Output '::error::wsl.exe still runs'
  exit 1
}
Write-Output 'wsl.exe opens no window'

Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;

public static class Covering {
  [DllImport("user32.dll", CharSet = CharSet.Unicode)]
  static extern IntPtr FindWindowEx(IntPtr parent, IntPtr after, string cls, string title);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr hwnd);
  [DllImport("user32.dll")] static extern bool ShowWindow(IntPtr hwnd, int command);

  // A window class, and its title or null for any title.
  static readonly string[][] Targets = {
    new string[] { "CASCADIA_HOSTING_WINDOW_CLASS", null },
    new string[] { "ConsoleWindowClass", null },
    new string[] { "#32770", "System Properties" },
  };

  // Hides every visible target window; returns how many were visible.
  public static int Hide() {
    int visible = 0;
    foreach (string[] target in Targets) {
      IntPtr hwnd = IntPtr.Zero;
      while ((hwnd = FindWindowEx(IntPtr.Zero, hwnd, target[0], target[1])) != IntPtr.Zero) {
        if (IsWindowVisible(hwnd)) {
          visible++;
          ShowWindow(hwnd, 0);
        }
      }
    }
    return visible;
  }
}
'@

$deadline = (Get-Date).AddSeconds(30)
while (($count = [Covering]::Hide()) -gt 0) {
  Write-Output "Hid $count covering windows"
  if ((Get-Date) -gt $deadline) {
    Write-Output '::error::A covering window is still up'
    exit 1
  }
  Start-Sleep -Milliseconds 200
}
exit 0
