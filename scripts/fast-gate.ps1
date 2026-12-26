<#
.SYNOPSIS
Fast Gate for nullCost: static guards + ktlint + detekt + compile + JVM/Robolectric unit tests.
Writes full logs to .harness/logs/ and prints concise structured feedback.
#>
[CmdletBinding()]
param(
    [string]$Module = "",
    [switch]$SkipStatic,
    [switch]$SkipTests,
    [switch]$NoDaemon
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\env.ps1"

$repoRoot = Get-NullCostRepoRoot
$logDir = Ensure-HarnessLogDir
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$logFile = Join-Path $logDir "fast-gate-$stamp.log"
$swTotal = [System.Diagnostics.Stopwatch]::StartNew()

$stageResults = [System.Collections.Generic.List[PSCustomObject]]::new()

function Record-Stage {
    param([string]$Stage, [string]$Status, [double]$Seconds, [string]$Note = "")
    $stageResults.Add([PSCustomObject]@{
        Stage   = $Stage
        Status  = $Status
        Seconds = [Math]::Round($Seconds, 1)
        Note    = $Note
    })
}

Push-Location $repoRoot
try {
    # Stage 1: Static security & architecture guards
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    & pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\check-guards.ps1" 2>&1 | Tee-Object -FilePath $logFile -Append | Out-Null
    $guardExit = $LASTEXITCODE
    $sw.Stop()
    if ($guardExit -ne 0) {
        Record-Stage "check-guards" "FAIL" $sw.Elapsed.TotalSeconds "See details below"
        & pwsh -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\check-guards.ps1"
        throw "Static guards failed."
    }
    Record-Stage "check-guards" "PASS" $sw.Elapsed.TotalSeconds "All 6 guards passed"

    # Verify Gradle Wrapper exists
    $gradlew = Join-Path $repoRoot "gradlew.bat"
    if (-not (Test-Path $gradlew)) {
        throw "gradlew.bat not found at repository root."
    }

    # Build task list
    $tasks = [System.Collections.Generic.List[string]]::new()
    if (-not [string]::IsNullOrWhiteSpace($Module)) {
        $mod = if ($Module.StartsWith(":")) { $Module } else { ":$Module" }
        $isPureJvm = ($mod -eq ":core:model" -or $mod -eq ":core:parser")
        if (-not $SkipStatic) {
            $tasks.Add("${mod}:ktlintCheck")
            $tasks.Add("${mod}:detekt")
        }
        if (-not $SkipTests) {
            if ($isPureJvm) {
                $tasks.Add("${mod}:test")
            } else {
                $tasks.Add("${mod}:testDebugUnitTest")
            }
        } else {
            if ($isPureJvm) {
                $tasks.Add("${mod}:compileKotlin")
            } else {
                $tasks.Add("${mod}:compileDebugKotlin")
            }
        }
    } else {
        if (-not $SkipStatic) {
            $tasks.Add("ktlintCheck")
            $tasks.Add("detekt")
        }
        if (-not $SkipTests) {
            $tasks.Add(":core:model:test")
            $tasks.Add(":core:parser:test")
            $tasks.Add(":core:database:testDebugUnitTest")
            $tasks.Add(":core:storage:testDebugUnitTest")
            $tasks.Add(":core:ui:testDebugUnitTest")
            $tasks.Add(":feature:ledger:testDebugUnitTest")
            $tasks.Add(":feature:stats:testDebugUnitTest")
            $tasks.Add(":feature:assets:testDebugUnitTest")
            $tasks.Add(":feature:settings:testDebugUnitTest")
            $tasks.Add(":app:testDebugUnitTest")
        } else {
            $tasks.Add("assembleDebug")
        }
    }

    # Stage 2: Gradle execution
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $gradleArgs = @("--console=plain", "--warning-mode=summary")
    if ($NoDaemon) {
        $gradleArgs += "--no-daemon"
    }
    $gradleArgs += $tasks.ToArray()
    Add-Content -Path $logFile -Value "`n=== GRADLE: gradlew.bat $($gradleArgs -join ' ') ==="
    $oldPref = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    & $gradlew @gradleArgs 2>&1 | Out-File -FilePath $logFile -Append -Encoding utf8
    $gradleExit = $LASTEXITCODE
    $ErrorActionPreference = $oldPref
    $sw.Stop()

    if ($gradleExit -ne 0) {
        Record-Stage "gradle-fast-gate" "FAIL" $sw.Elapsed.TotalSeconds "Exit $gradleExit"
        Write-Host "`n=== Fast Gate Summary ===" -ForegroundColor Red
        foreach ($r in $stageResults) {
            $c = if ($r.Status -eq "PASS") { "Green" } else { "Red" }
            Write-Host ("  [{0}] {1,-20} ({2}s) {3}" -f $r.Status, $r.Stage, $r.Seconds, $r.Note) -ForegroundColor $c
        }
        Write-Host "`nKey failure lines (full log: $logFile):" -ForegroundColor Yellow
        Get-Content $logFile | Select-String -Pattern "\.kt:[0-9]+:|\.kts:[0-9]+:|FAILURE:|What went wrong:|e: |FAILED|Error:|Violation" | Select-Object -Last 30 | ForEach-Object {
            Write-Host "  $($_.Line)"
        }
        exit 1
    }

    Record-Stage "gradle-fast-gate" "PASS" $sw.Elapsed.TotalSeconds "$($tasks.Count) task(s) green"
    $swTotal.Stop()

    Write-Host "`n=== Fast Gate Summary (Total: $([Math]::Round($swTotal.Elapsed.TotalSeconds, 1))s) ===" -ForegroundColor Green
    foreach ($r in $stageResults) {
        Write-Host ("  [{0}] {1,-20} ({2}s) {3}" -f $r.Status, $r.Stage, $r.Seconds, $r.Note) -ForegroundColor Green
    }
    Write-Host "  Log: $logFile" -ForegroundColor DarkGray
    exit 0
}
catch {
    Write-Host "`n[FAST GATE FAILED] $($_.Exception.Message)" -ForegroundColor Red
    Write-Host "  Log: $logFile" -ForegroundColor DarkGray
    exit 1
}
finally {
    Pop-Location
}
