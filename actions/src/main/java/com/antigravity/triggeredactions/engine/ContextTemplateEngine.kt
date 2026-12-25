package com.antigravity.triggeredactions.engine

import com.antigravity.triggeredactions.model.ContactFilterMode
import com.antigravity.triggeredactions.model.DndTargetMode
import com.antigravity.triggeredactions.model.GeofenceArea
import com.antigravity.triggeredactions.model.RingerModeFilter
import com.antigravity.triggeredactions.model.SetAction
import com.antigravity.triggeredactions.model.SetCondition
import com.antigravity.triggeredactions.model.SetTrigger
import com.antigravity.triggeredactions.model.SmsRecipientMode
import com.antigravity.triggeredactions.model.SoundProfile
import com.antigravity.triggeredactions.model.SystemActivityPreset
import com.antigravity.triggeredactions.model.TextMatchMode
import com.antigravity.triggeredactions.model.TriggerEventContext
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.UserToken
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.abs

/**
 * Result of matching an input string against a configured [TextMatchMode] filter.
 */
data class PatternMatchOutcome(
	val boolMatched: Boolean,
	val stringPrimaryMatch: String = "",
	val listCaptureGroups: List<String> = emptyList()
)

/**
 * Evaluates text/regex/OTP refinements, contact filters, context token substitution, and human-readable rule summaries.
 */
object ContextTemplateEngine {

	private const val INT_MAX_REGEX_LENGTH = 250
	private const val LONG_REGEX_TIMEOUT_MS = 150L
	private const val INT_MAX_TOKEN_NESTING_DEPTH = 6
	private val regexTokenPlaceholder = Regex("\\{([a-zA-Z0-9_.:]+)\\}")

	private val regexNestedQuantifierGuard = Pattern.compile("(\\([^)]*[+*][^)]*\\))[+*?]")

	// Non-OTP "code" collocations (e.g. "offer code", "promo code", "zip code", "error code") stripped prior to keyword scan
	private val regexNonAuthCodeCollocations = Pattern.compile(
		"\\b(offer|promo|promotional|discount|voucher|coupon|gift|referral|invite|basket|checkout|zip|post|postal|area|country|sort|swift|iban|dress|error|exit|status|color|colour|source|bar|qr)\\s+codes?\\b",
		Pattern.CASE_INSENSITIVE
	)

	// Promotional / newsletter marketing phrases that invalidate weak generic "code" matches unless strong 2FA phrases exist
	private val regexMarketingNoise = Pattern.compile(
		"(\\b\\d{1,2}%\\s*off\\b|\\bin\\s+the\\s+basket\\b|\\bat\\s+checkout\\b|\\bfree\\s+gift\\b|\\bblack\\s+friday\\b|\\bview\\s+this\\s+email\\s+online\\b|\\bunsubscribe\\b|\\boffer\\s+expires\\b)",
		Pattern.CASE_INSENSITIVE
	)

	// Strong unambiguous 2FA / authentication phrases
	private val regexStrongAuthKeyword = Pattern.compile(
		"\\b(otp|passcode|verification|2fa|two[- ]factor|one[- ]time|authenticator|login\\s+code|security\\s+code|auth(?:entication)?\\s+code|sign[- ]in\\s+code|never\\s+share|do\\s+not\\s+share)\\b",
		Pattern.CASE_INSENSITIVE
	)

	// General OTP keyword anchors (used once marketing/promo collocations have been stripped)
	private val regexOtpKeywordHint = Pattern.compile(
		"\\b(otp|passcode|verification|verify|2fa|two[- ]factor|one[- ]time|authenticate|security\\s+code|login\\s+code|auth\\s+code|pin|code)\\b",
		Pattern.CASE_INSENSITIVE
	)

	// Date & clock patterns stripped so "27th November 2026" or "11:59pm" never leak calendar years or times as OTPs
	private val regexCalendarDatesAndTimes = Pattern.compile(
		"(\\b\\d{1,2}(?:st|nd|rd|th)?\\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\s+\\d{4}\\b" +
			"|\\b(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\s+\\d{1,2}(?:st|nd|rd|th)?,?\\s+\\d{4}\\b" +
			"|\\b\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}\\b" +
			"|\\b\\d{1,2}:\\d{2}(?::\\d{2})?\\s*(?:am|pm)?\\b)",
		Pattern.CASE_INSENSITIVE
	)

	// Strict candidate shape: 4-8 digits, digit-hyphen-digit, UPPERCASE-only alphanumeric hyphenated (e.g. G4K-912, G-482910),
	// or 5-8 char strict UPPERCASE+digit mix (e.g. TYV0F, A7B9C) containing at least one uppercase letter and one digit.
	private val regexOtpCandidate = Pattern.compile(
		"(?<![\\dA-Za-z/_-])(?<!\\d\\.)(\\d{4,8}|\\d{3,4}-\\d{3,4}|[A-Z]{1,2}-\\d{4,8}|[A-Z0-9]{3,4}-[A-Z0-9]{3,4}|(?=[A-Z0-9]*[A-Z])(?=[A-Z0-9]*\\d)[A-Z0-9]{5,8})(?![\\dA-Za-z/_-])(?!\\.\\w)"
	)

	/**
	 * Bounded [CharSequence] wrapper that aborts catastrophic backtracking if regex matching exceeds [LONG_REGEX_TIMEOUT_MS].
	 */
	private class TimeoutCharSequence(
		private val innerSequence: CharSequence,
		private val longDeadlineMs: Long
	) : CharSequence {
		override val length: Int get() = innerSequence.length

		override fun get(index: Int): Char {
			if (System.currentTimeMillis() > longDeadlineMs) {
				throw RuntimeException("Regex evaluation timed out")
			}
			return innerSequence[index]
		}

		override fun subSequence(startIndex: Int, endIndex: Int): CharSequence {
			return TimeoutCharSequence(innerSequence.subSequence(startIndex, endIndex), longDeadlineMs)
		}

		override fun toString(): String = innerSequence.toString()
	}


