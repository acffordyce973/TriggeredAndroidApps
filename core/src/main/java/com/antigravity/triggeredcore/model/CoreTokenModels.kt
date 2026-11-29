package com.antigravity.triggeredcore.model

import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID

// ---- Token Types & Supporting Data ----

/**
 * Supported user-defined variable/token types shared across Triggered Android Apps.
 */
@Serializable
enum class TokenType(val stringLabel: String, val stringDescription: String) {
	TEXT("Text", "Plain text string reusable in notifications, webhooks, and templates (e.g. {device_name})."),
	NUMBER("Number", "Numeric value reusable in templates and thresholds (e.g. {low_battery})."),
	GEOFENCE("Geofence", "GPS location + radius reusable in Geofence triggers, conditions, and templates (e.g. {home})."),
	SOUND("Sound", "System ringtone or local audio file reusable in Play Sound actions (e.g. {alert_chime})."),
	WEBHOOK("Webhook", "Discord or generic HTTP REST endpoint reusable in Send Webhook actions."),
	SHAREX("ShareX", "ShareX (.sxcu) upload endpoint reusable in ShareX Upload actions."),
	FILE_PATH("File Path", "Device directory or file path reusable in file upload actions and templates."),
	LIST("List / Array", "Reusable list of apps, geofences, phone numbers, SSIDs, keywords, or folders (e.g. {otp_excluded_apps}).")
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
	val stringResponseUrlPath: String = "url"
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
 * @property stringTextValue Value for [TokenType.TEXT], [TokenType.NUMBER], or [TokenType.FILE_PATH].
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
	 * Returns a concise human-readable summary of this token's current value for UI display.
	 *
	 * @return Summary text or `[undefined]` if unconfigured on this device.
	 */
	fun getDisplaySummary(): String {
		if (boolIsUndefined) return TokenKeyHelper.UNDEFINED_PLACEHOLDER
		return when (enumType) {
			TokenType.TEXT -> stringTextValue.ifBlank { "(empty)" }
			TokenType.NUMBER -> stringTextValue.ifBlank { "0" }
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
					"${enumListItemKind.stringLabel}: (empty list)"
				} else {
					val stringPreview = listValues.take(3).joinToString(", ")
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
				TokenType.TEXT, TokenType.NUMBER, TokenType.FILE_PATH -> {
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
					mapResolved[stringKey] = objToken.listValues.joinToString(", ")
					mapResolved["$stringKey.count"] = objToken.listValues.size.toString()
				}
			}
		}
		return mapResolved
	}

	/**
	 * Expands a list of raw entries (such as excluded app packages or folder URIs) by replacing any
	 * `{token_key}` placeholder with the elements of the matching defined [UserToken].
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

		for (stringRaw in listRawEntries) {
			val stringTrimmed = stringRaw.trim()
			if (stringTrimmed.isEmpty()) continue
			if (stringTrimmed.startsWith("{") && stringTrimmed.endsWith("}") && stringTrimmed.length > 2) {
				val stringKey = normalizeTokenKey(stringTrimmed.substring(1, stringTrimmed.length - 1))
				val objTok = mapByKey[stringKey]
				if (objTok != null && !objTok.boolIsUndefined) {
					when (objTok.enumType) {
						TokenType.LIST -> objTok.listValues
							.map { it.trim() }
							.filter { it.isNotEmpty() }
							.forEach { setExpanded.add(it) }
						TokenType.TEXT, TokenType.NUMBER, TokenType.FILE_PATH -> {
							if (objTok.stringTextValue.isNotBlank()) setExpanded.add(objTok.stringTextValue.trim())
						}
						TokenType.GEOFENCE -> setExpanded.add(objTok.stringId)
						else -> Unit
					}
				}
			} else {
				setExpanded.add(stringTrimmed)
			}
		}
		return setExpanded.toList()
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
	 * or the `stringId` of a [TokenType.LIST] token with [CoreListItemKind.GEOFENCE].
	 *
	 * @param stringSelection Raw geofence ID or `{token_key}`.
	 * @param listTokens All configured [UserToken]s.
	 * @return Set of resolved concrete Geofence IDs.
	 */
	fun expandGeofenceSelection(
		stringSelection: String,
		listTokens: List<UserToken>
	): Set<String> {
		val stringTrimmed = stringSelection.trim()
		if (stringTrimmed.isEmpty()) return emptySet()

		val objById = listTokens.find { it.stringId == stringTrimmed }
		if (objById != null) {
			return when {
				objById.boolIsUndefined -> emptySet()
				objById.enumType == TokenType.GEOFENCE -> setOf(objById.stringId)
				objById.enumType == TokenType.LIST && objById.enumListItemKind == CoreListItemKind.GEOFENCE ->
					objById.listValues.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
				else -> setOf(stringTrimmed)
			}
		}

		if (stringTrimmed.startsWith("{") && stringTrimmed.endsWith("}") && stringTrimmed.length > 2) {
			val stringKey = normalizeTokenKey(stringTrimmed.substring(1, stringTrimmed.length - 1))
			val objByKey = listTokens.find { normalizeTokenKey(it.stringKey) == stringKey }
			if (objByKey != null && !objByKey.boolIsUndefined) {
				return when {
					objByKey.enumType == TokenType.GEOFENCE -> setOf(objByKey.stringId)
					objByKey.enumType == TokenType.LIST && objByKey.enumListItemKind == CoreListItemKind.GEOFENCE ->
						objByKey.listValues.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
					else -> emptySet()
				}
			}
			return emptySet()
		}

		return setOf(stringTrimmed)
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
}
