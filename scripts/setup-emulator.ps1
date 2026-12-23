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

Write-Host "[OK] Headless emulator '$AvdName' ready at $env:ANDROID_AVD_HOME" -ForegroundColor Green
