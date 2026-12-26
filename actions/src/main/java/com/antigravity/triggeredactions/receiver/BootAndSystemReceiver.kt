package com.antigravity.triggeredactions.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredactions.engine.TriggerDispatcher
import com.antigravity.triggeredactions.scheduler.ActionAlarmScheduler
import com.antigravity.triggeredactions.scheduler.ActionGeofenceScheduler
import com.antigravity.triggeredactions.service.TriggeredMonitorService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Restores geofences, exact alarms, and background monitoring after device boot, app updates, or clock changes.
 */
class BootAndSystemReceiver : BroadcastReceiver() {

	/**
	 * Restores scheduling after an allowed system event.
	 *
	 * @param objContext Android context.
	 * @param objIntent System broadcast carrying the event type.
	 * @return Unit.
	 */
	override fun onReceive(objContext: Context, objIntent: Intent) {
		val stringAction = objIntent.action ?: return
		val boolBoot = stringAction == Intent.ACTION_BOOT_COMPLETED || stringAction == "android.intent.action.QUICKBOOT_POWERON"
		if (!boolBoot && stringAction != Intent.ACTION_MY_PACKAGE_REPLACED &&
			stringAction != Intent.ACTION_TIME_CHANGED && stringAction != Intent.ACTION_TIMEZONE_CHANGED) return
		val objPending = goAsync()
		val objAppCtx = objContext.applicationContext

		CoroutineScope(Dispatchers.IO).launch {
			try {
				val objRepo = ActionsRepository.getInstance(objAppCtx)
				objRepo.ensureLoaded()
				val listSets = objRepo.flowActionSets.value
				val listGeos = objRepo.flowGeofences.value
				val objSettings = objRepo.flowSettings.value

				ActionGeofenceScheduler.synchronizeGeofences(
					objAppCtx,
					listGeos,
					listSets,
					objSettings.boolMasterEngineEnabled,
					objRepo.flowUserTokens.value
				)
				ActionAlarmScheduler.synchronizeTimeTriggers(
					objAppCtx,
					boolRestore = boolBoot || stringAction == Intent.ACTION_MY_PACKAGE_REPLACED,
					boolClockChanged = stringAction == Intent.ACTION_TIME_CHANGED || stringAction == Intent.ACTION_TIMEZONE_CHANGED
				)
				TriggeredMonitorService.synchronizeMonitorService(objAppCtx, listSets, objSettings)

				if (boolBoot) TriggerDispatcher.onDeviceBooted(objAppCtx)
			} catch (objException: Exception) {
				Log.e(
					TAG,
					"[BootAndSystemReceiver] Error handling broadcast $stringAction - ${objException.javaClass.simpleName}: ${objException.message}"
				)
			} finally {
				objPending.finish()
			}
		}
	}

	companion object {
		private const val TAG = "BootAndSystemReceiver"
	}
}
