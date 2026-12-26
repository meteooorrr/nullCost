<#
.SYNOPSIS
Static security, privacy, data-safety, and architecture DAG guard for nullCost.
#>
[CmdletBinding()]
param()

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\env.ps1"

$repoRoot = Get-NullCostRepoRoot
$violations = [System.Collections.Generic.List[string]]::new()
$results = [System.Collections.Generic.List[PSCustomObject]]::new()

function Add-CheckResult {
    param([string]$Name, [string[]]$CheckErrors)
    if ($CheckErrors.Count -eq 0) {
        $results.Add([PSCustomObject]@{ Guard = $Name; Status = "PASS"; Detail = "OK" })
    } else {
        $results.Add([PSCustomObject]@{ Guard = $Name; Status = "FAIL"; Detail = "$($CheckErrors.Count) violation(s)" })
        foreach ($e in $CheckErrors) { $violations.Add("[$Name] $e") }
    }
}

function Get-SourceFiles {
    param([string[]]$Extensions, [string]$SubPathFilter = "")
    $excludeDirs = @("/.git/", "/.gradle/", "/build/", "/.harness/", "/.idea/")
    $normalizedFilter = if ($SubPathFilter) { $SubPathFilter.Replace('\', '/') } else { "" }
    Get-ChildItem -Path $repoRoot -Recurse -File -ErrorAction SilentlyContinue | Where-Object {
        $norm = $_.FullName.Replace('\', '/')
        $extOk = $Extensions -contains $_.Extension.ToLowerInvariant()
        if (-not $extOk) { return $false }
        foreach ($ex in $excludeDirs) {
            if ($norm -like "*$ex*") { return $false }
        }
        if ($normalizedFilter -and ($norm -notlike "*$normalizedFilter*")) { return $false }
        return $true
    }
}

# 1. Zero-network guard (Manifests & dependencies)
$netErrors = [System.Collections.Generic.List[string]]::new()
$manifests = Get-SourceFiles -Extensions @(".xml") | Where-Object { $_.Name -eq "AndroidManifest.xml" }
foreach ($mf in $manifests) {
    $lines = Get-Content -Path $mf.FullName
    for ($i = 0; $i -lt $lines.Count; $i++) {
        $line = $lines[$i]
        if ($line -match 'android\.permission\.(INTERNET|ACCESS_NETWORK_STATE)') {
            # Allow ONLY if this element explicitly removes the permission via tools:node="remove"
            $window = ($lines[([Math]::Max(0, $i - 2))..([Math]::Min($lines.Count - 1, $i + 2))] -join " ")
            if ($window -notmatch 'tools:node\s*=\s*"remove"') {
                $rel = $mf.FullName.Substring($repoRoot.Length + 1)
                $netErrors.Add("${rel}:$($i + 1) requests forbidden network permission without tools:node=`"remove`"")
            }
        }
    }
}
$depFiles = Get-SourceFiles -Extensions @(".kts", ".toml") | Where-Object {
    $_.Name -eq "build.gradle.kts" -or $_.Name -eq "libs.versions.toml"
}
$forbiddenNetLibs = @(
    'com\.squareup\.okhttp3',
    'com\.squareup\.retrofit2',
    'io\.ktor:ktor-client',
    'com\.android\.volley',
    'com\.google\.firebase',
    'play-services-analytics'
)
foreach ($df in $depFiles) {
    $lines = Get-Content -Path $df.FullName
    for ($i = 0; $i -lt $lines.Count; $i++) {
        foreach ($pat in $forbiddenNetLibs) {
            if ($lines[$i] -match $pat) {
                $rel = $df.FullName.Substring($repoRoot.Length + 1)
                $netErrors.Add("${rel}:$($i + 1) references forbidden network/telemetry dependency ($pat)")
            }
        }
    }
}
Add-CheckResult -Name "Zero-Network" -CheckErrors $netErrors.ToArray()

# 2. Room destructive migration guard
$roomErrors = [System.Collections.Generic.List[string]]::new()
$ktFiles = Get-SourceFiles -Extensions @(".kt")
foreach ($kf in $ktFiles) {
    $lines = Get-Content -Path $kf.FullName
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i] -match 'fallbackToDestructiveMigration') {
            $rel = $kf.FullName.Substring($repoRoot.Length + 1)
            $roomErrors.Add("${rel}:$($i + 1) forbids fallbackToDestructiveMigration")
        }
    }
}
Add-CheckResult -Name "No-Destructive-Migration" -CheckErrors $roomErrors.ToArray()

# 3. Integer money guard (no Float/Double for monetary identifiers in src/main)
$moneyErrors = [System.Collections.Generic.List[string]]::new()
$mainKtFiles = $ktFiles | Where-Object { $_.FullName.Replace('\', '/') -like "*/src/main/*" }
$moneyRegex = '(?i)\b(amount|price|balance|money|income|expense|cost|cents|fee|creditLimit|targetAmount|principal|repayment)\w*\s*:\s*(Float|Double)\b'
foreach ($kf in $mainKtFiles) {
    $lines = Get-Content -Path $kf.FullName
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i] -match $moneyRegex -and $lines[$i] -notmatch 'SAFETY_ALLOW_FLOAT_UI') {
            $rel = $kf.FullName.Substring($repoRoot.Length + 1)
            $moneyErrors.Add("${rel}:$($i + 1) uses Float/Double for money field: $($lines[$i].Trim())")
        }
    }
}
Add-CheckResult -Name "Integer-Money-Only" -CheckErrors $moneyErrors.ToArray()

# 4. Data-deletion safety guard (no unannotated physical file/SAF deletes or Room @Delete)
$delErrors = [System.Collections.Generic.List[string]]::new()
$deletePatterns = @(
    '\.deleteRecursively\s*\(',
    'Files\.delete(IfExists)?\s*\(',
    '(?i)\b\w*(file|doc|document|dir|folder|receipt|backup|chart|csv|export|tree)\w*\.delete\s*\(',
    '^\s*@Delete\b'
)
foreach ($kf in $mainKtFiles) {
    $lines = Get-Content -Path $kf.FullName
    for ($i = 0; $i -lt $lines.Count; $i++) {
        $prev = if ($i -gt 0) { $lines[$i - 1] } else { "" }
        $curr = $lines[$i]
        foreach ($dp in $deletePatterns) {
            if ($curr -match $dp) {
                if (($curr -notmatch 'SAFETY_ALLOW_DELETE:') -and ($prev -notmatch 'SAFETY_ALLOW_DELETE:')) {
                    $rel = $kf.FullName.Substring($repoRoot.Length + 1)
                    $delErrors.Add("${rel}:$($i + 1) unannotated deletion detected (add '// SAFETY_ALLOW_DELETE: <reason>' if explicitly approved): $($curr.Trim())")
                }
            }
        }
    }
}
Add-CheckResult -Name "No-Auto-Delete" -CheckErrors $delErrors.ToArray()

# 5. Module dependency DAG guard
$dagErrors = [System.Collections.Generic.List[string]]::new()
$moduleRules = @{
    ":core:model"      = @{ Allowed = @(); ForbidAndroid = $true }
    ":core:parser"     = @{ Allowed = @(":core:model"); ForbidAndroid = $true }
    ":core:database"   = @{ Allowed = @(":core:model"); ForbidAndroid = $false }
    ":core:storage"    = @{ Allowed = @(":core:model"); ForbidAndroid = $false }
    ":core:ui"         = @{ Allowed = @(":core:model"); ForbidAndroid = $false }
    ":feature:ledger"  = @{ Allowed = @(":core:model", ":core:database", ":core:storage", ":core:parser", ":core:ui"); ForbidAndroid = $false }
    ":feature:stats"   = @{ Allowed = @(":core:model", ":core:database", ":core:storage", ":core:parser", ":core:ui"); ForbidAndroid = $false }
    ":feature:assets"  = @{ Allowed = @(":core:model", ":core:database", ":core:storage", ":core:parser", ":core:ui"); ForbidAndroid = $false }
    ":feature:settings"= @{ Allowed = @(":core:model", ":core:database", ":core:storage", ":core:parser", ":core:ui"); ForbidAndroid = $false }
    ":app"             = @{ Allowed = @(":core:model", ":core:database", ":core:storage", ":core:parser", ":core:ui", ":feature:ledger", ":feature:stats", ":feature:assets", ":feature:settings"); ForbidAndroid = $false }
}
foreach ($mod in $moduleRules.Keys) {
    $relDir = $mod.TrimStart(':').Replace(':', [System.IO.Path]::DirectorySeparatorChar)
    $gradleFile = Join-Path $repoRoot (Join-Path $relDir "build.gradle.kts")
    if (-not (Test-Path $gradleFile)) { continue }
    $content = Get-Content -Path $gradleFile -Raw
    $rule = $moduleRules[$mod]
    if ($rule.ForbidAndroid -and ($content -match 'com\.android\.|android\.library|android\.application')) {
        $dagErrors.Add("$mod must remain pure JVM (Android plugin detected in $($relDir.Replace('\', '/'))/build.gradle.kts)")
    }
    $matches = [regex]::Matches($content, 'project\("(:[^"]+)"\)')
    foreach ($m in $matches) {
        $dep = $m.Groups[1].Value
        if ($rule.Allowed -notcontains $dep) {
            $dagErrors.Add("$mod -> $dep violates module DAG (allowed: $($rule.Allowed -join ', '))")
        }
    }
}
Add-CheckResult -Name "Module-DAG" -CheckErrors $dagErrors.ToArray()

# 6. feature_list.json integrity & root AGENTS.md size guard
$metaErrors = [System.Collections.Generic.List[string]]::new()
$flPath = Join-Path $repoRoot "feature_list.json"
if (-not (Test-Path $flPath)) {
    $metaErrors.Add("Missing feature_list.json")
} else {
    try {
        $fl = Get-Content -Path $flPath -Raw | ConvertFrom-Json
        $ids = [System.Collections.Generic.HashSet[string]]::new()
        foreach ($f in $fl.features) {
            if (-not $ids.Add($f.id)) { $metaErrors.Add("Duplicate feature id: $($f.id)") }
            if ([string]::IsNullOrWhiteSpace($f.verify_cmd)) { $metaErrors.Add("$($f.id) missing verify_cmd") }
            if (-not $f.acceptance -or $f.acceptance.Count -eq 0) { $metaErrors.Add("$($f.id) empty acceptance criteria") }
        }
    } catch {
        $metaErrors.Add("Invalid JSON in feature_list.json: $($_.Exception.Message)")
    }
}
$agentsPath = Join-Path $repoRoot "AGENTS.md"
if (-not (Test-Path $agentsPath)) {
    $metaErrors.Add("Missing root AGENTS.md")
} else {
    $agentLines = (Get-Content -Path $agentsPath).Count
    if ($agentLines -gt 160) {
        $metaErrors.Add("Root AGENTS.md has $agentLines lines (must stay <= 150 lines; move details to docs/)")
    }
}
Add-CheckResult -Name "Harness-Metadata" -CheckErrors $metaErrors.ToArray()

# Structured output
Write-Host "=== nullCost Static Guards ===" -ForegroundColor Cyan
foreach ($r in $results) {
    $color = if ($r.Status -eq "PASS") { "Green" } else { "Red" }
    Write-Host ("  [{0}] {1,-26} {2}" -f $r.Status, $r.Guard, $r.Detail) -ForegroundColor $color
}

if ($violations.Count -gt 0) {
    Write-Host "`nViolations:" -ForegroundColor Red
    foreach ($v in $violations) {
        Write-Host "  - $v" -ForegroundColor Red
    }
    exit 1
}

exit 0
