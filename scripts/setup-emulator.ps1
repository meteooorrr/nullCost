<#
.SYNOPSIS
ON-DEMAND ONLY: Install lightweight headless Android 35 AOSP ATD x86_64 emulator into E:\Android\.
Do NOT invoke automatically without explicit user approval.
#>
[CmdletBinding()]
param(
    [string]$AvdName = "nullcost_api35_atd",
    [switch]$ConfirmInstall
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\env.ps1"

if (-not $ConfirmInstall) {
    Write-Host "This script installs Android Emulator + system-images/android-35/aosp_atd/x86_64 (~2.5-3.5 GB) strictly under E:\Android\." -ForegroundColor Yellow
    Write-Host "Target paths:"
    Write-Host "  ANDROID_HOME     = $env:ANDROID_HOME"
    Write-Host "  ANDROID_AVD_HOME = $env:ANDROID_AVD_HOME"
    Write-Host "Re-run with -ConfirmInstall to execute:" -ForegroundColor Cyan
    Write-Host "  pwsh -File ./scripts/setup-emulator.ps1 -ConfirmInstall"
    exit 0
}

[Environment]::SetEnvironmentVariable("ANDROID_AVD_HOME", $env:ANDROID_AVD_HOME, "User")
if (-not (Test-Path $env:ANDROID_AVD_HOME)) {
    New-Item -ItemType Directory -Path $env:ANDROID_AVD_HOME -Force | Out-Null
}

Write-Host "Installing emulator and system-images/android-35/aosp_atd/x86_64..." -ForegroundColor Cyan
& android sdk install emulator "system-images/android-35/aosp_atd/x86_64"
if ($LASTEXITCODE -ne 0) { throw "android sdk install failed with exit $LASTEXITCODE" }

Write-Host "Creating AVD '$AvdName' in $env:ANDROID_AVD_HOME ..." -ForegroundColor Cyan
"no" | & avdmanager create avd -n $AvdName -k "system-images;android-35;aosp_atd;x86_64" --force
if ($LASTEXITCODE -ne 0) { throw "avdmanager create avd failed with exit $LASTEXITCODE" }

# Patch default aosp_atd config.ini (320x640, 160dpi, GPU off) to interactive phone-grade defaults.
$avdConfigPath = Join-Path $env:ANDROID_AVD_HOME "$AvdName.avd\config.ini"
if (Test-Path $avdConfigPath) {
    $overrides = [ordered]@{
        "hw.lcd.width"   = "1080"
        "hw.lcd.height"  = "2400"
        "hw.lcd.density" = "420"
        "hw.gpu.enabled" = "yes"
        "hw.gpu.mode"    = "auto"
        "hw.keyboard"    = "yes"
        "hw.ramSize"     = "4G"
        "hw.cpu.ncore"   = "4"
        "hw.mainKeys"    = "no"
    }
    $seen = [System.Collections.Generic.HashSet[string]]::new()
    $updated = [System.Collections.Generic.List[string]]::new()
    foreach ($line in (Get-Content -Path $avdConfigPath)) {
        $key = ($line -split '=', 2)[0]
        if ($overrides.Contains($key)) {
            $updated.Add("$key=$($overrides[$key])")
            [void]$seen.Add($key)
        } else {
            $updated.Add($line)
        }
    }
    foreach ($key in $overrides.Keys) {
        if (-not $seen.Contains($key)) {
            $updated.Add("$key=$($overrides[$key])")
        }
    }
    Set-Content -Path $avdConfigPath -Value $updated -Encoding utf8
    Write-Host "Configured AVD display/GPU profile (1080x2400 @ 420dpi, 4G RAM, GPU auto, host keyboard)." -ForegroundColor Cyan
}

Write-Host "[OK] Emulator '$AvdName' ready at $env:ANDROID_AVD_HOME" -ForegroundColor Green
Write-Host "     Launch GUI window: pwsh -File ./scripts/start-emulator.ps1 -InstallAndLaunch" -ForegroundColor Cyan
