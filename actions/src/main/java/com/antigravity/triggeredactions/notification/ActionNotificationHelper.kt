package com.antigravity.triggeredactions.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.antigravity.triggeredactions.MainActivity
import com.antigravity.triggeredactions.R
import com.antigravity.triggeredactions.receiver.NotificationActionReceiver
import java.util.concurrent.atomic.AtomicInteger

/**
 * Manages notification channels, foreground service notifications, and user-triggered notifications.
 */
object ActionNotificationHelper {

	const val CHANNEL_MONITOR_ID = "triggered_actions_monitor"
	const val CHANNEL_EXECUTION_ID = "triggered_actions_execution"
	const val CHANNEL_USER_DEFAULT_ID = "triggered_actions_alerts_default"
	const val CHANNEL_USER_HIGH_ID = "triggered_actions_alerts_high"

	const val NOTIFICATION_ID_MONITOR = 4101
	const val NOTIFICATION_ID_EXECUTION = 4102

	private const val TAG = "ActionNotificationHelper"
	private val objNextUploadNotifId = AtomicInteger(20_000)

	/**
	 * Safely checks whether notifications are both enabled at the app level and granted `POST_NOTIFICATIONS`
	 * on Android 13+. Never throws if system services are unavailable or notifications are blocked.
	 *
	 * @param objContext Android context.
	 * @return True if posting a notification is permitted, false otherwise.
	 */
	fun canPostNotifications(objContext: Context): Boolean {
		return try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
				ContextCompat.checkSelfPermission(objContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
			) {
				return false
			}
			NotificationManagerCompat.from(objContext).areNotificationsEnabled()
		} catch (objException: Exception) {
			Log.w(
				TAG,
				"[ActionNotificationHelper] Error checking notification permission - ${objException.javaClass.simpleName}: ${objException.message}"
			)
			false
		}
	}

	/**
	 * Allocates a unique notification ID (`>= 20_000`) for a ShareX upload status notification so that
	 * in-progress updates and final completion/error states replace the same notification in-place.
	 *
	 * @return Positive notification ID safe from colliding with foreground service IDs.
	 */
	fun allocateUploadStatusNotificationId(): Int {
		val intCandidate = objNextUploadNotifId.getAndIncrement()
		if (intCandidate > 29_999) {
			objNextUploadNotifId.set(20_000)
			return 20_000
		}
		return intCandidate
	}

	/**
	 * Ensures all system and user alert notification channels exist.
	 *
	 * @param objContext Android context.
	 */
	fun ensureChannelsCreated(objContext: Context) {
		val objNotifMgr = objContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

		val listChannels = listOf(
			NotificationChannel(
				CHANNEL_MONITOR_ID,
				"Background Event Monitor",
				NotificationManager.IMPORTANCE_MIN
			).apply {
				description = "Silent ongoing indicator while dynamic device triggers are monitored."
				setShowBadge(false)
			},
			NotificationChannel(
				CHANNEL_EXECUTION_ID,
				"Active Sequence Execution",
				NotificationManager.IMPORTANCE_LOW
			).apply {
				description = "Displayed briefly while delayed or network Action Sets are executing."
				setShowBadge(false)
			},
			NotificationChannel(
				CHANNEL_USER_DEFAULT_ID,
				"Action Alerts (Standard)",
				NotificationManager.IMPORTANCE_DEFAULT
			).apply {
				description = "Standard notifications sent by Action Sets."
			},
			NotificationChannel(
				CHANNEL_USER_HIGH_ID,
				"Action Alerts (High Priority)",
				NotificationManager.IMPORTANCE_HIGH
			).apply {
				description = "Heads-up high priority notifications sent by Action Sets."
			}
		)
		objNotifMgr.createNotificationChannels(listChannels)
	}

	/**
	 * Builds the low-priority foreground notification for [com.antigravity.triggeredactions.service.TriggeredMonitorService].
	 *
	 * @param objContext Android context.
	 * @param intEnabledSetCount Number of currently enabled Action Sets.
	 * @return Configured [Notification].
	 */
	fun buildMonitorNotification(objContext: Context, intEnabledSetCount: Int): Notification {
		ensureChannelsCreated(objContext)
		val intentOpen = Intent(objContext, MainActivity::class.java).apply {
			flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
		}
		val piOpen = PendingIntent.getActivity(
			objContext,
			100,
			intentOpen,
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
		)

		val intentPause = Intent(objContext, NotificationActionReceiver::class.java).apply {
			action = NotificationActionReceiver.ACTION_TOGGLE_ENGINE
		}
		val piPause = PendingIntent.getBroadcast(
			objContext,
			101,
			intentPause,
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
		)

		return NotificationCompat.Builder(objContext, CHANNEL_MONITOR_ID)
			.setSmallIcon(R.drawable.ic_notification)
			.setContentTitle("Triggered Device Actions Active")
			.setContentText("Monitoring $intEnabledSetCount enabled set(s)")
			.setContentIntent(piOpen)
			.setOngoing(true)
			.setSilent(true)
			.setPriority(NotificationCompat.PRIORITY_MIN)
			.addAction(0, "Pause Engine", piPause)
			.build()
	}

	/**
	 * Builds the foreground notification shown while an Action Set sequence with delays or network calls runs.
	 *
	 * @param objContext Android context.
	 * @param stringStatusSummary Description of the currently executing set/step.
	 * @return Configured [Notification].
	 */
	fun buildExecutionNotification(objContext: Context, stringStatusSummary: String): Notification {
		ensureChannelsCreated(objContext)
		val intentOpen = Intent(objContext, MainActivity::class.java)
		val piOpen = PendingIntent.getActivity(
			objContext,
			102,
			intentOpen,
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
		)

		return NotificationCompat.Builder(objContext, CHANNEL_EXECUTION_ID)
			.setSmallIcon(R.drawable.ic_notification)
			.setContentTitle("Running Action Set")
			.setContentText(stringStatusSummary)
			.setContentIntent(piOpen)
			.setOngoing(true)
			.setSilent(true)
			.setPriority(NotificationCompat.PRIORITY_LOW)
			.build()
	}

	/**
	 * Resolves an optional user-specified Notification ID key into a deterministic Android notification ID
	 * safe from colliding with internal service IDs (`4101`, `4102`), or returns a unique timestamp ID when blank.
	 *
	 * @param stringNotificationIdKey Optional rendered ID/tag string (e.g. `"device_mode"` or `"1001"`).
	 * @return Positive Android notification ID (`>= 10_000` for custom keys, `>= 5_000` for unique IDs).
	 */
	fun resolveNotificationId(stringNotificationIdKey: String): Int {
		val stringTrimmed = stringNotificationIdKey.trim()
		if (stringTrimmed.isEmpty()) {
			return (System.currentTimeMillis() and 0x7FFFFFFF).toInt().coerceAtLeast(5000)
		}
		val intParsed = stringTrimmed.toIntOrNull()
		if (intParsed != null && intParsed >= 10_000) {
			return intParsed
		}
		return (stringTrimmed.hashCode() and 0x3FFFFFFF) + 10_000
	}

	/**
	 * Posts a user-configured notification from [com.antigravity.triggeredactions.model.SetAction.SendNotificationAction].
	 *
	 * @param objContext Android context.
	 * @param stringTitle Rendered title.
	 * @param stringMessage Rendered message body.
	 * @param boolHighPriority True for heads-up high importance channel.
	 * @param stringCopyValue Optional extracted `{match}` / URL text to attach as a one-tap Copy action button.
	 * @param stringTapTarget Optional URL or package name to open when tapped.
	 * @param stringNotificationIdKey Optional notification ID/tag key — matching keys overwrite the previous notification in-place.
	 */
	@SuppressLint("MissingPermission")
	fun postUserActionNotification(
		objContext: Context,
		stringTitle: String,
		stringMessage: String,
		boolHighPriority: Boolean,
		stringCopyValue: String = "",
		stringTapTarget: String = "",
		stringNotificationIdKey: String = ""
	) {
		if (!canPostNotifications(objContext)) {
			return
		}

		try {
			ensureChannelsCreated(objContext)
			val stringChannelId = if (boolHighPriority) CHANNEL_USER_HIGH_ID else CHANNEL_USER_DEFAULT_ID
			val intNotifId = resolveNotificationId(stringNotificationIdKey)

			val intentTap = when {
				stringTapTarget.startsWith("http://", ignoreCase = true) ||
					stringTapTarget.startsWith("https://", ignoreCase = true) -> {
					Intent(Intent.ACTION_VIEW, Uri.parse(stringTapTarget)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
				}
				stringTapTarget.isNotBlank() -> {
					objContext.packageManager.getLaunchIntentForPackage(stringTapTarget)
						?: Intent(objContext, MainActivity::class.java)
				}
				else -> Intent(objContext, MainActivity::class.java)
			}

			val piTap = PendingIntent.getActivity(
				objContext,
				intNotifId,
				intentTap,
				PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
			)

			val objBuilder = NotificationCompat.Builder(objContext, stringChannelId)
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle(stringTitle.ifBlank { "Triggered Actions" })
				.setContentText(stringMessage)
				.setStyle(NotificationCompat.BigTextStyle().bigText(stringMessage))
				.setContentIntent(piTap)
				.setAutoCancel(true)
				.setPriority(if (boolHighPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)

			if (stringCopyValue.isNotBlank()) {
				val intentCopy = Intent(objContext, NotificationActionReceiver::class.java).apply {
					action = NotificationActionReceiver.ACTION_COPY_TEXT
					putExtra(NotificationActionReceiver.EXTRA_COPY_TEXT, stringCopyValue)
				}
				val piCopy = PendingIntent.getBroadcast(
					objContext,
					intNotifId + 1,
					intentCopy,
					PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
				)
				objBuilder.addAction(0, "Copy", piCopy)
			}

			NotificationManagerCompat.from(objContext).notify(intNotifId, objBuilder.build())
		} catch (objException: Exception) {
			Log.w(
				TAG,
				"[ActionNotificationHelper] Error posting user notification - ${objException.javaClass.simpleName}: ${objException.message}"
			)
		}
	}

	/**
	 * Posts or updates an ongoing ShareX upload progress notification. Safely no-ops if the user
	 * has blocked notifications or denied `POST_NOTIFICATIONS`, ensuring uploads never fail to start.
	 *
	 * @param objContext Android context.
	 * @param intNotificationId Notification ID from [allocateUploadStatusNotificationId].
	 * @param stringProfileName Display name of the ShareX uploader profile.
	 * @param stringTargetLabel Filename or payload label being uploaded.
	 * @param intPercent Upload progress percentage (`0..100`), or `-1` for indeterminate progress.
	 */
	@SuppressLint("MissingPermission")
	fun postShareXUploadProgressNotification(
		objContext: Context,
		intNotificationId: Int,
		stringProfileName: String,
		stringTargetLabel: String,
		intPercent: Int = -1
	) {
		if (!canPostNotifications(objContext)) return
		try {
			ensureChannelsCreated(objContext)
			val stringSafeProfile = stringProfileName.ifBlank { "ShareX" }
			val stringSafeTarget = stringTargetLabel.ifBlank { "payload" }
			val boolIndeterminate = intPercent !in 0..100
			val stringStatusText = if (boolIndeterminate) {
				"Uploading $stringSafeTarget..."
			} else {
				"Uploading $stringSafeTarget ($intPercent%)"
			}

			val objBuilder = NotificationCompat.Builder(objContext, CHANNEL_EXECUTION_ID)
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle("Uploading to $stringSafeProfile")
				.setContentText(stringStatusText)
				.setOngoing(true)
				.setOnlyAlertOnce(true)
				.setSilent(true)
				.setProgress(100, if (boolIndeterminate) 0 else intPercent, boolIndeterminate)
				.setPriority(NotificationCompat.PRIORITY_LOW)

			NotificationManagerCompat.from(objContext).notify(intNotificationId, objBuilder.build())
		} catch (objException: Exception) {
			Log.w(
				TAG,
				"[ActionNotificationHelper] Error posting ShareX progress notification - ${objException.javaClass.simpleName}: ${objException.message}"
			)
		}
	}

	/**
	 * Replaces the ongoing ShareX upload progress notification with the final success or failure status.
	 * Safely no-ops if the user has blocked notifications or denied `POST_NOTIFICATIONS`.
	 *
	 * @param objContext Android context.
	 * @param intNotificationId Notification ID previously used for progress updates.
	 * @param stringProfileName Display name of the ShareX uploader profile.
	 * @param boolSuccess True if the upload succeeded, false on error.
	 * @param stringDetail Returned upload URL on success, or error summary on failure.
	 */
	@SuppressLint("MissingPermission")
	fun postShareXUploadResultNotification(
		objContext: Context,
		intNotificationId: Int,
		stringProfileName: String,
		boolSuccess: Boolean,
		stringDetail: String
	) {
		if (!canPostNotifications(objContext)) return
		try {
			ensureChannelsCreated(objContext)
			val stringSafeProfile = stringProfileName.ifBlank { "ShareX" }
			val stringTitle = if (boolSuccess) {
				"Uploaded to $stringSafeProfile"
			} else {
				"Upload Failed ($stringSafeProfile)"
			}
			val stringMessage = stringDetail.ifBlank {
				if (boolSuccess) "Upload completed." else "Unknown upload error."
			}

			val intentTap = if (boolSuccess &&
				(stringDetail.startsWith("http://", ignoreCase = true) || stringDetail.startsWith("https://", ignoreCase = true))
			) {
				Intent(Intent.ACTION_VIEW, Uri.parse(stringDetail)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
			} else {
				Intent(objContext, MainActivity::class.java)
			}
			val piTap = PendingIntent.getActivity(
				objContext,
				intNotificationId,
				intentTap,
				PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
			)

			val objBuilder = NotificationCompat.Builder(objContext, CHANNEL_USER_DEFAULT_ID)
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle(stringTitle)
				.setContentText(stringMessage)
				.setStyle(NotificationCompat.BigTextStyle().bigText(stringMessage))
				.setContentIntent(piTap)
				.setOngoing(false)
				.setAutoCancel(true)
				.setProgress(0, 0, false)
				.setPriority(NotificationCompat.PRIORITY_DEFAULT)

			if (boolSuccess && stringDetail.isNotBlank()) {
				val intentCopy = Intent(objContext, NotificationActionReceiver::class.java).apply {
					action = NotificationActionReceiver.ACTION_COPY_TEXT
					putExtra(NotificationActionReceiver.EXTRA_COPY_TEXT, stringDetail)
				}
				val piCopy = PendingIntent.getBroadcast(
					objContext,
					intNotificationId + 1,
					intentCopy,
					PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
				)
				objBuilder.addAction(0, "Copy", piCopy)
			}

			NotificationManagerCompat.from(objContext).notify(intNotificationId, objBuilder.build())
		} catch (objException: Exception) {
			Log.w(
				TAG,
				"[ActionNotificationHelper] Error posting ShareX result notification - ${objException.javaClass.simpleName}: ${objException.message}"
			)
		}
	}
}
