<#
.SYNOPSIS
Slow Gate for nullCost:
1. Build debug APK (:app:assembleDebug)
2. Inspect built APK via aapt2 for zero network permissions and .debug package ID
3. Unless -ApkOnly: install & smoke-launch on connected ADB device, or auto-boot headless aosp_atd emulator in E:\Android\avd.
#>
[CmdletBinding()]
param(
    [switch]$ApkOnly,
    [string]$AvdName = "nullcost_api35_atd"
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\env.ps1"

$repoRoot = Get-NullCostRepoRoot
$logDir = Ensure-HarnessLogDir
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$logFile = Join-Path $logDir "slow-gate-$stamp.log"
$apkPath = Join-Path $repoRoot "app\build\outputs\apk\debug\app-debug.apk"
$startedEmulatorProc = $null
$emulatorSerial = $null

Push-Location $repoRoot
try {
    Write-Host "=== Slow Gate: Stage 1 - Assemble Debug APK ===" -ForegroundColor Cyan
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

    Write-Host "=== Slow Gate: Stage 2 - Binary APK Zero-Network & Package Audit ===" -ForegroundColor Cyan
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
    Write-Host "  [PASS] APK verified: package=com.nullcost.app.debug, zero INTERNET/ACCESS_NETWORK_STATE permissions." -ForegroundColor Green

    if ($ApkOnly) {
        Write-Host "`n[SLOW GATE PASS (-ApkOnly)] Log: $logFile" -ForegroundColor Green
        exit 0
    }

    Write-Host "=== Slow Gate: Stage 3 - Device / Headless Emulator Smoke Test ===" -ForegroundColor Cyan
    & adb start-server 2>$null | Out-Null
    $devices = @(& pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\adb-safe.ps1" -Action devices)
    $targetSerial = ""

    if ($devices.Count -gt 0) {
        $targetSerial = $devices[0]
        Write-Host "  Using connected target: $targetSerial" -ForegroundColor Cyan
    } else {
        $emuBin = Join-Path $env:ANDROID_HOME "emulator\emulator.exe"
        $avdIni = Join-Path $env:ANDROID_AVD_HOME "$AvdName.ini"
        if (-not (Test-Path $emuBin) -or -not (Test-Path $avdIni)) {
            throw "No ADB device connected and headless emulator '$AvdName' is not installed yet. Connect a phone with USB debugging OR run 'pwsh -File ./scripts/setup-emulator.ps1' (or pass -ApkOnly)."
        }

        Write-Host "  No phone connected; booting headless emulator '$AvdName' from $env:ANDROID_AVD_HOME ..." -ForegroundColor Cyan
        $emuLog = Join-Path $logDir "emulator-$stamp.log"
        $startedEmulatorProc = Start-Process -FilePath $emuBin -ArgumentList @(
            "-avd", $AvdName,
            "-no-window", "-no-audio", "-no-boot-anim",
            "-gpu", "swiftshader_indirect",
            "-no-snapshot-save"
        ) -RedirectStandardOutput $emuLog -RedirectStandardError "$emuLog.err" -PassThru

        $deadline = (Get-Date).AddSeconds(120)
        while ((Get-Date) -lt $deadline) {
            Start-Sleep -Seconds 3
            $emuList = @(& pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\adb-safe.ps1" -Action devices | Where-Object { $_ -like "emulator-*" })
            if ($emuList.Count -gt 0) {
                $emulatorSerial = $emuList[0]
                $booted = (& adb -s $emulatorSerial shell getprop sys.boot_completed 2>$null) -join ""
                if ($booted.Trim() -eq "1") {
                    $targetSerial = $emulatorSerial
                    break
                }
            }
        }
        if ([string]::IsNullOrWhiteSpace($targetSerial)) {
            throw "Headless emulator failed to boot within 120s. See $emuLog"
        }
        Write-Host "  Headless emulator ready: $targetSerial" -ForegroundColor Green
    }

    & pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\adb-safe.ps1" -Action install -Serial $targetSerial -ApkPath $apkPath
    & pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\adb-safe.ps1" -Action launch -Serial $targetSerial
    Start-Sleep -Seconds 4
    & pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\adb-safe.ps1" -Action logcat-check -Serial $targetSerial

    Write-Host "`n[SLOW GATE PASS] Full APK audit + device smoke succeeded. Log: $logFile" -ForegroundColor Green
    exit 0
}
catch {
    Write-Host "`n[SLOW GATE FAILED] $($_.Exception.Message)" -ForegroundColor Red
    Write-Host "  Log: $logFile" -ForegroundColor DarkGray
    exit 1
}
finally {
    if ($emulatorSerial) {
        & adb -s $emulatorSerial emu kill 2>$null | Out-Null
    }
    if ($startedEmulatorProc -and -not $startedEmulatorProc.HasExited) {
        Stop-Process -Id $startedEmulatorProc.Id -Force -ErrorAction SilentlyContinue
    }
    Pop-Location
}
