package com.antigravity.triggeredactions

import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredactions.data.prepareActionsConfigExport
import com.antigravity.triggeredactions.engine.ActionExecutor
import com.antigravity.triggeredactions.engine.TriggerDispatcher
import com.antigravity.triggeredactions.engine.ConditionEvaluator
import com.antigravity.triggeredactions.engine.ContextTemplateEngine
import com.antigravity.triggeredactions.model.ActionSet
import com.antigravity.triggeredactions.model.ActionsConfigData
import com.antigravity.triggeredactions.model.ShareXProfile
import com.antigravity.triggeredactions.model.BatteryThresholdOperator
import com.antigravity.triggeredactions.model.LiveDeviceState
import com.antigravity.triggeredactions.model.RingerModeFilter
import com.antigravity.triggeredactions.model.SetAction
import com.antigravity.triggeredactions.model.SetCondition
import com.antigravity.triggeredactions.model.SetTrigger
import com.antigravity.triggeredactions.model.ShareContentType
import com.antigravity.triggeredactions.model.TriggerEventContext
import com.antigravity.triggeredactions.model.VolumeChannel
import com.antigravity.triggeredactions.network.ShareXClient
import com.antigravity.triggeredactions.notification.ActionNotificationHelper
import com.antigravity.triggeredactions.scheduler.ActionAlarmScheduler
import com.antigravity.triggeredactions.share.ShareTargetManager
import com.antigravity.triggeredcore.model.CoreShareXData
import com.antigravity.triggeredcore.model.CoreWebhookData
import com.antigravity.triggeredcore.model.TokenType
import com.antigravity.triggeredcore.model.UserToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for nested text tokens, `{app_name}`/`{app_version}`, Battery & Time token evaluation,
 * deterministic Notification overwrite IDs, and portable Action Set JSON export/import.
 */
class NewFeaturesTest {

	@Test
	fun testNestedTextTokensAndAppMetadataAndSafety() {
		val objCtx = TriggerEventContext(
			stringAppName = "Triggered Device Actions",
			stringAppVersion = "v1.7.0",
			stringTriggerOption = "Home",
			stringTriggerText = "Untrusted SMS containing {device_name}"
		)
		val mapCustom = mapOf(
			"device_name" to "Pixel 9",
			"text_loud" to "Loud",
			"message_device_mode" to "{device_name} is in {text_loud} mode for {trigger_option}.",
			"cycle_a" to "{cycle_b}",
			"cycle_b" to "{cycle_a}",
			"quoted_msg" to "Say \"hi\" on {device_name}"
		)

		val stringRendered = ContextTemplateEngine.renderTemplate(
			stringTemplate = "[{app_name} {app_version}] {message_device_mode}",
			objContext = objCtx,
			mapCustomTokens = mapCustom
		)
		assertEquals("[Triggered Device Actions v1.7.0] Pixel 9 is in Loud mode for Home.", stringRendered)

		// Untrusted runtime trigger_text must NOT recursively expand custom tokens
		val stringInjectionSafe = ContextTemplateEngine.renderTemplate(
			stringTemplate = "SMS: {trigger_text}",
			objContext = objCtx,
			mapCustomTokens = mapCustom
		)
		assertEquals("SMS: Untrusted SMS containing {device_name}", stringInjectionSafe)

		// Cycle terminates cleanly
		val stringCycle = ContextTemplateEngine.renderTemplate(
			stringTemplate = "{cycle_a}",
			objContext = objCtx,
			mapCustomTokens = mapCustom
		)
		assertEquals("{cycle_a}", stringCycle)

		// JSON escaping happens exactly once on the resolved nested value
		val stringJson = ContextTemplateEngine.renderTemplate(
			stringTemplate = "{\"text\":\"{quoted_msg}\"}",
			objContext = objCtx,
			boolJsonEscapeValues = true,
			mapCustomTokens = mapCustom
		)
		assertEquals("{\"text\":\"Say \\\"hi\\\" on Pixel 9\"}", stringJson)
	}

