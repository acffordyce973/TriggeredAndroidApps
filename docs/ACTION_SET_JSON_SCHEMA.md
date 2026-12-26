# Triggered Device Actions — Action Set JSON Schema (AI & Sharing Guide)

This document defines the exact JSON schema accepted by **Triggered Device Actions → Sets → Import Set** (and produced by **Export Set** on each Action Set card).

You can hand this file directly to an AI assistant (Gemini, Claude, ChatGPT, etc.) and ask it to generate or edit Action Sets — the app's importer accepts:
1. A portable **`ActionSetShareEnvelope`** object (`{ "listActionSets": [...], "listReferencedTokens": [...] }`) — **recommended**
2. A single bare **`ActionSet`** JSON object (`{ "stringName": "...", "listTriggers": [...], ... }`)
3. A JSON array of **`ActionSet`** objects (`[ { ... }, { ... } ]`)

*(Markdown code fences such as ```` ```json ... ``` ```` are automatically stripped on paste, and imported sets automatically receive fresh UUIDs so existing sets are never overwritten.)*

---

External invocation permission is local to each installation. Imported sets require opt-in in the app’s editor before an automation tool can request them.

## 1. Envelope Schema (`ActionSetShareEnvelope`)

```json
{
  "stringSchemaVersion": "1.0",
  "stringApp": "TriggeredDeviceActions",
  "listActionSets": [ /* ActionSet[] */ ],
  "listReferencedTokens": [ /* UserToken[] (optional) */ ]
}
```

---

## 2. `ActionSet` Object

| Field | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `stringId` | `string` | *(auto UUID)* | Ignored/regenerated on import; optional when authoring. |
| `stringName` | `string` | **Required** | Human-readable rule name shown in the Sets tab. |
| `stringDescription` | `string` | `""` | Optional summary shown under the name and exposed as `{set_description}`. |
| `boolIsEnabled` | `boolean` | `true` | Whether the set is active immediately after import (`false` recommended for AI drafts). |
| `listTriggers` | `SetTrigger[]` | `[]` | Any matching trigger fires the set (OR logic). Empty = manual run only. |
| `conditionMatchMode` | `string` | `"ALL_AND"` | `"ALL_AND"` or `"ANY_OR"`. |
| `listConditions` | `SetCondition[]` | `[]` | Conditions evaluated when triggered. Empty = unconditional. |
| `listActions` | `SetAction[]` | `[]` | Ordered sequential actions executed top-to-bottom. |
| `concurrencyPolicy` | `string` | `"SKIP_IF_RUNNING"` | `"SKIP_IF_RUNNING"`, `"RESTART_SEQUENCE"`, or `"RUN_PARALLEL"`. |
| `intCooldownSeconds` | `int` | `0` | Minimum seconds between consecutive executions. |

---

## 3. Triggers (`listTriggers`)

Every trigger object **must** include `"type"` (polymorphic class discriminator). `stringId` is optional (auto-generated if omitted).

