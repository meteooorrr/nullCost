# `:core:ui` Module Contract

## Role
Layer 1 shared Jetpack Compose & Material 3 UI design system module:
- `NullCostTheme` (light/dark tokens), typography, spacing.
- Global amount-hiding ("eye toggle") formatting helper (`MoneyText`).
- Reusable components: daily summary bar, category badges, confirmation dialogs, chart rendering primitives.

## Dependency Rules
- **Allowed project dependencies**: `:core:model` ONLY.
- **Forbidden**: Dependencies on `:core:database`, `:core:storage`, `:core:parser`, `:feature:*`, or `:app`.

## Invariants
- Composables must be stateless/hoisted where possible for fast Robolectric UI unit testing.
- Money display must always honor the privacy hide-amount flag.

## Verification
- Targeted fast gate: `pwsh -File ./scripts/fast-gate.ps1 -Module :core:ui`
