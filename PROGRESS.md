# nullCost Project Progress (S - Status)

> Updated at the end of every session. Keep concise and factual so a cold-start agent understands current state in <10 seconds.

## Current Snapshot
- **Active Milestone**: `M1` — 核心数据模型、数据库与日常记账闭环（`M0` 已全部完成）
- **Overall Progress**: `6 / 31` items passing (`H-001`, `H-002`, `F-001`, `F-002`, `F-003`, `F-004` passed; `F-005`..`F-029` pending)
- **Last Verified Gate**: `fast-gate.ps1 -Module :feature:settings`, full `fast-gate.ps1`, & full standalone `slow-gate.ps1` + interactive Android 35 emulator (`nullcost_api35_atd`) UI smoke walkthrough (PASS, 10 modules + 6 guards + ktlint + detekt + JVM/Robolectric Compose UI tests + APK zero-network audit + live emulator launch/seeding/UI zero-crash check)
- **Current Blocker**: None

## Environment Readiness
- **JDK 17**: `E:\Android\jdk-17` (verified)
- **Android SDK 35**: `E:\Android\Sdk` (`platforms/android-35`, `build-tools/35.0.0`, `platform-tools`, `emulator`, `system-images/android-35/aosp_atd/x86_64`)
- **ADB**: Single binary `E:\Android\Sdk\platform-tools\adb.exe` (verified)
- **Gradle Cache**: `E:\Android\gradle-home` (Gradle 8.11.1 Wrapper active; zero C-drive `.gradle` pollution)
- **Git Hooks**: Active via `.githooks/` (`commit-msg`, `pre-commit`, `pre-push`)
- **Emulator (`nullcost_api35_atd`)**: Installed & verified in `E:\Android\avd\nullcost_api35_atd.avd` (WHPX + hardware GPU `auto`, `1080×2400 @ 420dpi`, `4G RAM`; GUI launcher codified in `scripts/start-emulator.ps1` with automatic `aosp_atd` HWUI display fix)

## Next Recommended Action
1. Continue `M1` strictly one-by-one with **`F-005`** (`:feature:ledger`: manual quick bookkeeping screen and hybrid account balance linking).
2. Read `feature/ledger/AGENTS.md` before coding `F-005`.

## Session Log
- `2026-12-24`: Completed **`F-004`** (`:feature:settings` + `:app` wiring) — implemented built-in first-launch category seed data (`DefaultCategorySeeds`: 12 expense + 6 income categories with `CategoryIconCatalog` keys & 16-color `CategoryColorPalette`), thread-safe idempotent `CategoryTagRepository` (never overwrites user edits or re-seeds after archiving; soft-archive/restore only; atomic sort reordering), pure-Kotlin DI `CategoryTagManagementViewModel`, Material 3 Settings Hub / `CategoryManagementScreen` / `TagManagementScreen` / `CategoryTagEditorDialogs`, `:app` `AppContainer` + `MainActivity` startup seeding & API 35 `consumeWindowInsets` fix, and 12 repository/ViewModel/Robolectric Compose UI tests; also fixed `scripts/slow-gate.ps1` emulator array unwrapping; verified with targeted `:feature:settings` fast gate, full `fast-gate.ps1`, standalone `slow-gate.ps1`, and live Android 35 emulator interactive UI walkthrough.
- `2026-12-24`: Completed **`F-003`** (`:core:ui`) — built minimalist Material 3 light/dark `NullCostTheme` (`NullCostLightColorScheme`, `NullCostDarkColorScheme`, semantic finance `NullCostExtendedColors`, tabular-numeral `NullCostTypography`, `NullCostShapes`, `NullCostSpacing`), global privacy hide-amount state (`PrivacyMaskController`, `LocalHideAmounts`, `ProvidePrivacyMask`, `rememberPrivacyMaskController`, `PrivacyEyeToggleButton`), unified `MoneyMaskFormatter` / `MoneyText` / `TransactionAmountText` (masking to `****`), reusable components (`DailySummaryBar`, `CategoryIconCatalog`, `CategoryIconBadge`, `EmptyStateView`, `ConfirmActionDialog`), and 12 JVM + Robolectric Compose UI tests; passed targeted `:core:ui` fast gate, full `fast-gate.ps1`, and `slow-gate.ps1 -ApkOnly`.
- `2026-12-24`: Completed **`F-002`** (`:core:database`) — implemented `NullCostDatabase` (V1, `exportSchema = true`, exported `schemas/.../1.json`), explicit `NullCostMigrations` registry and `NullCostDatabaseFactory` (zero destructive migration), all 11 Room entities with indices/foreign keys, enum `NullCostTypeConverters`, 9 DAOs (`TransactionDao`, `TransactionSummaryDao`, `CategoryDao`, `TagDao`, `AccountDao`, `SavingsPlanDao`, `LoanDao`, `CorrectionRuleDao`, `ImportBatchDao`) + domain mappers, and Robolectric in-memory tests verifying CRUD, soft-delete/restore/recycle-bin purge guards, and exact SQL integer-cent aggregation matching `LedgerCalculator`; passed targeted and full `fast-gate.ps1`.
- `2026-12-24`: Completed **`F-001`** (`:core:model`) — expanded exact integer-cent `Money` value class (overflow-safe arithmetic, grouping/currency formatting, exact pure-integer `parseYuan`, `Long.MIN_VALUE` boundary safety), implemented all core `@Serializable` pure-JVM domain models (`Transaction`, `TransactionType`, `Category`, `Tag`, `Account`, `AccountType`, `SavingsPlan`, `LoanRecord`, `LoanRepayment`, `CorrectionRule`, `ImportBatch`) and `LedgerCalculator` calculation primitives with full JVM unit tests; passed targeted and full `fast-gate.ps1`.
- `2026-12-23`: Completed **M0 (`H-001` & `H-002`)** — landed full I-T-E-S-F harness (`AGENTS.md`, `PROGRESS.md`, `feature_list.json`, `init.ps1`/`init.sh`, `scripts/`, `.githooks/`, `docs/`), bootstrapped Gradle 8.11.1 Wrapper and 10-module DAG with per-module `AGENTS.md`, passed full fast gate and binary APK zero-network audit.
- `2026-12-23`: Installed & verified Android 35 `aosp_atd` emulator under `E:\Android\`, passed full `slow-gate.ps1` on `emulator-5554`, and codified interactive launcher (`scripts/start-emulator.ps1`), AVD display/GPU config patching (`scripts/setup-emulator.ps1`), and `aosp_atd` GUI rendering caveats into `AGENTS.md`, `docs/HARNESS.md`, and `docs/ENV_SETUP.md`.
