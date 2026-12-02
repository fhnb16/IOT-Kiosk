[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Serial,
    [Parameter(Mandatory)][string]$File,
    [string]$Adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
)
$ErrorActionPreference = 'Stop'
if ($Serial -notmatch '^[A-Za-z0-9._:-]+$') { throw 'Invalid ADB serial' }
$target = [IO.Path]::GetFullPath($File)
[IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($target)) | Out-Null
$info = [Diagnostics.ProcessStartInfo]::new($Adb, "-s $Serial exec-out screencap -p")
$info.UseShellExecute = $false
$info.CreateNoWindow = $true
$info.RedirectStandardOutput = $true
$proc = [Diagnostics.Process]::Start($info)
try {
    $stream = [IO.File]::Open($target, [IO.FileMode]::Create, [IO.FileAccess]::Write)
    try {
        $copy = $proc.StandardOutput.BaseStream.CopyToAsync($stream)
        if (!$proc.WaitForExit(20000)) { $proc.Kill(); throw 'ADB screenshot timed out' }
        $null = $copy.GetAwaiter().GetResult()
        if ($proc.ExitCode -ne 0 -or $stream.Length -lt 100) { throw 'Empty screenshot' }
    } finally { $stream.Dispose() }
} finally { $proc.Dispose() }
Write-Output $target
