<#
.SYNOPSIS
Launch the nullCost Android emulator (GUI window by default, or -Headless) with automatic
aosp_atd HWUI rendering fix, boot polling, and optional debug APK install & launch.
#>
[CmdletBinding()]
param(
    [string]$AvdName = "nullcost_api35_atd",
    [switch]$Headless,
    [ValidateSet("", "auto", "host", "swiftshader_indirect", "angle_indirect", "off")]
    [string]$Gpu = "",
    [switch]$InstallAndLaunch,
    [switch]$Build,
    [int]$TimeoutSeconds = 120
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\env.ps1"

$repoRoot = Get-NullCostRepoRoot
$logDir = Ensure-HarnessLogDir
$emuBin = Join-Path $env:ANDROID_HOME "emulator\emulator.exe"
$avdIni = Join-Path $env:ANDROID_AVD_HOME "$AvdName.ini"

if (-not (Test-Path $emuBin) -or -not (Test-Path $avdIni)) {
    throw "Emulator '$AvdName' is not installed under $env:ANDROID_HOME / $env:ANDROID_AVD_HOME. Run: pwsh -File ./scripts/setup-emulator.ps1 -ConfirmInstall"
}

function Get-OnlineEmulators {
    $all = @(& pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\adb-safe.ps1" -Action devices)
    return @($all | Where-Object { $_ -like "emulator-*" })
}

$existing = @(Get-OnlineEmulators)
$serial = ""

if ($existing.Count -gt 0) {
    $serial = [string]$existing[0]
    Write-Host "[INFO] Reusing already-running emulator: $serial" -ForegroundColor Cyan
} else {
    $gpuMode = if (-not [string]::IsNullOrWhiteSpace($Gpu)) {
        $Gpu
    } elseif ($Headless) {
        "swiftshader_indirect"
    } else {
        "auto"
    }

    $emuArgs = @(
        "-avd", $AvdName,
        "-gpu", $gpuMode,
        "-no-boot-anim",
        "-no-snapshot-save"
    )
    if ($Headless) {
        $emuArgs += @("-no-window", "-no-audio")
    }

    $stamp = Get-Date -Format "yyyyMMdd-HHmmss"
    $emuLog = Join-Path $logDir "emulator-$stamp.log"
    $modeLabel = if ($Headless) { "headless" } else { "GUI" }
    Write-Host "[INFO] Starting $modeLabel emulator '$AvdName' (-gpu $gpuMode)..." -ForegroundColor Cyan
    Write-Host "       Log: $emuLog" -ForegroundColor DarkGray

    $proc = Start-Process -FilePath $emuBin -ArgumentList $emuArgs `
        -RedirectStandardOutput $emuLog `
        -RedirectStandardError "$emuLog.err" `
        -PassThru

    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if ($proc.HasExited) {
            throw "Emulator process exited prematurely (exit $($proc.ExitCode)). Inspect $emuLog and $emuLog.err"
        }
        Start-Sleep -Seconds 2
        $emus = @(Get-OnlineEmulators)
        if ($emus.Count -gt 0) {
            $candidate = [string]$emus[0]
            $oldPref = $ErrorActionPreference
            $ErrorActionPreference = "Continue"
            $booted = (& adb -s $candidate shell getprop sys.boot_completed 2>$null) -join ""
            $ErrorActionPreference = $oldPref
            if ($booted.Trim() -eq "1") {
                $serial = $candidate
                break
            }
        }
    }

    if ([string]::IsNullOrWhiteSpace($serial)) {
        throw "Emulator failed to boot within ${TimeoutSeconds}s. Inspect $emuLog"
    }
    Write-Host "[OK] Emulator booted: $serial (PID $($proc.Id))" -ForegroundColor Green
}

# aosp_atd images default debug.hwui.drawing_enabled=0 to skip pixel rendering in headless CI.
# In GUI mode, enable HWUI drawing and normal brightness so the window renders visibly instead of black.
if (-not $Headless) {
    $hwui = (& adb -s $serial shell getprop debug.hwui.drawing_enabled 2>$null) -join ""
    if ($hwui.Trim() -eq "0") {
        Write-Host "[INFO] Enabling HWUI drawing for aosp_atd GUI rendering (debug.hwui.drawing_enabled=1)..." -ForegroundColor Cyan
        & adb -s $serial root 2>$null | Out-Null
        Start-Sleep -Seconds 2
        & adb -s $serial wait-for-device
        & adb -s $serial shell setprop debug.hwui.drawing_enabled 1
        & adb -s $serial shell settings put system screen_brightness 200
        Write-Host "[OK] GUI rendering enabled." -ForegroundColor Green
    }
}

if ($InstallAndLaunch) {
    $apkPath = Join-Path $repoRoot "app\build\outputs\apk\debug\app-debug.apk"
    if ($Build -or -not (Test-Path $apkPath)) {
        Write-Host "[INFO] Building debug APK (:app:assembleDebug)..." -ForegroundColor Cyan
        Push-Location $repoRoot
        try {
            & (Join-Path $repoRoot "gradlew.bat") --console=plain :app:assembleDebug
            if ($LASTEXITCODE -ne 0 -or -not (Test-Path $apkPath)) {
                throw "assembleDebug failed (exit $LASTEXITCODE)"
            }
        } finally {
            Pop-Location
        }
    }

    & pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\adb-safe.ps1" -Action install -Serial $serial -ApkPath $apkPath
    & adb -s $serial shell am force-stop com.nullcost.app.debug 2>$null | Out-Null
    & pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\adb-safe.ps1" -Action launch -Serial $serial
    Start-Sleep -Seconds 3
    & pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\adb-safe.ps1" -Action logcat-check -Serial $serial
}

Write-Host "[READY] Target serial: $serial (stop gracefully with: adb -s $serial emu kill)" -ForegroundColor Green
