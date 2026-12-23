<#
.SYNOPSIS
Configure git to use the repository-tracked .githooks directory.
#>
[CmdletBinding()]
param()

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\env.ps1"

$repoRoot = Get-NullCostRepoRoot
Push-Location $repoRoot
try {
    git config core.hooksPath .githooks
    $configured = git config --get core.hooksPath
    if ($configured -ne ".githooks") {
        throw "Failed to set core.hooksPath to .githooks (got '$configured')"
    }
    Write-Host "[OK] Git hooks enabled: core.hooksPath = $configured" -ForegroundColor Green
    Get-ChildItem (Join-Path $repoRoot ".githooks") -File | ForEach-Object {
        Write-Host "  - $($_.Name)" -ForegroundColor DarkGray
    }
} finally {
    Pop-Location
}
