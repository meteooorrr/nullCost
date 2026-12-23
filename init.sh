#!/usr/bin/env sh
# Cross-shell cold-start entrypoint for nullCost.
# Delegates to init.ps1 via PowerShell 7 (pwsh) or Windows PowerShell.
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
PS_SCRIPT="$SCRIPT_DIR/init.ps1"

if command -v pwsh.exe >/dev/null 2>&1; then
    exec pwsh.exe -NoProfile -ExecutionPolicy Bypass -File "$PS_SCRIPT" "$@"
elif command -v pwsh >/dev/null 2>&1; then
    exec pwsh -NoProfile -ExecutionPolicy Bypass -File "$PS_SCRIPT" "$@"
elif command -v powershell.exe >/dev/null 2>&1; then
    exec powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$PS_SCRIPT" "$@"
else
    echo "[ERROR] PowerShell (pwsh) not found. Please run init.ps1 from PowerShell." >&2
    exit 1
fi
