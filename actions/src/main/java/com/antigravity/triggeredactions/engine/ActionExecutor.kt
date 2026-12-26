package com.antigravity.triggeredactions.engine

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredactions.model.AudioStreamTarget
import com.antigravity.triggeredactions.model.DndTargetMode
import com.antigravity.triggeredactions.model.RingerModeFilter
import com.antigravity.triggeredactions.model.SetAction
import com.antigravity.triggeredactions.model.ShareXUploadMode
import com.antigravity.triggeredactions.model.SmsRecipientMode
import com.antigravity.triggeredactions.model.SoundProfile
import com.antigravity.triggeredactions.model.SoundSourceMode
import com.antigravity.triggeredactions.model.SystemActivityPreset
import com.antigravity.triggeredactions.model.TriggerEventContext
import com.antigravity.triggeredactions.model.VolumeChannel
import com.antigravity.triggeredactions.network.ShareXClient
import com.antigravity.triggeredactions.network.WebhookClient
import com.antigravity.triggeredactions.notification.ActionNotificationHelper
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.UserToken
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay

/**
 * Result of executing an individual [SetAction] within an [com.antigravity.triggeredactions.model.ActionSet].
 */
data class ActionStepOutcome(
	val boolSuccess: Boolean,
	val stringStepSummary: String,
	val objUpdatedContext: TriggerEventContext
)

/**
 * Executes individual [SetAction] steps (Sound, Notification, DnD, End Call, SMS, Webhook, ShareX Upload,
 * Start App / Shortcut / Activity, and Wait / Wait-For-Call-End).
 */
object ActionExecutor {

	private const val TAG = "ActionExecutor"
	private val mapRecentSmsDispatches = ConcurrentHashMap<String, Long>()
	private val objMainHandler = Handler(Looper.getMainLooper())

	/**
	 * Executes a single [SetAction] and returns its [ActionStepOutcome] along with any updated context tokens
	 * (such as `{last_upload_url}` from ShareX uploads).
	 *
	 * @param objContext Android context.
	 * @param objAction Action step to run.
	 * @param objEventContext Current event context variables.
	 * @param stringSetId Parent Action Set ID.
	 * @param stringSetName Parent Action Set Name.
	 * @return [ActionStepOutcome] with step status and log line.
	 */
	suspend fun executeSingleAction(
		objContext: Context,
		objAction: SetAction,
		objEventContext: TriggerEventContext,
		stringSetId: String,
		stringSetName: String,
		stringSetDescription: String = ""
	): ActionStepOutcome {
		val stringAppLabel = objEventContext.stringAppName.ifBlank {
			runCatching {
				objContext.applicationInfo.loadLabel(objContext.packageManager).toString()
			}.getOrDefault("Triggered Device Actions")
		}
		val stringAppVer = objEventContext.stringAppVersion.ifBlank {
			runCatching {
				val stringRawVer = objContext.packageManager.getPackageInfo(objContext.packageName, 0).versionName.orEmpty()
				if (stringRawVer.isBlank()) "" else if (stringRawVer.startsWith("v", ignoreCase = true)) stringRawVer else "v$stringRawVer"
			}.getOrDefault("")
		}
		val mapResolvedCustom = if (objEventContext.mapCustomTokens.isEmpty()) {
			TokenKeyHelper.resolveTokenMap(ActionsRepository.getInstance(objContext).flowUserTokens.value)
		} else {
			objEventContext.mapCustomTokens
		}
		val stringResolvedSourceName = objEventContext.stringTriggerSourceName.ifBlank {
			resolveInstalledAppName(objContext, objEventContext.stringTriggerSource)
		}
		val stringResolvedForegroundAppName = objEventContext.stringForegroundAppName.ifBlank {
			resolveInstalledAppName(objContext, objEventContext.stringForegroundPackage)
		}
		val objEnrichedContext = objEventContext.copy(
			stringTriggerSourceName = stringResolvedSourceName,
			stringForegroundAppName = stringResolvedForegroundAppName,
			stringAppName = stringAppLabel,
			stringAppVersion = stringAppVer,
			mapCustomTokens = mapResolvedCustom
		)
		return try {
			when (objAction) {
				is SetAction.PlaySoundAction -> executePlaySound(objContext, objAction, objEnrichedContext)
				is SetAction.SendNotificationAction -> executeSendNotification(objContext, objAction, objEnrichedContext, stringSetName, stringSetDescription)
				is SetAction.SetDndAction -> executeSetDnd(objContext, objAction, objEnrichedContext)
				is SetAction.SetBrightnessAction -> executeSetBrightness(objContext, objAction, objEnrichedContext)
				is SetAction.SetVolumeAction -> executeSetVolume(objContext, objAction, objEnrichedContext)
				is SetAction.EndCallAction -> executeEndCall(objContext, objAction, objEnrichedContext)
				is SetAction.SendSmsAction -> executeSendSms(objContext, objAction, objEnrichedContext, stringSetId, stringSetName, stringSetDescription)
				is SetAction.SendWebhookAction -> executeSendWebhook(objContext, objAction, objEnrichedContext, stringSetName, stringSetDescription)
				is SetAction.ShareXUploadAction -> executeShareXUpload(objContext, objAction, objEnrichedContext, stringSetName, stringSetDescription)
				is SetAction.StartAppAction -> executeStartApp(objContext, objAction, objEnrichedContext)
				is SetAction.StartAppShortcutAction -> executeStartShortcut(objContext, objAction, objEnrichedContext)
				is SetAction.StartAppActivityAction -> executeStartActivity(objContext, objAction, objEnrichedContext, stringSetName, stringSetDescription)
				is SetAction.WaitDelayAction -> executeInlineWait(objContext, objAction, objEnrichedContext)
				is SetAction.SetTokenAction -> executeSetToken(objContext, objAction, objEnrichedContext, stringSetName, stringSetDescription)
				is SetAction.OpenUrlOrFileAction -> executeOpenUrlOrFile(objContext, objAction, objEnrichedContext, stringSetName, stringSetDescription)
			}
		} catch (objException: Exception) {
			Log.e(
				TAG,
				"[ActionExecutor] Error running action ${objAction::class.simpleName} in $stringSetName - ${objException.javaClass.simpleName}: ${objException.message}"
			)
			ActionStepOutcome(
				boolSuccess = false,
				stringStepSummary = "Error (${objAction::class.simpleName}): ${objException.message}",
				objUpdatedContext = objEventContext
			)
		}
	}


	// ---- Individual Action Implementations ----

