package com.antigravity.triggeredcore.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.UUID

// ---- Token Types & Supporting Data ----

/**
 * Supported user-defined variable/token types shared across Triggered Android Apps.
 */
@Serializable
enum class TokenType(val stringLabel: String, val stringDescription: String) {
	TEXT("Text", "Plain text string reusable in notifications, webhooks, and templates — can also nest other {tokens} (e.g. {device_name})."),
	NUMBER("Number", "Numeric value reusable in templates and thresholds such as Battery % (e.g. {max_battery})."),
	TIME("Time", "24-hour clock time (HH:mm) reusable in Time triggers, time windows, and templates (e.g. {time_day_start})."),
	DATE("Date", "Calendar date (YYYY-MM-DD) reusable in templates (e.g. {trip_start_date})."),
	DATETIME("Date & Time", "Combined date and time (YYYY-MM-DD HH:mm) reusable in templates."),
	GEOFENCE("Geofence", "GPS location + radius reusable in Geofence triggers, conditions, and templates (e.g. {home})."),
	SOUND("Sound", "System ringtone or local audio file reusable in Play Sound actions (e.g. {alert_chime})."),
	WEBHOOK("Webhook", "Discord or generic HTTP REST endpoint reusable in Send Webhook actions."),
	SHAREX("ShareX", "ShareX (.sxcu) upload endpoint reusable in ShareX Upload actions."),
	FILE_PATH("File Path", "Device directory or file path reusable in file upload actions and templates."),
	LIST("List / Token Group", "Reusable group or list of geofence tokens, apps, phone numbers, SSIDs, keywords, or folders (e.g. {medical_centre}, {otp_excluded_apps}).")
}

/**
 * Element hint for a [TokenType.LIST] token so the Tokens editor can show specialized pickers.
 */
@Serializable
enum class CoreListItemKind(val stringLabel: String) {
	TEXT("Text / SSID / BT / Keywords"),
	APP_PACKAGE("Installed Apps"),
	PHONE_NUMBER("Phone Numbers"),
	GEOFENCE("Geofence Locations"),
	FOLDER_URI("Wallpaper Folders")
}

/**
 * Audio source mode for a [TokenType.SOUND] token.
 */
@Serializable
enum class CoreSoundSourceType {
	SYSTEM_RINGTONE,
	FILE_PATH
}

/**
 * Android ringtone channel type when [CoreSoundSourceType.SYSTEM_RINGTONE] is used.
 */
@Serializable
enum class CoreRingtoneType {
	NOTIFICATION,
	ALARM,
	RINGTONE,
	MEDIA
}

/**
 * Target webhook payload format for a [TokenType.WEBHOOK] token.
 */
@Serializable
enum class CoreWebhookType {
	DISCORD,
	GENERIC_HTTP
}

/**
 * HTTP method used by a [TokenType.SHAREX] upload token.
 */
@Serializable
enum class CoreShareXHttpMethod {
	POST,
	PUT
}

/**
 * Coordinates and radius payload for a [TokenType.GEOFENCE] token.
 *
 * @property doubleLatitude Center latitude in degrees.
 * @property doubleLongitude Center longitude in degrees.
 * @property floatRadiusMeters Geofence radius in meters.
 */
@Serializable
data class CoreGeofenceData(
	val doubleLatitude: Double = 0.0,
	val doubleLongitude: Double = 0.0,
	val floatRadiusMeters: Float = 150f
)

/**
 * Audio configuration payload for a [TokenType.SOUND] token.
 *
 * @property enumSourceType Whether this sound uses a system ringtone URI or a local file path.
 * @property enumRingtoneType Ringtone stream category when using system ringtones.
 * @property stringUriOrPath Content URI (system ringtone) or file path / SAF URI (file path mode).
 * @property stringSourceLabel Human-readable label of the chosen ringtone or file.
 */
@Serializable
data class CoreSoundData(
	val enumSourceType: CoreSoundSourceType = CoreSoundSourceType.SYSTEM_RINGTONE,
	val enumRingtoneType: CoreRingtoneType = CoreRingtoneType.NOTIFICATION,
	val stringUriOrPath: String = "",
	val stringSourceLabel: String = ""
)

/**
 * Webhook endpoint configuration payload for a [TokenType.WEBHOOK] token.
 *
 * @property enumType Discord webhook or generic HTTP REST endpoint.
 * @property stringUrl Target HTTP(S) URL.
 * @property stringDefaultUsername Optional Discord display username override.
 * @property mapHeaders Optional extra HTTP headers.
 */
