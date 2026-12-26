# Triggered Android Apps

A unified, multi-module Android monorepo containing two independent, battery-efficient, Material 3 sideloaded applications sharing a common `:core` library:

- **Triggered Device Actions** (`com.antigravity.triggeredactions`) — Event-driven Android device automation (Triggers → Conditions → Actions) with zero Accessibility Service footprint for full banking-app compatibility.
- **Triggered Live Wallpaper** (`com.antigravity.triggeredwallpaper`) — Context-aware Live Wallpaper engine that dynamically switches wallpaper folders by orientation, foldable posture, charging state, time/date schedule, and GPS geofences.

---

## ✨ Shared Core & Unified Tokens Tab

Both apps share the `:core` library (`com.antigravity.triggeredcore`), providing:

- **Dedicated `Tokens` Tab (`Status` | `Sets` | `Tokens` | `Rules` | `Settings`):**
	- Define reusable, forced-lowercase `{token}` variables of multiple types (with one-tap **Duplicate**, **Edit**, and **Delete** on each card):
		- **Geofence** (`{home}`, `{work}`) — Interactive OpenStreetMap + Leaflet picker; usable in Geofence triggers/conditions (alongside `"Any"`) and in templates (`{home}`, `{home.lat}`, `{home.lng}`, `{home.radius}`).
		- **Text** (`{device_name}`, `{message_device_mode}`) — Reusable custom strings across notifications, webhooks, SMS, ShareX uploads, and deep links; supports **nesting other custom or system `{tokens}`** inside a Text token value (e.g. `"{device_name} is in {text_loud} mode for {trigger_option}."`) with cycle and injection protection.
		- **Number** (`{max_battery}`) — Reusable numeric values usable in templates and inline in Battery Percentage triggers & conditions (safely handling `[undefined]` per-device tokens).
		- **Time** (`{time_day_start}`), **Date** (`{trip_start_date}`), & **Date & Time** — Reusable `HH:mm`, `YYYY-MM-DD`, and `YYYY-MM-DD HH:mm` tokens with native pickers; `Time` tokens can be selected inline in Time Schedule triggers and Time Window conditions as well as in templates.
		- **File Path** (`{screenshots_dir}`) — Portable `/storage/emulated/0/...` paths with file browser.
		- **Sound** *(Actions)* (`{alert_chime}`) — System ringtone (by Alarm/Notification/Ring/Media channel) or portable audio file path with per-device validity verification.
		- **Webhook** *(Actions)* (`{discord_alerts}`) — Reusable Discord rich-embed or generic HTTP REST endpoints.
		- **ShareX** *(Actions)* (`{my_sharex}`) — Reusable ShareX (`.sxcu`) uploaders with JSON/file import.
		- **List / Token Group** (`{medical_centre}`, `{otp_excluded_apps}`, `{trusted_wifi}`, `{family_numbers}`, `{portrait_folders}`) — Reusable groups/lists of Geofence tokens (including nested groups), Installed Apps, Phone Numbers, Text/SSID/Bluetooth/Keyword entries, or Per-Device Wallpaper Folders; supports `{token}` expansion across triggers/conditions/folders, human-readable Geofence group summaries, and `{token.count}` in templates.
- **Per-Device Tokens (`[undefined]` Support):**
	- Any token can be marked **Per-Device**.
	- When exporting a configuration and importing it onto a **different device**, per-device tokens keep their `{token}` key and all set references intact, while new per-device tokens are automatically cleared to **`[undefined]`** (and existing local per-device values on that device can be preserved when syncing updates).
	- A badge on the **`Tokens`** tab and warning banners in **`Tokens`** and **`Rules`** highlight every `[undefined]` or unavailable token with one-tap editing.
- **First-Launch Permissions Onboarding:** Automatic startup guidance and live missing-permission badges on `Settings` and `Status`.
- **Collapsible Set Cards & Full-Screen Quick-Jump Editors:** Clean overview cards with tap-to-expand details and `LazyColumn` editors with pinned quick-jump pills.

---

## 📱 Installing & Updating via Obtainium

Because both apps are built from this monorepo with their original `applicationId`s (`com.antigravity.triggeredactions` and `com.antigravity.triggeredwallpaper`) and signing key, existing installs update in-place with zero data loss.

### Obtainium Configuration
Add `https://github.com/acffordyce973/TriggeredAndroidApps` to Obtainium twice (once per app):

| Setting | Triggered Device Actions | Triggered Live Wallpaper |
| :--- | :--- | :--- |
| **App Source URL** | `https://github.com/acffordyce973/TriggeredAndroidApps` | `https://github.com/acffordyce973/TriggeredAndroidApps` |
| **Filter APKs by RegEx** | `TriggeredDeviceActions.*\.apk` | `TriggeredLiveWallpaper.*\.apk` |
| **Filter Release Titles/Tags by RegEx** *(if using per-app releases)* | `^actions-v` | `^wallpaper-v` |
| **Fallback to older releases** | Enabled | Enabled |

