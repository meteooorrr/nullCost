# `:feature:assets` Module Contract

## Role
Layer 2 feature module owning savings, accounts, liabilities, savings plans, and lending/borrowing:
- Accounts (bank card, Alipay, WeChat, cash, credit card, Huabei, custom) with optional credit limit, billing day, and due day.
- Total Assets / Total Liabilities / Net Worth overview + manual balance calibration (creates dedicated adjustment record without mutating history).
- Multiple targeted savings plans with selectable included accounts, progress bar, and monthly gap.
- Lending (`LEND`) & borrowing (`BORROW`) ledger with counterparties and partial repayment settlement.

## Dependency Rules
- **Allowed project dependencies**: `:core:*` ONLY.
- **Forbidden**: Any `:feature:*` or `:app` dependency.

## Invariants
- Manual balance calibration MUST NEVER rewrite historical transactions or distort daily income/expense stats.
- All balance, target, and repayment math uses `Long` cents (`Money`).

## Verification
- Targeted fast gate: `pwsh -File ./scripts/fast-gate.ps1 -Module :feature:assets`
