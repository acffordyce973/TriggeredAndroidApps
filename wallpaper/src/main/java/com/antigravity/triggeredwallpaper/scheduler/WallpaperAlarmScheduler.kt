package com.antigravity.triggeredwallpaper.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.antigravity.triggeredwallpaper.data.WallpaperRepository
import com.antigravity.triggeredwallpaper.engine.ConditionEvaluator
import com.antigravity.triggeredwallpaper.engine.DeviceStateManager
import com.antigravity.triggeredwallpaper.model.FolderSet
import com.antigravity.triggeredwallpaper.model.WallpaperTarget
import com.antigravity.triggeredwallpaper.receiver.WallpaperAlarmReceiver
import com.antigravity.triggeredwallpaper.service.TriggeredWallpaperService
import java.util.Calendar

object WallpaperAlarmScheduler {

	const val ACTION_ALARM_TRIGGER = "com.antigravity.triggeredwallpaper.ACTION_ALARM_TRIGGER"
	private const val REQUEST_CODE_ALARM = 4040
	private const val TAG = "WallpaperAlarmScheduler"

	/**
	 * Checks whether Triggered Live Wallpaper is currently active on the system.
	 *
	 * :param context: Context instance.
	 * :type context: Context
	 * :return: True if active, false otherwise.
	 * :rtype: Boolean
	 */
	fun isLiveWallpaperActive(context: Context): Boolean {
		if (TriggeredWallpaperService.isEngineActive()) return true
		return try {
			val wallpaperManager = WallpaperManager.getInstance(context)
			wallpaperManager.wallpaperInfo?.packageName == context.packageName
		} catch (e: Exception) {
			true // Assume active if detection fails to prevent canceling valid schedules
		}
	}

