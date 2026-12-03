[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Serial,
    [ValidateSet('ru.fhnb.iotkiosk', 'ru.fhnb.iotkiosk.debug')][string]$Package = 'ru.fhnb.iotkiosk.debug',
    [ValidateRange(1,168)][int]$Hours = 72,
    [ValidateRange(1,60)][int]$IntervalMinutes = 15,
    [ValidateRange(1,60)][int]$CpuWindowSeconds = 10,
    [switch]$Once,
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

function Get-ClockTicks {
    # AT_CLKTCK is an auxv key/value pair. Android toybox can print both 32- and 64-bit tables.
    $words = (Read-Panel 'shell od -An -v -tu4 /proc/self/auxv') -split '\s+'
    foreach ($stride in @(4,2)) {
        $ticks = 0
        $pageSize = 0
        for ($i = 0; $i + $stride -le $words.Count; $i += $stride) {
            $key = [long]$words[$i]
            if ($key -eq 0) { break }
            $value = [long]$words[$i + [int]($stride / 2)]
            if ($key -eq 6) { $pageSize = $value }
            if ($key -eq 17) { $ticks = $value }
        }
        if ($pageSize -in @(4096,16384,65536) -and $ticks -gt 0) { return $ticks }
    }
    throw 'Unable to identify AT_CLKTCK'
}

function Read-Counters([string]$ProcessId) {
    $lines = (Read-Panel "shell cat /proc/$ProcessId/stat /proc/uptime") -split '\r?\n'
    if ($lines.Count -ne 2 -or $lines[0] -notmatch '^\d+ \(.*\) (.+)$') { throw 'Unable to read process counters' }
    $fields = $Matches[1] -split '\s+'
    return @{
        ticks = [long]$fields[11] + [long]$fields[12]
        start = $fields[19]
        uptime = [double]::Parse(($lines[1] -split '\s+')[0], [Globalization.CultureInfo]::InvariantCulture)
    }
}

if ((Read-Panel 'get-state') -ne 'device') { throw 'Select an authorized, connected device' }
$file = [IO.File]::Open($Output, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::Read)
$writer = [IO.StreamWriter]::new($file, [Text.UTF8Encoding]::new($false))
$writer.AutoFlush = $true
$timer = [Diagnostics.Stopwatch]::StartNew()
$interval = [TimeSpan]::FromMinutes($IntervalMinutes)
$duration = if ($Once) { [TimeSpan]::Zero } else { [TimeSpan]::FromHours($Hours) }
$pattern = [regex]::Escape($Package)
$lastIdentity = $null
try {
    $ticksPerSecond = try { Get-ClockTicks } catch { $null }
    $header = [ordered]@{
        type='run'; package=$Package; firmware=(Read-Panel 'shell getprop ro.build.display.id')
        model=(Read-Panel 'shell getprop ro.product.model'); sdk=(Read-Panel 'shell getprop ro.build.version.sdk')
        started=[DateTime]::UtcNow.ToString('o'); hours=$duration.TotalHours; intervalMinutes=$IntervalMinutes
        clockTicksPerSecond=$ticksPerSecond; cpuWindowSeconds=$CpuWindowSeconds
    }
    $packageInfo = Read-Panel "shell dumpsys package $Package"
    if ($packageInfo -match '(?m)^\s*versionCode=(\d+)') { $header.versionCode = [long]$Matches[1] }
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
            foreach ($name in 'Activities','WebViews','Views','AppContexts') {
                if ($memory -match "\b${name}:\s*(\d+)") { $row[$name] = [int]$Matches[1] }
            }
            $before = if ($ticksPerSecond) { try { Read-Counters $ids } catch { $null } }
            $identity = if ($before) { "$ids/$($before.start)" } else { $ids }
            $row.restartedSinceLastSample = $null
            if ($null -ne $lastIdentity) { $row.restartedSinceLastSample = $lastIdentity -ne $identity }
            $lastIdentity = $identity
            if ($before) {
                Start-Sleep -Seconds $CpuWindowSeconds
                $after = Read-Counters $ids
                $seconds = $after.uptime - $before.uptime
                if ($after.start -ne $before.start) { throw 'Process restarted during CPU window' }
                if ($seconds -le 0 -or $after.ticks -lt $before.ticks) { throw 'Invalid CPU counters' }
                $row.cpuSource = 'proc'
                $row.cpuSeconds = [Math]::Round($seconds, 2)
                $row.cpuPercent = [Math]::Round(100 * ($after.ticks - $before.ticks) / ($ticksPerSecond * $seconds), 2)
            } else {
                $row.cpuSource = 'dumpsys'
                $cpu = Read-Panel 'shell dumpsys cpuinfo'
                if ($cpu -match "(?m)^\s*([0-9.]+)%\s+${ids}/${pattern}:") {
                    $row.cpuPercent = [double]::Parse($Matches[1], [Globalization.CultureInfo]::InvariantCulture)
                }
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