	@Test
	fun testBatteryConditionWithNumberTokenAndUndefinedPerDeviceToken() {
		val objPhoneMax = UserToken(
			stringKey = "max_battery",
			stringDisplayName = "Max Battery",
			enumType = TokenType.NUMBER,
			boolPerDevice = true,
			boolIsUndefined = false,
			stringTextValue = "80"
		)
		val objUndefinedMax = UserToken(
			stringKey = "max_battery",
			stringDisplayName = "Max Battery",
			enumType = TokenType.NUMBER,
			boolPerDevice = true,
			boolIsUndefined = true,
			stringTextValue = ""
		)

		val objCond = SetCondition.BatteryStatusCondition(
			thresholdOperator = BatteryThresholdOperator.GREATER_THAN_OR_EQUAL,
			intBatteryPercent = 50,
			stringBatteryPercentToken = "{max_battery}"
		)
		val objState82 = LiveDeviceState(intBatteryPercent = 82)
		val objState75 = LiveDeviceState(intBatteryPercent = 75)

		assertTrue(
			ConditionEvaluator.evaluateSingleCondition(objCond, objState82, emptyList(), listUserTokens = listOf(objPhoneMax))
		)
		assertFalse(
			ConditionEvaluator.evaluateSingleCondition(objCond, objState75, emptyList(), listUserTokens = listOf(objPhoneMax))
		)
		// Undefined per-device token safely evaluates to false
		assertFalse(
			ConditionEvaluator.evaluateSingleCondition(objCond, objState82, emptyList(), listUserTokens = listOf(objUndefinedMax))
		)
	}

	@Test
	fun testTimeConditionAndAlarmSchedulerWithTimeToken() {
		val objStart = UserToken(
			stringKey = "time_day_start",
			stringDisplayName = "Day Start",
			enumType = TokenType.TIME,
			stringTextValue = "08:00"
		)
		val objEnd = UserToken(
			stringKey = "time_day_end",
			stringDisplayName = "Day End",
			enumType = TokenType.TIME,
			stringTextValue = "21:30"
		)
		val objUndefined = UserToken(
			stringKey = "time_day_start",
			stringDisplayName = "Day Start",
			enumType = TokenType.TIME,
			boolPerDevice = true,
			boolIsUndefined = true
		)

		val objCond = SetCondition.TimeCondition(
			boolUseTimeWindow = true,
			stringStartTimeToken = "{time_day_start}",
			stringEndTimeToken = "{time_day_end}"
		)
		val objStateNoon = LiveDeviceState(intHour = 12, intMinute = 0)
		val objStateEarly = LiveDeviceState(intHour = 7, intMinute = 30)

		assertTrue(
			ConditionEvaluator.evaluateSingleCondition(objCond, objStateNoon, emptyList(), listUserTokens = listOf(objStart, objEnd))
		)
		assertFalse(
			ConditionEvaluator.evaluateSingleCondition(objCond, objStateEarly, emptyList(), listUserTokens = listOf(objStart, objEnd))
		)
		assertFalse(
			ConditionEvaluator.evaluateSingleCondition(objCond, objStateNoon, emptyList(), listUserTokens = listOf(objUndefined, objEnd))
		)

		val objTrig = SetTrigger.TimeScheduleTrigger(boolIsInterval = false, stringTimeToken = "{time_day_start}")
		assertTrue(ActionAlarmScheduler.computeNextFireTimeMs(objTrig, 1_700_000_000_000L, listOf(objStart)) > 0L)
		assertEquals(-1L, ActionAlarmScheduler.computeNextFireTimeMs(objTrig, 1_700_000_000_000L, listOf(objUndefined)))
	}

