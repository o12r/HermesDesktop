# Adds an immediate custom action to the MSI that stops the running Hermes.exe from the install dir
# before files-in-use detection, so upgrades replace the old version without a "close the app" prompt.
param([Parameter(Mandatory=$true)][string]$Msi)
$ErrorActionPreference = 'Stop'
$inst = New-Object -ComObject WindowsInstaller.Installer
function Call($o,$m,$a){ $o.GetType().InvokeMember($m,'InvokeMethod',$null,$o,$a) }
$db = Call $inst 'OpenDatabase' @($Msi,1)
$v = Call $db 'OpenView' @("SELECT Action FROM CustomAction WHERE Action='StopRunningHermes'")
Call $v 'Execute' $null | Out-Null
if (Call $v 'Fetch' $null) {
  Call $v 'Close' $null | Out-Null
  foreach ($q in @("DELETE FROM CustomAction WHERE Action='StopRunningHermes'","DELETE FROM InstallExecuteSequence WHERE Action='StopRunningHermes'")) { $d = Call $db 'OpenView' @($q); Call $d 'Execute' $null | Out-Null; Call $d 'Close' $null | Out-Null }
} else { Call $v 'Close' $null | Out-Null }
$v = Call $db 'OpenView' @("SELECT Sequence FROM InstallExecuteSequence WHERE Action='InstallValidate'")
Call $v 'Execute' $null | Out-Null
$r = Call $v 'Fetch' $null
$seq = $r.IntegerData(1) - 1
Call $v 'Close' $null | Out-Null
# type 98 = exe + command line (34) + ignore exit code (64). Matches by full path so the agent's own hermes.exe is never touched.
$cmd = '"[System64Folder]WindowsPowerShell\v1.0\powershell.exe" -NoProfile -WindowStyle Hidden -Command "Get-Process Hermes -EA SilentlyContinue | Where-Object Path -like ''[INSTALLDIR]*'' | Stop-Process -Force"'
$rec = $inst.CreateRecord(1); $rec.StringData(1) = $cmd
$v = Call $db 'OpenView' @("INSERT INTO CustomAction (Action,Type,Source,Target) VALUES ('StopRunningHermes',98,'TARGETDIR',?)")
Call $v 'Execute' @($rec) | Out-Null; Call $v 'Close' $null | Out-Null
$v = Call $db 'OpenView' @("INSERT INTO InstallExecuteSequence (Action,Sequence) VALUES ('StopRunningHermes',$seq)")
Call $v 'Execute' $null | Out-Null; Call $v 'Close' $null | Out-Null
Call $db 'Commit' $null | Out-Null
"patched seq=$seq"