@Serializable
data class CoreWebhookData(
	val enumType: CoreWebhookType = CoreWebhookType.DISCORD,
	val stringUrl: String = "",
	val stringDefaultUsername: String = "Triggered Actions",
	val mapHeaders: Map<String, String> = emptyMap()
)

/**
 * ShareX (.sxcu) upload endpoint configuration payload for a [TokenType.SHAREX] token.
 *
 * @property stringRequestUrl Upload endpoint URL.
 * @property enumMethod HTTP method (POST or PUT).
 * @property stringFileFormName Multipart form field name for the uploaded file.
 * @property mapHeaders Custom HTTP headers (e.g. authorization keys).
 * @property mapArguments Extra form arguments sent alongside the upload.
 * @property stringResponseUrlPath JSON path to extract the resulting URL (e.g. "url" or "data.link").
 */
@Serializable
data class CoreShareXData(
	val stringRequestUrl: String = "",
	val enumMethod: CoreShareXHttpMethod = CoreShareXHttpMethod.POST,
	val stringFileFormName: String = "file",
	val mapHeaders: Map<String, String> = emptyMap(),
	val mapArguments: Map<String, String> = emptyMap(),
	val stringResponseUrlPath: String = "{response}"
)


// ---- Unified User Token Model ----

/**
 * A user-defined variable/token stored in the Tokens tab and referenced across sets via `{stringKey}`.
 *
 * @property stringId Stable internal UUID so renames preserve references in sets.
 * @property stringKey Forced lowercase token slug (e.g. `home`, `device_name`), used as `{home}`.
 * @property stringDisplayName Human-readable label shown in pickers and cards.
 * @property enumType Data type of this token.
 * @property boolPerDevice When true, importing this config onto a different device resets the value to `[undefined]` unless kept locally.
 * @property boolIsUndefined True when a per-device token has not yet been configured on the current device.
 * @property boolIsWritable When true, Action Sets may update this token's value at runtime via the Set Token action. Defaults to false.
 * @property stringTextValue Value for [TokenType.TEXT], [TokenType.NUMBER], [TokenType.TIME], [TokenType.DATE], [TokenType.DATETIME], or [TokenType.FILE_PATH].
 * @property objGeofence Payload for [TokenType.GEOFENCE].
 * @property objSound Payload for [TokenType.SOUND].
 * @property objWebhook Payload for [TokenType.WEBHOOK].
 * @property objShareX Payload for [TokenType.SHAREX].
 */