---

## 🧩 Module Highlights

### 1. Triggered Device Actions (`:actions`)
- **22 Triggers:** Geofence Location (specific, `"Any"`, or `{geofence_group}`), Time Schedule / Interval (fixed or `{time_token}`), Device Booted, App Installed / Updated / Removed, Do Not Disturb Changed, Screen Brightness Changed, Volume / Ringer Mode Changed (multi-channel), Android Share Menu (custom Direct Share targets with selectable MIME categories), Notification Posted / Dismissed (with hardened `OTP_PRESET` extractor & Excluded Apps), Battery Level (fixed or `{number_token}`), Charging / Plugged In (`AC`/`USB`/`Wireless`/`Dock`), Wi-Fi Connected/Disconnected, Mobile Data, Bluetooth Device, Screen On/Off/Unlocked, Incoming/Ongoing/Missed Phone Call, Incoming SMS, Media Playing.
- **14 Conditions:** Geofence (`Any`, specific, or `{geofence_group}`), Time Range (overnight wraparound, fixed or `{time_token}`), Days of Week, Months, Battery Level (fixed or `{number_token}`), Volume Level & Ringer Mode (`Media`, `Notification`, `Alarm`, `Ring`, `Voice Call`; `Loud`/`Vibrate`/`Silent`), Charging State, Wi-Fi, Mobile Data, Bluetooth, Screen/Lock State, Do Not Disturb State, Active App — combined with `ALL_AND` / `ANY_OR` and per-condition `NOT` inversion.
- **15 Actions:** Play Sound (via Sound Tokens + optional `{number_token}` volume override + **Respect Do Not Disturb / Silent Mode** toggle enabled by default), Send Notification (with optional **Notification ID** to overwrite/replace notifications across sets), Set Do Not Disturb (`targetSdk = 34`), Set Screen Brightness (fixed or `{number_token}`), Set Channel Volume & Ringer Mode (fixed or `{number_token}`), End Call, Send SMS, Send Webhook (Discord `Embed` / `Markdown` / `Standard / Legacy` formats or generic HTTP), ShareX Upload (supports Auto/Text/File + `{trigger_source}` from Share Menu + safe upload status notifications), Start App (supports `{tokens}`), **Open URL / File in Default App** (supports `{tokens}` + optional App Chooser), Start App Shortcut, Start App Activity / Deep Link, Wait / Wait-For-Call-End (fixed or `{number_token}`), Set Writable Token Value (updates tokens explicitly marked `Writable by Actions`).
- **Unified Token Engine, Sorting & Selective Cross-App Import:** Sortable **Tokens** tab (`Name A–Z`, `Name Z–A`, `Key A–Z`, `Type`, `Needs Setup First`) and sortable **Token Guide & Examples** popup (`Category`, `A–Z`, `Z–A`), plus **Import from Triggered Wallpaper / Actions JSON** with grouped type-header selection so you can import full categories or individual tokens.
- **Per-Set JSON Export, Import & AI Authoring:** Export any individual Action Set directly from its card as portable JSON (Copy or Share), and import shared or AI-authored sets via paste or `.json` file. See the complete AI-readable schema reference in [docs/ACTION_SET_JSON_SCHEMA.md](docs/ACTION_SET_JSON_SCHEMA.md).
- **Safe Set Management:** Confirmation prompt ("Are you sure?") before deleting any Action Set or Wallpaper Folder Set.

### External Invocation

In the Action Set editor, enable **Allow External Invocation** for each set you want an automation tool to run. In **Settings → External Invocation**, copy the access key to your trusted automation tool. Send an explicit broadcast to `com.antigravity.triggeredactions/.receiver.ExternalInvocationReceiver` using the action `com.antigravity.triggeredactions.ACTION_EXTERNAL_TRIGGER` and the string extras `access_key` and `set_id`. A unique `set_name` can replace `set_id`. Update old integrations to use this receiver and provide the key.

External runs respect the engine pause switch, the set’s enabled state, its conditions, and its cooldown. The access key stays local to the installation. Imports and duplicates require fresh per-set opt-in. Use **Revoke Key** to invalidate existing integrations, then copy a new key when needed.

### Actions Backups

Use **Settings → Backup & Restore** to export configurations. With **Include Webhook & ShareX Credentials** off, JSON exports remove integration endpoints, headers, query and form parameters, credential-bearing templates, and token values referenced from those fields. Restore the integration settings locally after import. Other free-form values remain part of the configuration. Actions uses manual JSON backups for rules and credentials.

