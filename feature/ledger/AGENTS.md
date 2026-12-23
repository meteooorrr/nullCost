# `:feature:ledger` Module Contract

## Role
Layer 2 feature module owning daily cashflow & quick logging:
- Home daily-grouped ledger with per-day income / expense / balance summary.
- Manual quick-entry (expense, income, transfer, credit-card/Huabei repayment) with hybrid account balance linkage.
- Refund offset & reimbursement/exclude-from-stats flags.
- Recycle bin soft-delete, restore, and user-confirmed hard delete.
- Offline chat quick-entry UI and bundled ML Kit Chinese OCR wrapper (via Photo Picker, calling `:core:parser` for text structuring and auto-correction learning).

## Dependency Rules
- **Allowed project dependencies**: `:core:*` ONLY.
- **Forbidden**: Any `:feature:*` or `:app` dependency.

## Invariants
- Deletion MUST default to soft delete; hard delete requires explicit confirmation inside recycle bin.
- Photo selection MUST use Android Photo Picker (never `READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE`).

## Verification
- Targeted fast gate: `pwsh -File ./scripts/fast-gate.ps1 -Module :feature:ledger`
