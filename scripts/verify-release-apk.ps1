<#
.SYNOPSIS
Release APK verification gate for nullCost:
1. Parse versionCode / versionName from app/build.gradle.kts (and verify -ExpectedTag parity)
2. Build :app:assembleRelease (unless -SkipBuild)
3. Audit APK via aapt2 (package=com.nullcost.app, version parity, ZERO network permissions)
4. Inspect APK ZIP lib/* entries (real-device arm64-v8a + armeabi-v7a only; ZERO x86/x86_64)
5. Verify signing certificate via apksigner (unless -AllowUnsigned)
6. Emit dist APK (nullCost-v<versionName>.apk) and SHA256SUMS.txt
#>
[CmdletBinding()]
param(
    [switch]$SkipBuild,
    [switch]$AllowUnsigned,
    [string]$ExpectedTag = "",
    [string]$OutputDir = ""
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\env.ps1"
Add-Type -AssemblyName System.IO.Compression.FileSystem

$repoRoot = Get-NullCostRepoRoot
$logDir = Ensure-HarnessLogDir
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$logFile = Join-Path $logDir "release-gate-$stamp.log"

$appGradlePath = Join-Path $repoRoot "app/build.gradle.kts"
$distDir = if ([string]::IsNullOrWhiteSpace($OutputDir)) {
    Join-Path $repoRoot "app/build/outputs/release-dist"
} else {
    $OutputDir
}

Push-Location $repoRoot
try {
    Write-Host "=== Release Gate: Stage 1 - Version & Tag Parity ===" -ForegroundColor Cyan
    $gradleContent = Get-Content -Path $appGradlePath -Raw
    $vcMatch = [regex]::Match($gradleContent, 'versionCode\s*=\s*(\d+)')
    $vnMatch = [regex]::Match($gradleContent, 'versionName\s*=\s*"([^"]+)"')
    if (-not $vcMatch.Success -or -not $vnMatch.Success) {
        throw "Could not parse versionCode/versionName from $appGradlePath"
    }
    $versionCode = $vcMatch.Groups[1].Value
    $versionName = $vnMatch.Groups[1].Value
    $expectedTagFromGradle = "v$versionName"

    if (-not [string]::IsNullOrWhiteSpace($ExpectedTag) -and ($ExpectedTag -cne $expectedTagFromGradle)) {
        throw "TAG MISMATCH: ExpectedTag '$ExpectedTag' does not match versionName '$versionName' (expected '$expectedTagFromGradle')."
    }
    Write-Host "  [PASS] versionCode=$versionCode, versionName=$versionName (tag=$expectedTagFromGradle)" -ForegroundColor Green

    if (-not $SkipBuild) {
        Write-Host "=== Release Gate: Stage 2 - Assemble Release APK (R8 + Resource Shrinking) ===" -ForegroundColor Cyan
        $gradlew = if ($script:IsWindowsHost) {
            Join-Path $repoRoot "gradlew.bat"
        } else {
            Join-Path $repoRoot "gradlew"
        }
        $oldPref = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        & $gradlew --console=plain --warning-mode=summary :app:assembleRelease 2>&1 | Out-File -FilePath $logFile -Append -Encoding utf8
        $buildExit = $LASTEXITCODE
        $ErrorActionPreference = $oldPref
        if ($buildExit -ne 0) {
            Get-Content $logFile | Select-Object -Last 40 | ForEach-Object { Write-Host "  $_" }
            throw "assembleRelease failed (exit $buildExit). Full log: $logFile"
        }
        Write-Host "  [PASS] :app:assembleRelease succeeded" -ForegroundColor Green
    }

    Write-Host "=== Release Gate: Stage 3 - Locate Release APK ===" -ForegroundColor Cyan
    $releaseDir = Join-Path $repoRoot "app/build/outputs/apk/release"
    $signedApk = Join-Path $releaseDir "app-release.apk"
    $unsignedApk = Join-Path $releaseDir "app-release-unsigned.apk"
    $isUnsigned = $false

    if (Test-Path $signedApk) {
        $apkPath = $signedApk
    } elseif ($AllowUnsigned -and (Test-Path $unsignedApk)) {
        $apkPath = $unsignedApk
        $isUnsigned = $true
        Write-Host "  [WARN] Using unsigned APK (-AllowUnsigned): $apkPath" -ForegroundColor Yellow
    } else {
        throw "Signed release APK not found at '$signedApk'. Run 'pwsh -File ./scripts/init-release-keystore.ps1' (or set NULLCOST_KEYSTORE_*/env vars), or pass -AllowUnsigned for an R8 dry-run."
    }

    Write-Host "=== Release Gate: Stage 4 - aapt2 Zero-Network, Package & Version Audit ===" -ForegroundColor Cyan
    $aapt2 = Get-Aapt2Path
    if (-not $aapt2) { throw "aapt2 not found under ANDROID_HOME/build-tools." }

    $perms = (& $aapt2 dump permissions $apkPath 2>&1) -join "`n"
    Add-Content -Path $logFile -Value "`n=== RELEASE APK PERMISSIONS ===`n$perms"
    if ($perms -match 'android\.permission\.(INTERNET|ACCESS_NETWORK_STATE)') {
        throw "PRIVACY VIOLATION: Release APK contains forbidden network permission!`n$perms"
    }
    if ($perms -notmatch '(?m)^package:\s*com\.nullcost\.app\s*$') {
        throw "PACKAGE VIOLATION: Release APK package is not exactly 'com.nullcost.app'!`n$perms"
    }

    $badging = (& $aapt2 dump badging $apkPath 2>&1) -join "`n"
    Add-Content -Path $logFile -Value "`n=== RELEASE APK BADGING (HEAD) ===`n$(($badging -split "`n" | Select-Object -First 20) -join "`n")"
    $badgingPattern = "package:\s+name='com\.nullcost\.app'\s+versionCode='$([regex]::Escape($versionCode))'\s+versionName='$([regex]::Escape($versionName))'"
    if ($badging -notmatch $badgingPattern) {
        throw "BADGING MISMATCH: Release APK badging does not match com.nullcost.app v$versionName (code $versionCode)."
    }
    Write-Host "  [PASS] package=com.nullcost.app, versionName=$versionName, versionCode=$versionCode, zero network perms" -ForegroundColor Green

    Write-Host "=== Release Gate: Stage 5 - Real-Device ABI Filter Audit ===" -ForegroundColor Cyan
    $zip = [System.IO.Compression.ZipFile]::OpenRead($apkPath)
    try {
        $abis = [System.Collections.Generic.HashSet[string]]::new()
        foreach ($entry in $zip.Entries) {
            if ($entry.FullName -match '^lib/([^/]+)/.+\.so$') {
                [void]$abis.Add($Matches[1])
            }
        }
    }
    finally {
        $zip.Dispose()
    }
    $abiList = @($abis | Sort-Object)
    Add-Content -Path $logFile -Value "`n=== RELEASE APK ABIS ===`n$($abiList -join ', ')"
    if (($abis -notcontains "arm64-v8a") -or ($abis -notcontains "armeabi-v7a")) {
        throw "ABI VIOLATION: Expected arm64-v8a and armeabi-v7a native libs, found: $($abiList -join ', ')"
    }
    if (($abis -contains "x86") -or ($abis -contains "x86_64")) {
        throw "ABI VIOLATION: Emulator architecture (x86/x86_64) leaked into Release APK: $($abiList -join ', ')"
    }
    Write-Host "  [PASS] Native ABIs: $($abiList -join ', ') (emulator ABIs excluded)" -ForegroundColor Green

    Write-Host "=== Release Gate: Stage 6 - Signature Verification ===" -ForegroundColor Cyan
    if ($isUnsigned) {
        Write-Host "  [SKIP] Unsigned dry-run (-AllowUnsigned); skipping apksigner." -ForegroundColor Yellow
    } else {
        $apksigner = Get-ApksignerPath
        if (-not $apksigner) { throw "apksigner not found under ANDROID_HOME/build-tools." }
        $oldPref = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        $sigOut = (& $apksigner verify --verbose --print-certs $apkPath 2>&1) -join "`n"
        $sigExit = $LASTEXITCODE
        $ErrorActionPreference = $oldPref
        Add-Content -Path $logFile -Value "`n=== APKSIGNER VERIFY ===`n$sigOut"
        if ($sigExit -ne 0) {
            throw "apksigner verification failed (exit $sigExit).`n$sigOut"
        }
        Write-Host "  [PASS] Signature verified by apksigner" -ForegroundColor Green
    }

    Write-Host "=== Release Gate: Stage 7 - Emit Dist APK & SHA256SUMS.txt ===" -ForegroundColor Cyan
    if (-not (Test-Path $distDir)) {
        New-Item -ItemType Directory -Path $distDir -Force | Out-Null
    }
    $distFileName = if ($isUnsigned) {
        "nullCost-v$versionName-unsigned.apk"
    } else {
        "nullCost-v$versionName.apk"
    }
    $distApkPath = Join-Path $distDir $distFileName
    Copy-Item -Path $apkPath -Destination $distApkPath -Force

    $sha256 = (Get-FileHash -Path $distApkPath -Algorithm SHA256).Hash.ToLowerInvariant()
    $sumsPath = Join-Path $distDir "SHA256SUMS.txt"
    [System.IO.File]::WriteAllText($sumsPath, "$sha256  $distFileName`n", [System.Text.UTF8Encoding]::new($false))

    $apkSizeMb = [Math]::Round((Get-Item $distApkPath).Length / 1MB, 2)
    $mappingPath = Join-Path $repoRoot "app/build/outputs/mapping/release/mapping.txt"
    $mappingStatus = if (Test-Path $mappingPath) { $mappingPath } else { "(not found)" }

    Write-Host "`n[RELEASE GATE PASS]" -ForegroundColor Green
    Write-Host "  APK     : $distApkPath ($apkSizeMb MB)"
    Write-Host "  SHA-256 : $sha256"
    Write-Host "  Sums    : $sumsPath"
    Write-Host "  Mapping : $mappingStatus"
    Write-Host "  Log     : $logFile" -ForegroundColor DarkGray
    exit 0
}
catch {
    Write-Host "`n[RELEASE GATE FAILED] $($_.Exception.Message)" -ForegroundColor Red
    Write-Host "  Log: $logFile" -ForegroundColor DarkGray
    exit 1
}
finally {
    Pop-Location
}