| `"type"` | Fields & Defaults |
| :--- | :--- |
| `"geofence"` | `stringGeofenceId`: `""` (blank = Any, geofence ID, or `{geofence_group}`), `transitionMode`: `"ENTER"` \| `"EXIT"` \| `"BOTH"` |
| `"time_schedule"` | `boolIsInterval`: `false`, `intHour`: `8` (0..23), `intMinute`: `0` (0..59), `stringTimeToken`: `""` (e.g. `"{time_day_start}"`), `listDaysOfWeek`: `[]` (ISO 1=Mon..7=Sun; empty = daily), `intIntervalMinutes`: `60` |
| `"device_lock"` | `boolOnUnlocked`: `true` (`false` = locked) |
| `"screen_state"` | `boolOnScreenOn`: `true` (`false` = screen off) |
| `"wifi"` | `boolOnConnected`: `true`, `ssidMatchMode`: `TextMatchMode` (`"ANY"`), `stringSsidFilter`: `""` (supports `{list_token}`) |
| `"mobile_data"` | `boolOnConnected`: `true`, `boolRequireNotRoaming`: `false` |
| `"bluetooth"` | `boolOnConnected`: `true`, `deviceMatchMode`: `TextMatchMode` (`"ANY"`), `stringDeviceNameOrMac`: `""` |
| `"media_playback"` | `boolOnPlaybackStarted`: `true`, `boolOnTrackChanged`: `false`, `stringAppPackage`: `""`, `textMatchMode`: `TextMatchMode` (`"ANY"`), `stringTrackOrArtistFilter`: `""` |
| `"incoming_call"` | `contactFilterMode`: `ContactFilterMode` (`"ANY"`), `stringNumberOrRegex`: `""` |
| `"missed_call"` | `contactFilterMode`: `ContactFilterMode` (`"ANY"`), `missedCallFilter`: `"ANY_UNANSWERED"` \| `"MISSED_RANG_OUT_ONLY"` \| `"REJECTED_BY_USER_ONLY"`, `stringNumberOrRegex`: `""` |
| `"ongoing_call"` | `callDirection`: `"INCOMING_ANSWERED"` \| `"OUTGOING_STARTED"` \| `"ANY_ONGOING"` \| `"CALL_ENDED"`, `contactFilterMode`: `ContactFilterMode`, `stringNumberOrRegex`: `""` |
| `"sms_received"` | `contactFilterMode`: `ContactFilterMode`, `stringSenderFilter`: `""`, `bodyMatchMode`: `TextMatchMode` (`"ANY"`), `stringBodyPattern`: `""`, `stringExcludedBodyPatterns`: `""` (CSV `*` wildcards or `{list_token}`), `boolExcludedBodyCaseSensitive`: `false` |
| `"battery_status"` | `thresholdOperator`: `"DROPS_AT_OR_BELOW"` \| `"RISES_AT_OR_ABOVE"` \| `"EQUALS"`, `intBatteryPercent`: `20`, `stringBatteryPercentToken`: `""` (e.g. `"{max_battery}"`) |
| `"charging_state"` | `boolOnChargingConnected`: `true`, `sourceFilter`: `"ANY"` \| `"AC"` \| `"USB"` \| `"WIRELESS"` \| `"DOCK"` |
| `"notification_received"` | `stringPackageFilter`: `""`, `stringExcludedPackages`: `""` (CSV or `{app_list}`), `titleMatchMode`: `TextMatchMode`, `stringTitlePattern`: `""`, `bodyMatchMode`: `TextMatchMode` (`"OTP_PRESET"`), `stringBodyPattern`: `""`, `stringExcludedTitlePatterns`: `""` (CSV `*` wildcards or `{list_token}`), `boolExcludedTitleCaseSensitive`: `false`, `stringExcludedBodyPatterns`: `""`, `boolExcludedBodyCaseSensitive`: `false`, `boolIgnoreOngoing`: `true`, `boolIgnoreProgressBar`: `true`, `boolIgnoreGroupSummary`: `true` |
| `"notification_dismissed"` | `stringPackageFilter`: `""`, `stringExcludedPackages`: `""`, `dismissReason`: `"ANY"` \| `"USER_DISMISSED"` \| `"USER_CLICKED"` \| `"APP_CANCELLED"`, `titleMatchMode`: `TextMatchMode`, `stringTitlePattern`: `""`, `bodyMatchMode`: `TextMatchMode`, `stringBodyPattern`: `""` |
| `"device_booted"` | `intBootDelaySeconds`: `0` |
| `"app_package_event"` | `boolOnInstalled`: `true`, `boolOnUpdated`: `true`, `boolOnRemoved`: `false`, `packageMatchMode`: `TextMatchMode`, `stringPackageFilter`: `""` |
| `"dnd_changed"` | `boolAnyChange`: `true`, `targetMode`: `"ANY_DND_ON"` \| `"DND_OFF"` \| `"PRIORITY_ONLY"` \| `"ALARMS_ONLY"` \| `"TOTAL_SILENCE"` |
| `"brightness_changed"` | `boolAnyChange`: `true`, `thresholdOperator`: `"DROPS_AT_OR_BELOW"` \| `"RISES_AT_OR_ABOVE"` \| `"EQUALS"`, `intBrightnessPercent`: `50`, `stringBrightnessPercentToken`: `""` |
| `"volume_changed"` | `listChannels`: `["MEDIA"]` (`MEDIA`, `NOTIFICATION`, `ALARM`, `RING`, `CALL`; empty = Any), `boolAnyChange`: `true`, `thresholdOperator`: `"DROPS_AT_OR_BELOW"` \| `"RISES_AT_OR_ABOVE"` \| `"EQUALS"`, `intVolumePercent`: `50`, `stringVolumePercentToken`: `""`, `ringerModeFilter`: `"ANY"` \| `"LOUD_NORMAL"` \| `"VIBRATE"` \| `"SILENT"` |
| `"share_menu"` | `stringShareLabel`: `"Upload to Server"`, `listAcceptedTypes`: `["ANY"]` (`ANY`, `TEXT`, `IMAGE`, `VIDEO`, `AUDIO`, `ARCHIVE`, `DOCUMENT`, `FILE`) |