	// ---- Pattern & OTP Matching ----

	/**
	 * Evaluates [stringInput] against [matchMode] and [stringPattern], extracting primary match and capture groups.
	 *
	 * @param stringInput Text to inspect (e.g., notification body, SMS text, Wi-Fi SSID).
	 * @param matchMode Selected [TextMatchMode].
	 * @param stringPattern Filter pattern (ignored for `ANY` and `OTP_PRESET`).
	 * @return [PatternMatchOutcome] with match status and extracted values.
	 */
	fun evaluateTextMatch(
		stringInput: String,
		matchMode: TextMatchMode,
		stringPattern: String,
		listUserTokens: List<UserToken> = emptyList()
	): PatternMatchOutcome {
		// If pattern contains {token} references (e.g. {trusted_wifi}, {urgent_keywords}), expand and match ANY entry
		if (matchMode != TextMatchMode.ANY &&
			matchMode != TextMatchMode.OTP_PRESET &&
			listUserTokens.isNotEmpty() &&
			stringPattern.contains('{')
		) {
			val listExpanded = TokenKeyHelper.expandCommaOrTokenPattern(stringPattern, listUserTokens)
			if (listExpanded.isEmpty()) return PatternMatchOutcome(boolMatched = false)
			for (stringTerm in listExpanded) {
				val objOutcome = evaluateTextMatch(stringInput, matchMode, stringTerm, emptyList())
				if (objOutcome.boolMatched) return objOutcome
			}
			return PatternMatchOutcome(boolMatched = false)
		}

		return when (matchMode) {
			TextMatchMode.ANY -> PatternMatchOutcome(boolMatched = true, stringPrimaryMatch = stringInput)

			TextMatchMode.CONTAINS -> {
				if (stringPattern.isEmpty()) {
					PatternMatchOutcome(boolMatched = true, stringPrimaryMatch = stringInput)
				} else {
					val intIdx = stringInput.indexOf(stringPattern, ignoreCase = true)
					if (intIdx >= 0) {
						val stringSub = stringInput.substring(intIdx, intIdx + stringPattern.length)
						PatternMatchOutcome(boolMatched = true, stringPrimaryMatch = stringSub)
					} else {
						PatternMatchOutcome(boolMatched = false)
					}
				}
			}

			TextMatchMode.EQUALS -> {
				val boolEq = stringInput.trim().equals(stringPattern.trim(), ignoreCase = true)
				PatternMatchOutcome(
					boolMatched = boolEq,
					stringPrimaryMatch = if (boolEq) stringInput.trim() else ""
				)
			}

			TextMatchMode.WILDCARD -> {
				if (stringPattern.isBlank()) {
					PatternMatchOutcome(boolMatched = true, stringPrimaryMatch = stringInput)
				} else {
					val stringGlobRegex = buildGlobRegex(stringPattern.trim())
					evaluateSafeRegex(stringInput, stringGlobRegex, boolFullMatch = true)
				}
			}

			TextMatchMode.REGEX -> {
				if (stringPattern.isBlank()) {
					PatternMatchOutcome(boolMatched = false)
				} else {
					evaluateSafeRegex(stringInput, stringPattern, boolFullMatch = false)
				}
			}

			TextMatchMode.OTP_PRESET -> extractOtpFromText(stringInput)
		}
	}

	/**
	 * Extracts a genuine one-time passcode (4–8 digits or uppercase/numeric hyphenated token like `123-456` / `G4K-912`)
	 * while filtering out lowercase device hostnames (e.g. `acf-gzf7`), calendar dates (`November 2026`),
	 * and retail promotional/offer codes (`offer code 33202`, `30% off`).
	 *
	 * @param stringText Incoming notification or SMS message body.
	 * @return [PatternMatchOutcome] containing the extracted OTP code in `stringPrimaryMatch`.
	 */
	fun extractOtpFromText(stringText: String): PatternMatchOutcome {
		if (stringText.isBlank()) return PatternMatchOutcome(boolMatched = false)

		// 1. Strip URLs, non-auth "promo/offer code" collocations, and calendar date/time strings (preserving length alignment with spaces)
		var stringCleaned = replaceMatchesWithSpaces(stringText, Pattern.compile("https?://\\S+", Pattern.CASE_INSENSITIVE))
		stringCleaned = replaceMatchesWithSpaces(stringCleaned, regexNonAuthCodeCollocations)
		stringCleaned = replaceMatchesWithSpaces(stringCleaned, regexCalendarDatesAndTimes)

		// 2. Reject retail marketing newsletters unless an unambiguous 2FA phrase is explicitly present
		val boolHasMarketingNoise = regexMarketingNoise.matcher(stringText).find()
		val boolHasStrongAuth = regexStrongAuthKeyword.matcher(stringCleaned).find()
		if (boolHasMarketingNoise && !boolHasStrongAuth) {
			return PatternMatchOutcome(boolMatched = false)
		}

		// 3. Require at least one explicit OTP/verification keyword anchor (prevents random alerts/hostnames from triggering)
		val listKeywordPositions = mutableListOf<Int>()
		val objKwMatcher = regexOtpKeywordHint.matcher(stringCleaned)
		while (objKwMatcher.find()) {
			listKeywordPositions.add(objKwMatcher.start())
		}
		if (listKeywordPositions.isEmpty()) {
			return PatternMatchOutcome(boolMatched = false)
		}

		// 4. Collect valid candidate tokens and rank by proximity to the nearest OTP keyword
		val objCandidateMatcher = regexOtpCandidate.matcher(stringCleaned)
		data class ScoredCandidate(val stringCode: String, val intDistance: Int)
		val listCandidates = mutableListOf<ScoredCandidate>()

		while (objCandidateMatcher.find()) {
			val stringToken = objCandidateMatcher.group(1) ?: continue
			val intDigitCount = stringToken.count { it.isDigit() }
			val boolIsStrictUpperAlnumMix = !stringToken.contains('-') &&
				stringToken.length in 5..8 &&
				stringToken.all { it in 'A'..'Z' || it in '0'..'9' } &&
				stringToken.any { it in 'A'..'Z' } &&
				intDigitCount >= 1
			// Require at least 2 digits unless token is a strict 5-8 char uppercase+digit OTP like "TYV0F"
			if (intDigitCount < 2 && !boolIsStrictUpperAlnumMix) continue
			// Filter standalone 4-digit plausible years (1990..2035) unless strong 4-digit PIN phrasing is right next to it
			val intAsYear = stringToken.toIntOrNull()
			val intPos = objCandidateMatcher.start()
			val intMinDist = listKeywordPositions.minOf { abs(intPos - it) }
			if (stringToken.length == 4 && intAsYear != null && intAsYear in 1990..2035 && intMinDist > 25) {
				continue
			}
			listCandidates.add(ScoredCandidate(stringToken, intMinDist))
		}

		if (listCandidates.isEmpty()) {
			return PatternMatchOutcome(boolMatched = false)
		}

		val stringBest = listCandidates.minBy { it.intDistance }.stringCode
		return PatternMatchOutcome(
			boolMatched = true,
			stringPrimaryMatch = stringBest,
			listCaptureGroups = listOf(stringBest)
		)
	}

