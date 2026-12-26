# nullCost Agent Ground Rules (I - Instructions)

`nullCost` is a 100% offline Android personal expense & asset tracker built with Kotlin, Jetpack Compose, Material 3, Room, and pure-Kotlin DI (`AppContainer`). Every agent working in this repository MUST obey these immutable rules.

## 1. Session Cold Start & One-by-One Loop
1. **Always run cold start first**: Execute `pwsh -File ./init.ps1` (or `./init.sh`) before exploring files or editing code.
2. **Read status before acting**: Check `PROGRESS.md`, `feature_list.json`, and the target module's `<module>/AGENTS.md`.
3. **One-by-one closure**: Pick **exactly ONE** incomplete item (`"passes": false`) per session in dependency order. Never bundle unrelated features into one change.
4. **Verify before marking pass**: Run `pwsh -File ./scripts/fast-gate.ps1` (and `./scripts/slow-gate.ps1` when `gate_level` is `"slow"` or UI/device/manifest changes occurred).
5. **Immutable acceptance criteria**: NEVER delete, reorder, or weaken items in `feature_list.json`. Only flip `"passes"` from `false` to `true` after its `verify_cmd` exits 0.
6. **Atomic closeout**: Update `feature_list.json` + `PROGRESS.md` and create one atomic Git commit using the required template.

## 2. Hard Privacy & Data-Safety Redlines (Enforced by Scripts & Gates)
1. **Zero network (strictly offline)**:
   - NEVER request `android.permission.INTERNET` or `android.permission.ACCESS_NETWORK_STATE`.
   - `:app/src/main/AndroidManifest.xml` MUST retain `tools:node="remove"` strips for any transitive network permissions (e.g., from bundled ML Kit).
   - NEVER add HTTP clients, analytics, crash reporters, telemetry SDKs, or cloud sync code.
2. **Never auto-delete user data**:
   - Manual record deletion MUST soft-delete to the recycle bin (`deletedAt != null`). Hard delete is allowed ONLY via explicit user confirmation inside the recycle bin.
   - Room MUST NEVER call `fallbackToDestructiveMigration()` or `fallbackToDestructiveMigrationFrom(...)`. Every schema bump requires an explicit `Migration` + exported schema JSON.
   - Public SAF directory (`Documents/NullCost/`) is **append-only**: the app MUST NEVER auto-prune old CSVs, backups, charts, or receipts.
   - Physical file/SAF deletion and Room `@Delete` are statically blocked by `scripts/check-guards.ps1` unless annotated with `// SAFETY_ALLOW_DELETE: <reason>` inside approved cache or user-confirmed recycle-bin purge paths.
3. **Real-device ADB safety**:
   - Debug builds MUST use `applicationIdSuffix = ".debug"` (`com.nullcost.app.debug`) to physically isolate test data from release data.
   - NEVER run raw `adb uninstall`, `adb shell pm clear`, or `adb shell rm` on non-debug packages or external storage. Always go through `scripts/adb-safe.ps1`.
4. **Exact integer money math**:
   - All monetary amounts MUST be stored and calculated as integer `Long` cents via `:core:model`'s `Money` value class. NEVER use `Float` or `Double` for money fields or ledger arithmetic.

## 3. Immutable Architecture & Module DAG
- `applicationId`: `com.nullcost.app` (Debug: `com.nullcost.app.debug`)
- `minSdk`: `26` | `compileSdk` / `targetSdk`: `35` | JVM: `17`
- **DI**: Pure Kotlin constructor injection wired in `:app`'s `AppContainer` (no Hilt/KAPT/Dagger).
- **Strict Dependency Direction (enforced by Gradle + `scripts/check-guards.ps1`)**:

| Layer | Modules | Allowed Project Dependencies | Local Contract |
| --- | --- | --- | --- |
| Layer 0 (Pure JVM) | `:core:model` | None (zero Android imports) | `core/model/AGENTS.md` |
| Layer 0 (Pure JVM) | `:core:parser` | `:core:model` only (zero Android imports) | `core/parser/AGENTS.md` |
| Layer 1 (Android) | `:core:database`, `:core:storage`, `:core:ui` | `:core:model` only (no cross-core coupling) | `core/*/AGENTS.md` |
| Layer 2 (Feature) | `:feature:ledger`, `:feature:stats`, `:feature:assets`, `:feature:settings` | `:core:*` only (**feature-to-feature forbidden**) | `feature/*/AGENTS.md` |
| Layer 3 (Shell) | `:app` | `:core:*`, `:feature:*` (no module depends on `:app`) | `app/AGENTS.md` |