	@Test
	fun testNotificationOverwriteIdDeterminism() {
		val intIdA = ActionNotificationHelper.resolveNotificationId("device_mode")
		val intIdB = ActionNotificationHelper.resolveNotificationId("device_mode")
		val intIdOther = ActionNotificationHelper.resolveNotificationId("battery_alert")

		assertEquals(intIdA, intIdB)
		assertTrue(intIdA >= 10_000)
		assertTrue(intIdA != intIdOther)
		assertTrue(intIdA != ActionNotificationHelper.NOTIFICATION_ID_MONITOR)
		assertTrue(intIdA != ActionNotificationHelper.NOTIFICATION_ID_EXECUTION)
	}

	@Test
	fun testActionSetJsonExportAndImportFormats() {
		val objOriginal = ActionSet(
			stringName = "Charge Limit Alert",
			stringDescription = "Uses {max_battery} and overwrites notification.",
			boolIsEnabled = false,
			listTriggers = listOf(
				SetTrigger.BatteryStatusTrigger(
					thresholdOperator = BatteryThresholdOperator.RISES_AT_OR_ABOVE,
					intBatteryPercent = 80,
					stringBatteryPercentToken = "{max_battery}"
				)
			),
			listActions = listOf(
				SetAction.SendNotificationAction(
					stringTitleTemplate = "{app_name} {app_version}",
					stringMessageTemplate = "Reached {device_battery}",
					stringNotificationIdKey = "charge_limit"
				)
			)
		)

		val stringExported = ActionsRepository.exportActionSetToJson(objOriginal)
		val objEnvelope = ActionsRepository.parseActionSetsShareJson(stringExported)
		assertNotNull(objEnvelope)
		assertEquals(1, objEnvelope!!.listActionSets.size)
		assertEquals("Charge Limit Alert", objEnvelope.listActionSets[0].stringName)

		// Also accepts markdown-fenced JSON from AI responses
		val objFromFenced = ActionsRepository.parseActionSetsShareJson("```json\n$stringExported\n```")
		assertNotNull(objFromFenced)
		assertEquals(1, objFromFenced!!.listActionSets.size)

		// Also accepts a single bare ActionSet object
		val stringBare = """{"stringName":"Bare AI Set","boolIsEnabled":false,"listTriggers":[],"listConditions":[],"listActions":[]}"""
		val objBare = ActionsRepository.parseActionSetsShareJson(stringBare)
		assertNotNull(objBare)
		assertEquals("Bare AI Set", objBare!!.listActionSets[0].stringName)
	}

	@Test
	fun testVolumeStatusConditionWithTokenAndRingerMode() {
		val objVolTok = UserToken(
			stringKey = "night_media_vol",
			stringDisplayName = "Night Media Vol",
			enumType = TokenType.NUMBER,
			stringTextValue = "25"
		)
		val objUndefinedTok = UserToken(
			stringKey = "night_media_vol",
			stringDisplayName = "Night Media Vol",
			enumType = TokenType.NUMBER,
			boolPerDevice = true,
			boolIsUndefined = true
		)
		val objCond = SetCondition.VolumeStatusCondition(
			channel = VolumeChannel.MEDIA,
			boolCheckVolumePercent = true,
			thresholdOperator = BatteryThresholdOperator.LESS_THAN_OR_EQUAL,
			stringVolumePercentToken = "{night_media_vol}",
			ringerModeFilter = RingerModeFilter.VIBRATE
		)
		val objStateMatch = LiveDeviceState(
			intRingerMode = 1, // RINGER_MODE_VIBRATE
			mapChannelVolumes = mapOf(VolumeChannel.MEDIA to 20)
		)
		val objStateWrongMode = LiveDeviceState(
			intRingerMode = 2, // RINGER_MODE_NORMAL
			mapChannelVolumes = mapOf(VolumeChannel.MEDIA to 20)
		)

		assertTrue(
			ConditionEvaluator.evaluateSingleCondition(objCond, objStateMatch, emptyList(), listUserTokens = listOf(objVolTok))
		)
		assertFalse(
			ConditionEvaluator.evaluateSingleCondition(objCond, objStateWrongMode, emptyList(), listUserTokens = listOf(objVolTok))
		)
		assertFalse(
			ConditionEvaluator.evaluateSingleCondition(objCond, objStateMatch, emptyList(), listUserTokens = listOf(objUndefinedTok))
		)
	}

