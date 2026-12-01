param([string]$Serial = '192.168.1.189:5555',
      [string]$Adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",
      [string]$Output = "$PSScriptRoot\..\docs\capabilities.json")
$ErrorActionPreference = 'Stop'
& $Adb connect $Serial | Out-Host
if ((& $Adb -s $Serial get-state) -ne 'device') { throw "ADB transport unavailable: $Serial" }
$checks = [ordered]@{
    model='getprop ro.product.model'; device='getprop ro.product.device'; manufacturer='getprop ro.product.manufacturer'
    build='getprop ro.build.display.id'; android='getprop ro.build.version.release'; sdk='getprop ro.build.version.sdk'
    abi='getprop ro.product.cpu.abilist'; debug='getprop ro.debuggable'; secure='getprop ro.secure'
    verifiedBoot='getprop ro.boot.verifiedbootstate'; lowRam='getprop ro.config.low_ram'
    memory='head -3 /proc/meminfo'; cpu='tail -20 /proc/cpuinfo'; display='wm size'; density='wm density'; suPath='which su'
    privilegePackages="pm list packages | grep -Ei 'magisk|supersu|superuser|kingroot|kernelsu|apatch|shizuku|sui|dhizuku|lsposed'"
    sensors='dumpsys sensorservice | head -80'; keys='getevent -lp'; backlight='ls /sys/class/backlight /sys/class/leds'
    audio="dumpsys audio | grep -iA3 'STREAM_' | head -80"; services='cmd -l'
    packageHelp='cmd package help | head -40'; statusbarHelp='cmd statusbar help'
    nav='settings get global policy_control'; freeform='settings get global enable_freeform_support'
    features='pm list features'; webview='dumpsys webviewupdate'
    home='cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME'
    oem="pm list packages -e | grep -Ei 'sonoff|coolkit|launcher|home'"
    assistant='settings get secure assistant'; powerLongPress='settings get secure power_button_long_press'
}
$result = [ordered]@{ measuredAt=(Get-Date).ToUniversalTime().ToString('o'); strategy='in-window immersive'; primaryFlavor='webview'; probe=[ordered]@{} }
foreach ($key in $checks.Keys) {
    $value = & $Adb -s $Serial shell $checks[$key] 2>&1
    $result.probe[$key] = [ordered]@{ exitCode=$LASTEXITCODE; output=($value -join "`n").Trim() }
}
if ((& $Adb -s $Serial get-state) -ne 'device') { throw "Transport interrupted. Previous report retained." }
$result | ConvertTo-Json -Depth 6 | Set-Content -Encoding utf8 -LiteralPath $Output
Write-Output $Output
