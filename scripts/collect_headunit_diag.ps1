# Neta V Head Unit Read-Only Diagnostic Script
# Usage: .\collect_headunit_diag.ps1 [-DeviceIp "192.168.43.10:5555"]
param(
    [string]$DeviceIp = ""
)

$ErrorActionPreference = "Continue"

if ($DeviceIp -ne "") {
    Write-Host "Connecting to $DeviceIp ..." -ForegroundColor Cyan
    adb connect $DeviceIp
}

$devices = adb devices | Select-String "\tdevice$"
if (-not $devices) {
    Write-Host "No ADB device connected. Enable USB Debugging on the Neta V head unit, connect via USB or Wi-Fi (adb connect <ip>:5555), and re-run." -ForegroundColor Yellow
    exit 1
}

$timestamp = Get-Date -Format "yyyyMMdd_HHmmss"
$outDir = Join-Path $PSScriptRoot "..\headunit_diag\$timestamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

Write-Host "Collecting read-only head unit diagnostics to $outDir ..." -ForegroundColor Green

function Save-Adb {
    param([string]$FileName, [string]$Command)
    $path = Join-Path $outDir $FileName
    Write-Host "  -> $FileName"
    cmd /c "adb shell $Command" > $path 2>&1
}

Save-Adb "01_device_props.txt" "getprop ro.build.version.release; getprop ro.build.version.sdk; getprop ro.product.cpu.abi; getprop ro.product.cpu.abilist; getprop ro.product.manufacturer; getprop ro.product.model; getprop ro.build.display.id"
Save-Adb "02_display_metrics.txt" "wm size; wm density"
Save-Adb "03_window_layers.txt" "dumpsys window windows"
Save-Adb "04_location_gps.txt" "dumpsys location"
Save-Adb "05_packages_all.txt" "pm list packages -f"
Save-Adb "06_launcher_activities.txt" "cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.LAUNCHER"
Save-Adb "07_home_activities.txt" "cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.HOME"
Save-Adb "08_crash_buffer.txt" "logcat -d -b crash"
Save-Adb "09_wm_am_errors.txt" "logcat -d -t 500 ActivityManager:E WindowManager:E AndroidRuntime:E *:S"

# Highlight key AA/CarPlay/OBD/Map packages
$pkgFile = Join-Path $outDir "05_packages_all.txt"
$interesting = Get-Content $pkgFile | Select-String -Pattern "hozon|neta|car|auto|zlink|carlink|tlink|phonemirror|openheadunit|xxy|maps|waze|osmand|carscanner|launcher|setting|hvac|air"
$interesting | Out-File -FilePath (Join-Path $outDir "10_interesting_packages.txt") -Encoding UTF8

Write-Host "`nDone! Review 02_display_metrics.txt, 03_window_layers.txt, 04_location_gps.txt, and 10_interesting_packages.txt in:" -ForegroundColor Green
Write-Host "  $outDir" -ForegroundColor White
