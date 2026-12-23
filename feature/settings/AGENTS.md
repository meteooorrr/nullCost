# `:feature:settings` Module Contract

## Role
Layer 2 feature module owning customization, import, storage/backup, and local privacy lock:
- Custom 1-level quick categories (icon/color/sort/archive) and optional tags.
- Historical bill import wizard (WeChat/Alipay/custom CSV & XLSX) with duplicate preview, category mapping/creation, and batch manual undo.
- SAF public directory binding (`Documents/NullCost/`), yearly CSV sync, and one-click migration backup/restore.
- Biometric / local salted-hash PIN privacy lock settings.

## Dependency Rules
- **Allowed project dependencies**: `:core:*` ONLY.
- **Forbidden**: Any `:feature:*` or `:app` dependency.

## Invariants
- Historical imports MUST NOT retroactively alter current account balances.
- Restoring a migration backup MUST snapshot current DB first to prevent accidental data loss.
- Public SAF directory files are append-only; never auto-clean old backups or exports.

## Verification
- Targeted fast gate: `pwsh -File ./scripts/fast-gate.ps1 -Module :feature:settings`