	/**
	 * Validates whether a [SoundProfile] resolves to a playable file or system ringtone URI on this device.
	 * Device-specific `content://media/...` ringtone URIs imported from another phone return `false`.
	 *
	 * @param objContext Android context.
	 * @param objProfile Sound profile to verify.
	 * @return True if the sound is accessible and playable on this device.
	 */
	fun isSoundProfileValidOnDevice(objContext: Context, objProfile: SoundProfile): Boolean {
		return when (objProfile.sourceMode) {
			SoundSourceMode.FILE_PATH -> {
				val stringPath = objProfile.stringCustomFilePath.trim()
				if (stringPath.isEmpty()) return false
				if (stringPath.startsWith("content://", ignoreCase = true)) {
					runCatching {
						objContext.contentResolver.openAssetFileDescriptor(Uri.parse(stringPath), "r")?.use { true } ?: false
					}.getOrDefault(false)
				} else {
					val fileTarget = File(stringPath)
					fileTarget.exists() && fileTarget.isFile && fileTarget.canRead()
				}
			}

			SoundSourceMode.SYSTEM_RINGTONE -> {
				val stringUri = objProfile.stringRingtoneUri.trim()
				if (stringUri.isEmpty()) return true // Device default for stream is always valid
				if (stringUri.startsWith("content://settings/system/", ignoreCase = true)) return true
				runCatching {
					objContext.contentResolver.openAssetFileDescriptor(Uri.parse(stringUri), "r")?.use { true } ?: false
				}.getOrDefault(false)
			}
		}
	}

	private fun resolveDefaultUriForStream(audioStream: AudioStreamTarget): Uri? {
		return when (audioStream) {
			AudioStreamTarget.ALARM -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
				?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
			AudioStreamTarget.RING -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
				?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
			else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
		}
	}

	/**
	 * Determines whether audible sound playback should be suppressed based on current Do Not Disturb
	 * interruption filter and ringer mode when [boolRespectDndAndSilent] is enabled.
	 *
	 * @param intDndFilter Current [NotificationManager.getCurrentInterruptionFilter] value.
	 * @param intRingerMode Current [AudioManager.getRingerMode] value.
	 * @param boolRespectDndAndSilent Whether the action respects DnD / Silent / Vibrate-only mode.
	 * @return Human-readable suppression reason, or `null` if audible playback is allowed.
	 */
	fun evaluateSoundSuppressionReason(
		intDndFilter: Int,
		intRingerMode: Int,
		boolRespectDndAndSilent: Boolean
	): String? {
		if (!boolRespectDndAndSilent) return null
		if (intDndFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY ||
			intDndFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS ||
			intDndFilter == NotificationManager.INTERRUPTION_FILTER_NONE
		) {
			return "Do Not Disturb active"
		}
		return when (intRingerMode) {
			AudioManager.RINGER_MODE_SILENT -> "Silent mode active"
			AudioManager.RINGER_MODE_VIBRATE -> "Vibrate-only mode active"
			else -> null
		}
	}

	private suspend fun executePlaySound(
		objContext: Context,
		objAction: SetAction.PlaySoundAction,
		objEventContext: TriggerEventContext
	): ActionStepOutcome {
		val objAudioMgr = objContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
		val objNotifMgr = objContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
		val intDndFilter = runCatching { objNotifMgr?.currentInterruptionFilter }
			.getOrNull() ?: NotificationManager.INTERRUPTION_FILTER_ALL
		val intRingerMode = runCatching { objAudioMgr?.ringerMode }
			.getOrNull() ?: AudioManager.RINGER_MODE_NORMAL

		val stringSuppressionReason = evaluateSoundSuppressionReason(
			intDndFilter = intDndFilter,
			intRingerMode = intRingerMode,
			boolRespectDndAndSilent = objAction.boolRespectDndAndSilent
		)
		if (stringSuppressionReason != null) {
			if (intRingerMode == AudioManager.RINGER_MODE_VIBRATE &&
				intDndFilter == NotificationManager.INTERRUPTION_FILTER_ALL &&
				objAction.boolVibrate
			) {
				triggerVibration(objContext)
				return ActionStepOutcome(
					boolSuccess = true,
					stringStepSummary = "Vibrated only ($stringSuppressionReason)",
					objUpdatedContext = objEventContext
				)
			}
			return ActionStepOutcome(
				boolSuccess = true,
				stringStepSummary = "Sound skipped ($stringSuppressionReason)",
				objUpdatedContext = objEventContext
			)
		}

		val objRepo = ActionsRepository.getInstance(objContext)
		objRepo.ensureLoaded()
		val objProfile = objAction.stringSoundProfileId.takeIf { it.isNotBlank() }?.let { stringId ->
			objRepo.flowSoundProfiles.value.find { it.stringId == stringId }
		}

		val effectiveStream = objProfile?.audioStream ?: objAction.audioStream
		val intStreamType = when (effectiveStream) {
			AudioStreamTarget.ALARM -> AudioManager.STREAM_ALARM
			AudioStreamTarget.NOTIFICATION -> AudioManager.STREAM_NOTIFICATION
			AudioStreamTarget.MEDIA -> AudioManager.STREAM_MUSIC
			AudioStreamTarget.RING -> AudioManager.STREAM_RING
		}
		val intUsage = when (effectiveStream) {
			AudioStreamTarget.ALARM -> AudioAttributes.USAGE_ALARM
			AudioStreamTarget.NOTIFICATION -> AudioAttributes.USAGE_NOTIFICATION
			AudioStreamTarget.MEDIA -> AudioAttributes.USAGE_MEDIA
			AudioStreamTarget.RING -> AudioAttributes.USAGE_NOTIFICATION_RINGTONE
		}

		var intSavedVolume = -1
		val intEffectiveVolOverride = if (objAction.stringVolumeOverrideToken.isNotBlank()) {
			TokenKeyHelper.resolveNumberToken(objAction.stringVolumeOverrideToken, objRepo.flowUserTokens.value)?.toInt() ?: -1
		} else {
			objAction.intVolumeOverridePercent
		}
		if (objAudioMgr != null && intEffectiveVolOverride in 0..100) {
			intSavedVolume = objAudioMgr.getStreamVolume(intStreamType)
			val intMaxVol = objAudioMgr.getStreamMaxVolume(intStreamType)
			val intTargetVol = ((intMaxVol * intEffectiveVolOverride) / 100).coerceIn(0, intMaxVol)
			runCatching { objAudioMgr.setStreamVolume(intStreamType, intTargetVol, 0) }
		}

		if (objAction.boolVibrate) {
			triggerVibration(objContext)
		}

		var boolUsedFallback = false
		val uriSound: Uri? = if (objProfile != null) {
			when (objProfile.sourceMode) {
				SoundSourceMode.FILE_PATH -> {
					val stringPath = objProfile.stringCustomFilePath.trim()
					when {
						stringPath.startsWith("content://", ignoreCase = true) && isSoundProfileValidOnDevice(objContext, objProfile) -> {
							Uri.parse(stringPath)
						}
						stringPath.isNotBlank() && File(stringPath).exists() -> {
							Uri.fromFile(File(stringPath))
						}
						else -> {
							boolUsedFallback = true
							resolveDefaultUriForStream(effectiveStream)
						}
					}
				}
				SoundSourceMode.SYSTEM_RINGTONE -> {
					if (objProfile.stringRingtoneUri.isNotBlank() && isSoundProfileValidOnDevice(objContext, objProfile)) {
						Uri.parse(objProfile.stringRingtoneUri)
					} else {
						if (objProfile.stringRingtoneUri.isNotBlank()) boolUsedFallback = true
						resolveDefaultUriForStream(effectiveStream)
					}
				}
			}
		} else {
			when {
				objAction.stringCustomFilePath.isNotBlank() && File(objAction.stringCustomFilePath).exists() -> {
					Uri.fromFile(File(objAction.stringCustomFilePath))
				}
				objAction.stringRingtoneUri.isNotBlank() -> Uri.parse(objAction.stringRingtoneUri)
				else -> resolveDefaultUriForStream(effectiveStream)
			}
		}

		val objPlayer = MediaPlayer()
		try {
			objPlayer.setAudioAttributes(
				AudioAttributes.Builder()
					.setUsage(intUsage)
					.setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
					.build()
			)
			if (uriSound != null) {
				objPlayer.setDataSource(objContext, uriSound)
				objPlayer.isLooping = false
				objPlayer.prepare()
				objPlayer.start()
				val longMaxWaitMs = (objAction.intMaxDurationSeconds.coerceIn(1, 60) * 1000L)
				val longDurationMs = objPlayer.duration.takeIf { it > 0 }?.toLong()?.coerceAtMost(longMaxWaitMs) ?: 2500L
				delay(longDurationMs)
			}
		} finally {
			runCatching {
				if (objPlayer.isPlaying) objPlayer.stop()
				objPlayer.release()
			}
			if (objAudioMgr != null && intSavedVolume >= 0) {
				runCatching { objAudioMgr.setStreamVolume(intStreamType, intSavedVolume, 0) }
			}
		}

		val stringLabel = objProfile?.stringName ?: effectiveStream.name
		val stringFallbackNote = if (boolUsedFallback) " (sound missing on device; used default)" else ""
		return ActionStepOutcome(
			boolSuccess = true,
			stringStepSummary = "Played sound '$stringLabel' on ${effectiveStream.name} stream$stringFallbackNote",
			objUpdatedContext = objEventContext
		)
	}

