<#
.SYNOPSIS
Dedicated real-device (physical Android phone) verification runner for nullCost.
Strictly targets physical devices (never silently falls back to an emulator) and enforces
package isolation (com.nullcost.app.debug), zero-network audits (aapt2 + on-device dumpsys),
and safe whitelisted ADB operations.
#>
[CmdletBinding()]
param(
    [string]$Serial = "",
    [switch]$CheckOnly,
    [switch]$RunFastGate,
    [switch]$SkipBuild,
    [switch]$SkipInstall,
    [switch]$CleanInstall,
    [switch]$CaptureLog,
    [switch]$Screenshot
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\env.ps1"

$repoRoot = Get-NullCostRepoRoot
$logDir = Ensure-HarnessLogDir
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$logFile = Join-Path $logDir "verify-device-$stamp.log"
$apkPath = Join-Path $repoRoot "app\build\outputs\apk\debug\app-debug.apk"
$minSdk = 26

Push-Location $repoRoot
try {
    Write-Host "============================================================" -ForegroundColor Cyan
    Write-Host "  nullCost Real-Device Verification (Physical Android Only)" -ForegroundColor Cyan
    Write-Host "============================================================" -ForegroundColor Cyan

    Write-Host "`n=== Stage 1 - Physical Device Pre-flight ===" -ForegroundColor Cyan
    & adb start-server 2>$null | Out-Null
    $allTargets = @(& "$PSScriptRoot\adb-safe.ps1" -Action devices-detail)
    $physicalAll = @($allTargets | Where-Object { -not $_.IsEmulator })
    $physicalOnline = @($physicalAll | Where-Object { $_.State -eq "device" })
    $physicalBlocked = @($physicalAll | Where-Object { $_.State -ne "device" })
    $emulatorsOnline = @($allTargets | Where-Object { $_.IsEmulator -and $_.State -eq "device" })

    if ($emulatorsOnline.Count -gt 0) {
        $emuNames = ($emulatorsOnline | ForEach-Object { $_.Serial }) -join ", "
        Write-Host "  [INFO] Ignoring online emulator(s): $emuNames" -ForegroundColor DarkGray
    }

    $targetSerial = ""
    if (-not [string]::IsNullOrWhiteSpace($Serial)) {
        if ($Serial -like "emulator-*") {
            throw "Refusing emulator serial '$Serial'. Use scripts/start-emulator.ps1 for emulator verification."
        }
        $selected = $physicalAll | Where-Object { $_.Serial -eq $Serial } | Select-Object -First 1
        if (-not $selected) {
            throw "Physical device '$Serial' not found via ADB. Check USB cable / wireless ADB connection."
        }
        if ($selected.State -ne "device") {
            throw "Physical device '$Serial' is currently '$($selected.State)'. Unlock phone and accept the USB debugging prompt (or re-pair wireless ADB)."
        }
        $targetSerial = $selected.Serial
    } else {
        if ($physicalOnline.Count -eq 1) {
            $targetSerial = $physicalOnline[0].Serial
        } elseif ($physicalOnline.Count -gt 1) {
            Write-Host "  Multiple physical devices connected:" -ForegroundColor Yellow
            foreach ($d in $physicalOnline) {
                Write-Host ("    - {0} (model: {1})" -f $d.Serial, $(if ($d.Model) { $d.Model } else { "unknown" }))
            }
            throw "Ambiguous target: re-run with -Serial <serial>."
        } elseif ($physicalBlocked.Count -gt 0) {
            foreach ($d in $physicalBlocked) {
                Write-Host ("  [BLOCKED] {0} -> state: {1}" -f $d.Serial, $d.State) -ForegroundColor Yellow
            }
            throw "Physical device detected but not ready. Unlock phone, tap 'Allow USB debugging' (check 'Always allow'), or reconnect cable/wireless ADB, then re-run."
        } else {
            throw "No physical Android device detected. Enable Developer Options + USB Debugging (or Android 11+ Wireless Debugging) and see docs/REAL_DEVICE_VERIFICATION.md."
        }
    }

    $info = & "$PSScriptRoot\adb-safe.ps1" -Action device-info -Serial $targetSerial
    if ($info.ApiLevel -lt $minSdk) {
        throw "Unsupported Android API level $($info.ApiLevel) on '$targetSerial'. nullCost requires minSdk $minSdk (Android 8.0+)."
    }

    Write-Host ("  Target Serial    : {0}" -f $targetSerial) -ForegroundColor Green
    Write-Host ("  Device Model     : {0} {1}" -f $info.Manufacturer, $info.Model)
    Write-Host ("  Android / API    : Android {0} (API {1}) | ABI: {2}" -f $info.AndroidRelease, $info.ApiLevel, $info.Abi)
    Write-Host ("  Display          : {0} @ {1} dpi" -f $info.ScreenSize, $info.ScreenDensity)
    Write-Host ("  Release Package  : com.nullcost.app ({0})" -f $(if ($info.ReleaseInstalled) { "INSTALLED - will remain untouched" } else { "not installed" }))
    Write-Host ("  Debug Package    : com.nullcost.app.debug ({0})" -f $(if ($info.DebugInstalled) { "installed - will upgrade in place" } else { "fresh install" }))

    if ($CheckOnly) {
        Write-Host "`n[PREFLIGHT PASS] Physical device '$targetSerial' is ready for nullCost verification." -ForegroundColor Green
        exit 0
    }

    if ($RunFastGate) {
        Write-Host "`n=== Stage 1.5 - Full Fast Gate ===" -ForegroundColor Cyan
        & pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\fast-gate.ps1"
        if ($LASTEXITCODE -ne 0) {
            throw "Fast gate failed; aborting real-device deployment."
        }
    }

    Write-Host "`n=== Stage 2 - Build Debug APK ===" -ForegroundColor Cyan
    if ($SkipBuild) {
        if (-not (Test-Path $apkPath)) {
            throw "-SkipBuild was specified, but '$apkPath' does not exist. Re-run without -SkipBuild."
        }
        $apkSizeMb = [Math]::Round((Get-Item $apkPath).Length / 1MB, 2)
        Write-Host "  [SKIP] Reusing existing app-debug.apk ($apkSizeMb MB)" -ForegroundColor Yellow
    } else {
        $oldPref = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        & (Join-Path $repoRoot "gradlew.bat") --console=plain :app:assembleDebug 2>&1 | Out-File -FilePath $logFile -Append -Encoding utf8
        $buildExit = $LASTEXITCODE
        $ErrorActionPreference = $oldPref
        if ($buildExit -ne 0 -or -not (Test-Path $apkPath)) {
            Get-Content $logFile | Select-Object -Last 30 | ForEach-Object { Write-Host "  $_" }
            throw "assembleDebug failed (exit $buildExit). Full log: $logFile"
        }
        $apkSizeMb = [Math]::Round((Get-Item $apkPath).Length / 1MB, 2)
        Write-Host "  [PASS] Built app-debug.apk ($apkSizeMb MB)" -ForegroundColor Green
    }

    Write-Host "`n=== Stage 3 - Static APK Zero-Network & Isolation Audit (aapt2) ===" -ForegroundColor Cyan
    $aapt2 = Get-Aapt2Path
    if (-not $aapt2) { throw "aapt2.exe not found under $env:ANDROID_HOME\build-tools" }

    $perms = (& $aapt2 dump permissions $apkPath 2>&1) -join "`n"
    Add-Content -Path $logFile -Value "`n=== APK PERMISSIONS ===`n$perms"
    if ($perms -match 'android\.permission\.(INTERNET|ACCESS_NETWORK_STATE)') {
        throw "PRIVACY VIOLATION: Built APK contains forbidden network permission!`n$perms"
    }
    if ($perms -notmatch 'package:\s*com\.nullcost\.app\.debug') {
        throw "ISOLATION VIOLATION: Debug APK package is not com.nullcost.app.debug!`n$perms"
    }
    Write-Host "  [PASS] Static APK verified: package=com.nullcost.app.debug, zero network permissions." -ForegroundColor Green

    Write-Host "`n=== Stage 4 - Safe Install & Launch on Physical Device ===" -ForegroundColor Cyan
    if ($SkipInstall) {
        if (-not $info.DebugInstalled) {
            throw "-SkipInstall was specified, but 'com.nullcost.app.debug' is not installed on '$targetSerial'. Push & tap-install it first via: pwsh -File ./scripts/adb-safe.ps1 -Action push-debug-apk -Serial $targetSerial -ApkPath `"$apkPath`""
        }
        Write-Host "  [SKIP] Reusing already-installed com.nullcost.app.debug on device." -ForegroundColor Yellow
    } else {
        & "$PSScriptRoot\adb-safe.ps1" -Action install -Serial $targetSerial -ApkPath $apkPath
    }
    if ($CleanInstall) {
        Write-Host "  [INFO] -CleanInstall requested: clearing com.nullcost.app.debug test data..." -ForegroundColor Yellow
        & "$PSScriptRoot\adb-safe.ps1" -Action clear-debug -Serial $targetSerial
    }
    & adb -s $targetSerial shell am force-stop com.nullcost.app.debug 2>$null | Out-Null
    Write-Host "  Launching com.nullcost.app.debug (keep phone screen unlocked to view UI)..." -ForegroundColor Cyan
    & "$PSScriptRoot\adb-safe.ps1" -Action launch -Serial $targetSerial

    Write-Host "`n=== Stage 5 - On-Device Runtime & Permission Verification ===" -ForegroundColor Cyan
    Start-Sleep -Seconds 4
    & "$PSScriptRoot\adb-safe.ps1" -Action logcat-check -Serial $targetSerial
    & "$PSScriptRoot\adb-safe.ps1" -Action verify-permissions -Serial $targetSerial

    if ($CaptureLog) {
        & "$PSScriptRoot\adb-safe.ps1" -Action capture-logcat -Serial $targetSerial | Out-Null
    }
    if ($Screenshot) {
        & "$PSScriptRoot\adb-safe.ps1" -Action screenshot -Serial $targetSerial | Out-Null
    }

    Write-Host "`n=== Stage 6 - Ready for Manual Walkthrough ===" -ForegroundColor Green
    Write-Host ("  Device : {0} {1} (Android {2}, API {3}, Serial: {4})" -f $info.Manufacturer, $info.Model, $info.AndroidRelease, $info.ApiLevel, $targetSerial)
    Write-Host "  Guide  : docs/REAL_DEVICE_VERIFICATION.md (Section 4 manual checklist)"
    Write-Host "  Log    : $logFile" -ForegroundColor DarkGray
    Write-Host "  Safe post-test commands (Debug package only):" -ForegroundColor DarkGray
    Write-Host "    Capture logs : pwsh -File ./scripts/adb-safe.ps1 -Action capture-logcat -Serial $targetSerial" -ForegroundColor DarkGray
    Write-Host "    Screenshot   : pwsh -File ./scripts/adb-safe.ps1 -Action screenshot -Serial $targetSerial" -ForegroundColor DarkGray
    Write-Host "    Clear debug  : pwsh -File ./scripts/adb-safe.ps1 -Action clear-debug -Serial $targetSerial" -ForegroundColor DarkGray
    Write-Host "    Remove debug : pwsh -File ./scripts/adb-safe.ps1 -Action uninstall-debug -Serial $targetSerial" -ForegroundColor DarkGray
    Write-Host "`n[REAL-DEVICE AUTOMATED CHECKS PASS]" -ForegroundColor Green
    exit 0
}
catch {
    Write-Host "`n[REAL-DEVICE VERIFICATION FAILED] $($_.Exception.Message)" -ForegroundColor Red
    Write-Host "  Log: $logFile" -ForegroundColor DarkGray
    exit 1
}
finally {
    Pop-Location
}
