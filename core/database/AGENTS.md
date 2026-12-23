# `:core:database` Module Contract

## Role
Layer 1 Android persistence module built on Room (SQLite). Owns all database entities, DAOs, schema exports (`schemas/`), explicit `Migration` definitions, and local repository adapters.

## Dependency Rules
- **Allowed project dependencies**: `:core:model` ONLY.
- **Forbidden**: Dependencies on `:core:storage`, `:core:ui`, `:core:parser`, `:feature:*`, or `:app`.

## Invariants
- **NEVER** call `fallbackToDestructiveMigration()` or `fallbackToDestructiveMigrationFrom(...)`.
- `exportSchema = true` MUST remain enabled; commit every version schema JSON under `core/database/schemas/`.
- All deletions default to soft delete (`deletedAt != null`). Physical `@Delete` requires explicit recycle-bin user confirmation and `// SAFETY_ALLOW_DELETE: <reason>`.
- All monetary columns store `Long` cents (`amountCents`, `balanceCents`, etc.).

## Verification
- Targeted fast gate: `pwsh -File ./scripts/fast-gate.ps1 -Module :core:database`