	@Test
	fun testShareMenuContentTypeMatching() {
		assertTrue(ShareTargetManager.matchesShareContentType("image/png", "photo.png", listOf(ShareContentType.IMAGE)))
		assertFalse(ShareTargetManager.matchesShareContentType("video/mp4", "clip.mp4", listOf(ShareContentType.IMAGE)))
		assertTrue(ShareTargetManager.matchesShareContentType("audio/mpeg", "song.mp3", listOf(ShareContentType.AUDIO)))
		assertTrue(ShareTargetManager.matchesShareContentType("application/zip", "backup.zip", listOf(ShareContentType.ARCHIVE)))
		assertTrue(ShareTargetManager.matchesShareContentType("application/octet-stream", "bundle.7z", listOf(ShareContentType.ARCHIVE)))
		assertTrue(ShareTargetManager.matchesShareContentType("text/plain", "", listOf(ShareContentType.TEXT)))
		assertTrue(ShareTargetManager.matchesShareContentType("application/pdf", "doc.pdf", listOf(ShareContentType.DOCUMENT)))
		assertTrue(ShareTargetManager.matchesShareContentType("video/mp4", "clip.mp4", listOf(ShareContentType.ANY)))
	}

	@Test
	fun testShareXResponseTemplatePreservesPlainTextAndLegacyBareJsonPath() {
		val stringPlainUrl = "https://acf.me.uk/Projects/Shared/?view=abc123"
		assertEquals(stringPlainUrl, ShareXClient.resolveResponseTemplate("{response}", stringPlainUrl))
		// Legacy bare "url" falls back to raw response for plain-text endpoints like WebServer/Shared
		assertEquals(stringPlainUrl, ShareXClient.resolveResponseTemplate("url", stringPlainUrl))
		// Legacy bare "url" still extracts JSON field when server returns JSON
		assertEquals(stringPlainUrl, ShareXClient.resolveResponseTemplate("url", """{"url":"$stringPlainUrl"}"""))
		assertEquals(stringPlainUrl, ShareXClient.resolveResponseTemplate("{json:data.link}", """{"data":{"link":"$stringPlainUrl"}}"""))
	}

	@Test
	fun testTriggerSourceAndDeviceAppNameTokensAndWritableTokenDefaults() {
		val objCtx = TriggerEventContext(
			stringTriggerSource = "com.google.android.apps.messaging",
			stringTriggerSourceName = "Messages",
			stringForegroundPackage = "com.android.chrome",
			stringForegroundAppName = "Chrome"
		)
		val stringRendered = ContextTemplateEngine.renderTemplate(
			"From {trigger_source:name} ({trigger_source_name}) while using {device_app:name} ({device_app_name})",
			objCtx
		)
		assertEquals("From Messages (Messages) while using Chrome (Chrome)", stringRendered)

		// Fallback to contact name or raw source when trigger_source is not an installed app
		val objCallCtx = TriggerEventContext(
			stringTriggerSource = "+447700900123",
			stringContactName = "Alice"
		)
		assertEquals("Alice", ContextTemplateEngine.renderTemplate("{trigger_source:name}", objCallCtx))

		// Legacy UserToken JSON without boolIsWritable defaults to false (not writable)
		val objLegacyToken = ActionsRepository.jsonSerializer.decodeFromString<UserToken>(
			"""{"stringKey":"mode","stringDisplayName":"Mode","enumType":"TEXT","stringTextValue":"Loud"}"""
		)
		assertFalse(objLegacyToken.boolIsWritable)

		// SetTokenAction round-trip serialization
		val objSetAction = SetAction.SetTokenAction(
			stringTokenKey = "last_app",
			stringValueTemplate = "{trigger_source:name}"
		)
		val stringJson = ActionsRepository.jsonSerializer.encodeToString(SetAction.serializer(), objSetAction)
		val objDecoded = ActionsRepository.jsonSerializer.decodeFromString(SetAction.serializer(), stringJson) as SetAction.SetTokenAction
		assertEquals("last_app", objDecoded.stringTokenKey)
		assertEquals("{trigger_source:name}", objDecoded.stringValueTemplate)
	}