### 2. Triggered Live Wallpaper (`:wallpaper`)
- **Triggers:** Time interval, screen rotation, foldable posture change, charging state change, double-tap, Quick Settings Tile, Next Wallpaper Tile.
- **Conditions:** Orientation, Foldable posture, Charging state, Time range, Days of week, Months, Geofence (`Any` or specific).
- **Rotation:** Turn off **Randomize Image Selection** for ordered rotation. Separate home and lock screens track their own intervals. The final minute of a time window is included, with the next rule evaluated at the start of the following minute.
- **Per-Device Overlay Tokens:** Bind the wallpaper label overlay's **Position** (`TEXT` token: `top`, `center`/`middle`, `bottom`) and **Vertical Offset** (`NUMBER` token: `-150..300` dp) to per-device tokens for effortless multi-device config sharing.
- **Cross-App Geofence Import:** Import Geofence tokens directly from Triggered Device Actions JSON backups (and vice versa).

---

## 🔐 Permissions

### Triggered Device Actions (`:actions`)
*(Strictly omits `BIND_ACCESSIBILITY_SERVICE` for banking-app safety)*

| Permission | Purpose |
| :--- | :--- |
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` / `ACCESS_BACKGROUND_LOCATION` | Hardware geofence triggers & location conditions |
| `ACCESS_NOTIFICATION_POLICY` | Global Do Not Disturb control (`targetSdk = 34`) |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Notification triggers, OTP extraction, and media session detection |
| `WRITE_SETTINGS` | Set Screen Brightness action |
| `SYSTEM_ALERT_WINDOW` | Transient `1x1` background activity launch bridge |
| `PACKAGE_USAGE_STATS` | Foreground app detection without AccessibilityService |
| `READ_PHONE_STATE` / `ANSWER_PHONE_CALLS` / `READ_CALL_LOG` / `READ_CONTACTS` | Call triggers, repeat-caller checks, contact filtering, End Call |
| `RECEIVE_SMS` / `SEND_SMS` | SMS triggers and Send SMS action |
| `BLUETOOTH_CONNECT` | Bluetooth device triggers & conditions |
| `SCHEDULE_EXACT_ALARM` / `RECEIVE_BOOT_COMPLETED` / `FOREGROUND_SERVICE` / `POST_NOTIFICATIONS` | Reliable alarms, boot triggers, and monitor service |
| `INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` | Webhooks, ShareX uploads, Wi-Fi/Mobile Data detection, OSM map tiles |

### Triggered Live Wallpaper (`:wallpaper`)

| Permission | Purpose |
| :--- | :--- |
| `MANAGE_EXTERNAL_STORAGE` / `READ_MEDIA_IMAGES` | Scanning local wallpaper image folders |
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` / `ACCESS_BACKGROUND_LOCATION` | Geofence wallpaper conditions |
| `SCHEDULE_EXACT_ALARM` / `RECEIVE_BOOT_COMPLETED` / `POST_NOTIFICATIONS` | Reliable scheduled wallpaper changes & notifications |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Keeping scheduled transitions reliable in Doze mode |
| `INTERNET` | Loading OpenStreetMap tiles in the Geofence map picker |

---

## Release Signing

Tagged GitHub builds require the configured release keystore and signing properties. Before uploading, the workflow verifies each APK against the public signing certificate used on the published Actions and Wallpaper releases. Branch builds use debug APKs. Local debug builds use the configured signing key when available so they can update existing installations.

To recover a failed tagged release with the latest workflow, open **Actions → Triggered Android Apps CI & Release → Run workflow**, select `main`, and enter the existing release tag. The workflow builds the commit at that tag and publishes the signed APK there.

## 🛠️ Building Locally

```powershell
# Run all unit tests across :core, :actions, and :wallpaper
.\gradlew.bat :core:testDebugUnitTest :actions:testDebugUnitTest :wallpaper:testDebugUnitTest

# Build both Debug APKs
.\BuildDebug.bat
```

---

## 🙏 Credits & Acknowledgments
- **Jetpack Compose & Material 3** (`androidx.compose`)
- **Kotlinx Serialization & Coroutines** (`org.jetbrains.kotlinx`)
- **Google Play Services Location** (`com.google.android.gms:play-services-location`)
- **OkHttp** (`com.squareup.okhttp3`)
- **Coil** (`io.coil-kt:coil-compose`)
- **AndroidX WebKit, WorkManager, Window, DocumentFile, Navigation 3**
- **Leaflet & OpenStreetMap** for interactive geofence map selection

---

## 📄 License
Licensed under the terms of the [LICENSE](LICENSE) file in this repository.