---

## 4. Conditions (`listConditions`)

Every condition object **must** include `"type"` and optionally `"boolInvert": false` (`true` negates the condition).

| `"type"` | Fields & Defaults |
| :--- | :--- |
| `"geofence"` | `stringGeofenceId`: `""` (blank = Any, geofence ID, or `{geofence_group}`), `boolInside`: `true` |
| `"time_window"` | `boolUseTimeWindow`: `true`, `intStartHour`: `8`, `intStartMinute`: `0`, `stringStartTimeToken`: `""` (e.g. `"{time_day_start}"`), `intEndHour`: `22`, `intEndMinute`: `0`, `stringEndTimeToken`: `""`, `listDaysOfWeek`: `[]` (1..7), `listMonths`: `[]` (1..12) |
| `"device_unlocked"` | `boolRequireUnlocked`: `true` |
| `"screen_state"` | `boolRequireScreenOn`: `true` |
| `"wifi_state"` | `boolRequireConnected`: `true`, `ssidMatchMode`: `TextMatchMode`, `stringSsidFilter`: `""` |
| `"mobile_data_state"` | `boolRequireConnected`: `true`, `boolRequireNotRoaming`: `false` |
| `"bluetooth_state"` | `boolRequireConnected`: `true`, `deviceMatchMode`: `TextMatchMode`, `stringDeviceNameOrMac`: `""` |
| `"media_playing"` | `boolRequirePlaying`: `true`, `stringAppPackage`: `""` |
| `"ongoing_call"` | `boolRequireInCall`: `true`, `contactFilterMode`: `ContactFilterMode` |
| `"dnd_status"` | `dndConditionMode`: `"ANY_DND_ON"` \| `"DND_OFF"` \| `"PRIORITY_ONLY"` \| `"ALARMS_ONLY"` \| `"TOTAL_SILENCE"` |
| `"battery_status"` | `thresholdOperator`: `"LESS_THAN_OR_EQUAL"` \| `"GREATER_THAN_OR_EQUAL"` \| `"EQUALS"`, `intBatteryPercent`: `50`, `stringBatteryPercentToken`: `""` (e.g. `"{max_battery}"`; evaluates to `false` if `[undefined]`) |
| `"charging_state"` | `boolRequireCharging`: `true`, `sourceFilter`: `"ANY"` \| `"AC"` \| `"USB"` \| `"WIRELESS"` \| `"DOCK"` |
| `"app_running"` | `stringPackageName`: `""`, `checkMode`: `"FOREGROUND_NOW"` \| `"RECENT_FOREGROUND"` \| `"FOREGROUND_OR_ACTIVE_MEDIA_NOTIF"`, `intRecentWindowSeconds`: `15` |
| `"volume_status"` | `channel`: `"MEDIA"` \| `"NOTIFICATION"` \| `"ALARM"` \| `"RING"` \| `"CALL"`, `boolCheckVolumePercent`: `true`, `thresholdOperator`: `"LESS_THAN_OR_EQUAL"` \| `"GREATER_THAN_OR_EQUAL"` \| `"EQUALS"`, `intVolumePercent`: `50`, `stringVolumePercentToken`: `""`, `ringerModeFilter`: `"ANY"` \| `"LOUD_NORMAL"` \| `"VIBRATE"` \| `"SILENT"` |

---

## 5. Actions (`listActions`)

Every action object **must** include `"type"`.