	@Test
	fun testPlaySoundRespectDndAndSilentDefaultsAndSuppression() {
		// Omitting boolRespectDndAndSilent in legacy JSON defaults to true
		val objLegacySound = ActionsRepository.jsonSerializer.decodeFromString(
			SetAction.serializer(),
			"""{"type":"play_sound","boolVibrate":true}"""
		) as SetAction.PlaySoundAction
		assertTrue(objLegacySound.boolRespectDndAndSilent)

		// DND active suppresses when enabled, allows when disabled
		assertEquals(
			"Do Not Disturb active",
			com.antigravity.triggeredactions.engine.ActionExecutor.evaluateSoundSuppressionReason(
				intDndFilter = android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY,
				intRingerMode = android.media.AudioManager.RINGER_MODE_NORMAL,
				boolRespectDndAndSilent = true
			)
		)
		assertEquals(
			null,
			com.antigravity.triggeredactions.engine.ActionExecutor.evaluateSoundSuppressionReason(
				intDndFilter = android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY,
				intRingerMode = android.media.AudioManager.RINGER_MODE_NORMAL,
				boolRespectDndAndSilent = false
			)
		)

		// Silent & Vibrate ringer modes suppress when enabled
		assertEquals(
			"Silent mode active",
			com.antigravity.triggeredactions.engine.ActionExecutor.evaluateSoundSuppressionReason(
				intDndFilter = android.app.NotificationManager.INTERRUPTION_FILTER_ALL,
				intRingerMode = android.media.AudioManager.RINGER_MODE_SILENT,
				boolRespectDndAndSilent = true
			)
		)
		assertEquals(
			"Vibrate-only mode active",
			com.antigravity.triggeredactions.engine.ActionExecutor.evaluateSoundSuppressionReason(
				intDndFilter = android.app.NotificationManager.INTERRUPTION_FILTER_ALL,
				intRingerMode = android.media.AudioManager.RINGER_MODE_VIBRATE,
				boolRespectDndAndSilent = true
			)
		)
		// Normal loud mode with DND off plays normally
		assertEquals(
			null,
			com.antigravity.triggeredactions.engine.ActionExecutor.evaluateSoundSuppressionReason(
				intDndFilter = android.app.NotificationManager.INTERRUPTION_FILTER_ALL,
				intRingerMode = android.media.AudioManager.RINGER_MODE_NORMAL,
				boolRespectDndAndSilent = true
			)
		)
	}

	@Test
	fun testNotificationProgressBarDefaultAndPreserveSetEnabledOnImport() {
		// Legacy NotificationReceivedTrigger JSON without boolIgnoreProgressBar defaults to true
		val objTrig = ActionsRepository.jsonSerializer.decodeFromString(
			SetTrigger.serializer(),
			"""{"type":"notification_received"}"""
		) as SetTrigger.NotificationReceivedTrigger
		assertTrue(objTrig.boolIgnoreOngoing)
		assertTrue(objTrig.boolIgnoreProgressBar)

		// Preserving local enabled/disabled state while overwriting set definition on import
		val listLocal = listOf(
			ActionSet(stringId = "s1", stringName = "Set One", stringDescription = "Old", boolIsEnabled = false),
			ActionSet(stringId = "s2", stringName = "Set Two", stringDescription = "Old", boolIsEnabled = true)
		)
		val listImported = listOf(
			ActionSet(stringId = "s1", stringName = "Set One", stringDescription = "Updated!", boolIsEnabled = true),
			ActionSet(stringId = "s2", stringName = "Set Two", stringDescription = "Updated!", boolIsEnabled = false),
			ActionSet(stringId = "s3", stringName = "Brand New", stringDescription = "New", boolIsEnabled = true)
		)
		val listMerged = ActionsRepository.preserveLocalActionSetEnabledStates(listImported, listLocal)
		assertEquals(3, listMerged.size)
		assertEquals("Updated!", listMerged[0].stringDescription)
		assertFalse(listMerged[0].boolIsEnabled) // Preserved local false
		assertTrue(listMerged[1].boolIsEnabled)  // Preserved local true
		assertTrue(listMerged[2].boolIsEnabled)  // Brand-new set keeps imported true
	}

