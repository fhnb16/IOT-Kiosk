[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Serial,
    [ValidateSet('ru.fhnb.iotkiosk', 'ru.fhnb.iotkiosk.debug')][string]$Package = 'ru.fhnb.iotkiosk.debug',
    [ValidateRange(1,168)][int]$Hours = 72,
    [ValidateRange(1,60)][int]$IntervalMinutes = 15,
    [string]$Adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",
    [string]$Output = (Join-Path $PWD ('panel-perf-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.jsonl'))
)

$ErrorActionPreference = 'Stop'
if ($Serial -notmatch '^[A-Za-z0-9._:-]+$') { throw 'Invalid ADB serial' }
if (!(Test-Path -LiteralPath $Adb -PathType Leaf)) { throw "ADB not found: $Adb" }

function Read-Panel([string]$Arguments) {
    $start = [Diagnostics.ProcessStartInfo]::new()
    $start.FileName = $Adb
    $start.Arguments = "-s $Serial $Arguments"
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    $process = [Diagnostics.Process]::Start($start)
    try {
        $stdout = $process.StandardOutput.ReadToEndAsync()
        $stderr = $process.StandardError.ReadToEndAsync()
        if (!$process.WaitForExit(15000)) { $process.Kill(); throw 'ADB read timed out' }
        if ($process.ExitCode -ne 0) { throw ('ADB: ' + $stderr.Result.Trim()) }
        return $stdout.Result.Trim()
    } finally { $process.Dispose() }
}

if ((Read-Panel 'get-state') -ne 'device') { throw 'Select an authorized, connected device' }
$file = [IO.File]::Open($Output, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::Read)
$writer = [IO.StreamWriter]::new($file, [Text.UTF8Encoding]::new($false))
$writer.AutoFlush = $true
$timer = [Diagnostics.Stopwatch]::StartNew()
$interval = [TimeSpan]::FromMinutes($IntervalMinutes)
$duration = [TimeSpan]::FromHours($Hours)
$pattern = [regex]::Escape($Package)
try {
    $header = [ordered]@{
        type='run'; package=$Package; firmware=(Read-Panel 'shell getprop ro.build.display.id')
        model=(Read-Panel 'shell getprop ro.product.model'); sdk=(Read-Panel 'shell getprop ro.build.version.sdk')
        started=[DateTime]::UtcNow.ToString('o'); hours=$Hours; intervalMinutes=$IntervalMinutes
    }
    $writer.WriteLine(($header | ConvertTo-Json -Compress))
    for ($step = 0; $step -le [Math]::Ceiling($duration.TotalMinutes / $IntervalMinutes); $step++) {
        $scheduled = [Math]::Min($step * $interval.TotalMilliseconds, $duration.TotalMilliseconds)
        $remaining = $scheduled - $timer.Elapsed.TotalMilliseconds
        if ($remaining -gt 0) { Start-Sleep -Milliseconds ([int]$remaining) }
        $row = [ordered]@{ type='sample'; utc=[DateTime]::UtcNow.ToString('o'); pid=$null; pssKiB=$null; cpuPercent=$null; status='ok' }
        try {
            # Use only the named main PID. Renderer and isolated services have separate accounting.
            $ids = Read-Panel "shell pidof $Package"
            if ($ids -notmatch '^\d+$') { throw 'Main process not running or ambiguous' }
            $row.pid = [int]$ids
            $memory = Read-Panel "shell dumpsys meminfo $ids"
            if ($memory -match '(?m)^\s*TOTAL PSS:\s*(\d+)' -or $memory -match '(?m)^\s*TOTAL\s+(\d+)') {
                $row.pssKiB = [long]$Matches[1]
            }
            $cpu = Read-Panel 'shell dumpsys cpuinfo'
            if ($cpu -match "(?m)^\s*([0-9.]+)%\s+${ids}/${pattern}:") {
                $row.cpuPercent = [double]::Parse($Matches[1], [Globalization.CultureInfo]::InvariantCulture)
            }
            if ((Read-Panel "shell pidof $Package") -ne $ids) {
                $row.status = 'Process restarted during sample'
                $row.pssKiB = $null
                $row.cpuPercent = $null
            } elseif ($null -eq $row.pssKiB -or $null -eq $row.cpuPercent) { $row.status='Metric missing' }
        } catch { $row.status = $_.Exception.Message }
        $writer.WriteLine(($row | ConvertTo-Json -Compress))
    }
} finally {
    $writer.Dispose()
    $timer.Stop()
}
Write-Output $Output
