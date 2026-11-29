# Gemini Agent Guide - Triggered Android Apps

## 📌 Monorepo Overview
**Triggered Android Apps** (`Projects/TriggeredAndroidApps`) is a multi-module Gradle Android monorepo housing two independent sideloaded Material 3 Android applications sharing a common `:core` library:

1. **`:core`** (`com.antigravity.triggeredcore`, `minSdk = 24`, `compileSdk = 36`)
	- Shared Android library containing:
		- `model/CoreTokenModels.kt`: Unified typed `UserToken` system (`TEXT`, `NUMBER`, `GEOFENCE`, `SOUND`, `WEBHOOK`, `SHAREX`, `FILE_PATH`, `LIST` with `CoreListItemKind`), forced-lowercase `{token_key}` normalization (`TokenKeyHelper`), list/geofence-group expansion helpers, reserved system-token collision protection, and cross-device `Per-Device` import logic (`[undefined]` state).
		- `ui/tokens/CoreTokensTab.kt`: Shared **Tokens & Variables** tab and `UserTokenEditDialog` supporting interactive geofence picking, system sound / audio file browsing, webhook & ShareX `.sxcu` editing, and `[undefined]` attention alerts.
		- `ui/components/InteractiveGeofenceMap.kt` + `assets/map.html`: Shared OpenStreetMap + Leaflet interactive geofence map picker.
		- `ui/components/PlaceholderHintTextField.kt`: Focus-clearing example placeholder text field.
		- `ui/theme/CoreTheme.kt`: Shared Material 3 dynamic color theme (`TriggeredAppsTheme`).

2. **`:actions` — Triggered Device Actions** (`com.antigravity.triggeredactions`, `minSdk = 29`, `targetSdk = 34`, `compileSdk = 36`)
	- Battery-efficient Android device automation app with 17 Triggers, 13 Conditions, 12 Actions, unified `{context}` + custom `{user_token}` substitution, Webhook/ShareX integration, and a 5-tab UI (`Status`, `Sets`, `Tokens`, `Rules`, `Settings`).
	- **Target SDK 34** is intentionally retained for sideloaded Global Do Not Disturb (`setInterruptionFilter`) control on Android 15/16.
	- **Banking-App Compatibility:** `AccessibilityService` / `BIND_ACCESSIBILITY_SERVICE` is strictly omitted from `AndroidManifest.xml` and source code so financial/banking apps never flag this package.

3. **`:wallpaper` — Triggered Live Wallpaper** (`com.antigravity.triggeredwallpaper`, `minSdk = 24`, `targetSdk = 36`, `compileSdk = 36`)
	- Context-aware Android Live Wallpaper engine switching image folders based on orientation, fold posture, charging, schedules, and geofences, with a 5-tab UI (`Status`, `Sets`, `Tokens`, `Rules`, `Settings`).

---

## 🚀 Build, Test & Release Workflow

- **Run all unit tests & debug builds:**
	```powershell
	.\gradlew.bat :core:testDebugUnitTest :actions:testDebugUnitTest :wallpaper:testDebugUnitTest :actions:assembleDebug :wallpaper:assembleDebug
	```
- **Per-app GitHub Releases (Obtainium-compatible):**
	- Push tag `actions-v<major>.<minor>.<revision>` → builds & publishes `TriggeredDeviceActions-<version>.apk`.
	- Push tag `wallpaper-v<major>.<minor>.<revision>` → builds & publishes `TriggeredLiveWallpaper-<version>.apk`.
	- Push tag `v<major>.<minor>.<revision>` → builds & publishes both APKs on a single GitHub Release.

---

## 📋 MANDATORY DOCUMENTATION RULES FOR AI AGENTS

Whenever you make changes to this repository, you **MUST** uphold the following:

1. **Permission Changes (`actions/src/main/AndroidManifest.xml` or `wallpaper/src/main/AndroidManifest.xml`):**
	- Immediately update the corresponding Permissions table in [`README.md`](file:///D:/Personal/Projects/TriggeredAndroidApps/README.md).
	- Never add `BIND_ACCESSIBILITY_SERVICE` unless explicitly requested by the repository owner.

2. **Dependency Changes (`gradle/libs.versions.toml` or module `build.gradle.kts`):**
	- Credit any newly added library or SDK in [`README.md`](file:///D:/Personal/Projects/TriggeredAndroidApps/README.md) under **Credits & Acknowledgments**.

3. **Feature / Token / Trigger / Condition / Action Changes:**
	- Synchronize all user-facing changes in [`README.md`](file:///D:/Personal/Projects/TriggeredAndroidApps/README.md).

---

## 📐 Coding Conventions

1. **Function Naming:** `<purpose><Name>` (e.g., `normalizeTokenKey`, `applyPerDeviceImport`, `evaluateSetConditions`). Compose `@Composable` functions use PascalCase.
2. **Variable Naming:** `<typePrefix><Name>` (`bool`, `int`, `long`, `float`, `double`, `string`, `list`, `set`, `map`, `file`, `dir`, `uri`, `intent`, `obj`).
3. **Indentation:** Tabs (`\t`) everywhere. Never spaces.
4. **Spacing & KDoc:** One blank line between functions; two blank lines before `// ---- Section ----` and one blank line after; comprehensive KDoc on all functions/classes; structured `[ScriptName] Action Target - ErrorType: Message` error logging.
5. **Versioning:** SemVer `<major>.<minor>.<revision>` in `actions/build.gradle.kts` and `wallpaper/build.gradle.kts`.

---

## 🔐 Keystore & Secrets Safety
- **NEVER** commit `keystore.properties`, `*.keystore`, `*.jks`, or `local.properties` to git.