	@Test
	fun testOtpExtractsUppercaseAlphanumericCodeAndDiscordFormatsAndOpenUrlAction() {
		// User-reported real-world security code message with 5-char uppercase alphanumeric code "TYV0F"
		val stringMsg = "Don't share this code with anyone. Fraudsters can use it to access your account and place orders. Your security code is TYV0F. It's valid for 20 minutes."
		val objOtpOutcome = ContextTemplateEngine.extractOtpFromText(stringMsg)
		assertTrue(objOtpOutcome.boolMatched)
		assertEquals("TYV0F", objOtpOutcome.stringPrimaryMatch)

		// Ensure plain uppercase words without digits still do NOT match
		val objNoCode = ContextTemplateEngine.extractOtpFromText("Your security code is FRAUD. Do not share.")
		assertFalse(objNoCode.boolMatched)

		// Discord Markdown & Standard/Legacy formats output plain content (so <@user> pings work)
		val stringMdJson = com.antigravity.triggeredactions.network.WebhookClient.buildDiscordJsonPayload(
			stringContent = "Code: 123456 <@123>",
			stringEmbedTitle = "OTP Alert",
			discordFormat = com.antigravity.triggeredactions.model.DiscordMessageFormat.MARKDOWN
		)
		assertTrue(stringMdJson.contains("\"content\":\"## OTP Alert\\nCode: 123456 <@123>\""))
		assertFalse(stringMdJson.contains("\"embeds\""))

		val stringLegacyJson = com.antigravity.triggeredactions.network.WebhookClient.buildDiscordJsonPayload(
			stringContent = "Code: 123456 <@123>",
			stringEmbedTitle = "OTP Alert",
			discordFormat = com.antigravity.triggeredactions.model.DiscordMessageFormat.STANDARD_LEGACY
		)
		assertTrue(stringLegacyJson.contains("\"content\":\"> **OTP Alert**\\nCode: 123456 <@123>\""))
		assertFalse(stringLegacyJson.contains("\"embeds\""))

		// OpenUrlOrFileAction round-trip serialization
		val objOpen = SetAction.OpenUrlOrFileAction(stringTargetTemplate = "{action_upload_url}", boolShowChooser = true)
		val stringOpenJson = ActionsRepository.jsonSerializer.encodeToString(SetAction.serializer(), objOpen)
		val objDecodedOpen = ActionsRepository.jsonSerializer.decodeFromString(SetAction.serializer(), stringOpenJson) as SetAction.OpenUrlOrFileAction
		assertEquals("{action_upload_url}", objDecodedOpen.stringTargetTemplate)
		assertTrue(objDecodedOpen.boolShowChooser)
	}

