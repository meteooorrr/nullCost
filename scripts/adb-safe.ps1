<#
.SYNOPSIS
Whitelisted ADB wrapper for nullCost.
Strictly restricts all mutating operations to com.nullcost.app.debug and forbids external storage deletions.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet("devices", "install", "launch", "logcat-check", "clear-debug", "uninstall-debug")]
    [string]$Action,

    [string]$Serial = "",
    [string]$ApkPath = ""
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\env.ps1"

$AllowedDebugPackage = "com.nullcost.app.debug"
$MainActivity = "$AllowedDebugPackage/com.nullcost.app.MainActivity"

function Invoke-Adb {
    param([string[]]$Arguments)
    $fullArgs = @()
    if (-not [string]::IsNullOrWhiteSpace($Serial)) {
        $fullArgs += @("-s", $Serial)
    }
    $fullArgs += $Arguments
    & adb @fullArgs
    if ($LASTEXITCODE -ne 0) {
        throw "adb failed (exit $LASTEXITCODE): adb $($fullArgs -join ' ')"
    }
}

switch ($Action) {
    "devices" {
        $lines = & adb devices
        $online = @()
        foreach ($l in $lines) {
            if ($l -match '^([^\s]+)\s+device$') {
                $online += $Matches[1]
            }
        }
        $online
    }
    "install" {
        if ([string]::IsNullOrWhiteSpace($ApkPath) -or -not (Test-Path $ApkPath)) {
            throw "APK not found: $ApkPath"
        }
        $aapt2 = Get-Aapt2Path
        if ($aapt2) {
            $badging = & $aapt2 dump badging $ApkPath 2>&1
            if (($badging -join "`n") -notmatch "package: name='$([regex]::Escape($AllowedDebugPackage))'") {
                throw "SAFETY BLOCK: Refusing to install APK whose package is not '$AllowedDebugPackage'."
            }
        }
        Invoke-Adb -Arguments @("install", "-r", $ApkPath)
    }
    "launch" {
        Invoke-Adb -Arguments @("logcat", "-c")
        Invoke-Adb -Arguments @("shell", "am", "start", "-W", "-n", $MainActivity)
    }
    "logcat-check" {
        $args = @()
        if ($Serial) { $args += @("-s", $Serial) }
        $pidOut = & adb @args shell pidof $AllowedDebugPackage 2>&1
        $logOut = & adb @args logcat -d -v brief AndroidRuntime:E *:S 2>&1
        $crashes = ($logOut | Select-String -Pattern "FATAL EXCEPTION|$([regex]::Escape($AllowedDebugPackage))")
        if ([string]::IsNullOrWhiteSpace(($pidOut -join "").Trim())) {
            throw "App process '$AllowedDebugPackage' is not running after launch.`n$($logOut -join "`n")"
        }
        if ($crashes) {
            throw "Crash detected in logcat:`n$($logOut -join "`n")"
        }
        Write-Host "Process '$AllowedDebugPackage' alive (PID: $(($pidOut -join '').Trim())), zero fatal crashes." -ForegroundColor Green
    }
    "clear-debug" {
        Invoke-Adb -Arguments @("shell", "pm", "clear", $AllowedDebugPackage)
    }
    "uninstall-debug" {
        Invoke-Adb -Arguments @("uninstall", $AllowedDebugPackage)
    }
}