	private fun replaceMatchesWithSpaces(stringInput: String, objPattern: Pattern): String {
		val objMatcher = objPattern.matcher(stringInput)
		val objChars = stringInput.toCharArray()
		while (objMatcher.find()) {
			for (intI in objMatcher.start() until objMatcher.end()) {
				objChars[intI] = ' '
			}
		}
		return String(objChars)
	}

	/**
	 * Validates whether a user regex string is safe to compile (within length limit and without nested quantifiers).
	 *
	 * @param stringRegex Raw regular expression pattern.
	 * @return Null if valid, or a descriptive error message if invalid/unsafe.
	 */
	fun validateRegexSafety(stringRegex: String): String? {
		if (stringRegex.length > INT_MAX_REGEX_LENGTH) {
			return "Regex exceeds maximum length of $INT_MAX_REGEX_LENGTH characters."
		}
		if (regexNestedQuantifierGuard.matcher(stringRegex).find()) {
			return "Regex contains nested quantifiers that could cause catastrophic backtracking."
		}
		return try {
			Pattern.compile(stringRegex)
			null
		} catch (objException: Exception) {
			"Invalid regex syntax: ${objException.message}"
		}
	}

	private fun evaluateSafeRegex(
		stringInput: String,
		stringPattern: String,
		boolFullMatch: Boolean
	): PatternMatchOutcome {
		if (validateRegexSafety(stringPattern) != null) {
			return PatternMatchOutcome(boolMatched = false)
		}
		return try {
			val objCompiled = Pattern.compile(stringPattern, Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
			val objBoundedInput = TimeoutCharSequence(
				stringInput,
				System.currentTimeMillis() + LONG_REGEX_TIMEOUT_MS
			)
			val objMatcher = objCompiled.matcher(objBoundedInput)
			val boolHit = if (boolFullMatch) objMatcher.matches() else objMatcher.find()
			if (!boolHit) {
				PatternMatchOutcome(boolMatched = false)
			} else {
				val listGroups = mutableListOf<String>()
				for (intIdx in 1..objMatcher.groupCount()) {
					listGroups.add(objMatcher.group(intIdx).orEmpty())
				}
				val stringPrimary = listGroups.firstOrNull { it.isNotEmpty() } ?: objMatcher.group(0).orEmpty()
				PatternMatchOutcome(
					boolMatched = true,
					stringPrimaryMatch = stringPrimary,
					listCaptureGroups = listGroups
				)
			}
		} catch (objException: Exception) {
			PatternMatchOutcome(boolMatched = false)
		}
	}

	private fun buildGlobRegex(stringGlob: String): String {
		val objBuilder = StringBuilder("^")
		for (charItem in stringGlob) {
			when (charItem) {
				'*' -> objBuilder.append(".*")
				'?' -> objBuilder.append('.')
				'.', '(', ')', '[', ']', '{', '}', '+', '^', '$', '|', '\\' -> {
					objBuilder.append('\\').append(charItem)
				}
				else -> objBuilder.append(charItem)
			}
		}
		objBuilder.append('$')
		return objBuilder.toString()
	}

	/**
	 * Evaluates whether [stringInput] matches ANY entry in a comma- or newline-separated wildcard exclusion
	 * list (also expanding `{list_token}` / `{text_token}` references from [listUserTokens]).
	 *
	 * Patterns containing `*` or `?` are matched as glob wildcards against the full string (with `DOTALL`
	 * so `*` crosses newlines); plain phrases without wildcards match as substrings.
	 *
	 * @param stringInput Notification title, notification body, or SMS body text.
	 * @param stringExclusionList Comma/newline-separated wildcard phrases (e.g. `"*deal*, *gift*"`) or `{list_token}`.
	 * @param boolCaseSensitive False (default) for case-insensitive matching; true for case-sensitive matching.
	 * @param listUserTokens Available user tokens for `{token}` expansion.
	 * @return True if [stringInput] should be excluded, false otherwise.
	 */
	fun matchesAnyWildcardExclusion(
		stringInput: String,
		stringExclusionList: String,
		boolCaseSensitive: Boolean = false,
		listUserTokens: List<UserToken> = emptyList()
	): Boolean {
		if (stringExclusionList.isBlank() || stringInput.isEmpty()) return false

		val listRawEntries = if (listUserTokens.isNotEmpty() && stringExclusionList.contains('{')) {
			TokenKeyHelper.expandCommaOrTokenPattern(stringExclusionList, listUserTokens)
		} else {
			stringExclusionList.split(',', '\n')
		}.flatMap { it.split('\n') }
			.map { it.trim() }
			.filter { it.isNotEmpty() }

		if (listRawEntries.isEmpty()) return false

		val intRegexFlags = if (boolCaseSensitive) {
			Pattern.DOTALL
		} else {
			Pattern.CASE_INSENSITIVE or Pattern.DOTALL
		}

		for (stringPattern in listRawEntries) {
			val boolHit = if (stringPattern.contains('*') || stringPattern.contains('?')) {
				val stringGlob = buildGlobRegex(stringPattern)
				runCatching {
					Pattern.compile(stringGlob, intRegexFlags).matcher(stringInput).matches()
				}.getOrDefault(false)
			} else {
				stringInput.contains(stringPattern, ignoreCase = !boolCaseSensitive)
			}
			if (boolHit) return true
		}
		return false
	}


	// ---- Contact Filter Matching ----

	/**
	 * Evaluates whether a phone number or sender satisfies a [ContactFilterMode] constraint.
	 *
	 * @param contactFilterMode Target [ContactFilterMode].
	 * @param stringNumberOrSender Phone number or alphanumeric sender ID.
	 * @param boolIsInContacts Whether the number matched a saved contact.
	 * @param boolIsStarred Whether the matched contact is starred/favorited.
	 * @param stringPattern Optional comma-separated number list or regex when using `SPECIFIC_NUMBERS_OR_REGEX`.
	 * @return True if the caller/sender matches the filter.
	 */
	fun matchesContactFilter(
		contactFilterMode: ContactFilterMode,
		stringNumberOrSender: String,
		boolIsInContacts: Boolean,
		boolIsStarred: Boolean,
		stringPattern: String = "",
		listUserTokens: List<UserToken> = emptyList()
	): Boolean {
		return when (contactFilterMode) {
			ContactFilterMode.ANY -> true
			ContactFilterMode.IN_CONTACTS -> boolIsInContacts
			ContactFilterMode.NOT_IN_CONTACTS -> !boolIsInContacts
			ContactFilterMode.STARRED_CONTACTS -> boolIsStarred
			ContactFilterMode.SPECIFIC_NUMBERS_OR_REGEX -> {
				if (stringPattern.isBlank()) return true
				val stringNormalizedInput = normalizePhoneDigits(stringNumberOrSender)
				val listTokens = if (listUserTokens.isNotEmpty() && stringPattern.contains('{')) {
					TokenKeyHelper.expandCommaOrTokenPattern(stringPattern, listUserTokens)
				} else {
					stringPattern.split(',').map { it.trim() }.filter { it.isNotEmpty() }
				}
				listTokens.any { stringToken ->
					if (stringToken.startsWith("re:", ignoreCase = true)) {
						evaluateSafeRegex(stringNumberOrSender, stringToken.substring(3), boolFullMatch = false).boolMatched
					} else {
						val stringNormToken = normalizePhoneDigits(stringToken).trimStart('0')
						val stringInputSubscriber = stringNormalizedInput.trimStart('0')
						(stringNormToken.length >= 4 && (
							stringInputSubscriber.endsWith(stringNormToken) ||
								stringNormToken.endsWith(stringInputSubscriber)
							)) ||
							stringNumberOrSender.contains(stringToken, ignoreCase = true)
					}
				}
			}
		}
	}

	private fun normalizePhoneDigits(stringRaw: String): String {
		return stringRaw.filter { it.isDigit() }
	}


	// ---- Context Variable Substitution ----

	/**
	 * Substitutes unified `{set_*}`, `{trigger*}`, `{device_*}`, `{action_*}`, and timestamp `{date}`/`{time}`/`{datetime}`
	 * placeholders in an action string template using values from [TriggerEventContext].
	 *
	 * @param stringTemplate Template containing `{tokens}`.
	 * @param objContext Runtime event data captured from the firing trigger and live device state.
	 * @param stringSetName Name of the executing [com.antigravity.triggeredactions.model.ActionSet].
	 * @param stringSetDescription Description of the executing [com.antigravity.triggeredactions.model.ActionSet].
	 * @param boolJsonEscapeValues Whether substituted values should be JSON-string escaped.
	 * @return Rendered string with placeholders expanded.
	 */
	fun renderTemplate(
		stringTemplate: String,
		objContext: TriggerEventContext,
		stringSetName: String = "",
		stringSetDescription: String = "",
		boolJsonEscapeValues: Boolean = false,
		mapCustomTokens: Map<String, String> = emptyMap()
	): String {
		if (!stringTemplate.contains('{')) return stringTemplate

		val dateEvent = Date(objContext.longTimestampMs)
		val mapSystemTokens = mutableMapOf(
			// App & Set metadata
			"app_name" to objContext.stringAppName.ifBlank { "Triggered Device Actions" },
			"app_version" to objContext.stringAppVersion,
			"set_name" to stringSetName,
			"set_description" to stringSetDescription,
			// Trigger event details
			"trigger" to objContext.stringTriggerSummary,
			"trigger_type" to objContext.stringTriggerType,
			"trigger_option" to objContext.stringTriggerOption,
			"trigger_filter" to objContext.stringTriggerFilter,
			"trigger_title" to objContext.stringTriggerTitle,
			"trigger_text" to objContext.stringTriggerText,
			"trigger_source" to objContext.stringTriggerSource,
			"trigger_source:name" to objContext.stringTriggerSourceName.ifBlank {
				objContext.stringContactName.ifBlank { objContext.stringTriggerSource }
			},
			"trigger_source_name" to objContext.stringTriggerSourceName.ifBlank {
				objContext.stringContactName.ifBlank { objContext.stringTriggerSource }
			},
			"trigger_match" to objContext.stringMatchedValue,
			// Live device snapshot
			"device_battery" to if (objContext.intBatteryPercent >= 0) "${objContext.intBatteryPercent}%" else "",
			"device_charging" to objContext.stringDeviceCharging,
			"device_wifi" to objContext.stringWifiSsid.ifBlank { "Disconnected" },
			"device_bt" to objContext.stringDeviceBluetooth.ifBlank { "None" },
			"device_location" to objContext.stringDeviceLocation.ifBlank { "Outside" },
			"device_app" to objContext.stringForegroundPackage,
			"device_app:name" to objContext.stringForegroundAppName.ifBlank { objContext.stringForegroundPackage },
			"device_app_name" to objContext.stringForegroundAppName.ifBlank { objContext.stringForegroundPackage },
			"device_dnd" to objContext.stringDeviceDnd,
			// Action chaining
			"action_upload_url" to objContext.stringLastUploadUrl,
			// Timestamps
			"date" to SimpleDateFormat("yyyy-MM-dd", Locale.US).format(dateEvent),
			"time" to SimpleDateFormat("HH:mm:ss", Locale.US).format(dateEvent),
			"datetime" to SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(dateEvent)
		)

		objContext.listRegexGroups.forEachIndexed { intIdx, stringGroup ->
			mapSystemTokens["trigger_match_${intIdx + 1}"] = stringGroup
		}

		// Collect user-defined custom tokens (system built-in keys take precedence)
		val mapRawCustom = linkedMapOf<String, String>()
		val mapAllCustom = objContext.mapCustomTokens + mapCustomTokens
		for ((stringCustomKey, stringCustomVal) in mapAllCustom) {
			if (stringCustomKey !in mapSystemTokens) {
				mapRawCustom[stringCustomKey] = stringCustomVal
			}
		}

		// Resolve nested {tokens} inside custom token values (cycle-safe, depth-bounded, without re-expanding system values)
		val mapResolvedCustomCache = mutableMapOf<String, String>()
		fun resolveTokenValue(stringKey: String, setVisited: MutableSet<String>, intDepth: Int): String? {
			mapSystemTokens[stringKey]?.let { return it }
			mapResolvedCustomCache[stringKey]?.let { return it }
			val stringRawVal = mapRawCustom[stringKey] ?: return null
			if (!stringRawVal.contains('{') || intDepth >= INT_MAX_TOKEN_NESTING_DEPTH) {
				return stringRawVal
			}
			if (!setVisited.add(stringKey)) {
				return "{$stringKey}"
			}
			val stringExpanded = regexTokenPlaceholder.replace(stringRawVal) { objMatch ->
				val stringNestedKey = objMatch.groupValues[1]
				resolveTokenValue(stringNestedKey, setVisited, intDepth + 1) ?: objMatch.value
			}
			setVisited.remove(stringKey)
			if (setVisited.isEmpty()) {
				mapResolvedCustomCache[stringKey] = stringExpanded
			}
			return stringExpanded
		}

		return regexTokenPlaceholder.replace(stringTemplate) { objMatch ->
			val stringKey = objMatch.groupValues[1]
			val stringRawVal = resolveTokenValue(stringKey, mutableSetOf(), 0)
			if (stringRawVal == null) {
				objMatch.value
			} else if (boolJsonEscapeValues) {
				escapeJsonValue(stringRawVal)
			} else {
				stringRawVal
			}
		}
	}

	private fun escapeJsonValue(stringRaw: String): String {
		return buildString(stringRaw.length) {
			for (charItem in stringRaw) {
				when (charItem) {
					'\\' -> append("\\\\")
					'"' -> append("\\\"")
					'\n' -> append("\\n")
					'\r' -> append("\\r")
					'\t' -> append("\\t")
					else -> append(charItem)
				}
			}
		}
	}


	// ---- Human-Readable Rule Summaries ----

	/**
	 * Formats a concise human-readable chip label for a [SetTrigger].
	 *
	 * @param objTrigger Trigger instance.
	 * @param listGeofences Available geofences to resolve names.
	 * @param listUserTokens Optional user tokens to resolve Geofence group, Battery, and Time token labels.
	 * @return Readable summary string.
	 */
	fun getTriggerSummary(
		objTrigger: SetTrigger,
		listGeofences: List<GeofenceArea> = emptyList(),
		listUserTokens: List<UserToken> = emptyList()
	): String {
		return when (objTrigger) {
			is SetTrigger.GeofenceTrigger -> {
				val stringGeo = if (objTrigger.stringGeofenceId.isBlank()) {
					"Any Location"
				} else {
					listGeofences.find { it.stringId == objTrigger.stringGeofenceId }?.stringName
						?: TokenKeyHelper.findTokenByReference(objTrigger.stringGeofenceId, listUserTokens)?.stringDisplayName
						?: "Geofence"
				}
				"Geofence: $stringGeo (${objTrigger.transitionMode.name})"
			}
			is SetTrigger.TimeScheduleTrigger -> {
				if (objTrigger.boolIsInterval) {
					"Every ${objTrigger.intIntervalMinutes}m"
				} else if (objTrigger.stringTimeToken.isNotBlank()) {
					val pairTime = TokenKeyHelper.resolveTimeToken(objTrigger.stringTimeToken, listUserTokens)
					val stringDetail = if (pairTime != null) {
						String.format(Locale.US, " (%02d:%02d)", pairTime.first, pairTime.second)
					} else if (listUserTokens.isNotEmpty()) {
						" (${TokenKeyHelper.UNDEFINED_PLACEHOLDER})"
					} else {
						""
					}
					"At ${objTrigger.stringTimeToken}$stringDetail"
				} else {
					String.format(Locale.US, "At %02d:%02d", objTrigger.intHour, objTrigger.intMinute)
				}
			}
			is SetTrigger.DeviceLockTrigger -> if (objTrigger.boolOnUnlocked) "Device Unlocked" else "Device Locked"
			is SetTrigger.ScreenStateTrigger -> if (objTrigger.boolOnScreenOn) "Screen On" else "Screen Off"
			is SetTrigger.WifiTrigger -> {
				val stringState = if (objTrigger.boolOnConnected) "Wi-Fi Connected" else "Wi-Fi Disconnected"
				if (objTrigger.ssidMatchMode == TextMatchMode.ANY || objTrigger.stringSsidFilter.isBlank()) stringState
				else "$stringState (${objTrigger.stringSsidFilter})"
			}
			is SetTrigger.MobileDataTrigger -> if (objTrigger.boolOnConnected) "Mobile Data Connected" else "Mobile Data Disconnected"
			is SetTrigger.BluetoothTrigger -> {
				val stringState = if (objTrigger.boolOnConnected) "BT Connected" else "BT Disconnected"
				if (objTrigger.deviceMatchMode == TextMatchMode.ANY || objTrigger.stringDeviceNameOrMac.isBlank()) stringState
				else "$stringState (${objTrigger.stringDeviceNameOrMac})"
			}
			is SetTrigger.MediaPlaybackTrigger -> {
				val stringState = if (objTrigger.boolOnPlaybackStarted) "Media Playing" else "Media Stopped"
				if (objTrigger.stringAppPackage.isBlank()) stringState else "$stringState (${objTrigger.stringAppPackage.substringAfterLast('.')})"
			}
			is SetTrigger.IncomingCallTrigger -> "Incoming Call (${objTrigger.contactFilterMode.name})"
			is SetTrigger.MissedCallTrigger -> "Missed Call (${objTrigger.contactFilterMode.name})"
			is SetTrigger.OngoingCallTrigger -> "Call: ${objTrigger.callDirection.name}"
			is SetTrigger.SmsReceivedTrigger -> {
				if (objTrigger.bodyMatchMode == TextMatchMode.OTP_PRESET) "SMS Received (OTP)"
				else "SMS Received (${objTrigger.contactFilterMode.name})"
			}
			is SetTrigger.BatteryStatusTrigger -> {
				val stringTarget = if (objTrigger.stringBatteryPercentToken.isNotBlank()) {
					val doubleVal = TokenKeyHelper.resolveNumberToken(objTrigger.stringBatteryPercentToken, listUserTokens)
					if (doubleVal != null) "${objTrigger.stringBatteryPercentToken} (${doubleVal.toInt()}%)"
					else if (listUserTokens.isNotEmpty()) "${objTrigger.stringBatteryPercentToken} (${TokenKeyHelper.UNDEFINED_PLACEHOLDER})"
					else objTrigger.stringBatteryPercentToken
				} else {
					"${objTrigger.intBatteryPercent}%"
				}
				"Battery ${objTrigger.thresholdOperator.name} $stringTarget"
			}
			is SetTrigger.ChargingStateTrigger -> if (objTrigger.boolOnChargingConnected) "Plugged In (${objTrigger.sourceFilter.name})" else "Unplugged"
			is SetTrigger.NotificationReceivedTrigger -> {
				val stringFilter = if (objTrigger.bodyMatchMode == TextMatchMode.OTP_PRESET) "OTP Code" else objTrigger.bodyMatchMode.name
				val intExclCount = objTrigger.stringExcludedPackages.split(',').count { it.isNotBlank() }
				val stringExclSuffix = if (intExclCount > 0) " [-$intExclCount app]" else ""
				if (objTrigger.stringPackageFilter.isBlank()) "Notification ($stringFilter)$stringExclSuffix"
				else "Notif: ${objTrigger.stringPackageFilter.substringAfterLast('.')} ($stringFilter)$stringExclSuffix"
			}
			is SetTrigger.NotificationDismissedTrigger -> "Notification Dismissed (${objTrigger.dismissReason.name})"
			is SetTrigger.DeviceBootedTrigger -> {
				if (objTrigger.intBootDelaySeconds > 0) "Device Booted (+${objTrigger.intBootDelaySeconds}s)"
				else "Device Booted"
			}
			is SetTrigger.AppPackageEventTrigger -> {
				val listEvents = buildList {
					if (objTrigger.boolOnInstalled) add("Installed")
					if (objTrigger.boolOnUpdated) add("Updated")
					if (objTrigger.boolOnRemoved) add("Removed")
				}.joinToString("/").ifBlank { "Any" }
				if (objTrigger.stringPackageFilter.isBlank() || objTrigger.packageMatchMode == TextMatchMode.ANY) {
					"App $listEvents"
				} else {
					"App $listEvents (${objTrigger.stringPackageFilter})"
				}
			}
			is SetTrigger.DndChangedTrigger -> {
				if (objTrigger.boolAnyChange) "DnD Changed (Any)"
				else "DnD Changed -> ${objTrigger.targetMode.name}"
			}
			is SetTrigger.BrightnessChangedTrigger -> {
				if (objTrigger.boolAnyChange) "Brightness Changed (Any)"
				else {
					val stringTarget = objTrigger.stringBrightnessPercentToken.ifBlank { "${objTrigger.intBrightnessPercent}%" }
					"Brightness ${objTrigger.thresholdOperator.name} $stringTarget"
				}
			}
			is SetTrigger.VolumeChangedTrigger -> {
				val stringCh = if (objTrigger.listChannels.isEmpty()) "Any"
				else objTrigger.listChannels.joinToString("/") { it.stringLabel }
				val stringMode = if (objTrigger.ringerModeFilter != RingerModeFilter.ANY) " • ${objTrigger.ringerModeFilter.stringLabel}" else ""
				if (objTrigger.boolAnyChange) {
					"Volume Changed ($stringCh)$stringMode"
				} else {
					val stringTarget = objTrigger.stringVolumePercentToken.ifBlank { "${objTrigger.intVolumePercent}%" }
					"Volume ($stringCh) ${objTrigger.thresholdOperator.name} $stringTarget$stringMode"
				}
			}
			is SetTrigger.ShareMenuTrigger -> {
				val stringLabel = objTrigger.stringShareLabel.ifBlank { "Share Menu" }
				"Share: \"$stringLabel\""
			}
		}
	}

	/**
	 * Formats a concise human-readable chip label for a [SetCondition].
	 *
	 * @param objCondition Condition instance.
	 * @param listGeofences Available geofences to resolve names.
	 * @param listUserTokens Optional user tokens to resolve Geofence group, Battery, and Time token labels.
	 * @return Readable summary string.
	 */
	fun getConditionSummary(
		objCondition: SetCondition,
		listGeofences: List<GeofenceArea> = emptyList(),
		listUserTokens: List<UserToken> = emptyList()
	): String {
		val stringPrefix = if (objCondition.boolInvert) "NOT " else ""
		val stringCore = when (objCondition) {
			is SetCondition.GeofenceCondition -> {
				val stringGeo = if (objCondition.stringGeofenceId.isBlank()) {
					"Any Location"
				} else {
					listGeofences.find { it.stringId == objCondition.stringGeofenceId }?.stringName
						?: TokenKeyHelper.findTokenByReference(objCondition.stringGeofenceId, listUserTokens)?.stringDisplayName
						?: "Geofence"
				}
				val stringDir = if (objCondition.boolInside) "Inside" else "Outside"
				"$stringDir $stringGeo"
			}
			is SetCondition.TimeCondition -> {
				if (objCondition.boolUseTimeWindow) {
					val stringStart = if (objCondition.stringStartTimeToken.isNotBlank()) {
						objCondition.stringStartTimeToken
					} else {
						String.format(Locale.US, "%02d:%02d", objCondition.intStartHour, objCondition.intStartMinute)
					}
					val stringEnd = if (objCondition.stringEndTimeToken.isNotBlank()) {
						objCondition.stringEndTimeToken
					} else {
						String.format(Locale.US, "%02d:%02d", objCondition.intEndHour, objCondition.intEndMinute)
					}
					"Time $stringStart–$stringEnd"
				} else {
					"Selected Days/Months"
				}
			}
			is SetCondition.DeviceUnlockedCondition -> if (objCondition.boolRequireUnlocked) "Device Unlocked" else "Device Locked"
			is SetCondition.ScreenStateCondition -> if (objCondition.boolRequireScreenOn) "Screen On" else "Screen Off"
			is SetCondition.WifiCondition -> {
				val stringBase = if (objCondition.boolRequireConnected) "Wi-Fi Connected" else "Wi-Fi Disconnected"
				if (objCondition.ssidMatchMode == TextMatchMode.ANY || objCondition.stringSsidFilter.isBlank()) stringBase
				else "$stringBase (${objCondition.stringSsidFilter})"
			}
			is SetCondition.MobileDataCondition -> if (objCondition.boolRequireConnected) "Mobile Data On" else "Mobile Data Off"
			is SetCondition.BluetoothCondition -> {
				val stringBase = if (objCondition.boolRequireConnected) "BT Connected" else "BT Disconnected"
				if (objCondition.deviceMatchMode == TextMatchMode.ANY || objCondition.stringDeviceNameOrMac.isBlank()) stringBase
				else "$stringBase (${objCondition.stringDeviceNameOrMac})"
			}
			is SetCondition.MediaPlayingCondition -> if (objCondition.boolRequirePlaying) "Media Playing" else "Media Not Playing"
			is SetCondition.OngoingCallCondition -> if (objCondition.boolRequireInCall) "Ongoing Call" else "No Active Call"
			is SetCondition.DndStatusCondition -> "DnD: ${objCondition.dndConditionMode.name}"
			is SetCondition.BatteryStatusCondition -> {
				val stringTarget = if (objCondition.stringBatteryPercentToken.isNotBlank()) {
					val doubleVal = TokenKeyHelper.resolveNumberToken(objCondition.stringBatteryPercentToken, listUserTokens)
					if (doubleVal != null) "${objCondition.stringBatteryPercentToken} (${doubleVal.toInt()}%)"
					else if (listUserTokens.isNotEmpty()) "${objCondition.stringBatteryPercentToken} (${TokenKeyHelper.UNDEFINED_PLACEHOLDER})"
					else objCondition.stringBatteryPercentToken
				} else {
					"${objCondition.intBatteryPercent}%"
				}
				"Battery ${objCondition.thresholdOperator.name} $stringTarget"
			}
			is SetCondition.ChargingCondition -> if (objCondition.boolRequireCharging) "Charging (${objCondition.sourceFilter.name})" else "Discharging"
			is SetCondition.AppRunningCondition -> "App Open: ${objCondition.stringPackageName.substringAfterLast('.').ifBlank { "Unset" }}"
			is SetCondition.VolumeStatusCondition -> {
				val listParts = mutableListOf<String>()
				if (objCondition.boolCheckVolumePercent) {
					val stringTarget = objCondition.stringVolumePercentToken.ifBlank { "${objCondition.intVolumePercent}%" }
					listParts.add("${objCondition.channel.stringLabel} ${objCondition.thresholdOperator.name} $stringTarget")
				}
				if (objCondition.ringerModeFilter != RingerModeFilter.ANY) {
					listParts.add("Mode: ${objCondition.ringerModeFilter.stringLabel}")
				}
				"Volume: ${listParts.joinToString(" • ").ifBlank { "Any" }}"
			}
		}
		return "$stringPrefix$stringCore"
	}

	/**
	 * Formats a concise human-readable chip label for a [SetAction].
	 *
	 * @param objAction Action instance.
	 * @return Readable summary string.
	 */
	fun getActionSummary(objAction: SetAction, listSoundProfiles: List<SoundProfile> = emptyList()): String {
		return when (objAction) {
			is SetAction.PlaySoundAction -> {
				val objSound = objAction.stringSoundProfileId.takeIf { it.isNotBlank() }?.let { stringId ->
					listSoundProfiles.find { it.stringId == stringId }
				}
				if (objSound != null) "Play Sound: ${objSound.stringName}"
				else "Play Sound (${objAction.audioStream.name})"
			}
			is SetAction.SendNotificationAction -> "Notify: ${objAction.stringTitleTemplate}"
			is SetAction.SetDndAction -> {
				if (objAction.targetMode == DndTargetMode.OFF_ALLOW_ALL && objAction.boolSetRingerLoudWhenOff) {
					"Set DnD: OFF (Loud)"
				} else {
					"Set DnD: ${objAction.targetMode.name}"
				}
			}
			is SetAction.SetBrightnessAction -> {
				if (objAction.boolAutoBrightness) "Brightness: Auto"
				else if (objAction.stringBrightnessPercentToken.isNotBlank()) "Brightness: ${objAction.stringBrightnessPercentToken}"
				else "Brightness: ${objAction.intBrightnessPercent}%"
			}
			is SetAction.SetVolumeAction -> {
				val listParts = mutableListOf<String>()
				if (objAction.boolChangeChannelVolume) {
					val stringTarget = objAction.stringVolumePercentToken.ifBlank { "${objAction.intVolumePercent}%" }
					listParts.add("${objAction.channel.stringLabel} -> $stringTarget")
				}
				if (objAction.ringerModeTarget != RingerModeFilter.ANY) {
					listParts.add(objAction.ringerModeTarget.stringLabel)
				}
				"Set Volume: ${listParts.joinToString(", ").ifBlank { "Unchanged" }}"
			}
			is SetAction.EndCallAction -> "End Phone Call"
			is SetAction.SendSmsAction -> {
				val stringDest = if (objAction.recipientMode == SmsRecipientMode.TRIGGER_CALLER_OR_SENDER) {
					"Caller/Sender"
				} else {
					objAction.stringCustomPhoneNumber.ifBlank { "Number" }
				}
				"Send SMS -> $stringDest"
			}
			is SetAction.SendWebhookAction -> if (objAction.boolIsDiscordFormat) {
				"Discord (${objAction.discordFormat.stringLabel})"
			} else {
				"HTTP Webhook (${objAction.stringHttpMethod})"
			}
			is SetAction.ShareXUploadAction -> when (objAction.resolveEffectiveUploadMode()) {
				com.antigravity.triggeredactions.model.ShareXUploadMode.AUTO_DETECT -> "ShareX Upload (Auto)"
				com.antigravity.triggeredactions.model.ShareXUploadMode.FILE -> "ShareX Upload File"
				com.antigravity.triggeredactions.model.ShareXUploadMode.TEXT -> "ShareX Upload Text"
			}
			is SetAction.StartAppAction -> "Start App: ${objAction.stringPackageName.substringAfterLast('.').ifBlank { "Unset" }}"
			is SetAction.StartAppShortcutAction -> "Shortcut: ${objAction.stringShortcutLabel.ifBlank { objAction.stringPackageName }}"
			is SetAction.StartAppActivityAction -> {
				if (objAction.systemPreset == SystemActivityPreset.NONE_CUSTOM_COMPONENT) {
					"Activity: ${objAction.stringActivityClassName.substringAfterLast('.')}"
				} else {
					"OS Activity: ${objAction.systemPreset.name}"
				}
			}
			is SetAction.WaitDelayAction -> {
				val stringDelay = objAction.stringDelaySecondsToken.ifBlank { "${objAction.intDelaySeconds}s" }
				if (objAction.boolWaitUntilCallEndsFirst) {
					"Wait Call End + $stringDelay"
				} else {
					"Wait $stringDelay"
				}
			}
			is SetAction.SetTokenAction -> {
				val stringKey = TokenKeyHelper.normalizeTokenKey(objAction.stringTokenKey)
				val stringTarget = if (stringKey.isNotBlank()) "{$stringKey}" else "(Unset)"
				"Set Token $stringTarget = ${objAction.stringValueTemplate.take(24).ifBlank { "(empty)" }}"
			}
			is SetAction.OpenUrlOrFileAction -> {
				"Open: ${objAction.stringTargetTemplate.take(28).ifBlank { "(Unset)" }}"
			}
		}
	}
}