## 4. Environment & Tooling Discipline
- All SDK/JDK/Gradle/AVD paths stay on `E:\Android\`:
  - `JAVA_HOME=E:\Android\jdk-17`
  - `ANDROID_HOME=E:\Android\Sdk`
  - `GRADLE_USER_HOME=E:\Android\gradle-home`
  - `ANDROID_AVD_HOME=E:\Android\avd`
- Signing keystore stays outside the repo in `E:\Android\signing\` (NEVER commit `.jks`/`.keystore`/`keystore.properties`).
- NEVER install Android SDK packages or emulator images without explicit user confirmation (use `scripts/setup-emulator.ps1` only when approved).
- Gate logs write to `.harness/logs/`; inspect those files when a gate summary reports failure instead of re-running blindly.

## 5. Verification Gates & Daily Command Reference
- **Cold start**: `pwsh -File ./init.ps1` (add `-Smoke` for optional baseline fast gate)
- **Static guards only (<2s)**: `pwsh -File ./scripts/check-guards.ps1`
- **Fast gate (targeted)**: `pwsh -File ./scripts/fast-gate.ps1 -Module :<module>`
- **Fast gate (full, mandatory before commit)**: `pwsh -File ./scripts/fast-gate.ps1`
  - Runs: `check-guards` -> `ktlintCheck` -> `detekt` -> compile -> JVM unit & Robolectric Compose UI tests.
- **Slow gate (APK audit only)**: `pwsh -File ./scripts/slow-gate.ps1 -ApkOnly`
- **Slow gate (full device/emulator smoke)**: `pwsh -File ./scripts/slow-gate.ps1`
  - Runs: `assembleDebug` -> `aapt2` zero-network & `.debug` audit -> safe ADB install/launch/logcat/permission check (add `-PhysicalOnly` or `-Serial <id>` to lock onto a physical phone).
- **Real-device verification (physical Android only)**: `pwsh -File ./scripts/verify-device.ps1`
  - Pre-flight check only: `pwsh -File ./scripts/verify-device.ps1 -CheckOnly` (strictly targets physical devices, never falls back to emulator; follow `docs/REAL_DEVICE_VERIFICATION.md`).
- **Interactive emulator GUI (with `aosp_atd` display fix)**: `pwsh -File ./scripts/start-emulator.ps1 -InstallAndLaunch`
  - Auto-enables `debug.hwui.drawing_enabled=1` for `aosp_atd` GUI windows (add `-Build` to rebuild APK, `-Headless` for headless mode; stop via `adb -s emulator-5554 emu kill`).
- **Release keystore setup (first time per machine)**: `pwsh -File ./scripts/init-release-keystore.ps1`
- **Release APK gate (signed R8 audit + `SHA256SUMS.txt`)**: `pwsh -File ./scripts/verify-release-apk.ps1`
  - Add `-AllowUnsigned` for an R8 dry-run without a keystore; logs write to `.harness/logs/release-gate-*.log`.

## 6. Git Commit & Hook Contract
- Hooks live in `.githooks/` (activate via `pwsh -File ./scripts/setup-hooks.ps1`):
  - `commit-msg`: validates required template.
  - `pre-commit`: blocks signing keys/secrets and runs `check-guards.ps1`.
  - `pre-push`: runs full `fast-gate.ps1`.
- Commit format: `<type>(<scope>): [<ID>] <concise summary>`
  - `type`: `feat | fix | refactor | test | docs | chore | build`
  - `scope`: `harness | app | core-model | core-parser | core-database | core-storage | core-ui | feature-ledger | feature-stats | feature-assets | feature-settings | deps`
  - `ID`: `H-XXX` (harness) or `F-XXX` (feature from `feature_list.json`)
  - Example: `feat(core-parser): [F-017] implement offline chat expense parser`
- NEVER bypass hooks with `--no-verify` unless the user explicitly instructs you to do so.

## 7. Reference Docs
- `docs/HARNESS.md`: Gate pipeline, scripts, and session workflow details.
- `docs/ARCHITECTURE.md`: Module boundaries, `AppContainer`, and testing strategy.
- `docs/DATA_SCHEMA.md`: Room schema, migration rules, and `Documents/NullCost/` SAF layout.
- `docs/ENV_SETUP.md`: Windows lightweight Android SDK setup guide.
- `docs/REAL_DEVICE_VERIFICATION.md`: Physical Android device verification SOP, safety checks, and manual checklist.
- `docs/RELEASE_GUIDE.md`: Release SOP, multi-machine keystore backup, GitHub Actions Secrets setup, and version-bump checklist.