@Serializable
data class UserToken(
	val stringId: String = UUID.randomUUID().toString(),
	val stringKey: String,
	val stringDisplayName: String,
	val enumType: TokenType = TokenType.TEXT,
	val boolPerDevice: Boolean = false,
	val boolIsUndefined: Boolean = false,
	val boolIsWritable: Boolean = false,
	val stringTextValue: String = "",
	val objGeofence: CoreGeofenceData? = null,
	val objSound: CoreSoundData? = null,
	val objWebhook: CoreWebhookData? = null,
	val objShareX: CoreShareXData? = null,
	val enumListItemKind: CoreListItemKind = CoreListItemKind.TEXT,
	val listValues: List<String> = emptyList()
) {
	/**
	 * Returns the `{key}` token placeholder string for this token.
	 *
	 * @return Lowercase token wrapped in curly braces.
	 */
	fun getPlaceholder(): String = TokenKeyHelper.formatTokenPlaceholder(stringKey)

	/**
	 * Returns true if this token's type supports runtime mutation via a Set Token action.
	 *
	 * @return True for scalar and list token types (`TEXT`, `NUMBER`, `TIME`, `DATE`, `DATETIME`, `FILE_PATH`, `LIST`).
	 */
	fun supportsActionWrite(): Boolean {
		return enumType == TokenType.TEXT ||
			enumType == TokenType.NUMBER ||
			enumType == TokenType.TIME ||
			enumType == TokenType.DATE ||
			enumType == TokenType.DATETIME ||
			enumType == TokenType.FILE_PATH ||
			enumType == TokenType.LIST
	}

	/**
	 * Returns a concise human-readable summary of this token's current value for UI display.
	 *
	 * @param listAllTokens Optional list of all tokens used to resolve human-readable names for grouped tokens (such as Geofence groups).
	 * @return Summary text or `[undefined]` if unconfigured on this device.
	 */
	fun getDisplaySummary(listAllTokens: List<UserToken> = emptyList()): String {
		if (boolIsUndefined) return TokenKeyHelper.UNDEFINED_PLACEHOLDER
		return when (enumType) {
			TokenType.TEXT -> stringTextValue.ifBlank { "(empty)" }
			TokenType.NUMBER -> stringTextValue.ifBlank { "0" }
			TokenType.TIME -> stringTextValue.ifBlank { "(no time set)" }
			TokenType.DATE -> stringTextValue.ifBlank { "(no date set)" }
			TokenType.DATETIME -> stringTextValue.ifBlank { "(no date/time set)" }
			TokenType.FILE_PATH -> stringTextValue.ifBlank { "(no path set)" }
			TokenType.GEOFENCE -> {
				val objGeo = objGeofence ?: return TokenKeyHelper.UNDEFINED_PLACEHOLDER
				String.format(
					Locale.US,
					"%.5f, %.5f (%dm)",
					objGeo.doubleLatitude,
					objGeo.doubleLongitude,
					objGeo.floatRadiusMeters.toInt()
				)
			}
			TokenType.SOUND -> {
				val objSnd = objSound ?: return TokenKeyHelper.UNDEFINED_PLACEHOLDER
				val stringPrefix = if (objSnd.enumSourceType == CoreSoundSourceType.SYSTEM_RINGTONE) {
					"System ${objSnd.enumRingtoneType.name.lowercase().replaceFirstChar { it.uppercase() }}"
				} else {
					"File"
				}
				val stringDetail = objSnd.stringSourceLabel.ifBlank { objSnd.stringUriOrPath.ifBlank { "Not selected" } }
				"$stringPrefix: $stringDetail"
			}
			TokenType.WEBHOOK -> {
				val objWh = objWebhook ?: return TokenKeyHelper.UNDEFINED_PLACEHOLDER
				"${objWh.enumType.name}: ${objWh.stringUrl.ifBlank { "(no URL)" }}"
			}
			TokenType.SHAREX -> {
				val objSx = objShareX ?: return TokenKeyHelper.UNDEFINED_PLACEHOLDER
				"${objSx.enumMethod.name} ${objSx.stringRequestUrl.ifBlank { "(no URL)" }}"
			}
			TokenType.LIST -> {
				val intCount = listValues.size
				if (intCount == 0) {
					"${enumListItemKind.stringLabel}: (empty group)"
				} else {
					val listDisplayItems = if (enumListItemKind == CoreListItemKind.GEOFENCE && listAllTokens.isNotEmpty()) {
						val mapById = listAllTokens.associateBy { it.stringId }
						listValues.map { stringVal -> mapById[stringVal]?.stringDisplayName ?: stringVal }
					} else {
						listValues
					}
					val stringPreview = listDisplayItems.take(3).joinToString(", ")
					val stringMore = if (intCount > 3) " +${intCount - 3} more" else ""
					"${enumListItemKind.stringLabel} ($intCount): $stringPreview$stringMore"
				}
			}
		}
	}

	/**
	 * Returns a copy of this token with its device-specific value cleared and marked `[undefined]`.
	 *
	 * @return Cleared token preserving `stringId`, `stringKey`, `stringDisplayName`, `enumType`, and `boolPerDevice`.
	 */
	fun clearValueAsUndefined(): UserToken = copy(
		boolIsUndefined = true,
		stringTextValue = "",
		objGeofence = if (enumType == TokenType.GEOFENCE) CoreGeofenceData() else null,
		objSound = if (enumType == TokenType.SOUND) CoreSoundData() else null,
		objWebhook = if (enumType == TokenType.WEBHOOK) CoreWebhookData() else null,
		objShareX = if (enumType == TokenType.SHAREX) CoreShareXData() else null,
		listValues = emptyList()
	)
}


// ---- Token Key Normalization, Resolution & Per-Device Import Helper ----

/**
 * Utilities for normalizing user token keys, preventing collisions with built-in tokens,
 * resolving user tokens into template substitution maps, and applying per-device import rules.
 */
object TokenKeyHelper {
	const val UNDEFINED_PLACEHOLDER = "[undefined]"

