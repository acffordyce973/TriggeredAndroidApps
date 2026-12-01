package com.antigravity.triggeredactions

import android.app.Application
import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredactions.engine.TriggerDispatcher
import com.antigravity.triggeredactions.notification.ActionNotificationHelper
import com.antigravity.triggeredactions.scheduler.ActionAlarmScheduler
import com.antigravity.triggeredactions.scheduler.ActionGeofenceScheduler
import com.antigravity.triggeredactions.service.TriggeredMonitorService
import com.antigravity.triggeredactions.share.ShareTargetManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Application entrypoint wiring repository configuration changes to background schedulers and monitor services.
 */
class TriggeredActionsApp : Application() {

	private val objAppScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	override fun onCreate() {
		super.onCreate()
		ActionNotificationHelper.ensureChannelsCreated(this)

		val objRepo = ActionsRepository.getInstance(this)
		objRepo.setOnConfigChangedListener { objConfig ->
			ActionGeofenceScheduler.synchronizeGeofences(
				this,
				objConfig.listGeofences,
				objConfig.listActionSets,
				objConfig.objSettings.boolMasterEngineEnabled,
				objConfig.listUserTokens
			)
			ActionAlarmScheduler.synchronizeTimeTriggers(
				this,
				objConfig.listActionSets,
				objConfig.objSettings.boolMasterEngineEnabled
			)
			TriggeredMonitorService.synchronizeMonitorService(
				this,
				objConfig.listActionSets,
				objConfig.objSettings
			)
			ShareTargetManager.synchronizeShareShortcuts(
				this,
				objConfig.listActionSets,
				objConfig.objSettings.boolMasterEngineEnabled
			)
		}

		objAppScope.launch {
			objRepo.ensureLoaded()
			ActionGeofenceScheduler.synchronizeGeofences(
				this@TriggeredActionsApp,
				objRepo.flowGeofences.value,
				objRepo.flowActionSets.value,
				objRepo.flowSettings.value.boolMasterEngineEnabled,
				objRepo.flowUserTokens.value
			)
			ActionAlarmScheduler.synchronizeTimeTriggers(
				this@TriggeredActionsApp,
				objRepo.flowActionSets.value,
				objRepo.flowSettings.value.boolMasterEngineEnabled
			)
			TriggeredMonitorService.synchronizeMonitorService(
				this@TriggeredActionsApp,
				objRepo.flowActionSets.value,
				objRepo.flowSettings.value
			)
			ShareTargetManager.synchronizeShareShortcuts(
				this@TriggeredActionsApp,
				objRepo.flowActionSets.value,
				objRepo.flowSettings.value.boolMasterEngineEnabled
			)
			// Catch-up Device Booted dispatch if OS boot count incremented (handles delayed unlocks or OEM-suppressed BOOT_COMPLETED)
			TriggerDispatcher.onDeviceBooted(this@TriggeredActionsApp)
		}
	}
}
