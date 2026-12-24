<#
.SYNOPSIS
Whitelisted ADB wrapper for nullCost.
Strictly restricts all mutating operations to com.nullcost.app.debug and forbids external storage deletions.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet(
        "devices",
        "devices-detail",
        "device-info",
        "install",
        "push-debug-apk",
        "launch",
        "logcat-check",
        "verify-permissions",
        "capture-logcat",
        "screenshot",
        "clear-debug",
        "uninstall-debug"
    )]
    [string]$Action,

    [string]$Serial = "",
    [string]$ApkPath = "",
    [string]$OutputPath = "",
    [int]$TimeoutSeconds = 45
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\env.ps1"

$AllowedDebugPackage = "com.nullcost.app.debug"
$ReleasePackage = "com.nullcost.app"
$MainActivity = "$AllowedDebugPackage/com.nullcost.app.MainActivity"

function Get-AdbPrefixArgs {
    $prefix = @()
    if (-not [string]::IsNullOrWhiteSpace($Serial)) {
        $prefix += @("-s", $Serial)
    }
    return $prefix
}

function Invoke-Adb {
    param([string[]]$Arguments)
    $fullArgs = @(Get-AdbPrefixArgs) + $Arguments
    & adb @fullArgs
    if ($LASTEXITCODE -ne 0) {
        throw "adb failed (exit $LASTEXITCODE): adb $($fullArgs -join ' ')"
    }
}

function Invoke-AdbCapture {
    param([string[]]$Arguments)
    $fullArgs = @(Get-AdbPrefixArgs) + $Arguments
    $oldPref = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    $output = & adb @fullArgs 2>&1
    $exitCode = $LASTEXITCODE
    $ErrorActionPreference = $oldPref
    return [PSCustomObject]@{
        ExitCode = $exitCode
        Lines    = @($output | ForEach-Object { $_.ToString() })
        Text     = (($output | ForEach-Object { $_.ToString() }) -join "`n")
    }
}

function Get-DeviceProperty {
    param([string]$PropName)
    $res = Invoke-AdbCapture -Arguments @("shell", "getprop", $PropName)
    if ($res.ExitCode -ne 0) { return "" }
    return $res.Text.Trim()
}