| `"type"` | Fields & Defaults |
| :--- | :--- |
| `"play_sound"` | `stringSoundProfileId`: `""`, `audioStream`: `"ALARM"` \| `"NOTIFICATION"` \| `"MEDIA"` \| `"RING"`, `intVolumeOverridePercent`: `-1` (0..100 or -1 for unchanged), `boolVibrate`: `true`, `boolRespectDndAndSilent`: `true` (default `true` when omitted), `intMaxDurationSeconds`: `10` |
| `"send_notification"` | `stringTitleTemplate`: `""`, `stringMessageTemplate`: `""`, `boolHighPriority`: `true`, `boolAddCopyMatchButton`: `false`, `stringTapOpenUrlOrPackage`: `""`, `stringNotificationIdKey`: `""` (set matching ID across sets to overwrite instead of stacking; supports `{tokens}`) |
| `"set_dnd"` | `targetMode`: `"OFF_ALLOW_ALL"` \| `"PRIORITY_ONLY"` \| `"ALARMS_ONLY"` \| `"TOTAL_SILENCE"`, `boolSetRingerLoudWhenOff`: `false` |
| `"set_brightness"` | `boolAutoBrightness`: `false`, `intBrightnessPercent`: `50`, `stringBrightnessPercentToken`: `""` |
| `"set_volume"` | `channel`: `"MEDIA"` \| `"NOTIFICATION"` \| `"ALARM"` \| `"RING"` \| `"CALL"`, `boolChangeChannelVolume`: `true`, `intVolumePercent`: `50`, `stringVolumePercentToken`: `""`, `ringerModeTarget`: `"ANY"` \| `"LOUD_NORMAL"` \| `"VIBRATE"` \| `"SILENT"` |
| `"end_call"` | `longDelayBeforeEndMs`: `250` |
| `"send_sms"` | `recipientMode`: `"TRIGGER_CALLER_OR_SENDER"` \| `"CUSTOM_NUMBER"`, `stringCustomPhoneNumber`: `""`, `stringMessageTemplate`: `""`, `intSubscriptionId`: `-1`, `intRecipientCooldownSeconds`: `60` |
| `"send_webhook"` | `stringProfileId`: `""`, `stringCustomUrl`: `""`, `boolIsDiscordFormat`: `true`, `discordFormat`: `"EMBED"` \| `"MARKDOWN"` \| `"STANDARD_LEGACY"`, `stringHttpMethod`: `"POST"`, `mapCustomHeaders`: `{}`, `stringBodyOrMessageTemplate`: `"{trigger_match}"`, `stringDiscordEmbedTitle`: `""`, `stringDiscordFooter`: `""` (defaults to `YYYY-MM-DD HH:MM:SS` in `EMBED` mode; italicized below message otherwise), `stringDiscordThumbnailUrl`: `""` (top-right image URL in `EMBED` mode), `stringDiscordUsername`: `""` |
| `"sharex_upload"` | `stringShareXProfileId`: `""`, `uploadMode`: `"AUTO_DETECT"` \| `"TEXT"` \| `"FILE"` (null falls back to `boolUploadFile`), `boolUploadFile`: `false`, `stringTextContentTemplate`: `"{trigger_text}"`, `stringTextFileNameTemplate`: `"snippet_{datetime}.txt"`, `stringFilePathOrDirectory`: `""` (blank in `AUTO_DETECT` uses `{trigger_source}`), `boolPickLatestFileInDir`: `false`, `boolCopyUrlToClipboard`: `true`, `boolNotifyOnComplete`: `true` |
| `"start_app"` | `stringPackageName`: `""`, `boolClearTask`: `false` |
| `"start_app_shortcut"` | `stringPackageName`: `""`, `stringShortcutLabel`: `""`, `stringIntentUri`: `""` |
| `"start_app_activity"` | `systemPreset`: `"NONE_CUSTOM_COMPONENT"` \| `"APP_DETAILS_SETTINGS"` \| `"WIFI_SETTINGS"` \| `"BLUETOOTH_SETTINGS"` \| `"DND_SETTINGS"` \| `"NOTIFICATION_ACCESS_SETTINGS"` \| `"BATTERY_SAVER_SETTINGS"` \| `"TETHER_HOTSPOT_SETTINGS"` \| `"CUSTOM_URI_DEEPLINK"`, `stringTargetPackage`: `""`, `stringActivityClassName`: `""`, `stringCustomDataUri`: `""`, `mapExtras`: `{}` |
| `"wait_delay"` | `intDelaySeconds`: `20`, `stringDelaySecondsToken`: `""`, `boolWaitUntilCallEndsFirst`: `false`, `intMaxCallWaitSeconds`: `120` |
| `"set_token"` | `stringTokenKey`: `""` (must target a token with `boolIsWritable: true`), `stringValueTemplate`: `""` (supports `{tokens}`), `listWriteOperation`: `"REPLACE"` \| `"APPEND"` \| `"REMOVE"` (for `LIST` tokens) |
| `"open_url_or_file"` | `stringTargetTemplate`: `""` (URL, URI, or local file path; supports `{tokens}`), `boolShowChooser`: `false` |

