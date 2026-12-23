# Shared environment normalizer for nullCost Harness scripts.
# Dot-source this file: . "$PSScriptRoot\env.ps1"

$script:NullCostRepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path

function Get-NullCostRepoRoot {
    return $script:NullCostRepoRoot
}

function Initialize-NullCostEnv {
    $defaults = @{
        "JAVA_HOME"        = "E:\Android\jdk-17"
        "ANDROID_HOME"     = "E:\Android\Sdk"
        "ANDROID_SDK_ROOT" = "E:\Android\Sdk"
        "GRADLE_USER_HOME" = "E:\Android\gradle-home"
        "ANDROID_AVD_HOME" = "E:\Android\avd"
    }

    foreach ($key in $defaults.Keys) {
        $current = [Environment]::GetEnvironmentVariable($key, "Process")
        if ([string]::IsNullOrWhiteSpace($current)) {
            $userVal = [Environment]::GetEnvironmentVariable($key, "User")
            if (-not [string]::IsNullOrWhiteSpace($userVal)) {
                [Environment]::SetEnvironmentVariable($key, $userVal, "Process")
            } else {
                [Environment]::SetEnvironmentVariable($key, $defaults[$key], "Process")
            }
        }
    }

    $priorityPaths = @(
        (Join-Path $env:JAVA_HOME "bin"),
        (Join-Path $env:ANDROID_HOME "platform-tools"),
        (Join-Path $env:ANDROID_HOME "cmdline-tools\latest\bin"),
        (Join-Path $env:ANDROID_HOME "emulator")
    )

    $existingEntries = @()
    if ($env:Path) {
        $existingEntries = $env:Path.Split(';', [System.StringSplitOptions]::RemoveEmptyEntries)
    }

    $merged = [System.Collections.Generic.List[string]]::new()
    foreach ($p in $priorityPaths) {
        if ((Test-Path $p) -and -not ($merged -contains $p)) {
            $merged.Add($p)
        }
    }
    foreach ($p in $existingEntries) {
        if (-not ($merged -contains $p)) {
            $merged.Add($p)
        }
    }
    $env:Path = ($merged -join ';')
}

function Ensure-HarnessLogDir {
    $logDir = Join-Path $script:NullCostRepoRoot ".harness\logs"
    if (-not (Test-Path $logDir)) {
        New-Item -ItemType Directory -Path $logDir -Force | Out-Null
    }
    return $logDir
}

function Get-Aapt2Path {
    $candidate = Join-Path $env:ANDROID_HOME "build-tools\35.0.0\aapt2.exe"
    if (Test-Path $candidate) { return $candidate }
    $buildToolsRoot = Join-Path $env:ANDROID_HOME "build-tools"
    if (Test-Path $buildToolsRoot) {
        $found = Get-ChildItem -Path $buildToolsRoot -Filter "aapt2.exe" -Recurse -ErrorAction SilentlyContinue |
            Sort-Object FullName -Descending | Select-Object -First 1
        if ($found) { return $found.FullName }
    }
    return $null
}

Initialize-NullCostEnv
