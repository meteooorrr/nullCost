# `:feature:stats` Module Contract

## Role
Layer 2 feature module owning multi-dimensional financial analytics & chart export:
- Weekly / monthly / yearly switcher with arbitrary historical year/month browsing (including imported multi-year history).
- Income/expense trend line/bar chart with YoY/MoM comparisons.
- Category share pie chart & ranking + daily spending heatmap/bar chart.
- High-resolution PNG chart report rendering and export to SAF `charts/`.

## Dependency Rules
- **Allowed project dependencies**: `:core:*` ONLY.
- **Forbidden**: Any `:feature:*` or `:app` dependency.

## Invariants
- Strictly exclude soft-deleted records, internal transfers/repayments, balance adjustments, and `excludeFromStats` entries; offset linked refunds.
- All aggregation math MUST stay in integer `Long` cents until final display formatting.

## Verification
- Targeted fast gate: `pwsh -File ./scripts/fast-gate.ps1 -Module :feature:stats`
