<#
.SYNOPSIS
Cold-start entrypoint for every new nullCost Agent/Developer session (<2s read-only).
Pass -Smoke to also run a baseline fast-gate check.
#>
[CmdletBinding()]
param(
    [switch]$Smoke
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\scripts\env.ps1"

$repoRoot = Get-NullCostRepoRoot
$sw = [System.Diagnostics.Stopwatch]::StartNew()

Push-Location $repoRoot
try {
    Write-Host "============================================================" -ForegroundColor Cyan
    Write-Host "  nullCost Cold-Start Briefing (I-T-E-S-F Harness)" -ForegroundColor Cyan
    Write-Host "============================================================" -ForegroundColor Cyan

    # 1. Environment & Toolchain
    $javaCmd = Get-Command java -ErrorAction SilentlyContinue
    $adbCmd = Get-Command adb -ErrorAction SilentlyContinue
    $aapt2 = Get-Aapt2Path
    $hooksPath = (git config --get core.hooksPath 2>$null)
    $emuInstalled = Test-Path (Join-Path $env:ANDROID_HOME "emulator\emulator.exe")
    $avdExists = Test-Path (Join-Path $env:ANDROID_AVD_HOME "nullcost_api35_atd.ini")

    Write-Host "`n[E/T] Toolchain & Environment" -ForegroundColor Yellow
    Write-Host ("  JAVA_HOME        : {0} ({1})" -f $env:JAVA_HOME, $(if ($javaCmd) { "OK" } else { "MISSING" }))
    Write-Host ("  ANDROID_HOME     : {0} (aapt2: {1})" -f $env:ANDROID_HOME, $(if ($aapt2) { "OK" } else { "MISSING" }))
    Write-Host ("  ADB              : {0}" -f $(if ($adbCmd) { $adbCmd.Source } else { "MISSING" }))
    Write-Host ("  GRADLE_USER_HOME : {0}" -f $env:GRADLE_USER_HOME)
    Write-Host ("  ANDROID_AVD_HOME : {0} (emulator: {1}, avd: {2})" -f $env:ANDROID_AVD_HOME, $(if ($emuInstalled) { "installed" } else { "not-installed" }), $(if ($avdExists) { "ready" } else { "not-created" }))
    Write-Host ("  Git Hooks        : {0}" -f $(if ($hooksPath -eq ".githooks") { "ACTIVE (.githooks)" } else { "INACTIVE (run scripts/setup-hooks.ps1)" }))

    # 2. Connected ADB Targets (quick non-blocking check)
    $adbDevices = @()
    if ($adbCmd) {
        $oldPref = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        $rawDevices = & adb devices 2>$null
        $ErrorActionPreference = $oldPref
        foreach ($l in $rawDevices) {
            if ($l -match '^([^\s]+)\s+device$') { $adbDevices += $Matches[1] }
        }
    }
    Write-Host ("  ADB Targets      : {0}" -f $(if ($adbDevices.Count -gt 0) { $adbDevices -join ", " } else { "none connected" }))

    # 3. Git Status & Recent Commits
    $branch = (git rev-parse --abbrev-ref HEAD 2>$null)
    $dirtyCount = @(git status --porcelain 2>$null).Count
    $recentCommits = @(git log -n 5 --oneline 2>$null)

    Write-Host "`n[Git] Repository State" -ForegroundColor Yellow
    Write-Host ("  Branch           : {0} (dirty files: {1})" -f $branch, $dirtyCount)
    foreach ($c in $recentCommits) {
        Write-Host "    $c" -ForegroundColor DarkGray
    }

    # 4. Feature List Progress & Next One-by-One Item
    $flPath = Join-Path $repoRoot "feature_list.json"
    if (Test-Path $flPath) {
        $fl = Get-Content -Path $flPath -Raw | ConvertFrom-Json
        $total = $fl.features.Count
        $passed = @($fl.features | Where-Object { $_.passes -eq $true }).Count
        $nextItem = $fl.features | Where-Object { $_.passes -ne $true } | Select-Object -First 1

        Write-Host "`n[S] Feature Queue ($passed / $total passing)" -ForegroundColor Yellow
        if ($nextItem) {
            Write-Host ("  Next One-by-One  : [{0}] ({1} | {2}) {3}" -f $nextItem.id, $nextItem.milestone, $nextItem.module, $nextItem.title) -ForegroundColor Green
            Write-Host ("  Gate Level       : {0}" -f $nextItem.gate_level)
            Write-Host ("  Verify Command   : {0}" -f $nextItem.verify_cmd)
            Write-Host "  Acceptance:"
            foreach ($acc in $nextItem.acceptance) {
                Write-Host "    - $acc"
            }
            if ($nextItem.module -like ":*") {
                $modAgents = Join-Path $repoRoot (Join-Path ($nextItem.module.TrimStart(':').Replace(':', '\')) "AGENTS.md")
                if (Test-Path $modAgents) {
                    Write-Host ("  Module Contract  : {0}" -f $modAgents.Substring($repoRoot.Length + 1)) -ForegroundColor Cyan
                }
            }
        } else {
            Write-Host "  All features in feature_list.json are passing!" -ForegroundColor Green
        }
    }

    # 5. PROGRESS.md Snapshot
    $progPath = Join-Path $repoRoot "PROGRESS.md"
    if (Test-Path $progPath) {
        Write-Host "`n[S] PROGRESS.md Snapshot" -ForegroundColor Yellow
        Get-Content -Path $progPath | Select-String -Pattern "^- \*\*(Active Milestone|Overall Progress|Last Verified Gate|Current Blocker)\*\*:" | ForEach-Object {
            Write-Host "  $($_.Line)"
        }
    }

    $sw.Stop()
    Write-Host ("`n[OK] Cold-start complete in {0}s. Read AGENTS.md before editing." -f [Math]::Round($sw.Elapsed.TotalSeconds, 2)) -ForegroundColor Cyan

    if ($Smoke) {
        Write-Host "`nRunning baseline -Smoke fast gate..." -ForegroundColor Cyan
        & pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\scripts\fast-gate.ps1"
        exit $LASTEXITCODE
    }
}
finally {
    Pop-Location
}
