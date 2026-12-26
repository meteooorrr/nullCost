<p align="center">
  <a href="../README.md">简体中文</a> |
  <a href="README-EN.md">English</a>
</p>

<div align="center">

# nullCost

**A 100% offline Android personal expense & asset tracker built for zero-friction logging, exact integer-cent accounting, and complete local data ownership.**

[![Version](https://img.shields.io/badge/version-v1.0.0--beta.1-blue.svg)](https://github.com/meteooorrr/nullCost/releases)
[![Download](https://img.shields.io/badge/download-APK%20(Releases)-2ea44f.svg?logo=android&logoColor=white)](https://github.com/meteooorrr/nullCost/releases)
[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026--35)-3DDC84.svg?logo=android&logoColor=white)](../app/build.gradle.kts)
[![Offline](https://img.shields.io/badge/network-100%25%20offline%20(0%20permissions)-success.svg)](../app/src/main/AndroidManifest.xml)
[![Stack](https://img.shields.io/badge/Kotlin%202.0-Jetpack%20Compose%20%7C%20Material%203-7F52FF.svg?logo=kotlin&logoColor=white)](../gradle/libs.versions.toml)
[![Progress](https://img.shields.io/badge/V1%20features-31%2F31%20passing-brightgreen.svg)](../feature_list.json)
[![License](https://img.shields.io/badge/license-MIT-orange.svg)](../LICENSE)

</div>

---

**nullCost** is a privacy-first, strictly offline personal finance application for Android written in Kotlin and Jetpack Compose (Material 3). It requires **zero network permissions**, contains **zero analytics, telemetry, ads, or cloud sync**, stores all monetary values as exact integer `Long` cents (`Money`), and keeps your records transparently accessible in a standard local `Documents/NullCost/` folder.

> **Current Status**: **V1 (`1.0.0`) complete — `31 / 31` planned features implemented and verified** across unit tests, Robolectric Compose UI tests, static privacy/architecture guards, APK zero-network audits, Android 35 emulator walkthroughs, and physical Android 14 device verification. Now entering public beta **`v1.0.0-beta.1`**.

## Download (Beta Pre-release)

- **Download APK**: Visit [GitHub Releases](https://github.com/meteooorrr/nullCost/releases) to download `nullCost-v1.0.0-beta.1.apk` and `SHA256SUMS.txt` (this link points to the Releases page while in Pre-release beta; `/releases/latest` activates once stable `v1.0.0` is published).
- **Compatibility & Security**: Android 8.0+ (`arm64-v8a` / `armeabi-v7a`), package `com.nullcost.app`, zero network permissions. Future `beta.2` and stable `v1.0.0` builds share the same signing key for seamless in-place upgrades preserving all data.
- **Install Tip**: Allow "Install unknown apps" when prompted on first sideload, and consider binding `Documents/NullCost/` under **Settings → Data & Backup**.

## Screenshots

<table>
  <tr>
    <td align="center" width="25%">
      <img src="screenshots/ledger-dark.png" width="210" alt="Daily Ledger (Dark Mode)" /><br />
      <sub><b>Daily Ledger (Dark Mode)</b><br />Daily summary bars & Recycle Bin badge</sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/privacy-mask.png" width="210" alt="Privacy Eye Mask" /><br />
      <sub><b>Privacy Eye Mask</b><br />One-tap global **** amount masking</sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/ocr-confirm.png" width="210" alt="Offline Receipt OCR" /><br />
      <sub><b>Offline Receipt OCR</b><br />Bundled ML Kit & auto-correction</sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/stats-charts.png" width="210" alt="Trends & Category Breakdown" /><br />
      <sub><b>Trends & Category Breakdown</b><br />Canvas line chart, donut & ranking</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="25%">
      <img src="screenshots/assets-overview.png" width="210" alt="Net Worth & Accounts" /><br />
      <sub><b>Net Worth & Accounts</b><br />Assets, liabilities, savings & loans</sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/bill-import.png" width="210" alt="Historical Bill Import" /><br />
      <sub><b>Historical Bill Import</b><br />WeChat/Alipay parsing, dedupe & mapping</sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/saf-backup.png" width="210" alt="SAF Directory & Migration Backup" /><br />
      <sub><b>SAF & Migration Backup</b><br />Yearly CSV & SHA-256 full backup</sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/exported-report.png" width="210" alt="Exported HD PNG Report" /><br />
      <sub><b>Exported HD PNG Report</b><br />MoM/YoY, trends, breakdown & heatmap</sub>
    </td>
  </tr>
</table>

## Features

### 1. Daily Ledger & Zero-Friction Entry
- **Quick Manual Entry**: Log expenses, income, transfers, and credit-card/debt repayments with a 4-column quick category grid ("tap-to-log"), custom date/time, notes, optional tags, and compact numeric keypad.
- **Hybrid Account Linkage**: Selecting an account automatically updates its balance; transfers and debt repayments perform bilateral account updates while remaining excluded from daily spending statistics.
- **Daily-Grouped Home Ledger**: Reverse-chronological transaction stream with per-day income, expense, and net summary bars, monthly overview cards, quick month picker, and detail/edit flows.
- **Refund Offset & Reimbursements**: Record full or partial refunds against existing expenses for accurate net-expense accounting and automatic balance rollback; mark items as reimbursement / excluded from stats.
- **Recycle Bin (Soft-Delete Safety)**: Deleting any transaction moves it to the Recycle Bin and safely rolls back linked account balances. Supports one-tap restore and user-confirmed permanent purge (never auto-cleared).
- **Custom Categories & Tags**: Built-in default category seeds (non-destructive on upgrades), custom category creation/editing (name, icon, color, ordering, archive without distorting history), and multi-tag management with confirmed permanent deletion for archived tags.

### 2. Assets, Liabilities, Savings Plans & Loans
- **Deposit & Liability Accounts**: Manage 9 account types (bank card, Alipay, WeChat, cash, credit card, Huabei, custom assets/liabilities, etc.) with optional credit limit, billing day, due day, and available credit tracking; supports archive, restore, and reference-checked confirmed permanent deletion for archived accounts.
- **Real-Time Net Worth & Balance Calibration**: Live Total Assets, Total Liabilities, and Net Worth summary card; manual balance calibration generates standalone `BALANCE_ADJUSTMENT` records without modifying historical transactions or distorting daily spending.
- **Multi-Plan Savings Tracker**: Create multiple goal-based savings plans with target amount, target date, and flexible account linking; automatically computes saved totals, completion progress, and remaining monthly savings gap.
- **Lending & Borrowing Ledger**: Track money lent ("owed to me") and borrowed ("I owe") with incremental partial repayments, one-tap full settlement, optional account cashflow linkage, and live integration into asset/liability details and net worth.

### 3. Multi-Period Analytics & HD Chart Export
- **Week / Month / Year Engine**: Switch seamlessly between weekly, monthly, and yearly views and browse arbitrary historical periods (`1970–2100`) under unified net-expense accounting.
- **Interactive Trend Charts & Comparisons**: Pure Compose Canvas line and bar trend charts with tap node inspection, accompanied by period-over-period (MoM/WoW) and year-over-year (YoY) delta cards.
- **Category Breakdown & Daily Distribution**: Expense and income donut share chart, descending category rankings with drill-down transaction dialogs, and monthly daily calendar heatmap / bar distribution views.
- **HD PNG Report Export**: Offscreen 1080p PNG report rendering (respecting privacy amount masking) exported to `Documents/NullCost/charts/` or via the Android system Save-As dialog.

### 4. Offline Chat Entry, Receipt OCR & Local Auto-Correction
- **Offline Natural-Language Chat Entry**: Pure-JVM Chinese colloquial parser supporting single and multi-item inputs (e.g. `"午饭28 奶茶15"`, `"买菜 35.5 微信"`, `"昨天打车18"`, `"工资 8000 招商"`), spoken currency units, relative/explicit dates, direction, account hints, and notes.
- **Offline Payment/Bill Screenshot OCR**: Uses Android's system Photo Picker (zero broad gallery permissions) and bundled offline ML Kit Chinese OCR (`com.google.mlkit:text-recognition-chinese`, no Play Services download, transitive `datatransport` components stripped) to extract amount, merchant, time, payment method, and direction from WeChat Pay and Alipay screenshots.
- **Editable Confirmation Cards & Auto-Learning**: Review and edit parsed entries in batch before saving; changing a category immediately writes to the local keyword/merchant correction dictionary so future parses improve automatically.

### 5. Historical Bill Import & Batch Undo
- **Official & Custom Bill Parsers**: Built-in parsers for WeChat Pay (CSV/XLSX) and Alipay (auto-detecting UTF-8 and GBK/GB18030 CSV/XLSX), plus a custom CSV/XLSX column-mapping engine with multi-sheet support and XML/ZIP-bomb hardening.
- **Duplicate Detection & Category Mapping**: Flags suspected duplicates (by time window, amount, type, and summary similarity, defaulting them to skip) and handles unknown categories via mapping to existing categories or one-tap creation.
- **Balance-Safe Import & Batch Undo**: Historical imports never retroactively mutate current account balances; every import is tracked by batch ID and supports one-tap soft-delete undo.

### 6. Local Data Ownership, Migration Backup & Privacy Lock
- **Append-Only Public SAF Directory**: Bind `Documents/NullCost/` once via Android SAF (`OPEN_DOCUMENT_TREE`) with structured subdirectories (`records/`, `backups/`, `charts/`, `imports/`, `receipts/`), health checks, and strict append-only guarantees (never auto-deletes user files).
- **Yearly Plaintext CSV Export**: Export multi-year ledgers into Excel-compatible UTF-8 BOM CSV files (`records/2024.csv`, `2025.csv`, ...).
- **One-Tap Migration Backup & Verified Restore**: Generate timestamped, SHA-256 verified full-database migration ZIP archives covering all 11 Room tables (including recycle bin); restoring validates checksums & integrity and automatically creates a pre-restore safety snapshot before overwriting non-empty data.
- **Local Privacy Lock & Amount Masking**: Protect access with BiometricPrompt and a local salted PBKDF2-HMAC-SHA256 PIN fallback, toggle global privacy-eye amount masking (`****`) across all screens/dialogs/exports, and enable optional `FLAG_SECURE` to block screenshots and recent-apps previews.

## Milestone Progress

| Milestone | Scope | Status |
| --- | --- | --- |
| **M0** | Engineering Harness (`AGENTS.md`, static guards, CI gates, Git hooks) & 10-module Gradle skeleton | Done (`2/2`) |
| **M1** | Core integer-cent domain models, Room V1 database, Material 3 UI & privacy mask, categories/tags, quick entry, daily ledger, refunds, recycle bin | Done (`8/8`) |
| **M2** | Deposit & liability accounts, net worth summary, manual balance calibration, multi-plan savings tracker, lending/borrowing ledger | Done (`4/4`) |
| **M3** | Week/Month/Year stats engine, interactive trend charts & YoY/MoM cards, category pie/ranking & monthly heatmap, HD PNG report export | Done (`4/4`) |
| **M4** | Offline Chinese chat parser, local correction dictionary, conversational confirmation UI, bundled offline ML Kit receipt OCR | Done (`4/4`) |
| **M5** | WeChat Pay CSV/XLSX parser, Alipay GBK/UTF-8 CSV/XLSX parser, custom column-mapping & duplicate detection, import wizard & batch undo | Done (`4/4`) |
| **M6** | Append-only SAF `Documents/NullCost/` manager, yearly UTF-8 BOM CSV export, SHA-256 migration backup/restore, biometric/PIN privacy lock, V1 end-to-end acceptance | Done (`5/5`) |

> See [feature_list.json](../feature_list.json) and [PROGRESS.md](../PROGRESS.md) for detailed acceptance criteria and verification logs.

## Privacy & Data-Safety Guarantees

- **Zero Network Permissions**: `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` are statically forbidden and stripped via `tools:node="remove"` in [AndroidManifest.xml](../app/src/main/AndroidManifest.xml), then double-audited by `aapt2` and on-device `dumpsys`.
- **Exact Integer-Cent Math**: All monetary fields and ledger calculations use `Money(cents: Long)` — never `Float` or `Double`.
- **No Destructive Migrations**: Room forbids `fallbackToDestructiveMigration()`; every schema upgrade requires an explicit `Migration` and exported schema JSON.
- **Never Auto-Delete User Data**: Transactions soft-delete to the Recycle Bin, `Documents/NullCost/` is strictly append-only, and static guards block unapproved deletion APIs.
- **Debug/Release Isolation**: Debug builds use `com.nullcost.app.debug` (`applicationIdSuffix = ".debug"`) so test data never touches release data.

## Architecture & File Structure

nullCost follows a strict 10-module unidirectional dependency DAG with pure-Kotlin constructor DI (`AppContainer`, no Hilt/Dagger/KAPT):

```text
nullCost/
├── app/                   # Layer 3: App shell, AppContainer DI, Compose Navigation, privacy lock host, Manifest permission strips
├── feature/               # Layer 2: Feature modules (feature-to-feature dependencies forbidden)
│   ├── ledger/            #   Quick entry, chat entry, receipt OCR, daily home ledger, refunds, recycle bin
│   ├── stats/             #   Multi-period stats engine, Compose Canvas charts, HD PNG report renderer/exporter
│   ├── assets/            #   Accounts, net worth, balance calibration, savings plans, lending/borrowing ledger
│   └── settings/          #   Categories/tags, historical bill import wizard, SAF & migration backup/restore, privacy lock
├── core/                  # Layer 1 (Android Core) & Layer 0 (Pure JVM)
│   ├── model/             #   Layer 0 (Pure JVM): Money(Long cents), domain entities & ledger calculators
│   ├── parser/            #   Layer 0 (Pure JVM): Chat parser, correction engine, OCR extractor, WeChat/Alipay/Custom bill parsers & deduper
│   ├── database/          #   Layer 1: Room V1 database, 11 tables, DAOs, exported schemas & migration registry
│   ├── storage/           #   Layer 1: SAF Documents/NullCost/ manager, yearly CSV exporter, chart/receipt writers, SHA-256 backup codec
│   └── ui/                #   Layer 1: Material 3 theme, privacy-eye mask, MoneyText, DailySummaryBar & shared dialogs
├── scripts/               # Verification gates (check-guards, fast-gate, slow-gate, adb-safe, verify-device, emulator launcher)
└── docs/                  # Architecture, data schema, Windows CLI setup, harness guide, real-device SOP & screenshots
```

### Public Local Directory Layout (`Documents/NullCost/`)

```text
Documents/NullCost/
├── records/    # Yearly UTF-8 BOM plaintext CSV exports (2024.csv, 2025.csv, 2026.csv)
├── backups/    # Timestamped SHA-256 migration backup ZIPs (nullcost_backup_YYYYMMDD_HHMMSS.zip)
├── charts/     # Exported HD PNG statistics reports (stats_YYYY_MM.png, stats_YYYY_Www.png, stats_YYYY.png)
├── imports/    # Optional folder for source WeChat/Alipay/Custom historical bills
└── receipts/   # User-saved receipt images organized by receipts/YYYY/MM/
```

## Dependencies

- **JDK**: JDK 17 LTS
- **Android SDK**: `compileSdk = 35`, `targetSdk = 35`, `minSdk = 26`, Build Tools `35.0.0`
- **Build System**: Gradle `8.11.1` Wrapper, Android Gradle Plugin `8.7.3`, Kotlin `2.0.21`, KSP `2.0.21-1.0.28`
- **Core Libraries**:
  - Jetpack Compose BOM `2024.12.01`, Material 3, Navigation Compose `2.8.5`
  - Room `2.6.1` (SQLite), Kotlinx Coroutines `1.9.0`, Kotlinx Serialization JSON `1.7.3`
  - AndroidX Biometric `1.1.0`, DocumentFile `1.0.1`
  - Bundled Offline ML Kit Chinese Text Recognition `16.0.1`
- **Quality & Testing**: ktlint `12.1.2`, detekt `1.23.7`, JUnit 4, Robolectric `4.14.1`, Compose UI Test

## How to Build

### 1. Environment Setup

You can build nullCost either in Android Studio or via a lightweight CLI-only setup (**JDK 17 + Android Command-line Tools**, no Android Studio required). See [ENV_SETUP.md](ENV_SETUP.md) for the complete Windows setup guide.

### 2. Clone & Cold-Start Check

```powershell
git clone https://github.com/meteooorrr/nullCost.git
cd nullCost

# Verify toolchain, Git hooks, and repository state
pwsh -File ./init.ps1

# (Optional) Activate local Git hooks (commit-msg, pre-commit, pre-push)
pwsh -File ./scripts/setup-hooks.ps1
```

### 3. Run Fast Gate (Guards + Lint + Compile + All JVM & Robolectric Tests)

```powershell
# Full 10-module fast gate
pwsh -File ./scripts/fast-gate.ps1

# Or target a single module (e.g. :core:parser)
pwsh -File ./scripts/fast-gate.ps1 -Module :core:parser
```

### 4. Build Debug APK & Run Zero-Network Audit

```powershell
# Build debug APK (com.nullcost.app.debug) + aapt2 zero-network & package audit
pwsh -File ./scripts/slow-gate.ps1 -ApkOnly

# Full slow gate: build + APK audit + safe ADB install/launch/logcat/permission smoke test
pwsh -File ./scripts/slow-gate.ps1

# Build & audit Release APK (R8 shrinking + zero-network/ABI/signature checks + SHA256SUMS.txt)
pwsh -File ./scripts/verify-release-apk.ps1

# Standard Gradle build (Debug APK output: app/build/outputs/apk/debug/app-debug.apk)
./gradlew :app:assembleDebug
```

### 5. Real-Device or Emulator Verification

```powershell
# Physical Android device verification (strictly targets physical phone; see docs/REAL_DEVICE_VERIFICATION.md)
pwsh -File ./scripts/verify-device.ps1

# Interactive Android 35 emulator GUI with automatic install & launch
pwsh -File ./scripts/start-emulator.ps1 -Build -InstallAndLaunch
```

> Tip: If Maven Central / Google Maven access is slow in your network environment, pass `-Pnullcost.useAliyunMirror=true` to Gradle.

## Documentation

- [README.md](../README.md) — Simplified Chinese README（默认中文说明）
- [ARCHITECTURE.md](ARCHITECTURE.md) — Module boundaries, `AppContainer` DI, and testing strategy
- [DATA_SCHEMA.md](DATA_SCHEMA.md) — Room schema, migration rules, and `Documents/NullCost/` SAF layout
- [ENV_SETUP.md](ENV_SETUP.md) — Lightweight Windows Android CLI build setup
- [HARNESS.md](HARNESS.md) — Verification gates, static guards, and engineering workflow
- [REAL_DEVICE_VERIFICATION.md](REAL_DEVICE_VERIFICATION.md) — Physical Android device verification SOP
- [RELEASE_GUIDE.md](RELEASE_GUIDE.md) — Release SOP, multi-machine keystore backup, GitHub Actions Secrets & checklist

## License

This project is licensed under the [MIT License](../LICENSE).