	val setReservedSystemKeys: Set<String> = setOf(
		"app_name",
		"app_version",
		"set_name",
		"set_description",
		"trigger",
		"trigger_type",
		"trigger_option",
		"trigger_filter",
		"trigger_title",
		"trigger_text",
		"trigger_source",
		"trigger_match",
		"trigger_match_1",
		"trigger_match_2",
		"trigger_match_3",
		"trigger_match_4",
		"trigger_match_5",
		"device_battery",
		"device_charging",
		"device_wifi",
		"device_bt",
		"device_location",
		"device_app",
		"device_dnd",
		"action_upload_url",
		"date",
		"time",
		"datetime"
	)

	/**
	 * Normalizes a display name or raw key into a forced lowercase `{token_key}` slug.
	 *
	 * @param stringRaw Raw user input (e.g. "Device Name" or "My-Home 1").
	 * @return Lowercase underscore-delimited key (e.g. "device_name", "my_home_1").
	 */
	fun normalizeTokenKey(stringRaw: String): String {
		return stringRaw
			.trim()
			.lowercase(Locale.US)
			.replace(Regex("[^a-z0-9]+"), "_")
			.replace(Regex("_+"), "_")
			.trim('_')
	}

	/**
	 * Checks whether the normalized key collides with a built-in system token.
	 *
	 * @param stringKey Normalized or raw token key.
	 * @return True if reserved by the system engine.
	 */
	fun isReservedKey(stringKey: String): Boolean {
		return normalizeTokenKey(stringKey) in setReservedSystemKeys
	}

	/**
	 * Ensures a unique, non-reserved token key given a desired base name and existing keys.
	 *
	 * @param stringDesired Desired name or key.
	 * @param setExistingKeys Existing normalized keys to avoid colliding with.
	 * @return Unique valid lowercase token key.
	 */
	fun generateUniqueKey(stringDesired: String, setExistingKeys: Set<String>): String {
		var stringBase = normalizeTokenKey(stringDesired)
		if (stringBase.isBlank()) stringBase = "token"
		if (isReservedKey(stringBase)) stringBase = "custom_$stringBase"
		if (stringBase !in setExistingKeys) return stringBase
		var intSuffix = 2
		while ("${stringBase}_$intSuffix" in setExistingKeys || isReservedKey("${stringBase}_$intSuffix")) {
			intSuffix++
		}
		return "${stringBase}_$intSuffix"
	}

	/**
	 * Wraps a token key in curly braces in forced lowercase format.
	 *
	 * @param stringKey Raw or normalized token key.
	 * @return Formatted placeholder such as `{home}`.
	 */
	fun formatTokenPlaceholder(stringKey: String): String {
		return "{${normalizeTokenKey(stringKey)}}"
	}

	/**
	 * Builds a flat template-substitution map from all user tokens.
	 *
	 * Undefined per-device tokens resolve to `[undefined]`. Geofence tokens also expose
	 * `{key.lat}`, `{key.lng}`, and `{key.radius}` helper fields.
	 *
	 * @param listTokens List of configured user tokens.
	 * @return Map of normalized key (without braces) to resolved string value.
	 */
	fun resolveTokenMap(listTokens: List<UserToken>): Map<String, String> {
		val mapResolved = linkedMapOf<String, String>()
		val mapById = listTokens.associateBy { it.stringId }
		for (objToken in listTokens) {
			val stringKey = normalizeTokenKey(objToken.stringKey)
			if (stringKey.isBlank()) continue

			if (objToken.boolIsUndefined) {
				mapResolved[stringKey] = UNDEFINED_PLACEHOLDER
				if (objToken.enumType == TokenType.GEOFENCE) {
					mapResolved["$stringKey.lat"] = UNDEFINED_PLACEHOLDER
					mapResolved["$stringKey.lng"] = UNDEFINED_PLACEHOLDER
					mapResolved["$stringKey.radius"] = UNDEFINED_PLACEHOLDER
				} else if (objToken.enumType == TokenType.LIST) {
					mapResolved["$stringKey.count"] = "0"
				}
				continue
			}

			when (objToken.enumType) {
				TokenType.TEXT, TokenType.NUMBER, TokenType.TIME, TokenType.DATE, TokenType.DATETIME, TokenType.FILE_PATH -> {
					mapResolved[stringKey] = objToken.stringTextValue
				}
				TokenType.GEOFENCE -> {
					mapResolved[stringKey] = objToken.stringDisplayName
					val objGeo = objToken.objGeofence
					if (objGeo != null) {
						mapResolved["$stringKey.lat"] = String.format(Locale.US, "%.6f", objGeo.doubleLatitude)
						mapResolved["$stringKey.lng"] = String.format(Locale.US, "%.6f", objGeo.doubleLongitude)
						mapResolved["$stringKey.radius"] = objGeo.floatRadiusMeters.toInt().toString()
					}
				}
				TokenType.SOUND -> {
					mapResolved[stringKey] = objToken.objSound?.stringSourceLabel
						?.ifBlank { objToken.stringDisplayName }
						?: objToken.stringDisplayName
				}
				TokenType.WEBHOOK -> {
					mapResolved[stringKey] = objToken.objWebhook?.stringUrl
						?.ifBlank { objToken.stringDisplayName }
						?: objToken.stringDisplayName
				}
				TokenType.SHAREX -> {
					mapResolved[stringKey] = objToken.objShareX?.stringRequestUrl
						?.ifBlank { objToken.stringDisplayName }
						?: objToken.stringDisplayName
				}
				TokenType.LIST -> {
					val listRenderedItems = if (objToken.enumListItemKind == CoreListItemKind.GEOFENCE) {
						objToken.listValues.map { stringVal -> mapById[stringVal]?.stringDisplayName ?: stringVal }
					} else {
						objToken.listValues
					}
					mapResolved[stringKey] = listRenderedItems.joinToString(", ")
					mapResolved["$stringKey.count"] = objToken.listValues.size.toString()
				}
			}
		}
		return mapResolved
	}

