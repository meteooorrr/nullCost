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

## Verification
- Targeted fast gate: `pwsh -File ./scripts/fast-gate.ps1 -Module :app`
- Binary APK privacy audit: `pwsh -File ./scripts/slow-gate.ps1 -ApkOnly`