	@Suppress("DEPRECATION")
	private fun triggerVibration(objContext: Context) {
		runCatching {
			val objVibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				val objVm = objContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
				objVm?.defaultVibrator
			} else {
				objContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
			}
			objVibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 250L, 120L, 250L), -1))
		}
	}

	private fun executeSendNotification(
		objContext: Context,
		objAction: SetAction.SendNotificationAction,
		objEventContext: TriggerEventContext,
		stringSetName: String,
		stringSetDescription: String
	): ActionStepOutcome {
		val stringTitle = ContextTemplateEngine.renderTemplate(objAction.stringTitleTemplate, objEventContext, stringSetName, stringSetDescription)
		val stringBody = ContextTemplateEngine.renderTemplate(objAction.stringMessageTemplate, objEventContext, stringSetName, stringSetDescription)
		val stringCopyCandidate = objEventContext.stringMatchedValue.ifBlank { objEventContext.stringLastUploadUrl }
		val stringTapTarget = ContextTemplateEngine.renderTemplate(objAction.stringTapOpenUrlOrPackage, objEventContext, stringSetName, stringSetDescription)
		val stringNotifIdKey = ContextTemplateEngine.renderTemplate(objAction.stringNotificationIdKey, objEventContext, stringSetName, stringSetDescription)

		ActionNotificationHelper.postUserActionNotification(
			objContext = objContext,
			stringTitle = stringTitle,
			stringMessage = stringBody,
			boolHighPriority = objAction.boolHighPriority,
			stringCopyValue = if (objAction.boolAddCopyMatchButton) stringCopyCandidate else "",
			stringTapTarget = stringTapTarget,
			stringNotificationIdKey = stringNotifIdKey
		)
		return ActionStepOutcome(
			boolSuccess = true,
			stringStepSummary = "Sent notification: \"$stringTitle\"",
			objUpdatedContext = objEventContext
		)
	}

	private fun executeSetDnd(
		objContext: Context,
		objAction: SetAction.SetDndAction,
		objEventContext: TriggerEventContext
	): ActionStepOutcome {
		val objNotifMgr = objContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
			?: return ActionStepOutcome(false, "NotificationManager unavailable", objEventContext)

		val intFilter = when (objAction.targetMode) {
			DndTargetMode.OFF_ALLOW_ALL -> NotificationManager.INTERRUPTION_FILTER_ALL
			DndTargetMode.PRIORITY_ONLY -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
			DndTargetMode.ALARMS_ONLY -> NotificationManager.INTERRUPTION_FILTER_ALARMS
			DndTargetMode.TOTAL_SILENCE -> NotificationManager.INTERRUPTION_FILTER_NONE
		}

		// Optional WRITE_SECURE_SETTINGS direct zen_mode write if granted via ADB
		val intZenConstant = when (objAction.targetMode) {
			DndTargetMode.OFF_ALLOW_ALL -> 0
			DndTargetMode.PRIORITY_ONLY -> 1
			DndTargetMode.TOTAL_SILENCE -> 2
			DndTargetMode.ALARMS_ONLY -> 3
		}
		if (ContextCompat.checkSelfPermission(objContext, Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
			runCatching {
				Settings.Global.putInt(objContext.contentResolver, "zen_mode", intZenConstant)
			}
		}

		if (!objNotifMgr.isNotificationPolicyAccessGranted) {
			return ActionStepOutcome(
				boolSuccess = false,
				stringStepSummary = "Set DnD failed: Do Not Disturb Access not granted",
				objUpdatedContext = objEventContext
			)
		}

		objNotifMgr.setInterruptionFilter(intFilter)
		if (objAction.targetMode == DndTargetMode.OFF_ALLOW_ALL && objAction.boolSetRingerLoudWhenOff) {
			runCatching {
				val objAudio = objContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
				objAudio?.ringerMode = AudioManager.RINGER_MODE_NORMAL
			}
		}
		DeviceStateCollector.refreshDeviceState(objContext)
		val stringLoudSuffix = if (objAction.targetMode == DndTargetMode.OFF_ALLOW_ALL && objAction.boolSetRingerLoudWhenOff) " (Ringer Loud)" else ""
		return ActionStepOutcome(
			boolSuccess = true,
			stringStepSummary = "Set Do Not Disturb -> ${objAction.targetMode.name}$stringLoudSuffix",
			objUpdatedContext = objEventContext
		)
	}

	private fun executeSetBrightness(
		objContext: Context,
		objAction: SetAction.SetBrightnessAction,
		objEventContext: TriggerEventContext
	): ActionStepOutcome {
		if (!Settings.System.canWrite(objContext)) {
			return ActionStepOutcome(
				boolSuccess = false,
				stringStepSummary = "Set Brightness failed: Modify System Settings permission not granted",
				objUpdatedContext = objEventContext
			)
		}

		return if (objAction.boolAutoBrightness) {
			Settings.System.putInt(
				objContext.contentResolver,
				Settings.System.SCREEN_BRIGHTNESS_MODE,
				Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
			)
			ActionStepOutcome(
				boolSuccess = true,
				stringStepSummary = "Enabled Adaptive / Auto Brightness",
				objUpdatedContext = objEventContext
			)
		} else {
			val intClampedPct = if (objAction.stringBrightnessPercentToken.isNotBlank()) {
				val listTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
				val doubleResolved = TokenKeyHelper.resolveNumberToken(objAction.stringBrightnessPercentToken, listTokens)
					?: return ActionStepOutcome(
						boolSuccess = false,
						stringStepSummary = "Set Brightness skipped: token ${objAction.stringBrightnessPercentToken} is ${TokenKeyHelper.UNDEFINED_PLACEHOLDER}",
						objUpdatedContext = objEventContext
					)
				doubleResolved.toInt().coerceIn(0, 100)
			} else {
				objAction.intBrightnessPercent.coerceIn(0, 100)
			}
			val intRawBrightness = ((intClampedPct * 255) / 100).coerceIn(1, 255)
			Settings.System.putInt(
				objContext.contentResolver,
				Settings.System.SCREEN_BRIGHTNESS_MODE,
				Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
			)
			Settings.System.putInt(
				objContext.contentResolver,
				Settings.System.SCREEN_BRIGHTNESS,
				intRawBrightness
			)
			ActionStepOutcome(
				boolSuccess = true,
				stringStepSummary = "Set Screen Brightness -> $intClampedPct%",
				objUpdatedContext = objEventContext
			)
		}
	}

	private fun executeSetVolume(
		objContext: Context,
		objAction: SetAction.SetVolumeAction,
		objEventContext: TriggerEventContext
	): ActionStepOutcome {
		val objAudioMgr = objContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
			?: return ActionStepOutcome(false, "AudioManager unavailable", objEventContext)

		val listParts = mutableListOf<String>()

		if (objAction.ringerModeTarget != RingerModeFilter.ANY) {
			val intMode = when (objAction.ringerModeTarget) {
				RingerModeFilter.LOUD_NORMAL -> AudioManager.RINGER_MODE_NORMAL
				RingerModeFilter.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
				RingerModeFilter.SILENT -> AudioManager.RINGER_MODE_SILENT
				RingerModeFilter.ANY -> AudioManager.RINGER_MODE_NORMAL
			}
			runCatching {
				objAudioMgr.ringerMode = intMode
				listParts.add("Ringer -> ${objAction.ringerModeTarget.stringLabel}")
			}.onFailure { objEx ->
				return ActionStepOutcome(
					boolSuccess = false,
					stringStepSummary = "Set Ringer Mode failed (Do Not Disturb access may be required): ${objEx.message}",
					objUpdatedContext = objEventContext
				)
			}
		}

		if (objAction.boolChangeChannelVolume) {
			val intTargetPct = if (objAction.stringVolumePercentToken.isNotBlank()) {
				val listTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
				val doubleResolved = TokenKeyHelper.resolveNumberToken(objAction.stringVolumePercentToken, listTokens)
					?: return ActionStepOutcome(
						boolSuccess = false,
						stringStepSummary = "Set Volume skipped: token ${objAction.stringVolumePercentToken} is ${TokenKeyHelper.UNDEFINED_PLACEHOLDER}",
						objUpdatedContext = objEventContext
					)
				doubleResolved.toInt().coerceIn(0, 100)
			} else {
				objAction.intVolumePercent.coerceIn(0, 100)
			}
			val intStream = DeviceStateCollector.getAndroidStreamType(objAction.channel)
			val intMax = objAudioMgr.getStreamMaxVolume(intStream)
			val intTargetIdx = ((intMax * intTargetPct) / 100).coerceIn(0, intMax)
			runCatching {
				objAudioMgr.setStreamVolume(intStream, intTargetIdx, 0)
				listParts.add("${objAction.channel.stringLabel} -> $intTargetPct%")
			}.onFailure { objEx ->
				return ActionStepOutcome(
					boolSuccess = false,
					stringStepSummary = "Set Volume (${objAction.channel.stringLabel}) failed: ${objEx.message}",
					objUpdatedContext = objEventContext
				)
			}
		}

		DeviceStateCollector.refreshDeviceState(objContext)
		return ActionStepOutcome(
			boolSuccess = true,
			stringStepSummary = "Set Volume: ${listParts.joinToString(", ").ifBlank { "No change" }}",
			objUpdatedContext = objEventContext
		)
	}

	@Suppress("DEPRECATION")
	@SuppressLint("MissingPermission")
	private suspend fun executeEndCall(
		objContext: Context,
		objAction: SetAction.EndCallAction,
		objEventContext: TriggerEventContext
	): ActionStepOutcome {
		if (ContextCompat.checkSelfPermission(objContext, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
			return ActionStepOutcome(
				boolSuccess = false,
				stringStepSummary = "End Call failed: ANSWER_PHONE_CALLS permission not granted",
				objUpdatedContext = objEventContext
			)
		}

		if (objAction.longDelayBeforeEndMs > 0L) {
			delay(objAction.longDelayBeforeEndMs.coerceAtMost(5000L))
		}

		val objTelecom = objContext.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
			?: return ActionStepOutcome(false, "TelecomManager unavailable", objEventContext)

		val boolEnded = objTelecom.endCall()
		return ActionStepOutcome(
			boolSuccess = boolEnded,
			stringStepSummary = if (boolEnded) "Ended active/ringing phone call" else "No active call to end",
			objUpdatedContext = objEventContext
		)
	}

	@Suppress("DEPRECATION")
	private fun executeSendSms(
		objContext: Context,
		objAction: SetAction.SendSmsAction,
		objEventContext: TriggerEventContext,
		stringSetId: String,
		stringSetName: String,
		stringSetDescription: String
	): ActionStepOutcome {
		if (ContextCompat.checkSelfPermission(objContext, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
			return ActionStepOutcome(
				boolSuccess = false,
				stringStepSummary = "Send SMS failed: SEND_SMS permission not granted",
				objUpdatedContext = objEventContext
			)
		}

		val stringRawRecipient = when (objAction.recipientMode) {
			SmsRecipientMode.TRIGGER_CALLER_OR_SENDER -> objEventContext.stringCallerOrSenderNumber
			SmsRecipientMode.CUSTOM_NUMBER -> ContextTemplateEngine.renderTemplate(
				objAction.stringCustomPhoneNumber,
				objEventContext,
				stringSetName,
				stringSetDescription
			)
		}.trim()

		if (stringRawRecipient.isEmpty() || !stringRawRecipient.any { it.isDigit() }) {
			return ActionStepOutcome(
				boolSuccess = false,
				stringStepSummary = "Send SMS skipped: No valid phone number available (${stringRawRecipient.ifBlank { "empty" }})",
				objUpdatedContext = objEventContext
			)
		}

		// Anti-loop per-recipient rate limiter
		val stringCooldownKey = "$stringSetId:${stringRawRecipient.filter { it.isDigit() }}"
		val longNow = System.currentTimeMillis()
		if (objAction.intRecipientCooldownSeconds > 0) {
			val longPrev = mapRecentSmsDispatches[stringCooldownKey] ?: 0L
			if (longNow - longPrev < objAction.intRecipientCooldownSeconds * 1000L) {
				return ActionStepOutcome(
					boolSuccess = true,
					stringStepSummary = "Send SMS skipped (recipient cooldown active for $stringRawRecipient)",
					objUpdatedContext = objEventContext
				)
			}
		}

		val stringRenderedBody = ContextTemplateEngine.renderTemplate(
			objAction.stringMessageTemplate,
			objEventContext,
			stringSetName,
			stringSetDescription
		)
		if (stringRenderedBody.isBlank()) {
			return ActionStepOutcome(false, "Send SMS failed: Message body is empty", objEventContext)
		}

		val objSmsMgr = if (objAction.intSubscriptionId >= 0) {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				objContext.getSystemService(SmsManager::class.java)?.createForSubscriptionId(objAction.intSubscriptionId)
			} else {
				SmsManager.getSmsManagerForSubscriptionId(objAction.intSubscriptionId)
			}
		} else {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				objContext.getSystemService(SmsManager::class.java)
			} else {
				SmsManager.getDefault()
			}
		} ?: return ActionStepOutcome(false, "SmsManager unavailable on this device", objEventContext)

		val listParts = objSmsMgr.divideMessage(stringRenderedBody)
		objSmsMgr.sendMultipartTextMessage(stringRawRecipient, null, listParts, null, null)
		mapRecentSmsDispatches[stringCooldownKey] = longNow

		return ActionStepOutcome(
			boolSuccess = true,
			stringStepSummary = "Sent SMS to $stringRawRecipient (${listParts.size} part(s))",
			objUpdatedContext = objEventContext
		)
	}

	private suspend fun executeSendWebhook(
		objContext: Context,
		objAction: SetAction.SendWebhookAction,
		objEventContext: TriggerEventContext,
		stringSetName: String,
		stringSetDescription: String
	): ActionStepOutcome {
		val objRepo = ActionsRepository.getInstance(objContext)
		objRepo.ensureLoaded()
		val objProfile = objRepo.flowWebhookProfiles.value.find { it.stringId == objAction.stringProfileId }

		val stringRawUrl = objProfile?.stringUrl?.takeIf { it.isNotBlank() } ?: objAction.stringCustomUrl
		val stringTargetUrl = ContextTemplateEngine.renderTemplate(
			stringRawUrl,
			objEventContext,
			stringSetName,
			stringSetDescription
		).trim()
		val boolIsDiscord = objProfile?.boolIsDiscord ?: objAction.boolIsDiscordFormat
		val mapCombinedHeaders = (objProfile?.mapHeaders.orEmpty() + objAction.mapCustomHeaders).mapValues { (_, v) ->
			ContextTemplateEngine.renderTemplate(v, objEventContext, stringSetName, stringSetDescription)
		}

		val objResult = if (boolIsDiscord) {
			val stringMsg = ContextTemplateEngine.renderTemplate(
				objAction.stringBodyOrMessageTemplate,
				objEventContext,
				stringSetName,
				stringSetDescription
			)
			val stringEmbedTitle = ContextTemplateEngine.renderTemplate(
				objAction.stringDiscordEmbedTitle,
				objEventContext,
				stringSetName,
				stringSetDescription
			)
			val stringFooter = ContextTemplateEngine.renderTemplate(
				objAction.stringDiscordFooter,
				objEventContext,
				stringSetName,
				stringSetDescription
			)
			val stringThumbUrl = ContextTemplateEngine.renderTemplate(
				objAction.stringDiscordThumbnailUrl,
				objEventContext,
				stringSetName,
				stringSetDescription
			)
			val stringRawUser = objAction.stringDiscordUsername.ifBlank { objProfile?.stringDiscordUsername.orEmpty() }
			val stringUser = ContextTemplateEngine.renderTemplate(
				stringRawUser,
				objEventContext,
				stringSetName,
				stringSetDescription
			)
			WebhookClient.sendDiscordWebhook(
				stringWebhookUrl = stringTargetUrl,
				stringMessageContent = stringMsg,
				stringEmbedTitle = stringEmbedTitle,
				stringUsername = stringUser,
				mapHeaders = mapCombinedHeaders,
				discordFormat = objAction.discordFormat,
				stringFooterText = stringFooter,
				stringThumbnailUrl = stringThumbUrl
			)
		} else {
			val boolIsJsonTemplate = objAction.stringBodyOrMessageTemplate.trimStart().startsWith("{")
			val stringRenderedBody = ContextTemplateEngine.renderTemplate(
				objAction.stringBodyOrMessageTemplate,
				objEventContext,
				stringSetName,
				stringSetDescription,
				boolJsonEscapeValues = boolIsJsonTemplate
			)
			val stringVerb = objAction.stringHttpMethod.ifBlank { objProfile?.stringDefaultMethod ?: "POST" }
			WebhookClient.executeGenericWebhook(
				stringUrl = stringTargetUrl,
				stringMethod = stringVerb,
				mapHeaders = mapCombinedHeaders,
				stringBody = stringRenderedBody
			)
		}

		return ActionStepOutcome(
			boolSuccess = objResult.boolSuccess,
			stringStepSummary = "Webhook: ${objResult.stringDetail}",
			objUpdatedContext = objEventContext
		)
	}

	private suspend fun executeShareXUpload(
		objContext: Context,
		objAction: SetAction.ShareXUploadAction,
		objEventContext: TriggerEventContext,
		stringSetName: String,
		stringSetDescription: String
	): ActionStepOutcome {
		val objRepo = ActionsRepository.getInstance(objContext)
		objRepo.ensureLoaded()
		val intUploadNotifId = ActionNotificationHelper.allocateUploadStatusNotificationId()
		val objProfile = objRepo.flowShareXProfiles.value.find { it.stringId == objAction.stringShareXProfileId }
			?: objRepo.flowShareXProfiles.value.firstOrNull()
		if (objProfile == null) {
			if (objAction.boolNotifyOnComplete) {
				ActionNotificationHelper.postShareXUploadResultNotification(
					objContext = objContext,
					intNotificationId = intUploadNotifId,
					stringProfileName = "ShareX",
					boolSuccess = false,
					stringDetail = "No ShareX profile configured."
				)
			}
			return ActionStepOutcome(false, "ShareX Upload failed: No ShareX profile configured", objEventContext)
		}

		val enumMode = objAction.resolveEffectiveUploadMode()
		val stringCandidatePath = ContextTemplateEngine.renderTemplate(
			objAction.stringFilePathOrDirectory.ifBlank { "{trigger_source}" },
			objEventContext,
			stringSetName,
			stringSetDescription
		).trim()
		val fileCandidateBase = if (stringCandidatePath.isNotEmpty()) File(stringCandidatePath) else null
		val fileResolvedTarget = when {
			fileCandidateBase == null -> null
			objAction.boolPickLatestFileInDir && fileCandidateBase.isDirectory -> {
				fileCandidateBase.listFiles()?.filter { it.isFile }?.maxByOrNull { it.lastModified() }
			}
			fileCandidateBase.exists() && fileCandidateBase.isFile -> fileCandidateBase
			else -> null
		}

		val boolShouldUploadFile = when (enumMode) {
			ShareXUploadMode.FILE -> true
			ShareXUploadMode.TEXT -> false
			ShareXUploadMode.AUTO_DETECT -> fileResolvedTarget != null
		}

		val objUploadRes = if (boolShouldUploadFile) {
			if (fileResolvedTarget == null) {
				val stringErr = "No file found at $stringCandidatePath"
				if (objAction.boolNotifyOnComplete) {
					ActionNotificationHelper.postShareXUploadResultNotification(
						objContext = objContext,
						intNotificationId = intUploadNotifId,
						stringProfileName = objProfile.stringName,
						boolSuccess = false,
						stringDetail = stringErr
					)
				}
				return ActionStepOutcome(false, "ShareX Upload failed: $stringErr", objEventContext)
			}
			if (objAction.boolNotifyOnComplete) {
				ActionNotificationHelper.postShareXUploadProgressNotification(
					objContext = objContext,
					intNotificationId = intUploadNotifId,
					stringProfileName = objProfile.stringName,
					stringTargetLabel = fileResolvedTarget.name,
					intPercent = 0
				)
			}
			ShareXClient.uploadFile(
				objProfile = objProfile,
				fileTarget = fileResolvedTarget,
				onProgress = if (objAction.boolNotifyOnComplete) {
					{ longWritten, longTotal ->
						val intPct = if (longTotal > 0L) {
							((longWritten * 100L) / longTotal).toInt().coerceIn(0, 100)
						} else {
							-1
						}
						ActionNotificationHelper.postShareXUploadProgressNotification(
							objContext = objContext,
							intNotificationId = intUploadNotifId,
							stringProfileName = objProfile.stringName,
							stringTargetLabel = fileResolvedTarget.name,
							intPercent = intPct
						)
					}
				} else {
					null
				}
			)
		} else {
			val stringText = ContextTemplateEngine.renderTemplate(
				objAction.stringTextContentTemplate.ifBlank { "{trigger_text}" },
				objEventContext,
				stringSetName,
				stringSetDescription
			)
			val stringFileName = ContextTemplateEngine.renderTemplate(
				objAction.stringTextFileNameTemplate.ifBlank { "snippet_{datetime}.txt" },
				objEventContext,
				stringSetName,
				stringSetDescription
			)
			if (objAction.boolNotifyOnComplete) {
				ActionNotificationHelper.postShareXUploadProgressNotification(
					objContext = objContext,
					intNotificationId = intUploadNotifId,
					stringProfileName = objProfile.stringName,
					stringTargetLabel = stringFileName,
					intPercent = -1
				)
			}
			ShareXClient.uploadText(
				objProfile = objProfile,
				stringTextContent = stringText,
				stringFileName = stringFileName,
				onProgress = if (objAction.boolNotifyOnComplete) {
					{ longWritten, longTotal ->
						val intPct = if (longTotal > 0L) {
							((longWritten * 100L) / longTotal).toInt().coerceIn(0, 100)
						} else {
							-1
						}
						ActionNotificationHelper.postShareXUploadProgressNotification(
							objContext = objContext,
							intNotificationId = intUploadNotifId,
							stringProfileName = objProfile.stringName,
							stringTargetLabel = stringFileName,
							intPercent = intPct
						)
					}
				} else {
					null
				}
			)
		}

		if (!objUploadRes.boolSuccess) {
			if (objAction.boolNotifyOnComplete) {
				ActionNotificationHelper.postShareXUploadResultNotification(
					objContext = objContext,
					intNotificationId = intUploadNotifId,
					stringProfileName = objProfile.stringName,
					boolSuccess = false,
					stringDetail = objUploadRes.stringErrorDetail
				)
			}
			return ActionStepOutcome(
				boolSuccess = false,
				stringStepSummary = "ShareX Upload failed: ${objUploadRes.stringErrorDetail}",
				objUpdatedContext = objEventContext
			)
		}

		val stringUrl = objUploadRes.stringResultUrl
		if (objAction.boolCopyUrlToClipboard && stringUrl.isNotBlank()) {
			objMainHandler.post {
				val objClip = objContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
				objClip?.setPrimaryClip(ClipData.newPlainText("ShareX URL", stringUrl))
			}
		}

		if (objAction.boolNotifyOnComplete) {
			ActionNotificationHelper.postShareXUploadResultNotification(
				objContext = objContext,
				intNotificationId = intUploadNotifId,
				stringProfileName = objProfile.stringName,
				boolSuccess = true,
				stringDetail = stringUrl
			)
		}

		return ActionStepOutcome(
			boolSuccess = true,
			stringStepSummary = "ShareX Uploaded -> $stringUrl",
			objUpdatedContext = objEventContext.copy(stringLastUploadUrl = stringUrl)
		)
	}

	private suspend fun executeStartApp(
		objContext: Context,
		objAction: SetAction.StartAppAction,
		objEventContext: TriggerEventContext
	): ActionStepOutcome {
		val stringPkg = ContextTemplateEngine.renderTemplate(
			objAction.stringPackageName,
			objEventContext
		).trim()
		if (stringPkg.isEmpty()) {
			return ActionStepOutcome(false, "Start App failed: Package name empty", objEventContext)
		}
		val intentLaunch = objContext.packageManager.getLaunchIntentForPackage(stringPkg)
			?: return ActionStepOutcome(false, "Start App failed: Launch intent not found for $stringPkg", objEventContext)

		if (objAction.boolClearTask) {
			intentLaunch.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
		}
		val boolLaunched = BackgroundLaunchBridge.launchActivityFromBackground(
			objContext,
			intentLaunch,
			"Open $stringPkg"
		)
		return ActionStepOutcome(
			boolSuccess = boolLaunched,
			stringStepSummary = if (boolLaunched) "Launched app $stringPkg" else "Posted launch notification for $stringPkg",
			objUpdatedContext = objEventContext
		)
	}

	private suspend fun executeStartShortcut(
		objContext: Context,
		objAction: SetAction.StartAppShortcutAction,
		objEventContext: TriggerEventContext
	): ActionStepOutcome {
		if (objAction.stringIntentUri.isBlank()) {
			return ActionStepOutcome(false, "Start Shortcut failed: Shortcut intent URI is empty", objEventContext)
		}
		val intentShortcut = Intent.parseUri(objAction.stringIntentUri, Intent.URI_INTENT_SCHEME)
		val boolLaunched = BackgroundLaunchBridge.launchActivityFromBackground(
			objContext,
			intentShortcut,
			"Run Shortcut: ${objAction.stringShortcutLabel}"
		)
		return ActionStepOutcome(
			boolSuccess = boolLaunched,
			stringStepSummary = if (boolLaunched) "Launched shortcut ${objAction.stringShortcutLabel}" else "Posted fallback notification for shortcut",
			objUpdatedContext = objEventContext
		)
	}

	private suspend fun executeStartActivity(
		objContext: Context,
		objAction: SetAction.StartAppActivityAction,
		objEventContext: TriggerEventContext,
		stringSetName: String,
		stringSetDescription: String
	): ActionStepOutcome {
		val stringResolvedPkg = ContextTemplateEngine.renderTemplate(
			objAction.stringTargetPackage,
			objEventContext,
			stringSetName,
			stringSetDescription
		).trim().ifBlank { objEventContext.stringForegroundPackage }

		val intentTarget: Intent = when (objAction.systemPreset) {
			SystemActivityPreset.APP_DETAILS_SETTINGS -> {
				if (stringResolvedPkg.isBlank()) {
					return ActionStepOutcome(false, "OS App Info failed: No target package specified", objEventContext)
				}
				Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
					data = Uri.fromParts("package", stringResolvedPkg, null)
				}
			}
			SystemActivityPreset.WIFI_SETTINGS -> Intent(Settings.ACTION_WIFI_SETTINGS)
			SystemActivityPreset.BLUETOOTH_SETTINGS -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
			SystemActivityPreset.DND_SETTINGS -> Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)
			SystemActivityPreset.NOTIFICATION_ACCESS_SETTINGS -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
			SystemActivityPreset.BATTERY_SAVER_SETTINGS -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
			SystemActivityPreset.TETHER_HOTSPOT_SETTINGS -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
			SystemActivityPreset.CUSTOM_URI_DEEPLINK -> {
				val stringUri = ContextTemplateEngine.renderTemplate(objAction.stringCustomDataUri, objEventContext, stringSetName, stringSetDescription)
				Intent(Intent.ACTION_VIEW, Uri.parse(stringUri)).apply {
					if (stringResolvedPkg.isNotBlank()) setPackage(stringResolvedPkg)
				}
			}
			SystemActivityPreset.NONE_CUSTOM_COMPONENT -> {
				if (stringResolvedPkg.isBlank() || objAction.stringActivityClassName.isBlank()) {
					return ActionStepOutcome(false, "Custom Activity failed: Package or Activity class missing", objEventContext)
				}
				Intent().apply {
					component = ComponentName(stringResolvedPkg, objAction.stringActivityClassName.trim())
					if (objAction.stringCustomDataUri.isNotBlank()) {
						data = Uri.parse(
							ContextTemplateEngine.renderTemplate(objAction.stringCustomDataUri, objEventContext, stringSetName, stringSetDescription)
						)
					}
				}
			}
		}

		for ((stringExtraK, stringExtraV) in objAction.mapExtras) {
			if (stringExtraK.isNotBlank()) {
				intentTarget.putExtra(
					stringExtraK,
					ContextTemplateEngine.renderTemplate(stringExtraV, objEventContext, stringSetName, stringSetDescription)
				)
			}
		}

		val boolLaunched = BackgroundLaunchBridge.launchActivityFromBackground(
			objContext,
			intentTarget,
			"Open ${objAction.systemPreset.name}"
		)
		return ActionStepOutcome(
			boolSuccess = boolLaunched,
			stringStepSummary = if (boolLaunched) {
				"Launched activity ${objAction.systemPreset.name} ($stringResolvedPkg)"
			} else {
				"Posted launch notification for ${objAction.systemPreset.name}"
			},
			objUpdatedContext = objEventContext
		)
	}

	/**
	 * Resolves the effective delay for both inline waits and alarm continuations.
	 *
	 * @param objAction Wait step with a literal duration or number token.
	 * @param listTokens Current user tokens.
	 * @return Non-negative delay in seconds, or null for a missing or invalid token.
	 */
	internal fun resolveWaitSeconds(objAction: SetAction.WaitDelayAction, listTokens: List<UserToken>): Int? {
		if (objAction.stringDelaySecondsToken.isBlank()) return objAction.intDelaySeconds.coerceAtLeast(0)
		val doubleDelay = TokenKeyHelper.resolveNumberToken(objAction.stringDelaySecondsToken, listTokens) ?: return null
		return doubleDelay.takeIf { it.isFinite() }?.toInt()?.coerceAtLeast(0)
	}

	/**
	 * Performs inline coroutine suspension for waits (`<= 45s`) and optional `boolWaitUntilCallEndsFirst` polling.
	 *
	 * @param objContext Android context.
	 * @param objAction Wait action configuration.
	 * @param objEventContext Current event context.
	 * @param intSecs Effective duration previously resolved from the configuration, or null for an unavailable token.
	 * @return [ActionStepOutcome] once the wait finishes, or a failure for an unavailable token.
	 */
	suspend fun executeInlineWait(
		objContext: Context,
		objAction: SetAction.WaitDelayAction,
		objEventContext: TriggerEventContext,
		intSecs: Int? = resolveWaitSeconds(objAction, ActionsRepository.getInstance(objContext).flowUserTokens.value)
	): ActionStepOutcome {
		if (intSecs == null) return ActionStepOutcome(
			boolSuccess = false,
			stringStepSummary = "Wait skipped: token ${objAction.stringDelaySecondsToken} is unavailable",
			objUpdatedContext = objEventContext
		)
		if (objAction.boolWaitUntilCallEndsFirst) {
			waitForPhoneCallIdle(objContext, objAction.intMaxCallWaitSeconds)
		}
		if (intSecs > 0) {
			delay(intSecs * 1000L)
		}
		val stringSummary = if (objAction.boolWaitUntilCallEndsFirst) {
			"Waited for call end + ${intSecs}s"
		} else {
			"Waited ${intSecs}s"
		}
		return ActionStepOutcome(true, stringSummary, objEventContext)
	}

	private suspend fun executeSetToken(
		objContext: Context,
		objAction: SetAction.SetTokenAction,
		objEventContext: TriggerEventContext,
		stringSetName: String,
		stringSetDescription: String
	): ActionStepOutcome {
		val stringRenderedValue = ContextTemplateEngine.renderTemplate(
			stringTemplate = objAction.stringValueTemplate,
			objContext = objEventContext,
			stringSetName = stringSetName,
			stringSetDescription = stringSetDescription
		)
		val objRepo = ActionsRepository.getInstance(objContext)
		val (boolOk, stringSummary) = objRepo.updateWritableTokenValue(
			stringTokenKeyOrRef = objAction.stringTokenKey,
			stringRenderedValue = stringRenderedValue,
			listWriteOperation = objAction.listWriteOperation
		)
		val objRefreshedCtx = if (boolOk) {
			objEventContext.copy(
				mapCustomTokens = TokenKeyHelper.resolveTokenMap(objRepo.flowUserTokens.value)
			)
		} else {
			objEventContext
		}
		return ActionStepOutcome(
			boolSuccess = boolOk,
			stringStepSummary = stringSummary,
			objUpdatedContext = objRefreshedCtx
		)
	}

	private suspend fun executeOpenUrlOrFile(
		objContext: Context,
		objAction: SetAction.OpenUrlOrFileAction,
		objEventContext: TriggerEventContext,
		stringSetName: String,
		stringSetDescription: String
	): ActionStepOutcome {
		val stringTarget = ContextTemplateEngine.renderTemplate(
			stringTemplate = objAction.stringTargetTemplate,
			objContext = objEventContext,
			stringSetName = stringSetName,
			stringSetDescription = stringSetDescription
		).trim()

		if (stringTarget.isEmpty()) {
			return ActionStepOutcome(false, "Open URL/File failed: Target is empty", objEventContext)
		}

		val regexUriScheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.*")
		val intentView: Intent = when {
			stringTarget.startsWith("content://", ignoreCase = true) -> {
				val uriContent = Uri.parse(stringTarget)
				val stringMime = runCatching { objContext.contentResolver.getType(uriContent) }.getOrNull()
				Intent(Intent.ACTION_VIEW).apply {
					if (!stringMime.isNullOrBlank()) {
						setDataAndType(uriContent, stringMime)
					} else {
						data = uriContent
					}
					addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
				}
			}
			regexUriScheme.matches(stringTarget) -> {
				Intent(Intent.ACTION_VIEW, Uri.parse(stringTarget))
			}
			else -> {
				val fileLocal = File(stringTarget)
				if (fileLocal.exists() && fileLocal.isFile) {
					val uriFile = FileProvider.getUriForFile(
						objContext,
						"${objContext.packageName}.fileprovider",
						fileLocal
					)
					val stringExt = fileLocal.extension.lowercase()
					val stringMime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(stringExt) ?: "*/*"
					Intent(Intent.ACTION_VIEW).apply {
						setDataAndType(uriFile, stringMime)
						addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
					}
				} else if (stringTarget.contains('.') && !stringTarget.startsWith("/") && !stringTarget.contains(' ')) {
					Intent(Intent.ACTION_VIEW, Uri.parse("https://$stringTarget"))
				} else {
					return ActionStepOutcome(
						false,
						"Open URL/File failed: File not found or invalid URL ($stringTarget)",
						objEventContext
					)
				}
			}
		}

		val intentLaunch = if (objAction.boolShowChooser) {
			Intent.createChooser(intentView, "Open with")
		} else {
			intentView
		}
		val boolLaunched = BackgroundLaunchBridge.launchActivityFromBackground(
			objContext,
			intentLaunch,
			"Open $stringTarget"
		)
		return ActionStepOutcome(
			boolSuccess = boolLaunched,
			stringStepSummary = if (boolLaunched) "Opened $stringTarget" else "Posted notification to open $stringTarget",
			objUpdatedContext = objEventContext
		)
	}

	/**
	 * Resolves an installed Android package name to its user-facing application label, returning
	 * empty string if [stringCandidatePackage] is blank or does not correspond to an installed package.
	 *
	 * @param objContext Android context.
	 * @param stringCandidatePackage Potential Android package name (e.g. `com.whatsapp`).
	 * @return Human-readable app display name (e.g. `WhatsApp`), or empty string if not a package.
	 */
	fun resolveInstalledAppName(objContext: Context, stringCandidatePackage: String): String {
		val stringTrimmed = stringCandidatePackage.trim()
		if (stringTrimmed.isEmpty() || !stringTrimmed.contains('.')) return ""
		return runCatching {
			val objPm = objContext.packageManager
			val objInfo = objPm.getApplicationInfo(stringTrimmed, 0)
			objPm.getApplicationLabel(objInfo).toString().trim()
		}.getOrDefault("")
	}

	/**
	 * Suspends until `TelephonyManager.callState == CALL_STATE_IDLE` (or until [intMaxSeconds] elapses).
	 *
	 * @param objContext Android context.
	 * @param intMaxSeconds Safety timeout in seconds.
	 */
	@Suppress("DEPRECATION")
	suspend fun waitForPhoneCallIdle(objContext: Context, intMaxSeconds: Int) {
		val longDeadline = System.currentTimeMillis() + (intMaxSeconds.coerceIn(5, 3600) * 1000L)
		while (System.currentTimeMillis() < longDeadline) {
			val objState = DeviceStateCollector.refreshDeviceState(objContext)
			if (objState.intCallState == TelephonyManager.CALL_STATE_IDLE) {
				return
			}
			delay(500L)
		}
	}
}