	/**
	 * Looks up a [UserToken] by either its `stringId`, `{token_key}` placeholder, or normalized `stringKey`.
	 *
	 * @param stringRef Raw token ID, `{token_key}`, or bare token key.
	 * @param listTokens All configured [UserToken]s.
	 * @return Matching [UserToken], or null if not found.
	 */
	fun findTokenByReference(stringRef: String, listTokens: List<UserToken>): UserToken? {
		val stringTrimmed = stringRef.trim()
		if (stringTrimmed.isEmpty()) return null
		listTokens.find { it.stringId == stringTrimmed }?.let { return it }
		val stringKey = if (stringTrimmed.startsWith("{") && stringTrimmed.endsWith("}") && stringTrimmed.length > 2) {
			normalizeTokenKey(stringTrimmed.substring(1, stringTrimmed.length - 1))
		} else {
			normalizeTokenKey(stringTrimmed)
		}
		if (stringKey.isBlank()) return null
		return listTokens.find { normalizeTokenKey(it.stringKey) == stringKey }
	}

	/**
	 * Resolves a numeric token reference (by `{key}`, key, or ID) into a [Double].
	 * Returns `null` if the token is missing, `[undefined]` on this device, or not a valid number.
	 *
	 * @param stringTokenRef Token reference such as `{max_battery}` or token ID.
	 * @param listTokens All configured [UserToken]s.
	 * @return Resolved numeric value, or null if undefined/invalid.
	 */
	fun resolveNumberToken(stringTokenRef: String, listTokens: List<UserToken>): Double? {
		val objToken = findTokenByReference(stringTokenRef, listTokens) ?: return null
		if (objToken.boolIsUndefined) return null
		if (objToken.enumType != TokenType.NUMBER && objToken.enumType != TokenType.TEXT) return null
		return objToken.stringTextValue.trim().toDoubleOrNull()
	}

	/**
	 * Resolves a [TokenType.TIME] (or `HH:mm` text) token reference into an `(hour, minute)` pair.
	 * Returns `null` if the token is missing, `[undefined]` on this device, or not a valid `HH:mm` clock time.
	 *
	 * @param stringTokenRef Token reference such as `{time_day_start}` or token ID.
	 * @param listTokens All configured [UserToken]s.
	 * @return Pair of `(hour 0..23, minute 0..59)`, or null if undefined/invalid.
	 */
	fun resolveTimeToken(stringTokenRef: String, listTokens: List<UserToken>): Pair<Int, Int>? {
		val objToken = findTokenByReference(stringTokenRef, listTokens) ?: return null
		if (objToken.boolIsUndefined) return null
		if (objToken.enumType != TokenType.TIME && objToken.enumType != TokenType.TEXT) return null
		return parseHourMinute(objToken.stringTextValue)
	}

