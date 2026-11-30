# Defines Test-SmartScreenBlock for winget-install-test.ps1; dot-source it.

# Returns true when $Processes, the processes started after winget, include CHXSmartScreen.exe
# and no process whose name contains $Setup: winget started no setup while SmartScreen runs.
function Test-SmartScreenBlock([object[]] $Processes, [string] $Setup) {
  $smartScreen = $false
  foreach ($process in $Processes) {
    if ($process.Name -like "*$Setup*") { return $false }
    if ($process.Name -eq 'CHXSmartScreen.exe') { $smartScreen = $true }
  }
  return $smartScreen
}