	@Test
	fun testDiscordFooterThumbnailAndWildcardExclusions() {
		// 1. Embed mode with blank footer uses YYYY-MM-DD HH:MM:SS (no ISO "timestamp") and supports top-right thumbnail
		val stringEmbedDefault = com.antigravity.triggeredactions.network.WebhookClient.buildDiscordJsonPayload(
			stringContent = "Hello",
			stringEmbedTitle = "Alert",
			discordFormat = com.antigravity.triggeredactions.model.DiscordMessageFormat.EMBED,
			stringFooterText = "",
			stringThumbnailUrl = "https://example.com/icon.png"
		)
		assertTrue(stringEmbedDefault.contains("\"footer\":{\"text\":\""))
		assertTrue(Regex("\"footer\":\\{\"text\":\"\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\"\\}").containsMatchIn(stringEmbedDefault))
		assertFalse(stringEmbedDefault.contains("\"timestamp\""))
		assertTrue(stringEmbedDefault.contains("\"thumbnail\":{\"url\":\"https://example.com/icon.png\"}"))

		// 2. Embed mode with custom footer uses custom text
		val stringEmbedCustom = com.antigravity.triggeredactions.network.WebhookClient.buildDiscordJsonPayload(
			stringContent = "Hello",
			stringEmbedTitle = "Alert",
			discordFormat = com.antigravity.triggeredactions.model.DiscordMessageFormat.EMBED,
			stringFooterText = "acf-titan"
		)
		assertTrue(stringEmbedCustom.contains("\"footer\":{\"text\":\"acf-titan\"}"))

		// 3. Markdown & Standard/Legacy append italicized footer only when provided (not auto-timestamped)
		val stringMdFooter = com.antigravity.triggeredactions.network.WebhookClient.buildDiscordJsonPayload(
			stringContent = "Body",
			stringEmbedTitle = "Title",
			discordFormat = com.antigravity.triggeredactions.model.DiscordMessageFormat.MARKDOWN,
			stringFooterText = "My Footer"
		)
		assertTrue(stringMdFooter.contains("\"content\":\"## Title\\nBody\\n\\n*My Footer*\""))

		val stringLegacyFooter = com.antigravity.triggeredactions.network.WebhookClient.buildDiscordJsonPayload(
			stringContent = "Body",
			stringEmbedTitle = "Title",
			discordFormat = com.antigravity.triggeredactions.model.DiscordMessageFormat.STANDARD_LEGACY,
			stringFooterText = "My Footer"
		)
		assertTrue(stringLegacyFooter.contains("\"content\":\"> **Title**\\nBody\\n\\n*My Footer*\""))

		// 4. Wildcard title & message exclusions (user's exact PayPal deal/order example)
		val stringNotifTitle = "Here's a deal you can't miss!"
		val stringNotifBody = "Get 25% off your order when you pay by PayPal."
		assertTrue(ContextTemplateEngine.matchesAnyWildcardExclusion(stringNotifTitle, "*deal*, *gift*", boolCaseSensitive = false))
		assertTrue(ContextTemplateEngine.matchesAnyWildcardExclusion(stringNotifBody, "*order*", boolCaseSensitive = false))
		assertFalse(ContextTemplateEngine.matchesAnyWildcardExclusion(stringNotifTitle, "*DEAL*", boolCaseSensitive = true))
		assertTrue(ContextTemplateEngine.matchesAnyWildcardExclusion(stringNotifTitle, "*DEAL*", boolCaseSensitive = false))
		assertFalse(ContextTemplateEngine.matchesAnyWildcardExclusion("Security code 123456", "*deal*, *gift*", boolCaseSensitive = false))
	}

	/** Verifies fail-closed selection for external rule requests. */
	@Test
	fun requireExternalRuleOptInAndActiveEngine() {
		val objRule = ActionSet(stringId = "eligible", stringName = "Allowed", boolAllowExternalInvocation = true)
		val listRules = listOf(objRule,
			objRule.copy(stringId = "disabled", stringName = "Disabled", boolIsEnabled = false),
			objRule.copy(stringId = "private", stringName = "Private", boolAllowExternalInvocation = false))
		assertEquals(objRule, TriggerDispatcher.findExternallyInvocableSet(true, listRules, "eligible", ""))
		assertNull(TriggerDispatcher.findExternallyInvocableSet(false, listRules, "eligible", ""))
		assertNull(TriggerDispatcher.findExternallyInvocableSet(true, listRules, "disabled", ""))
		assertNull(TriggerDispatcher.findExternallyInvocableSet(true, listRules, "private", "Allowed"))
		assertNull(TriggerDispatcher.findExternallyInvocableSet(true, listRules + objRule.copy(stringId = "duplicate"), "", "allowed"))
	}

