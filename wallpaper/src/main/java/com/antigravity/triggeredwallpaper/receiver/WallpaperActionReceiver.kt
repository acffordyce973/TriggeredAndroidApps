package com.antigravity.triggeredwallpaper.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.antigravity.triggeredwallpaper.data.WallpaperRepository
import com.antigravity.triggeredwallpaper.engine.ConditionEvaluator
import com.antigravity.triggeredwallpaper.engine.DeviceStateManager
import com.antigravity.triggeredwallpaper.model.FolderSet
import com.antigravity.triggeredwallpaper.model.WallpaperTarget
import com.antigravity.triggeredwallpaper.notification.WallpaperNotificationManager
import com.antigravity.triggeredwallpaper.scheduler.WallpaperAlarmScheduler
import com.antigravity.triggeredwallpaper.service.TriggeredWallpaperService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Events that determine whether an already matching screen should advance. */
internal enum class WallpaperRefreshTrigger {
	MANUAL,
	CONDITIONS,
	SCHEDULED,
	CHARGING,
	SCREEN_ON
}

/** Handles notification actions and coordinates independent home and lock image selection. */

class WallpaperActionReceiver : BroadcastReceiver() {

	companion object {
		const val ACTION_NEXT_IMAGE = "com.antigravity.triggeredwallpaper.ACTION_NEXT_IMAGE"

		private const val TAG = "WallpaperActionReceiver"
		private val objAdvanceMutex = Mutex()
		private var longLastManualAdvanceMs: Long? = null

		/**
		 * Snapshot of the selected image and interval baseline for one screen.
		 *
		 * @property stringSetId Selected set ID.
		 * @property stringUri URI of the displayed image.
		 * @property stringName Image display name.
		 * @property stringPath Folder display path.
		 * @property longChangedMs Last rotation or failed interval attempt time.
		 */
		private data class ScreenSelection(
			val stringSetId: String?, val stringUri: String?, val stringName: String?, val stringPath: String?, val longChangedMs: Long
		)

		/**
		 * Re-evaluates active rules and advances each screen according to the specified event.
		 *
		 * @param objContext Android context.
		 * @param refreshTrigger Event driving the reevaluation.
		 * @return Unit after selection, persistence, and scheduling.
		 */
		internal suspend fun advanceToNextImage(
			objContext: Context, refreshTrigger: WallpaperRefreshTrigger = WallpaperRefreshTrigger.MANUAL
		) = withContext(Dispatchers.IO) {
			val objRepo = WallpaperRepository.getInstance(objContext)
			if (!objRepo.ensureLoaded()) return@withContext
			objAdvanceMutex.withLock {
				if (refreshTrigger == WallpaperRefreshTrigger.MANUAL) {
					val longElapsed = SystemClock.elapsedRealtime()
					val longPrevious = longLastManualAdvanceMs
					if (longPrevious != null && longElapsed - longPrevious < 400L) return@withLock
					longLastManualAdvanceMs = longElapsed
				}

				val objConfig = objRepo.getCommittedConfig() ?: return@withLock
				val objSettings = objConfig.objSettings
				val objState = DeviceStateManager.getDeviceState(objContext)
				val longNow = System.currentTimeMillis()
				val objHomeSet = ConditionEvaluator.evaluateMatchingSet(
					objState, WallpaperTarget.HOME, objConfig.listFolderSets, objConfig.listGeofences, objSettings, objConfig.listUserTokens
				)
				val objHome = selectScreenImage(
					objRepo, objHomeSet, WallpaperTarget.HOME, refreshTrigger,
					ScreenSelection(objSettings.stringCurrentHomeSetId, objSettings.stringCurrentHomeImageUri,
						objSettings.stringCurrentHomeImageName, objSettings.stringCurrentHomeImagePath, objSettings.longLastHomeImageChangeMs),
					longNow
				)
				val objLock = if (objSettings.boolSeparateHomeAndLock) {
					val objSet = ConditionEvaluator.evaluateMatchingSet(
						objState, WallpaperTarget.LOCK, objConfig.listFolderSets, objConfig.listGeofences, objSettings, objConfig.listUserTokens
					)
					selectScreenImage(
						objRepo, objSet, WallpaperTarget.LOCK, refreshTrigger,
						ScreenSelection(objSettings.stringCurrentLockSetId, objSettings.stringCurrentLockImageUri,
							objSettings.stringCurrentLockImageName, objSettings.stringCurrentLockImagePath, objSettings.longLastLockImageChangeMs),
						longNow
					)
				} else {
					objHome
				}
				val objNextSettings = objSettings.copy(
					stringCurrentHomeSetId = objHome.stringSetId,
					stringCurrentHomeImageUri = objHome.stringUri,
					stringCurrentHomeImageName = objHome.stringName,
					stringCurrentHomeImagePath = objHome.stringPath,
					longLastHomeImageChangeMs = objHome.longChangedMs,
					stringCurrentLockSetId = objLock.stringSetId,
					stringCurrentLockImageUri = objLock.stringUri,
					stringCurrentLockImageName = objLock.stringName,
					stringCurrentLockImagePath = objLock.stringPath,
					longLastLockImageChangeMs = objLock.longChangedMs
				)
				val boolSaved = objNextSettings == objSettings || objRepo.updateAppSettings { objCurrent ->
					if (objRepo.getCommittedConfig() === objConfig) objNextSettings else objCurrent
				}
				if (boolSaved && objNextSettings != objSettings && objRepo.flowSettings.value == objNextSettings) {
					objContext.sendBroadcast(Intent(TriggeredWallpaperService.ACTION_REFRESH_FRAME).setPackage(objContext.packageName))
					WallpaperNotificationManager.showOrUpdateNotification(objContext)
				}
				WallpaperAlarmScheduler.scheduleNextAlarm(objContext, longMinimumDelayMs = if (boolSaved) 500L else 60_000L)
			}
		}

		/**
		 * Chooses an image for one screen when its set changes or this event calls for a rotation.
		 *
		 * @param objRepo Wallpaper repository supplying image candidates.
		 * @param objSet Matching set, or null if the existing selection should be retained.
		 * @param wallpaperTarget Screen whose selection is being evaluated.
		 * @param refreshTrigger Event that triggered the evaluation.
		 * @param objCurrent Existing selection and interval timestamp.
		 * @param longNow Current wall-clock time in milliseconds.
		 * @return Selected image state, or the existing selection if no change is due.
		 */
		private suspend fun selectScreenImage(
			objRepo: WallpaperRepository, objSet: FolderSet?, wallpaperTarget: WallpaperTarget,
			refreshTrigger: WallpaperRefreshTrigger, objCurrent: ScreenSelection, longNow: Long
		): ScreenSelection {
			if (objSet == null) return objCurrent
			val boolSetChanged = objSet.stringId != objCurrent.stringSetId
			val longDeadline = WallpaperAlarmScheduler.getIntervalDeadlineMs(objSet, objCurrent.stringSetId, objCurrent.longChangedMs, longNow)
			val boolIntervalDue = longDeadline != null && longDeadline <= longNow
			val boolAdvance = when (refreshTrigger) {
				WallpaperRefreshTrigger.MANUAL -> true
				WallpaperRefreshTrigger.CONDITIONS -> false
				WallpaperRefreshTrigger.SCHEDULED -> boolIntervalDue
				WallpaperRefreshTrigger.CHARGING -> objSet.boolChangeOnCharging
				WallpaperRefreshTrigger.SCREEN_ON -> objSet.boolChangeOnScreenOn || boolIntervalDue
			}
			if (!boolSetChanged && !boolAdvance && objCurrent.stringUri != null) return objCurrent
			val objImage = objRepo.selectNextImage(objSet, wallpaperTarget, objCurrent.stringUri.takeUnless { boolSetChanged })
			if (objImage != null) {
				return ScreenSelection(objSet.stringId, objImage.stringUri, objImage.stringDisplayName, objImage.stringFolderPath, longNow)
			}
			// Keep the current image as a fallback, but retry an empty set on its next interval.
			return if (boolSetChanged || boolIntervalDue) objCurrent.copy(stringSetId = objSet.stringId, longChangedMs = longNow) else objCurrent
		}
	}

	/**
	 * Advances the wallpaper after an explicit Next Image notification action.
	 *
	 * @param context Receiver context.
	 * @param intent Notification command.
	 * @return Unit.
	 */
	override fun onReceive(context: Context, intent: Intent) {
		val stringAction = intent.action ?: return
		if (stringAction == ACTION_NEXT_IMAGE || stringAction == TriggeredWallpaperService.ACTION_TRIGGER_NEXT) {
			val asyncPendingResult = goAsync()
			CoroutineScope(Dispatchers.IO).launch {
				try {
					advanceToNextImage(context)
				} catch (objException: Exception) {
					Log.e(TAG, "[WallpaperActionReceiver] Error advancing image - ${objException.javaClass.simpleName}: ${objException.message}")
				} finally {
					asyncPendingResult.finish()
				}
			}
		}
	}
}
