param([string]$Serial = "", [string]$OutputDirectory = "$PWD")
$ErrorActionPreference = "Stop"
if (-not (Get-Command adb -ErrorAction SilentlyContinue)) { throw "ADB is not on PATH." }
if (-not $Serial) {
    $devices = @(adb devices | Where-Object { $_ -match '^\S+\s+device\s*$' })
    if ($devices.Count -ne 1) { throw "Connect exactly one authorized device or specify -Serial." }
    $Serial = ($devices[0] -split '\s+')[0]
}
if ((& adb -s $Serial get-state 2>$null) -ne 'device') { throw "Selected device is unavailable." }
$sections = [ordered]@{
    "Device model" = "getprop ro.product.model"
    "Android release" = "getprop ro.build.version.release"
    "Security patch" = "getprop ro.build.version.security_patch"
    "Firmware" = "getprop ro.build.version.incremental"
    "Kernel" = "uname -a"
    "Battery" = "dumpsys battery"
    "Battery vendor current_now (raw; S10e observed mA)" = "cat /sys/class/power_supply/battery/current_now"
    "Battery vendor current_avg (raw; S10e observed mA)" = "cat /sys/class/power_supply/battery/current_avg"
    "Battery vendor batt_current_ua_now (named microamps)" = "cat /sys/class/power_supply/battery/batt_current_ua_now"
    "Battery vendor batt_current_ua_avg (named microamps)" = "cat /sys/class/power_supply/battery/batt_current_ua_avg"
    "Samsung battery_cycle (raw)" = "cat /sys/class/power_supply/battery/battery_cycle"
    "Samsung fg_cycle (raw)" = "cat /sys/class/power_supply/battery/fg_cycle"
    "Samsung fg_asoc (raw)" = "cat /sys/class/power_supply/battery/fg_asoc"
    "Samsung fg_fullcapnom (raw)" = "cat /sys/class/power_supply/battery/fg_fullcapnom"
    "Samsung fg_full_voltage (raw)" = "cat /sys/class/power_supply/battery/fg_full_voltage"
    "Thermal" = "dumpsys thermalservice"
    "Hardware properties" = "dumpsys hardware_properties"
    "Current CPU clock kHz" = "cat /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq"
    "Maximum CPU clock kHz" = "cat /sys/devices/system/cpu/cpu*/cpufreq/cpuinfo_max_freq"
    "USB features" = "pm list features | grep usb"
    "USB drivers" = "ls /sys/bus/usb/drivers"
    "USB kernel configuration" = "zcat /proc/config.gz | grep -Ei 'CONFIG_USB_NET_RNDIS_HOST|CONFIG_USB_F_RNDIS|CONFIG_USB_NET_CDCETHER|CONFIG_USB_NET_CDC_NCM'"
    "Display size" = "wm size"
    "Display density" = "wm density"
}
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
$path = Join-Path $OutputDirectory ("JFS_ADB_Diagnostics_{0}.txt" -f (Get-Date -Format "yyyyMMdd_HHmmss_fff"))
"JFS ADB diagnostic snapshot | $(Get-Date -Format o) | Imported PC observations, not live app data" | Set-Content -LiteralPath $path -Encoding UTF8
foreach ($s in $sections.GetEnumerator()) {
    "" | Add-Content -LiteralPath $path -Encoding UTF8
    "=== $($s.Key) ===" | Add-Content -LiteralPath $path -Encoding UTF8
    $old = $ErrorActionPreference
    try {
        $ErrorActionPreference = "Continue"
        $output = & adb -s $Serial shell $s.Value 2>&1
        $exit = $LASTEXITCODE
    } finally { $ErrorActionPreference = $old }
    $output | ForEach-Object { $_.ToString() } | Add-Content -LiteralPath $path -Encoding UTF8
    "ADB exit code: $exit" | Add-Content -LiteralPath $path -Encoding UTF8
}
Write-Host "Saved PC snapshot: $path"
Get-FileHash -Algorithm SHA256 -LiteralPath $path