	/**
	 * Parses a 24-hour clock string (`HH:mm` or `H:mm`) into an `(hour, minute)` pair.
	 *
	 * @param stringRaw Raw clock string (e.g. `"08:30"`).
	 * @return Pair of `(hour, minute)` if valid, or null otherwise.
	 */
	fun parseHourMinute(stringRaw: String): Pair<Int, Int>? {
		val listParts = stringRaw.trim().split(":")
		if (listParts.size != 2) return null
		val intHour = listParts[0].toIntOrNull() ?: return null
		val intMinute = listParts[1].toIntOrNull() ?: return null
		if (intHour !in 0..23 || intMinute !in 0..59) return null
		return intHour to intMinute
	}

	/**
	 * Expands a list of raw entries (such as excluded app packages or folder URIs) by replacing any
	 * `{token_key}` placeholder with the elements of the matching defined [UserToken] (recursively for nested token groups).
	 *
	 * @param listRawEntries Raw list containing literal values and/or `{token_key}` references.
	 * @param listTokens All configured [UserToken]s.
	 * @return Deduplicated flattened list of resolved string values.
	 */
	fun expandListEntries(
		listRawEntries: List<String>,
		listTokens: List<UserToken>
	): List<String> {
		if (listRawEntries.isEmpty()) return emptyList()
		val mapByKey = listTokens.associateBy { normalizeTokenKey(it.stringKey) }
		val setExpanded = linkedSetOf<String>()
		expandListEntriesRecursive(listRawEntries, mapByKey, setExpanded, mutableSetOf())
		return setExpanded.toList()
	}

	private fun expandListEntriesRecursive(
		listRawEntries: List<String>,
		mapByKey: Map<String, UserToken>,
		setExpanded: MutableSet<String>,
		setVisitedKeys: MutableSet<String>
	) {
		for (stringRaw in listRawEntries) {
			val stringTrimmed = stringRaw.trim()
			if (stringTrimmed.isEmpty()) continue
			if (stringTrimmed.startsWith("{") && stringTrimmed.endsWith("}") && stringTrimmed.length > 2) {
				val stringKey = normalizeTokenKey(stringTrimmed.substring(1, stringTrimmed.length - 1))
				if (!setVisitedKeys.add(stringKey)) continue
				val objTok = mapByKey[stringKey]
				if (objTok != null && !objTok.boolIsUndefined) {
					when (objTok.enumType) {
						TokenType.LIST -> expandListEntriesRecursive(
							objTok.listValues,
							mapByKey,
							setExpanded,
							setVisitedKeys
						)
						TokenType.TEXT, TokenType.NUMBER, TokenType.TIME, TokenType.DATE, TokenType.DATETIME, TokenType.FILE_PATH -> {
							if (objTok.stringTextValue.isNotBlank()) setExpanded.add(objTok.stringTextValue.trim())
						}
						TokenType.GEOFENCE -> setExpanded.add(objTok.stringId)
						else -> Unit
					}
				}
				setVisitedKeys.remove(stringKey)
			} else {
				setExpanded.add(stringTrimmed)
			}
		}
	}

	/**
	 * Splits a comma-separated pattern string (e.g. Wi-Fi SSIDs, Bluetooth devices, phone numbers, keywords)
	 * and expands any `{token_key}` references into their resolved list items.
	 *
	 * @param stringRaw Raw comma-separated text or single `{token_key}`.
	 * @param listTokens All configured [UserToken]s.
	 * @return Flattened list of non-empty terms.
	 */
	fun expandCommaOrTokenPattern(
		stringRaw: String,
		listTokens: List<UserToken>
	): List<String> {
		if (stringRaw.isBlank()) return emptyList()
		val listParts = stringRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
		return expandListEntries(listParts, listTokens)
	}

	/**
	 * Resolves a Geofence selection ID that may either be a direct Geofence ID, a `{geofence_list}` placeholder,
	 * or the `stringId` of a [TokenType.LIST] token with [CoreListItemKind.GEOFENCE] (supporting nested Geofence groups).
	 *
	 * @param stringSelection Raw geofence ID or `{token_key}`.
	 * @param listTokens All configured [UserToken]s.
	 * @return Set of resolved concrete Geofence IDs.
	 */
	fun expandGeofenceSelection(
		stringSelection: String,
		listTokens: List<UserToken>
	): Set<String> {
		val setResult = linkedSetOf<String>()
		expandGeofenceSelectionRecursive(stringSelection, listTokens, setResult, mutableSetOf())
		return setResult
	}

