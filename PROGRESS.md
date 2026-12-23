# nullCost Project Progress (S - Status)

> Updated at the end of every session. Keep concise and factual so a cold-start agent understands current state in <10 seconds.

## Current Snapshot
- **Active Milestone**: `M1` — 核心数据模型、数据库与日常记账闭环（`M0` 已全部完成）
- **Overall Progress**: `2 / 31` items passing (`H-001`, `H-002` passed; `F-001`..`F-029` pending)
- **Last Verified Gate**: `fast-gate.ps1` (PASS, 10 modules + guards + ktlint + detekt + JVM/Robolectric tests) & `slow-gate.ps1` (PASS, `com.nullcost.app.debug` 17.33 MB, zero network permissions, `emulator-5554` install/launch/zero-crash smoke verified)
- **Current Blocker**: None

## Environment Readiness
- **JDK 17**: `E:\Android\jdk-17` (verified)
- **Android SDK 35**: `E:\Android\Sdk` (`platforms/android-35`, `build-tools/35.0.0`, `platform-tools`, `emulator`, `system-images/android-35/aosp_atd/x86_64`)
- **ADB**: Single binary `E:\Android\Sdk\platform-tools\adb.exe` (verified)
- **Gradle Cache**: `E:\Android\gradle-home` (Gradle 8.11.1 Wrapper active; zero C-drive `.gradle` pollution)
- **Git Hooks**: Active via `.githooks/` (`commit-msg`, `pre-commit`, `pre-push`)
- **Emulator (`nullcost_api35_atd`)**: Installed & verified in `E:\Android\avd\nullcost_api35_atd.avd` (WHPX + hardware GPU `auto`, `1080×2400 @ 420dpi`, `4G RAM`; GUI launcher codified in `scripts/start-emulator.ps1` with automatic `aosp_atd` HWUI display fix)

## Next Recommended Action
1. Start `M1` strictly one-by-one with **`F-001`** (`:core:model`: Money value class + core domain entities & enums).
2. Read `core/model/AGENTS.md` and `docs/DATA_SCHEMA.md` before coding `F-001`.

## Session Log
- `2026-12-23`: Completed **M0 (`H-001` & `H-002`)** — landed full I-T-E-S-F harness (`AGENTS.md`, `PROGRESS.md`, `feature_list.json`, `init.ps1`/`init.sh`, `scripts/`, `.githooks/`, `docs/`), bootstrapped Gradle 8.11.1 Wrapper and 10-module DAG with per-module `AGENTS.md`, passed full fast gate and binary APK zero-network audit.
- `2026-12-23`: Installed & verified Android 35 `aosp_atd` emulator under `E:\Android\`, passed full `slow-gate.ps1` on `emulator-5554`, and codified interactive launcher (`scripts/start-emulator.ps1`), AVD display/GPU config patching (`scripts/setup-emulator.ps1`), and `aosp_atd` GUI rendering caveats into `AGENTS.md`, `docs/HARNESS.md`, and `docs/ENV_SETUP.md`.
