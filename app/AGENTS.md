# `:app` Module Contract

## Role
Layer 3 Android application shell:
- Wires all `:core:*` and `:feature:*` modules via pure Kotlin `AppContainer` (constructor injection).
- Hosts top-level Compose `NavHost` and bottom navigation shell.
- Enforces final APK privacy & isolation settings in `build.gradle.kts` and `AndroidManifest.xml`.

## Dependency Rules
- **Allowed project dependencies**: `:core:*` and `:feature:*`.
- **Forbidden**: No other module may depend on `:app`. No business logic or SQL queries inside `:app`.

## Invariants
- `applicationId = "com.nullcost.app"`, Debug build MUST keep `applicationIdSuffix = ".debug"`.
- `AndroidManifest.xml` MUST keep `tools:node="remove"` strips for `INTERNET` and `ACCESS_NETWORK_STATE`, and `android:allowBackup="false"`.
- `signingConfigs.release` reads ONLY from gitignored `keystore.properties` or CI env vars (`NULLCOST_KEYSTORE_PATH`, `NULLCOST_STORE_PASSWORD`, `NULLCOST_KEY_ALIAS`, `NULLCOST_KEY_PASSWORD`); NEVER hardcode signing secrets.
- `release` build keeps real-device ABI filtering (`arm64-v8a`, `armeabi-v7a`) and R8 shrinking; `debug` stays unfiltered so `x86_64` emulators continue to work.

## Verification
- Targeted fast gate: `pwsh -File ./scripts/fast-gate.ps1 -Module :app`
- Binary APK privacy audit: `pwsh -File ./scripts/slow-gate.ps1 -ApkOnly`
- Release APK gate (R8 + ABI + zero-network + signature): `pwsh -File ./scripts/verify-release-apk.ps1` (add `-AllowUnsigned` without keystore)
