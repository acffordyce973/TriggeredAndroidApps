package com.antigravity.triggeredactions.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredactions.model.SetTrigger
import com.antigravity.triggeredactions.receiver.AlarmBroadcastReceiver
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.UserToken
import java.util.Calendar
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Schedules exact wakeful alarms for [SetTrigger.TimeScheduleTrigger] rules (both fixed clock times and intervals).
 */
object ActionAlarmScheduler {

	private const val TAG = "ActionAlarmScheduler"

	private const val PREFS = "time_trigger_alarms"
	private const val EXTRA_DEADLINE = "scheduled_deadline"

	/**
	 * Records the rule and deadline needed to restore or cancel a scheduled alarm.
	 *
	 * @property stringSetId Parent set ID.
	 * @property objSchedule Effective trigger with a resolved clock time.
	 * @property longDeadlineMs Scheduled wall-clock deadline.
	 */
	@Serializable
	internal data class TimeTriggerAlarm(
		val stringSetId: String,
		val objSchedule: SetTrigger.TimeScheduleTrigger,
		val longDeadlineMs: Long
	)

	/**
	 * Reconciles persisted alarms against the latest committed configuration.
	 *
	 * @param objContext Android context, after repository initialization.
	 * @param boolRestore Whether to re-register alarms cleared by reboot or update.
	 * @param boolClockChanged Whether to recalculate fixed times after a clock or timezone change.
	 * @return Unit.
	 */
	@Synchronized
	fun synchronizeTimeTriggers(objContext: Context, boolRestore: Boolean = false, boolClockChanged: Boolean = false) {
		val objAlarmMgr = objContext.getSystemService(AlarmManager::class.java) ?: return
		val objConfig = ActionsRepository.getInstance(objContext).getCommittedConfig()
		val objPrefs = objContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
		val mapExisting = readTimeAlarms(objContext)
		val setWanted = mutableSetOf<String>()
		val objEditor = objPrefs.edit()
		val longNow = System.currentTimeMillis()

		for (objSet in objConfig.listActionSets) {
			for (objTrigger in objSet.listTriggers.filterIsInstance<SetTrigger.TimeScheduleTrigger>()) {
				val objIntent = buildTimeAlarmIntent(objContext, objSet.stringId, objTrigger.stringId)
				// Cancel alarms created by releases that identified them with a hash request code.
				val objLegacy = PendingIntent.getBroadcast(
					objContext, "${objSet.stringId}:${objTrigger.stringId}".hashCode(),
					Intent(objIntent).setData(null), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
				)
				objLegacy?.cancel()
				if (!objConfig.objSettings.boolMasterEngineEnabled || !objSet.boolIsEnabled) continue

				val objSchedule = resolveEffectiveSchedule(objTrigger, objConfig.listUserTokens) ?: continue
				val stringKey = objIntent.dataString!!
				val objExisting = mapExisting[stringKey]
				val boolSame = objExisting != null && objExisting.objSchedule == objSchedule &&
					(!boolClockChanged || objSchedule.boolIsInterval)
				val longDeadline = if (boolSame) objExisting.longDeadlineMs else computeNextFireTimeMs(objSchedule, longNow)
				if (longDeadline < 0) continue
				setWanted.add(stringKey)
				val boolPending = PendingIntent.getBroadcast(
					objContext, 0, objIntent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
				) != null
				if (!boolSame || boolRestore || !boolPending) {
					registerTimeAlarm(objContext, objAlarmMgr, objIntent, longDeadline)
					objEditor.putString(stringKey, ActionsRepository.jsonSerializer.encodeToString(TimeTriggerAlarm(objSet.stringId, objSchedule, longDeadline)))
				}
			}
		}
		for ((stringKey, objOld) in mapExisting) {
			if (stringKey in setWanted) continue
			val objIntent = buildTimeAlarmIntent(objContext, objOld.stringSetId, objOld.objSchedule.stringId)
			PendingIntent.getBroadcast(objContext, 0, objIntent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.cancel()
			objEditor.remove(stringKey)
		}
		objEditor.apply()
	}

	/**
	 * Claims a current alarm delivery and schedules its next occurrence.
	 *
	 * @param objContext Android application context, after repository initialization.
	 * @param objIntent Delivery intent carrying rule identity and deadline.
	 * @return True when a current enabled schedule produced the delivery.
	 */
	@Synchronized
	fun advanceTimeAlarm(objContext: Context, objIntent: Intent): Boolean {
		val stringKey = objIntent.dataString ?: return false
		val objOld = readTimeAlarms(objContext)[stringKey] ?: return false
		if (objIntent.getLongExtra(EXTRA_DEADLINE, -1L) != objOld.longDeadlineMs) return false
		val objConfig = ActionsRepository.getInstance(objContext).getCommittedConfig()
		if (!objConfig.objSettings.boolMasterEngineEnabled) return false
		val objSet = objConfig.listActionSets.find { it.boolIsEnabled && it.stringId == objOld.stringSetId } ?: return false
		val objTrigger = objSet.listTriggers.filterIsInstance<SetTrigger.TimeScheduleTrigger>()
			.find { it.stringId == objOld.objSchedule.stringId } ?: return false
		val objCurrent = resolveEffectiveSchedule(objTrigger, objConfig.listUserTokens)
		if (objCurrent != objOld.objSchedule) return false
		val objAlarmMgr = objContext.getSystemService(AlarmManager::class.java) ?: return false
		val longDeadline = computeNextFireTimeMs(objOld.objSchedule, System.currentTimeMillis())
		if (longDeadline > 0L) {
			registerTimeAlarm(objContext, objAlarmMgr, objIntent, longDeadline)
			objContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
				.putString(stringKey, ActionsRepository.jsonSerializer.encodeToString(objOld.copy(longDeadlineMs = longDeadline))).apply()
		}
		return true
	}

	/**
	 * Resolves only the fields that affect the trigger's alarm deadline.
	 *
	 * @param objTrigger Stored time trigger.
	 * @param listTokens Current configuration tokens.
	 * @return Normalized schedule, or null for an unresolved time token.
	 */
	internal fun resolveEffectiveSchedule(objTrigger: SetTrigger.TimeScheduleTrigger, listTokens: List<UserToken>): SetTrigger.TimeScheduleTrigger? {
		if (objTrigger.boolIsInterval) return SetTrigger.TimeScheduleTrigger(
			stringId = objTrigger.stringId, boolIsInterval = true, intIntervalMinutes = objTrigger.intIntervalMinutes.coerceAtLeast(1)
		)
		val (intHour, intMinute) = if (objTrigger.stringTimeToken.isNotBlank()) {
			TokenKeyHelper.resolveTimeToken(objTrigger.stringTimeToken, listTokens) ?: return null
		} else {
			objTrigger.intHour.coerceIn(0, 23) to objTrigger.intMinute.coerceIn(0, 59)
		}
		return SetTrigger.TimeScheduleTrigger(
			stringId = objTrigger.stringId, intHour = intHour, intMinute = intMinute,
			listDaysOfWeek = objTrigger.listDaysOfWeek.distinct().sorted()
		)
	}

	/**
	 * Reads the small index of alarms previously registered by this installation.
	 *
	 * @param objContext Android context.
	 * @return Persisted alarms keyed by their intent URI.
	 */
	private fun readTimeAlarms(objContext: Context): Map<String, TimeTriggerAlarm> {
		return objContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.mapNotNull { (stringKey, objValue) ->
			val stringJson = objValue as? String ?: return@mapNotNull null
			try {
				stringKey to ActionsRepository.jsonSerializer.decodeFromString<TimeTriggerAlarm>(stringJson)
			} catch (objException: IllegalArgumentException) {
				Log.e(TAG, "[ActionAlarmScheduler] Error reading saved alarm - ${objException.javaClass.simpleName}: ${objException.message}")
				null
			}
		}.toMap()
	}

	/**
	 * Computes the next epoch millisecond timestamp when [objTrigger] should fire after [longNowMs].
	 *
	 * @param objTrigger Time schedule trigger configuration.
	 * @param longNowMs Current epoch time in milliseconds.
	 * @param listUserTokens Configured user tokens for resolving optional `TIME` token references.
	 * @return Next trigger epoch timestamp in milliseconds, or `-1L` if disabled or referencing an `[undefined]` time token.
	 */
	fun computeNextFireTimeMs(
		objTrigger: SetTrigger.TimeScheduleTrigger,
		longNowMs: Long,
		listUserTokens: List<UserToken> = emptyList()
	): Long {
		val objSchedule = resolveEffectiveSchedule(objTrigger, listUserTokens) ?: return -1L
		if (objSchedule.boolIsInterval) return longNowMs + objSchedule.intIntervalMinutes * 60_000L

		val objBaseCal = Calendar.getInstance().apply { timeInMillis = longNowMs }
		for (intDayOffset in 0..7) {
			val objCandidate = (objBaseCal.clone() as Calendar).apply {
				add(Calendar.DAY_OF_YEAR, intDayOffset)
				set(Calendar.HOUR_OF_DAY, objSchedule.intHour)
				set(Calendar.MINUTE, objSchedule.intMinute)
				set(Calendar.SECOND, 0)
				set(Calendar.MILLISECOND, 0)
			}

			if (objCandidate.timeInMillis <= longNowMs) continue

			val intCalDow = objCandidate.get(Calendar.DAY_OF_WEEK)
			val intIsoDow = if (intCalDow == Calendar.SUNDAY) 7 else intCalDow - 1
			if (objSchedule.listDaysOfWeek.isEmpty() || intIsoDow in objSchedule.listDaysOfWeek) {
				return objCandidate.timeInMillis
			}
		}
		return -1L
	}

	/**
	 * Constructs the stable identity of one alarm, independently of extras or hash collisions.
	 *
	 * @param objContext Android context.
	 * @param stringSetId Parent set ID.
	 * @param stringTriggerId Trigger ID within the set.
	 * @return Explicit alarm delivery intent.
	 */
	private fun buildTimeAlarmIntent(objContext: Context, stringSetId: String, stringTriggerId: String): Intent {
		return Intent(objContext, AlarmBroadcastReceiver::class.java).apply {
			action = AlarmBroadcastReceiver.ACTION_TIME_TRIGGER
			data = Uri.Builder().scheme("triggered-actions").authority("time").appendPath(stringSetId).appendPath(stringTriggerId).build()
			putExtra(AlarmBroadcastReceiver.EXTRA_SET_ID, stringSetId)
			putExtra(AlarmBroadcastReceiver.EXTRA_TRIGGER_ID, stringTriggerId)
		}
	}

	/**
	 * Registers an alarm and attaches the expected deadline for stale-delivery detection.
	 *
	 * @param objContext Android context.
	 * @param objAlarmMgr System alarm service.
	 * @param objIntent Explicit trigger intent.
	 * @param longDeadline Wall-clock timestamp in milliseconds.
	 * @return Unit.
	 */
	private fun registerTimeAlarm(objContext: Context, objAlarmMgr: AlarmManager, objIntent: Intent, longDeadline: Long) {
		val objPi = PendingIntent.getBroadcast(
			objContext, 0, Intent(objIntent).putExtra(EXTRA_DEADLINE, longDeadline),
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
		)
		scheduleExactSafe(objAlarmMgr, longDeadline, objPi)
	}

	/**
	 * Schedules the best permitted wakeup alarm for a time trigger.
	 *
	 * @param objAlarmMgr System alarm service.
	 * @param longTriggerAtMs Scheduled wall-clock timestamp.
	 * @param objPendingIntent Broadcast delivered at the deadline.
	 * @return Unit.
	 */

	private fun scheduleExactSafe(
		objAlarmMgr: AlarmManager,
		longTriggerAtMs: Long,
		objPendingIntent: PendingIntent
	) {
		try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !objAlarmMgr.canScheduleExactAlarms()) {
				objAlarmMgr.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longTriggerAtMs, objPendingIntent)
			} else {
				objAlarmMgr.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longTriggerAtMs, objPendingIntent)
			}
		} catch (objException: SecurityException) {
			Log.e(
				TAG,
				"[ActionAlarmScheduler] SecurityException scheduling exact alarm - ${objException.javaClass.simpleName}: ${objException.message}"
			)
			objAlarmMgr.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longTriggerAtMs, objPendingIntent)
		}
	}
}