	private fun expandGeofenceSelectionRecursive(
		stringSelection: String,
		listTokens: List<UserToken>,
		setResult: MutableSet<String>,
		setVisitedIds: MutableSet<String>
	) {
		val stringTrimmed = stringSelection.trim()
		if (stringTrimmed.isEmpty()) return

		val objById = listTokens.find { it.stringId == stringTrimmed }
		if (objById != null) {
			if (!setVisitedIds.add(objById.stringId)) return
			when {
				objById.boolIsUndefined -> Unit
				objById.enumType == TokenType.GEOFENCE -> setResult.add(objById.stringId)
				objById.enumType == TokenType.LIST && objById.enumListItemKind == CoreListItemKind.GEOFENCE -> {
					objById.listValues.forEach { stringItem ->
						expandGeofenceSelectionRecursive(stringItem, listTokens, setResult, setVisitedIds)
					}
				}
				else -> setResult.add(stringTrimmed)
			}
			setVisitedIds.remove(objById.stringId)
			return
		}

		if (stringTrimmed.startsWith("{") && stringTrimmed.endsWith("}") && stringTrimmed.length > 2) {
			val stringKey = normalizeTokenKey(stringTrimmed.substring(1, stringTrimmed.length - 1))
			val objByKey = listTokens.find { normalizeTokenKey(it.stringKey) == stringKey }
			if (objByKey != null && !objByKey.boolIsUndefined) {
				expandGeofenceSelectionRecursive(objByKey.stringId, listTokens, setResult, setVisitedIds)
			}
			return
		}

		setResult.add(stringTrimmed)
	}

	/**
	 * Applies per-device import rules when loading an exported configuration onto a device.
	 *
	 * - Non-per-device tokens and same-device restores keep their imported values intact.
	 * - Cross-device per-device tokens preserve an existing local device value if [boolKeepExistingLocalValues] is true
	 *   and a matching local token of the same key/type is already defined; otherwise they are cleared and marked
	 *   `boolIsUndefined = true` (`[undefined]`) while preserving the token key and references.
	 *
	 * @param listImported Tokens from the imported configuration file.
	 * @param listExistingLocal Current tokens already stored on this device.
	 * @param boolSameDevice True if the backup originated from this exact device.
	 * @param boolKeepExistingLocalValues True to keep already-configured local values for matching per-device tokens.
	 * @return Processed list of tokens ready to be persisted on this device.
	 */
	fun applyPerDeviceImport(
		listImported: List<UserToken>,
		listExistingLocal: List<UserToken>,
		boolSameDevice: Boolean,
		boolKeepExistingLocalValues: Boolean = true
	): List<UserToken> {
		val mapLocalByKey = listExistingLocal.associateBy { normalizeTokenKey(it.stringKey) }
		val mapLocalById = listExistingLocal.associateBy { it.stringId }

		return listImported.map { objImported ->
			if (!objImported.boolPerDevice || boolSameDevice) {
				objImported
			} else {
				val objLocalMatch = (mapLocalByKey[normalizeTokenKey(objImported.stringKey)]
					?: mapLocalById[objImported.stringId])
					?.takeIf { it.enumType == objImported.enumType && !it.boolIsUndefined }

				if (boolKeepExistingLocalValues && objLocalMatch != null) {
					objLocalMatch.copy(
						stringId = objImported.stringId,
						stringKey = normalizeTokenKey(objImported.stringKey),
						stringDisplayName = objImported.stringDisplayName,
						boolPerDevice = true,
						boolIsUndefined = false
					)
				} else {
					objImported.clearValueAsUndefined()
				}
			}
		}
	}

	@Serializable
	private data class LegacyExternalGeofence(
		val stringId: String = UUID.randomUUID().toString(),
		val stringName: String = "",
		val doubleLatitude: Double = 0.0,
		val doubleLongitude: Double = 0.0,
		val floatRadiusMeters: Float = 150f
	)

	@Serializable
	private data class ExternalTokensEnvelope(
		val listUserTokens: List<UserToken> = emptyList(),
		val listGeofences: List<LegacyExternalGeofence> = emptyList()
	)