	/** Checks credential removal in inline actions, tokens, and both typed profile collections. */
	@Test
	fun redactCredentialsAcrossConfigExport() {
		val stringSecret = "example-credential-do-not-export"
		val stringUrl = "https://example.invalid/?key=$stringSecret"
		val objAction = SetAction.SendWebhookAction(
			stringCustomUrl = stringUrl, mapCustomHeaders = mapOf("Authorization" to "Bearer {credential_alias}"),
			stringBodyOrMessageTemplate = stringSecret
		)
		val objConfig = ActionsConfigData(
			listActionSets = listOf(ActionSet(stringName = "Backup", boolAllowExternalInvocation = true, listActions = listOf(objAction))),
			listShareXProfiles = listOf(ShareXProfile(stringName = "Uploader", stringRequestUrl = stringUrl,
				mapParameters = mapOf("key" to stringSecret), mapArguments = mapOf("token" to stringSecret))),
			listUserTokens = listOf(
				UserToken(stringKey = "uploader", stringDisplayName = "Uploader", enumType = TokenType.SHAREX,
					objShareX = CoreShareXData(stringRequestUrl = stringUrl, mapHeaders = mapOf("key" to stringSecret))),
				UserToken(stringKey = "webhook", stringDisplayName = "Webhook", enumType = TokenType.WEBHOOK,
					objWebhook = CoreWebhookData(stringUrl = stringUrl)),
				UserToken(stringKey = "credential_alias", stringDisplayName = "Credential alias", stringTextValue = "{api_key}"),
				UserToken(stringKey = "api_key", stringDisplayName = "API key", stringTextValue = stringSecret),
				UserToken(stringKey = "name", stringDisplayName = "Name", stringTextValue = "Portable ordinary text")
			)
		)
		val objRedacted = prepareActionsConfigExport(objConfig, false)
		assertFalse(ActionsRepository.jsonSerializer.encodeToString(ActionsConfigData.serializer(), objRedacted).contains(stringSecret))
		assertTrue(objRedacted.listUserTokens.first { it.stringKey == "api_key" }.boolIsUndefined)
		assertEquals("Portable ordinary text", objRedacted.listUserTokens.last().stringTextValue)
		assertFalse(objRedacted.listActionSets.single().boolAllowExternalInvocation)
		assertEquals(objConfig.listUserTokens, prepareActionsConfigExport(objConfig, true).listUserTokens)
	}

	/** Checks that waits use the token and interval identity ignores unused clock fields. */
	@Test
	fun resolveEffectiveWaitAndIntervalSchedule() {
		val objWait = SetAction.WaitDelayAction(intDelaySeconds = 60, stringDelaySecondsToken = "{delay}")
		val objToken = UserToken(stringKey = "delay", stringDisplayName = "Delay", enumType = TokenType.NUMBER, stringTextValue = "2")
		assertEquals(2, ActionExecutor.resolveWaitSeconds(objWait, listOf(objToken)))
		assertEquals(600, ActionExecutor.resolveWaitSeconds(objWait, listOf(objToken.copy(stringTextValue = "600"))))
		assertNull(ActionExecutor.resolveWaitSeconds(objWait, listOf(objToken.copy(boolIsUndefined = true))))
		val objTrigger = SetTrigger.TimeScheduleTrigger(stringId = "interval", boolIsInterval = true, intIntervalMinutes = 15)
		assertEquals(
			ActionAlarmScheduler.resolveEffectiveSchedule(objTrigger, emptyList()),
			ActionAlarmScheduler.resolveEffectiveSchedule(objTrigger.copy(intHour = 22, stringTimeToken = "{other}"), emptyList())
		)
	}
}
