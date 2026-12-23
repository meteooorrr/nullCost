# `:core:model` Module Contract

## Role
Layer 0 pure-JVM domain model module. Holds exact integer money types (`Money` in `Long` cents), immutable ledger/asset/savings/loan/import domain models, and pure calculation primitives.

## Dependency Rules
- **Allowed project dependencies**: NONE.
- **Forbidden**: Any `com.android.*` plugin or Android SDK imports (`android.*`, `androidx.*`).

## Invariants
- All monetary fields MUST use `Long` cents (or `Money`). Never use `Float` or `Double`.
- Domain models must remain immutable Kotlin data/value classes with zero I/O or UI concerns.

## Verification
- Targeted fast gate: `pwsh -File ./scripts/fast-gate.ps1 -Module :core:model`