	private val jsonLenient = Json {
		ignoreUnknownKeys = true
		isLenient = true
	}

	/**
	 * Parses all user tokens (plus any legacy `listGeofences` not already represented in `listUserTokens`)
	 * from an exported Triggered Device Actions or Triggered Live Wallpaper JSON backup.
	 *
	 * @param stringJson Raw JSON text from an exported config file.
	 * @param setSupportedTypes Optional filter limiting returned tokens to types supported by the host app.
	 * @return List of parsed [UserToken]s, or `null` if the JSON could not be parsed.
	 */
	fun parseTokensFromExternalJson(
		stringJson: String,
		setSupportedTypes: Set<TokenType> = TokenType.entries.toSet()
	): List<UserToken>? {
		val objEnvelope = runCatching {
			jsonLenient.decodeFromString<ExternalTokensEnvelope>(stringJson)
		}.getOrNull() ?: return null

		val listResult = mutableListOf<UserToken>()
		val setSeenIds = mutableSetOf<String>()
		val setSeenKeys = mutableSetOf<String>()

		for (objTok in objEnvelope.listUserTokens) {
			if (objTok.enumType !in setSupportedTypes) continue
			val stringNormKey = normalizeTokenKey(objTok.stringKey)
			if (stringNormKey.isBlank()) continue
			setSeenIds.add(objTok.stringId)
			setSeenKeys.add(stringNormKey)
			listResult.add(objTok.copy(stringKey = stringNormKey))
		}

		if (TokenType.GEOFENCE in setSupportedTypes) {
			for (objGeo in objEnvelope.listGeofences) {
				if (objGeo.stringName.isBlank()) continue
				if (objGeo.stringId in setSeenIds) continue
				val stringKey = generateUniqueKey(objGeo.stringName, setSeenKeys)
				setSeenIds.add(objGeo.stringId)
				setSeenKeys.add(stringKey)
				listResult.add(
					UserToken(
						stringId = objGeo.stringId,
						stringKey = stringKey,
						stringDisplayName = objGeo.stringName,
						enumType = TokenType.GEOFENCE,
						objGeofence = CoreGeofenceData(
							doubleLatitude = objGeo.doubleLatitude,
							doubleLongitude = objGeo.doubleLongitude,
							floatRadiusMeters = objGeo.floatRadiusMeters
						)
					)
				)
			}
		}

		return listResult
	}

	/**
	 * Filters and relevance-ranks installed `(appLabel, packageName)` pairs for a user search query.
	 *
	 * When [stringQuery] is blank, returns [listApps] in its original order without truncation.
	 * When [stringQuery] is non-blank, matches are ranked so display-name matches always appear ahead
	 * of incidental package-name matches (preventing `com.google.*` or `org.*` packages from crowding out
	 * apps whose names start with the typed letters):
	 * - Tier 0: Display name starts with query
	 * - Tier 1: A word in the display name starts with query
	 * - Tier 2: Display name contains query anywhere
	 * - Tier 3: Package name contains query
	 *
	 * @param listApps Available `(appLabel, packageName)` pairs.
	 * @param stringQuery Raw user search input.
	 * @return Relevance-sorted matching `(appLabel, packageName)` pairs.
	 */
	fun filterAndRankInstalledApps(
		listApps: List<Pair<String, String>>,
		stringQuery: String
	): List<Pair<String, String>> {
		val stringQ = stringQuery.trim()
		if (stringQ.isEmpty()) return listApps

		val regexWordSplit = Regex("[\\s\\-_./:()]+")
		return listApps.mapNotNull { pairApp ->
			val stringLabel = pairApp.first
			val stringPkg = pairApp.second
			val intRank = when {
				stringLabel.startsWith(stringQ, ignoreCase = true) -> 0
				stringLabel.split(regexWordSplit).any { it.startsWith(stringQ, ignoreCase = true) } -> 1
				stringLabel.contains(stringQ, ignoreCase = true) -> 2
				stringPkg.contains(stringQ, ignoreCase = true) -> 3
				else -> -1
			}
			if (intRank >= 0) intRank to pairApp else null
		}.sortedWith(
			compareBy<Pair<Int, Pair<String, String>>> { it.first }
				.thenBy(String.CASE_INSENSITIVE_ORDER) { it.second.first }
				.thenBy(String.CASE_INSENSITIVE_ORDER) { it.second.second }
		).map { it.second }
	}
}