	/**
	 * Schedules the next calendar boundary or rotation of a currently matching screen.
	 *
	 * @param objContext Android context. A repository still loading leaves any existing alarm alone.
	 * @param longMinimumDelayMs Minimum delay before a retry when a selection could not be saved.
	 * @return Unit.
	 */
	@Synchronized
	fun scheduleNextAlarm(objContext: Context, longMinimumDelayMs: Long = 500L) {
		val objAlarmManager = objContext.getSystemService(AlarmManager::class.java) ?: return
		val objConfig = WallpaperRepository.getInstance(objContext).getCommittedConfig() ?: return
		val objSettings = objConfig.objSettings
		val objState = DeviceStateManager.getDeviceState(objContext)
		val objHome = ConditionEvaluator.evaluateMatchingSet(
			objState, WallpaperTarget.HOME, objConfig.listFolderSets, objConfig.listGeofences, objSettings, objConfig.listUserTokens
		)
		val objLock = if (objSettings.boolSeparateHomeAndLock) ConditionEvaluator.evaluateMatchingSet(
			objState, WallpaperTarget.LOCK, objConfig.listFolderSets, objConfig.listGeofences, objSettings, objConfig.listUserTokens
		) else null
		val longNow = System.currentTimeMillis()
		val longNext = listOfNotNull(
			getIntervalDeadlineMs(objHome, objSettings.stringCurrentHomeSetId, objSettings.longLastHomeImageChangeMs, longNow),
			getIntervalDeadlineMs(objLock, objSettings.stringCurrentLockSetId, objSettings.longLastLockImageChangeMs, longNow),
			getNextCalendarBoundaryMs(objConfig.listFolderSets, longNow)
		).minOrNull()
		if (longNext == null) {
			cancelAlarm(objContext)
			return
		}

		val objIntent = Intent(objContext, WallpaperAlarmReceiver::class.java).setAction(ACTION_ALARM_TRIGGER)
		val objPending = PendingIntent.getBroadcast(
			objContext, REQUEST_CODE_ALARM, objIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
		)
		val longTrigger = longNext.coerceAtLeast(longNow + longMinimumDelayMs)
		try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !objAlarmManager.canScheduleExactAlarms()) {
				objAlarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longTrigger, objPending)
			} else {
				objAlarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longTrigger, objPending)
			}
		} catch (objException: SecurityException) {
			Log.w(TAG, "[WallpaperAlarmScheduler] Error scheduling exact alarm - ${objException.javaClass.simpleName}: ${objException.message}")
			objAlarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longTrigger, objPending)
		}
	}

	/**
	 * Cancels any scheduled wallpaper alarm.
	 *
	 * :param context: Context instance.
	 * :type context: Context
	 */
	fun cancelAlarm(context: Context) {
		val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
		val intentAlarm = Intent(context, WallpaperAlarmReceiver::class.java).apply {
			action = ACTION_ALARM_TRIGGER
		}
		val pendingIntent = PendingIntent.getBroadcast(
			context,
			REQUEST_CODE_ALARM,
			intentAlarm,
			PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
		)
		if (pendingIntent != null) {
			alarmManager.cancel(pendingIntent)
		}
	}

	/**
	 * Computes a screen's next interval deadline from its own selected set and last rotation.
	 *
	 * @param objSet Set currently matching this screen, if any.
	 * @param stringCurrentSetId ID of the screen's last selected set.
	 * @param longLastChangeMs Last rotation time for this screen.
	 * @param longNowMs Current wall-clock time in milliseconds.
	 * @return Interval deadline, or null if no interval is enabled.
	 */
	internal fun getIntervalDeadlineMs(
		objSet: FolderSet?, stringCurrentSetId: String?, longLastChangeMs: Long, longNowMs: Long
	): Long? {
		if (objSet == null || objSet.intIntervalMinutes <= 0) return null
		val longIntervalMs = objSet.intIntervalMinutes * 60_000L
		return if (objSet.stringId == stringCurrentSetId) {
			if (longLastChangeMs > 0L) longLastChangeMs + longIntervalMs else longNowMs
		} else {
			longNowMs + longIntervalMs
		}
	}

	/**
	 * Finds the next local time boundary where any enabled calendar rule could change.
	 *
	 * @param listSets Configured Folder Sets.
	 * @param longNowMs Current time in milliseconds.
	 * @param objTimeZone Zone used by the rule evaluator.
	 * @return Next start, minute after an inclusive end, midnight, or month boundary, or null.
	 */
	internal fun getNextCalendarBoundaryMs(
		listSets: List<FolderSet>, longNowMs: Long, objTimeZone: java.util.TimeZone = java.util.TimeZone.getDefault()
	): Long? {
		val objNow = Calendar.getInstance(objTimeZone).apply { timeInMillis = longNowMs }
		val listBoundaries = mutableListOf<Long>()
		val listEnabled = listSets.filter { it.boolIsEnabled }
		for (objSet in listEnabled) {
			val objWindow = objSet.timeWindowCondition
			if (!objWindow.boolEnabled) continue
			listBoundaries.add(getNextOccurrenceMs(objNow, objWindow.intStartHour * 60 + objWindow.intStartMinute))
			// The configured final minute belongs to the window.
			listBoundaries.add(getNextOccurrenceMs(objNow, (objWindow.intEndHour * 60 + objWindow.intEndMinute + 1) % 1440))
		}
		if (listEnabled.any { it.listDaysOfWeek.isNotEmpty() }) {
			listBoundaries.add(getNextOccurrenceMs(objNow, 0))
		} else if (listEnabled.any { it.listMonths.isNotEmpty() }) {
			val objMonth = (objNow.clone() as Calendar).apply {
				set(Calendar.DAY_OF_MONTH, 1)
				add(Calendar.MONTH, 1)
				set(Calendar.HOUR_OF_DAY, 0)
				set(Calendar.MINUTE, 0)
				set(Calendar.SECOND, 0)
				set(Calendar.MILLISECOND, 0)
			}
			listBoundaries.add(objMonth.timeInMillis)
		}
		return listBoundaries.minOrNull()
	}

	/**
	 * Calculates the next occurrence of a local minute of day.
	 *
	 * @param objNow Current local calendar time.
	 * @param intMinuteOfDay Minute from midnight.
	 * @return Next occurrence in wall-clock milliseconds.
	 */
	private fun getNextOccurrenceMs(objNow: Calendar, intMinuteOfDay: Int): Long {
		val objTarget = (objNow.clone() as Calendar).apply {
			set(Calendar.HOUR_OF_DAY, intMinuteOfDay / 60)
			set(Calendar.MINUTE, intMinuteOfDay % 60)
			set(Calendar.SECOND, 0)
			set(Calendar.MILLISECOND, 0)
		}
		if (objTarget.timeInMillis <= objNow.timeInMillis) {
			objTarget.add(Calendar.DAY_OF_YEAR, 1)
			// Reapply the target to avoid carrying a DST gap into the next day.
			objTarget.set(Calendar.HOUR_OF_DAY, intMinuteOfDay / 60)
			objTarget.set(Calendar.MINUTE, intMinuteOfDay % 60)
		}
		return objTarget.timeInMillis
	}
}
