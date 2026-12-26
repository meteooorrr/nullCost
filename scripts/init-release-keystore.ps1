<#
.SYNOPSIS
Interactive release keystore initializer & GitHub Secrets Base64 exporter for nullCost.
Generates a PKCS12 RSA-4096 signing keystore outside the repository, writes gitignored
keystore.properties at the repo root, and exports ANDROID_KEYSTORE_BASE64.txt alongside the keystore.
#>
[CmdletBinding()]
param(
    [string]$KeystorePath = "E:\Android\signing\nullcost-release.jks",
    [string]$KeyAlias = "nullcost-release",
    [int]$ValidityDays = 10000,
    [switch]$ExportBase64Only
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\env.ps1"

$repoRoot = Get-NullCostRepoRoot
$normRepoRoot = [System.IO.Path]::GetFullPath($repoRoot).TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
$fullKeystorePath = [System.IO.Path]::GetFullPath($KeystorePath)

$comparison = if ($script:IsWindowsHost) { [System.StringComparison]::OrdinalIgnoreCase } else { [System.StringComparison]::Ordinal }
if ($fullKeystorePath.StartsWith($normRepoRoot, $comparison)) {
    throw "SAFETY VIOLATION: Refusing to place signing keystore inside the repository ($fullKeystorePath). Choose a path outside $repoRoot (e.g. E:\Android\signing\nullcost-release.jks)."
}

function Convert-SecureStringToPlainText {
    param([System.Security.SecureString]$SecureValue)
    return [System.Net.NetworkCredential]::new("", $SecureValue).Password
}

function Export-KeystoreBase64 {
    param([string]$SourceKeystorePath)
    if (-not (Test-Path $SourceKeystorePath)) {
        throw "Keystore not found at: $SourceKeystorePath"
    }
    $bytes = [System.IO.File]::ReadAllBytes($SourceKeystorePath)
    $b64 = [Convert]::ToBase64String($bytes)
    $parentDir = Split-Path $SourceKeystorePath -Parent
    $b64File = Join-Path $parentDir "ANDROID_KEYSTORE_BASE64.txt"
    [System.IO.File]::WriteAllText($b64File, $b64, [System.Text.UTF8Encoding]::new($false))

    $clipboardCopied = $false
    if (Get-Command Set-Clipboard -ErrorAction SilentlyContinue) {
        try {
            Set-Clipboard -Value $b64
            $clipboardCopied = $true
        } catch {
            $clipboardCopied = $false
        }
    }

    Write-Host "`n[OK] Exported Base64 secret outside repo:" -ForegroundColor Green
    Write-Host "  File      : $b64File" -ForegroundColor Cyan
    Write-Host "  Length    : $($b64.Length) chars" -ForegroundColor DarkGray
    if ($clipboardCopied) {
        Write-Host "  Clipboard : Copied (ready to paste into GitHub Secret ANDROID_KEYSTORE_BASE64)" -ForegroundColor Green
    }
    return $b64File
}

if ($ExportBase64Only) {
    $b64File = Export-KeystoreBase64 -SourceKeystorePath $fullKeystorePath
    Write-Host "`nNext steps:" -ForegroundColor Yellow
    Write-Host "  1. Open GitHub repo -> Settings -> Secrets and variables -> Actions"
    Write-Host "  2. Update/add secret ANDROID_KEYSTORE_BASE64 with the single-line content of $b64File"
    Write-Host "  3. Delete $b64File once saved in GitHub Secrets."
    exit 0
}

if (Test-Path $fullKeystorePath) {
    throw "Keystore already exists at '$fullKeystorePath'. Refusing to overwrite or delete an existing signing key! Use -ExportBase64Only to re-export Base64 for GitHub Secrets."
}

$keytoolName = if ($script:IsWindowsHost) { "keytool.exe" } else { "keytool" }
$keytool = if (-not [string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
    $candidate = Join-Path $env:JAVA_HOME (Join-Path "bin" $keytoolName)
    if (Test-Path $candidate) { $candidate } else { $keytoolName }
} else {
    $keytoolName
}

if (-not (Get-Command $keytool -ErrorAction SilentlyContinue) -and -not (Test-Path $keytool)) {
    throw "keytool not found. Ensure JAVA_HOME points to JDK 17 (expected E:\Android\jdk-17 on Windows)."
}

Write-Host "=== nullCost Release Keystore Setup ===" -ForegroundColor Cyan
Write-Host "  Target path : $fullKeystorePath"
Write-Host "  Alias       : $KeyAlias"
Write-Host "  Validity    : $ValidityDays days (RSA 4096, PKCS12)"
Write-Host "  Security    : Passwords are read silently and never logged or committed.`n"

$secPass1 = Read-Host -Prompt "Enter new keystore password (min 8 chars)" -AsSecureString
$secPass2 = Read-Host -Prompt "Confirm keystore password" -AsSecureString
$plainPass1 = Convert-SecureStringToPlainText -SecureValue $secPass1
$plainPass2 = Convert-SecureStringToPlainText -SecureValue $secPass2

if ($plainPass1.Length -lt 8) {
    throw "Password must be at least 8 characters long."
}
if ($plainPass1 -cne $plainPass2) {
    throw "Passwords do not match. Aborting without creating keystore."
}

$parentDir = Split-Path $fullKeystorePath -Parent
if (-not (Test-Path $parentDir)) {
    New-Item -ItemType Directory -Path $parentDir -Force | Out-Null
}

try {
    $env:NULLCOST_TMP_STOREPASS = $plainPass1
    $env:NULLCOST_TMP_KEYPASS = $plainPass1

    & $keytool -genkeypair -v `
        -storetype PKCS12 `
        -keystore $fullKeystorePath `
        -alias $KeyAlias `
        -keyalg RSA `
        -keysize 4096 `
        -validity $ValidityDays `
        -dname "CN=nullCost, OU=Release, O=nullCost, L=Unknown, ST=Unknown, C=CN" `
        -storepass:env NULLCOST_TMP_STOREPASS `
        -keypass:env NULLCOST_TMP_KEYPASS
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $fullKeystorePath)) {
        throw "keytool failed with exit code $LASTEXITCODE."
    }

    $normalizedForProps = $fullKeystorePath.Replace('\', '/')
    $propsPath = Join-Path $repoRoot "keystore.properties"
    $propsContent = @(
        "storeFile=$normalizedForProps"
        "storePassword=$plainPass1"
        "keyAlias=$KeyAlias"
        "keyPassword=$plainPass1"
    ) -join "`n"
    [System.IO.File]::WriteAllText($propsPath, $propsContent + "`n", [System.Text.UTF8Encoding]::new($false))

    Write-Host "`n[PASS] Created keystore and local gitignored config:" -ForegroundColor Green
    Write-Host "  Keystore            : $fullKeystorePath"
    Write-Host "  keystore.properties : $propsPath (gitignored & blocked by pre-commit hook)"
}
finally {
    Remove-Item Env:\NULLCOST_TMP_STOREPASS -ErrorAction SilentlyContinue
    Remove-Item Env:\NULLCOST_TMP_KEYPASS -ErrorAction SilentlyContinue
    $plainPass1 = $null
    $plainPass2 = $null
}

$b64File = Export-KeystoreBase64 -SourceKeystorePath $fullKeystorePath

Write-Host "`n=== REQUIRED NEXT STEPS ===" -ForegroundColor Yellow
Write-Host "  1. BACK UP '$fullKeystorePath' + password + alias '$KeyAlias' in your password manager (Bitwarden/1Password/KeePassXC)."
Write-Host "     Losing this keystore means existing users cannot upgrade in place!"
Write-Host "  2. In GitHub repo -> Settings -> Secrets and variables -> Actions -> New repository secret, add 4 secrets:"
Write-Host "       - ANDROID_KEYSTORE_BASE64   : single-line content of $b64File"
Write-Host "       - ANDROID_KEYSTORE_PASSWORD : the password you just entered"
Write-Host "       - ANDROID_KEY_ALIAS         : $KeyAlias"
Write-Host "       - ANDROID_KEY_PASSWORD      : the password you just entered"
Write-Host "  3. Delete '$b64File' after pasting into GitHub Secrets."
Write-Host "  4. Build & audit signed Release APK locally:"
Write-Host "       pwsh -File ./scripts/verify-release-apk.ps1"
