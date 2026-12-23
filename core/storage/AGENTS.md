# `:core:storage` Module Contract

## Role
Layer 1 Android external-storage module managing the user-authorized public SAF directory (`Documents/NullCost/`):
- Fixed subdirectories: `records/`, `backups/`, `charts/`, `imports/`, `receipts/`.
- Yearly plain UTF-8 BOM CSV export (`records/YYYY.csv`).
- Full migration backup bundle creation & verified restore (`backups/`).
- Exported stat charts (`charts/`) and optional receipt attachments (`receipts/YYYY/MM/`).

## Dependency Rules
- **Allowed project dependencies**: `:core:model` ONLY.
- **Forbidden**: Dependencies on `:core:database`, `:core:ui`, `:feature:*`, or `:app`.

## Invariants
- **Append-only public directory**: NEVER auto-delete or prune any file inside `Documents/NullCost/`.
- Use Android SAF (`OPEN_DOCUMENT_TREE` + `DocumentFile`); never request `MANAGE_EXTERNAL_STORAGE`.
- Never write outside the user-granted tree URI or app-private temporary staging directory.

## Verification
- Targeted fast gate: `pwsh -File ./scripts/fast-gate.ps1 -Module :core:storage`