switch ($Action) {
    "devices" {
        $res = Invoke-AdbCapture -Arguments @("devices")
        $online = @()
        foreach ($l in $res.Lines) {
            if ($l -match '^([^\s]+)\s+device$') {
                $online += $Matches[1]
            }
        }
        $online
    }
    "devices-detail" {
        $res = Invoke-AdbCapture -Arguments @("devices", "-l")
        if ($res.ExitCode -ne 0) {
            throw "adb devices -l failed (exit $($res.ExitCode)): $($res.Text)"
        }
        $list = @()
        foreach ($line in $res.Lines) {
            $trimmed = $line.Trim()
            if ([string]::IsNullOrWhiteSpace($trimmed) -or $trimmed -like "List of devices*" -or $trimmed -like "*daemon*") {
                continue
            }
            if ($trimmed -match '^([^\s]+)\s+(device|unauthorized|offline|authorizing|recovery|sideload)\b(.*)$') {
                $devSerial = $Matches[1]
                $state = $Matches[2]
                $rest = $Matches[3]
                $model = if ($rest -match 'model:([^\s]+)') { $Matches[1] } else { "" }
                $product = if ($rest -match 'product:([^\s]+)') { $Matches[1] } else { "" }
                $transportId = if ($rest -match 'transport_id:([^\s]+)') { $Matches[1] } else { "" }
                $list += [PSCustomObject]@{
                    Serial      = $devSerial
                    State       = $state
                    IsEmulator  = ($devSerial -like "emulator-*")
                    Model       = $model
                    Product     = $product
                    TransportId = $transportId
                }
            } elseif ($trimmed -match '^([^\s]+)\s+no permissions\b(.*)$') {
                $devSerial = $Matches[1]
                $list += [PSCustomObject]@{
                    Serial      = $devSerial
                    State       = "no_permissions"
                    IsEmulator  = ($devSerial -like "emulator-*")
                    Model       = ""
                    Product     = ""
                    TransportId = ""
                }
            }
        }
        $list
    }
    "device-info" {
        $manufacturer = Get-DeviceProperty "ro.product.manufacturer"
        $model = Get-DeviceProperty "ro.product.model"
        $release = Get-DeviceProperty "ro.build.version.release"
        $sdkStr = Get-DeviceProperty "ro.build.version.sdk"
        $apiLevel = 0
        [void][int]::TryParse($sdkStr, [ref]$apiLevel)
        $abi = Get-DeviceProperty "ro.product.cpu.abi"

        $wmSizeRes = Invoke-AdbCapture -Arguments @("shell", "wm", "size")
        $wmDensityRes = Invoke-AdbCapture -Arguments @("shell", "wm", "density")
        $screenSize = ($wmSizeRes.Lines | Where-Object { $_ -match 'Override size:|Physical size:' } | Select-Object -Last 1)
        if ($screenSize) { $screenSize = ($screenSize -replace '^[^:]+:\s*', '').Trim() } else { $screenSize = "unknown" }
        $screenDensity = ($wmDensityRes.Lines | Where-Object { $_ -match 'Override density:|Physical density:' } | Select-Object -Last 1)
        if ($screenDensity) { $screenDensity = ($screenDensity -replace '^[^:]+:\s*', '').Trim() } else { $screenDensity = "unknown" }

        $relPkgRes = Invoke-AdbCapture -Arguments @("shell", "pm", "path", $ReleasePackage)
        $dbgPkgRes = Invoke-AdbCapture -Arguments @("shell", "pm", "path", $AllowedDebugPackage)

        [PSCustomObject]@{
            Serial           = $Serial
            Manufacturer     = $manufacturer
            Model            = $model
            AndroidRelease   = $release
            ApiLevel         = $apiLevel
            Abi              = $abi
            ScreenSize       = $screenSize
            ScreenDensity    = $screenDensity
            ReleaseInstalled = ($relPkgRes.ExitCode -eq 0 -and $relPkgRes.Text -match 'package:')
            DebugInstalled   = ($dbgPkgRes.ExitCode -eq 0 -and $dbgPkgRes.Text -match 'package:')
        }
    }
    "install" {
        if ([string]::IsNullOrWhiteSpace($ApkPath) -or -not (Test-Path $ApkPath)) {
            throw "APK not found: $ApkPath"
        }
        $aapt2 = Get-Aapt2Path
        if ($aapt2) {
            $oldPref = $ErrorActionPreference
            $ErrorActionPreference = "Continue"
            $badging = & $aapt2 dump badging $ApkPath 2>&1
            $ErrorActionPreference = $oldPref
            if (($badging -join "`n") -notmatch "package: name='$([regex]::Escape($AllowedDebugPackage))'") {
                throw "SAFETY BLOCK: Refusing to install APK whose package is not '$AllowedDebugPackage'."
            }
        }
        $adbExe = (Get-Command adb -ErrorAction Stop).Source
        $argList = @(Get-AdbPrefixArgs) + @("install", "-r", $ApkPath)
        $psi = [System.Diagnostics.ProcessStartInfo]::new()
        $psi.FileName = $adbExe
        $psi.Arguments = (($argList | ForEach-Object { if ($_ -match '\s') { "`"$_`"" } else { $_ } }) -join " ")
        $psi.UseShellExecute = $false
        $psi.RedirectStandardOutput = $true
        $psi.RedirectStandardError = $true
        $psi.CreateNoWindow = $true

        $proc = [System.Diagnostics.Process]::Start($psi)
        try {
            $stdoutTask = $proc.StandardOutput.ReadToEndAsync()
            $stderrTask = $proc.StandardError.ReadToEndAsync()
            $exited = $proc.WaitForExit($TimeoutSeconds * 1000)
            if (-not $exited) {
                try { $proc.Kill() } catch {}
                throw ("adb install timed out after ${TimeoutSeconds}s (often caused by OEM ROM silent interception such as ColorOS OplusPackageInstallInterceptManager or an unapproved on-screen install prompt).`n" +
                    "Fallback (append-only, safe):`n" +
                    "  1. pwsh -File ./scripts/adb-safe.ps1 -Action push-debug-apk -Serial $Serial -ApkPath `"$ApkPath`"`n" +
                    "  2. Tap 'Download/nullcost-debug.apk' in the phone's File Manager to install '$AllowedDebugPackage'`n" +
                    "  3. pwsh -File ./scripts/verify-device.ps1 -SkipBuild -SkipInstall -Serial $Serial")
            }
            $combined = (($stdoutTask.Result, $stderrTask.Result) -join "`n").Trim()
            if ($proc.ExitCode -ne 0 -or $combined -notmatch 'Success') {
                $hint = ""
                if ($combined -match 'INSTALL_FAILED_USER_RESTRICTED') {
                    $hint = "`nHint: Your phone blocked ADB installation. Check Developer Options -> 'Install via USB' (Xiaomi/HyperOS) or 'Disable permission monitoring' (OPPO/OnePlus ColorOS), and approve any install prompt on the phone screen."
                } elseif ($combined -match 'INSTALL_FAILED_UPDATE_INCOMPATIBLE') {
                    $hint = "`nHint: Existing '$AllowedDebugPackage' has a different signing key. Run 'pwsh -File ./scripts/adb-safe.ps1 -Action uninstall-debug -Serial $Serial' and retry."
                }
                throw "adb install failed (exit $($proc.ExitCode)):`n$combined$hint"
            }
        } finally {
            $proc.Dispose()
        }
        Write-Host "Installed '$AllowedDebugPackage' successfully." -ForegroundColor Green
    }
    "push-debug-apk" {
        if ([string]::IsNullOrWhiteSpace($ApkPath) -or -not (Test-Path $ApkPath)) {
            throw "APK not found: $ApkPath"
        }
        $aapt2 = Get-Aapt2Path
        if ($aapt2) {
            $oldPref = $ErrorActionPreference
            $ErrorActionPreference = "Continue"
            $badging = & $aapt2 dump badging $ApkPath 2>&1
            $ErrorActionPreference = $oldPref
            if (($badging -join "`n") -notmatch "package: name='$([regex]::Escape($AllowedDebugPackage))'") {
                throw "SAFETY BLOCK: Refusing to push APK whose package is not '$AllowedDebugPackage'."
            }
        }
        $remotePath = "/sdcard/Download/nullcost-debug.apk"
        $res = Invoke-AdbCapture -Arguments @("push", $ApkPath, $remotePath)
        if ($res.ExitCode -ne 0) {
            throw "adb push failed (exit $($res.ExitCode)):`n$($res.Text)"
        }
        Write-Host "Pushed '$AllowedDebugPackage' APK to $remotePath (append-only). Tap it in File Manager -> Downloads to install." -ForegroundColor Green
    }
    "launch" {
        Invoke-Adb -Arguments @("logcat", "-c")
        Invoke-Adb -Arguments @("shell", "am", "start", "-W", "-n", $MainActivity)
    }
    "logcat-check" {
        $pidRes = Invoke-AdbCapture -Arguments @("shell", "pidof", $AllowedDebugPackage)
        $logRes = Invoke-AdbCapture -Arguments @("logcat", "-d", "-v", "brief", "AndroidRuntime:E", "*:S")
        $crashes = ($logRes.Lines | Select-String -Pattern "FATAL EXCEPTION|$([regex]::Escape($AllowedDebugPackage))")
        if ([string]::IsNullOrWhiteSpace($pidRes.Text.Trim())) {
            throw "App process '$AllowedDebugPackage' is not running after launch.`n$($logRes.Text)"
        }
        if ($crashes) {
            throw "Crash detected in logcat:`n$($logRes.Text)"
        }
        Write-Host "Process '$AllowedDebugPackage' alive (PID: $($pidRes.Text.Trim())), zero fatal crashes." -ForegroundColor Green
    }
    "verify-permissions" {
        $res = Invoke-AdbCapture -Arguments @("shell", "dumpsys", "package", $AllowedDebugPackage)
        if ($res.ExitCode -ne 0 -or [string]::IsNullOrWhiteSpace($res.Text) -or $res.Text -match 'Unable to find package') {
            throw "Package '$AllowedDebugPackage' not found on device when checking runtime permissions."
        }
        $forbidden = @($res.Lines | Select-String -Pattern 'android\.permission\.(INTERNET|ACCESS_NETWORK_STATE)')
        if ($forbidden.Count -gt 0) {
            $detail = ($forbidden | ForEach-Object { $_.Line.Trim() }) -join "`n"
            throw "PRIVACY VIOLATION: On-device dumpsys for '$AllowedDebugPackage' contains forbidden network permission:`n$detail"
        }
        Write-Host "On-device permission audit passed: '$AllowedDebugPackage' has zero INTERNET / ACCESS_NETWORK_STATE permissions." -ForegroundColor Green
    }
    "capture-logcat" {
        $logDir = Ensure-HarnessLogDir
        $targetPath = if (-not [string]::IsNullOrWhiteSpace($OutputPath)) {
            $OutputPath
        } else {
            Join-Path $logDir ("device-logcat-{0}.log" -f (Get-Date -Format "yyyyMMdd-HHmmss"))
        }
        $parent = Split-Path -Path $targetPath -Parent
        if ($parent -and -not (Test-Path $parent)) {
            New-Item -ItemType Directory -Path $parent -Force | Out-Null
        }
        $res = Invoke-AdbCapture -Arguments @("logcat", "-d", "-v", "threadtime")
        if ($res.ExitCode -ne 0) {
            throw "Failed to capture logcat (exit $($res.ExitCode)): $($res.Text)"
        }
        $res.Text | Out-File -FilePath $targetPath -Encoding utf8
        Write-Host "Captured device logcat to: $targetPath" -ForegroundColor Cyan
        $targetPath
    }
    "screenshot" {
        $logDir = Ensure-HarnessLogDir
        $targetPath = if (-not [string]::IsNullOrWhiteSpace($OutputPath)) {
            $OutputPath
        } else {
            Join-Path $logDir ("device-screen-{0}.png" -f (Get-Date -Format "yyyyMMdd-HHmmss"))
        }
        $parent = Split-Path -Path $targetPath -Parent
        if ($parent -and -not (Test-Path $parent)) {
            New-Item -ItemType Directory -Path $parent -Force | Out-Null
        }

        $adbExe = (Get-Command adb -ErrorAction Stop).Source
        $argList = @(Get-AdbPrefixArgs) + @("exec-out", "screencap", "-p")
        $psi = [System.Diagnostics.ProcessStartInfo]::new()
        $psi.FileName = $adbExe
        $psi.Arguments = ($argList -join " ")
        $psi.UseShellExecute = $false
        $psi.RedirectStandardOutput = $true
        $psi.RedirectStandardError = $true
        $psi.CreateNoWindow = $true

        $proc = [System.Diagnostics.Process]::Start($psi)
        try {
            $fs = [System.IO.File]::Create($targetPath)
            try {
                $proc.StandardOutput.BaseStream.CopyTo($fs)
            } finally {
                $fs.Dispose()
            }
            $stderr = $proc.StandardError.ReadToEnd()
            $proc.WaitForExit()
            if ($proc.ExitCode -ne 0 -or (Get-Item $targetPath).Length -eq 0) {
                throw "Screenshot capture failed (exit $($proc.ExitCode)): $stderr"
            }
        } finally {
            $proc.Dispose()
        }
        Write-Host "Captured device screenshot to: $targetPath" -ForegroundColor Cyan
        $targetPath
    }
    "clear-debug" {
        Invoke-Adb -Arguments @("shell", "pm", "clear", $AllowedDebugPackage)
    }
    "uninstall-debug" {
        Invoke-Adb -Arguments @("uninstall", $AllowedDebugPackage)
    }
}