### Shared Enum Values
- **`TextMatchMode`**: `"ANY"`, `"CONTAINS"`, `"EQUALS"`, `"WILDCARD"`, `"REGEX"`, `"OTP_PRESET"`
- **`ContactFilterMode`**: `"ANY"`, `"IN_CONTACTS"`, `"NOT_IN_CONTACTS"`, `"STARRED_CONTACTS"`, `"SPECIFIC_NUMBERS_OR_REGEX"`

---

## 6. Template Tokens (`{...}`)

Templates in notifications, webhooks, SMS, ShareX, and Notification IDs support:
- **App & Set:** `{app_name}`, `{app_version}`, `{set_name}`, `{set_description}`
- **Trigger:** `{trigger}`, `{trigger_type}`, `{trigger_option}`, `{trigger_filter}`, `{trigger_title}`, `{trigger_text}`, `{trigger_source}`, `{trigger_source:name}` (alias `{trigger_source_name}` — friendly app/contact name), `{trigger_match}`, `{trigger_match_1}`..`{trigger_match_5}`
- **Live Device State:** `{device_battery}`, `{device_charging}`, `{device_wifi}`, `{device_bt}`, `{device_location}`, `{device_app}`, `{device_app:name}` (alias `{device_app_name}` — friendly foreground app name), `{device_dnd}`
- **Chaining & Timestamps:** `{action_upload_url}`, `{date}`, `{time}`, `{datetime}`
- **Custom User Tokens:** Any lowercase `{token_key}` defined in the **Tokens** tab (`TEXT`, `NUMBER`, `TIME`, `DATE`, `DATETIME`, `GEOFENCE`, `SOUND`, `WEBHOOK`, `SHAREX`, `FILE_PATH`, `LIST`). `TEXT` tokens may also nest other `{tokens}` inside their value!

---

## 7. Complete Example (Ready to Import)

```json
{
  "stringSchemaVersion": "1.0",
  "stringApp": "TriggeredDeviceActions",
  "listActionSets": [
    {
      "stringName": "Charge Limit Reached Alert",
      "stringDescription": "Notifies when battery reaches the per-device {max_battery} limit and overwrites the same notification.",
      "boolIsEnabled": false,
      "listTriggers": [
        {
          "type": "battery_status",
          "thresholdOperator": "RISES_AT_OR_ABOVE",
          "intBatteryPercent": 80,
          "stringBatteryPercentToken": "{max_battery}"
        }
      ],
      "conditionMatchMode": "ALL_AND",
      "listConditions": [
        {
          "type": "charging_state",
          "boolRequireCharging": true,
          "sourceFilter": "ANY",
          "boolInvert": false
        }
      ],
      "listActions": [
        {
          "type": "send_notification",
          "stringTitleTemplate": "{app_name} {app_version}",
          "stringMessageTemplate": "Battery reached {device_battery} (limit: {max_battery}%) on {device_charging}.",
          "boolHighPriority": true,
          "boolAddCopyMatchButton": false,
          "stringTapOpenUrlOrPackage": "",
          "stringNotificationIdKey": "charge_limit_status"
        }
      ],
      "concurrencyPolicy": "SKIP_IF_RUNNING",
      "intCooldownSeconds": 300
    }
  ],
  "listReferencedTokens": [
    {
      "stringKey": "max_battery",
      "stringDisplayName": "Max Battery Limit",
      "enumType": "NUMBER",
      "boolPerDevice": true,
      "stringTextValue": "80"
    }
  ]
}
```
