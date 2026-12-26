# Closes the Windows first-run privacy screen ("Choose privacy settings for
# your device") that the windows-11-arm image shows over the desktop at logon,
# before the job starts: a covered window can print an earlier frame. Sets the
# DisablePrivacyExperience policy, stops the wwahost.exe app server that draws
# the screen in explorer's Shell_OOBEProxy window, then presses Esc on the
# Start menu that opens when the screen closes. A desktop without the screen
# is left alone. Fails when the screen or the Start menu stays up.
$ErrorActionPreference = 'Stop'

Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;

public static class Desktop {
  [DllImport("user32.dll", CharSet = CharSet.Unicode)]
  static extern IntPtr FindWindow(string cls, string title);
  [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr hwnd, out int pid);
  [DllImport("user32.dll")] static extern void keybd_event(byte key, byte scan, uint flags, UIntPtr extra);

  public static bool PrivacyScreen() { return FindWindow("Shell_OOBEProxy", null) != IntPtr.Zero; }

  // The process id of the foreground window, 0 without one.
  public static int ForegroundPid() {
    int pid = 0;
    IntPtr hwnd = GetForegroundWindow();
    if (hwnd != IntPtr.Zero) { GetWindowThreadProcessId(hwnd, out pid); }
    return pid;
  }

  public static void PressEsc() {
    keybd_event(0x1B, 0, 0, UIntPtr.Zero);
    keybd_event(0x1B, 0, 2, UIntPtr.Zero);
  }
}
'@

# Waits up to $Seconds for $Done to return true.
function WaitFor([int]$Seconds, [scriptblock]$Done) {
  $deadline = (Get-Date).AddSeconds($Seconds)
  while (-not (& $Done)) {
    if ((Get-Date) -gt $deadline) { return $false }
    Start-Sleep -Milliseconds 200
  }
  return $true
}

function StartMenuForeground {
  $process = Get-Process -Id ([Desktop]::ForegroundPid()) -ErrorAction SilentlyContinue
  return $process -and ($process.ProcessName -in 'SearchHost', 'StartMenuExperienceHost')
}

if (-not [Desktop]::PrivacyScreen()) {
  Write-Output 'No privacy screen'
  exit 0
}

$policy = 'HKLM:\SOFTWARE\Policies\Microsoft\Windows\OOBE'
New-Item -Path $policy -Force | Out-Null
Set-ItemProperty -Path $policy -Name DisablePrivacyExperience -Value 1 -Type DWord

$session = (Get-Process -Id $PID).SessionId
$hosts = @(Get-CimInstance Win32_Process -Filter "Name = 'WWAHost.exe' AND SessionId = $session" |
    Where-Object { $_.CommandLine -match '-ServerName:App\.wwa' })
foreach ($process in $hosts) {
  Write-Output "Stopping wwahost.exe $($process.ProcessId)"
  Stop-Process -Id $process.ProcessId -Force
}
if (-not (WaitFor 30 { -not [Desktop]::PrivacyScreen() })) {
  Write-Output '::error::The privacy screen is still up'
  exit 1
}
Write-Output 'Privacy screen closed'

if (WaitFor 10 { StartMenuForeground }) {
  [Desktop]::PressEsc()
  if (-not (WaitFor 10 { -not (StartMenuForeground) })) {
    Write-Output '::error::The Start menu is still open'
    exit 1
  }
  Write-Output 'Start menu closed'
}
exit 0
