package com.antigravity.triggeredactions.engine

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredactions.model.ActionSet
import com.antigravity.triggeredactions.model.BatteryThresholdOperator
import com.antigravity.triggeredactions.model.CallEventDirection
import com.antigravity.triggeredactions.model.ChargingSourceFilter
import com.antigravity.triggeredactions.model.DndConditionMode
import com.antigravity.triggeredactions.model.GeofenceArea
import com.antigravity.triggeredactions.model.GeofenceTransitionMode
import com.antigravity.triggeredactions.model.LiveDeviceState
import com.antigravity.triggeredactions.model.MissedCallFilter
import com.antigravity.triggeredactions.model.NotificationDismissReason
import com.antigravity.triggeredactions.model.RingerModeFilter
import com.antigravity.triggeredactions.model.SetAction
import com.antigravity.triggeredactions.model.SetCondition
import com.antigravity.triggeredactions.model.SetTrigger
import com.antigravity.triggeredactions.model.TextMatchMode
import com.antigravity.triggeredactions.model.TriggerEventContext
import com.antigravity.triggeredactions.model.VolumeChannel
import com.antigravity.triggeredactions.receiver.AlarmBroadcastReceiver
import com.antigravity.triggeredactions.service.TriggeredExecutionService
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.UserToken
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Central event router matching incoming system events against enabled [ActionSet] triggers,
 * evaluating `AND`/`OR` conditions, enforcing set cooldowns, populating unified `{trigger*}` and
 * `{device_*}` context tokens, and dispatching sequences to [TriggeredExecutionService].
 */
object TriggerDispatcher {

	private const val TAG = "TriggerDispatcher"
	private val mapLastTriggeredAtMs = ConcurrentHashMap<String, Long>()

	/**
	 * Executes a specific [ActionSet] immediately for manual user testing, bypassing trigger/condition checks.
	 *
	 * @param objContext Android context.
	 * @param objSet Target [ActionSet] to run.
	 */
	fun executeManualTestRun(objContext: Context, objSet: ActionSet) {
		val objRepo = ActionsRepository.getInstance(objContext)
		val objState = DeviceStateCollector.refreshDeviceState(objContext)
		val objManualContext = enrichWithDeviceState(
			TriggerEventContext(
				stringTriggerType = "Manual Test",
				stringTriggerSummary = "Manual Test Run",
				stringTriggerOption = "Manual"
			),
			objState,
			objRepo.flowGeofences.value
		)
		TriggeredExecutionService.enqueueActionSet(objContext, objSet, objManualContext)
	}

	/**
	 * Evaluates an authenticated external request using the current rule and device conditions.
	 *
	 * @param objContext Android application context.
	 * @param stringSetId Requested set ID, which takes precedence over the name.
	 * @param stringSetName Unique configured name, used when no ID was supplied.
	 * @return Unit. Unknown, disabled, and ineligible rules are ignored.
	 */
	suspend fun dispatchExternalInvocation(objContext: Context, stringSetId: String, stringSetName: String) {
		val objRepo = ActionsRepository.getInstance(objContext)
		objRepo.ensureLoaded()
		val objSettings = objRepo.flowSettings.value
		val objSet = findExternallyInvocableSet(
			objSettings.boolMasterEngineEnabled, objRepo.flowActionSets.value, stringSetId, stringSetName
		) ?: return

		if (objSet.listConditions.any { it is SetCondition.GeofenceCondition }) {
			DeviceStateCollector.ensureCachedLocationAvailable(objContext)
		}
		val objState = DeviceStateCollector.refreshDeviceState(objContext)
		val listGeofences = objRepo.flowGeofences.value
		val objEvent = enrichWithDeviceState(
			TriggerEventContext(
				stringTriggerType = "External Invocation",
				stringTriggerSummary = "External Invocation",
				stringTriggerOption = objSet.stringName
			),
			objState,
			listGeofences
		)
		if (!ConditionEvaluator.evaluateSetConditions(
				objSet, objState, listGeofences, objEvent, objSettings.boolIgnoreUnsupportedConditions,
				objRepo.flowUserTokens.value
			)
		) return

		// A location lookup may have suspended while the user paused or edited the rule.
		if (!objRepo.flowSettings.value.boolMasterEngineEnabled ||
			objRepo.flowActionSets.value.none { it == objSet }) return
		val longNow = System.currentTimeMillis()
		var boolClaimed = false
		mapLastTriggeredAtMs.compute(objSet.stringId) { _, longPrevious ->
			if (longPrevious == null || longNow - longPrevious >= objSet.intCooldownSeconds * 1000L) {
				boolClaimed = true
				longNow
			} else {
				longPrevious
			}
		}
		if (boolClaimed) TriggeredExecutionService.enqueueActionSet(objContext, objSet, objEvent)
	}

	/**
	 * Finds a locally authorized and enabled rule for an external request.
	 *
	 * @param boolMasterEnabled Whether the automation engine is active.
	 * @param listSets Currently configured Action Sets.
	 * @param stringSetId Requested ID.
	 * @param stringSetName Name used only when the ID is blank.
	 * @return Matching eligible [ActionSet], or null for missing or ambiguous matches.
	 */
	internal fun findExternallyInvocableSet(
		boolMasterEnabled: Boolean, listSets: List<ActionSet>, stringSetId: String, stringSetName: String
	): ActionSet? {
		if (!boolMasterEnabled) return null
		val objMatch = if (stringSetId.isNotBlank()) {
			listSets.singleOrNull { it.stringId == stringSetId }
		} else {
			listSets.singleOrNull { stringSetName.isNotBlank() && it.stringName.equals(stringSetName, ignoreCase = true) }
		}
		return objMatch?.takeIf { it.boolIsEnabled && it.boolAllowExternalInvocation }
	}


	// ---- Live Device Snapshot Enrichment ----

	private fun enrichWithDeviceState(
		objBase: TriggerEventContext,
		objState: LiveDeviceState,
		listGeofences: List<GeofenceArea>
	): TriggerEventContext {
		val stringCharging = if (objState.boolIsCharging) objState.chargingSource.name else "Discharging"
		val stringWifi = if (objState.boolWifiConnected) objState.stringWifiSsid.ifBlank { "Connected" } else "Disconnected"
		val stringBt = objState.setConnectedBluetoothNames.joinToString(", ").ifBlank { "None" }
		val listActiveGeoNames = listGeofences.filter { objGeo ->
			objState.setActiveGeofenceIds.contains(objGeo.stringId) || (
				objState.doubleLatitude != null && objState.doubleLongitude != null &&
					ConditionEvaluator.computeDistanceMeters(
						objState.doubleLatitude,
						objState.doubleLongitude,
						objGeo.doubleLatitude,
						objGeo.doubleLongitude
					) <= objGeo.floatRadiusMeters
				)
		}.map { it.stringName }
		val stringLocation = listActiveGeoNames.joinToString(", ").ifBlank { "Outside" }
		val stringDnd = when (objState.intDndFilter) {
			NotificationManager.INTERRUPTION_FILTER_ALL -> "Off"
			NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "Priority"
			NotificationManager.INTERRUPTION_FILTER_ALARMS -> "Alarms"
			NotificationManager.INTERRUPTION_FILTER_NONE -> "Total Silence"
			else -> "Unknown"
		}

		return objBase.copy(
			intBatteryPercent = if (objBase.intBatteryPercent >= 0) objBase.intBatteryPercent else objState.intBatteryPercent,
			stringDeviceCharging = objBase.stringDeviceCharging.ifBlank { stringCharging },
			stringWifiSsid = objBase.stringWifiSsid.ifBlank { stringWifi },
			stringDeviceBluetooth = objBase.stringDeviceBluetooth.ifBlank { stringBt },
			stringDeviceLocation = objBase.stringDeviceLocation.ifBlank { stringLocation },
			stringForegroundPackage = objBase.stringForegroundPackage.ifBlank { objState.stringCurrentForegroundPackage },
			stringDeviceDnd = objBase.stringDeviceDnd.ifBlank { stringDnd }
		)
	}


	// ---- Event Entrypoints ----

	/**
	 * Evaluates all enabled [ActionSet]s against a custom [triggerMatcher] predicate.
	 *
	 * @param objContext Android context.
	 * @param objBaseEvent Base event context from the receiver/listener.
	 * @param triggerMatcher Predicate returning non-null enriched [TriggerEventContext] when a [SetTrigger] matches.
	 */
	suspend fun dispatchEvent(
		objContext: Context,
		objBaseEvent: TriggerEventContext,
		triggerMatcher: (SetTrigger, TriggerEventContext) -> TriggerEventContext?
	) {
		try {
			val objRepo = ActionsRepository.getInstance(objContext)
			objRepo.ensureLoaded()
			val objSettings = objRepo.flowSettings.value
			if (!objSettings.boolMasterEngineEnabled) return

			val listSets = objRepo.flowActionSets.value.filter { it.boolIsEnabled }
			if (listSets.isEmpty()) return

			val listGeofences = objRepo.flowGeofences.value
			val listUserTokens = objRepo.flowUserTokens.value
			var objLazyState: LiveDeviceState? = null
			var objLazyEnrichedBase: TriggerEventContext? = null

			val longNow = System.currentTimeMillis()
			for (objSet in listSets) {
				if (objSet.intCooldownSeconds > 0) {
					val longLast = mapLastTriggeredAtMs[objSet.stringId] ?: 0L
					if (longNow - longLast < objSet.intCooldownSeconds * 1000L) {
						continue
					}
				}

				var objMatchedContext: TriggerEventContext? = null
				for (objTrigger in objSet.listTriggers) {
					val objCandidate = triggerMatcher(objTrigger, objLazyEnrichedBase ?: objBaseEvent)
					if (objCandidate != null) {
						val objState = objLazyState ?: DeviceStateCollector.refreshDeviceState(objContext).also { objLazyState = it }
						val objEnriched = if (objLazyEnrichedBase == null) {
							enrichWithDeviceState(objCandidate, objState, listGeofences).also {
								objLazyEnrichedBase = enrichWithDeviceState(objBaseEvent, objState, listGeofences)
							}
						} else {
							objCandidate
						}
						val stringGeoResolved = if (objEnriched.stringGeofenceId.isNotBlank() && objEnriched.stringGeofenceName.isBlank()) {
							listGeofences.find { it.stringId == objEnriched.stringGeofenceId }?.stringName.orEmpty()
						} else {
							objEnriched.stringGeofenceName
						}
						val stringResolvedOption = if (objTrigger is SetTrigger.GeofenceTrigger && stringGeoResolved.isNotBlank()) {
							stringGeoResolved
						} else {
							objEnriched.stringTriggerOption
						}
						val stringResolvedTitle = if (objTrigger is SetTrigger.GeofenceTrigger && stringGeoResolved.isNotBlank()) {
							stringGeoResolved
						} else {
							objEnriched.stringTriggerTitle
						}
						val stringGeoSummary = if (objTrigger is SetTrigger.GeofenceTrigger && stringGeoResolved.isNotBlank()) {
							val stringDir = objEnriched.stringTriggerFilter.ifBlank { objTrigger.transitionMode.name }
							"$stringDir $stringGeoResolved"
						} else {
							""
						}
						objMatchedContext = objEnriched.copy(
							stringGeofenceName = stringGeoResolved,
							stringTriggerOption = stringResolvedOption,
							stringTriggerTitle = stringResolvedTitle,
							stringTriggerSummary = objEnriched.stringTriggerSummary.ifBlank {
								stringGeoSummary.ifBlank {
									ContextTemplateEngine.getTriggerSummary(objTrigger, listGeofences, listUserTokens)
								}
							}
						)
						break
					}
				}

				if (objMatchedContext == null) continue

				var objState = objLazyState ?: DeviceStateCollector.refreshDeviceState(objContext).also { objLazyState = it }
				if (objState.doubleLatitude == null && objSet.listConditions.any { it is SetCondition.GeofenceCondition }) {
					DeviceStateCollector.ensureCachedLocationAvailable(objContext)
					objState = DeviceStateCollector.refreshDeviceState(objContext).also { objLazyState = it }
				}
				val boolConditionsMet = ConditionEvaluator.evaluateSetConditions(
					objSet = objSet,
					objState = objState,
					listGeofences = listGeofences,
					objEventContext = objMatchedContext,
					boolIgnoreUnsupported = objSettings.boolIgnoreUnsupportedConditions,
					listUserTokens = listUserTokens
				)

				if (boolConditionsMet) {
					mapLastTriggeredAtMs[objSet.stringId] = longNow
					TriggeredExecutionService.enqueueActionSet(objContext, objSet, objMatchedContext)
				}
			}
		} catch (objException: Exception) {
			Log.e(
				TAG,
				"[TriggerDispatcher] Error dispatching event ${objBaseEvent.stringTriggerType} - ${objException.javaClass.simpleName}: ${objException.message}"
			)
		}
	}

	/**
	 * Dispatches a Geofence enter/exit boundary event.
	 */
	suspend fun onGeofenceTransition(
		objContext: Context,
		listGeofenceIds: List<String>,
		boolEntered: Boolean
	) {
		val stringTransition = if (boolEntered) "Entered" else "Exited"
		for (stringGeoId in listGeofenceIds) {
			val objBase = TriggerEventContext(
				stringTriggerType = "Geofence Location",
				stringTriggerFilter = stringTransition,
				stringGeofenceId = stringGeoId
			)
			val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
			dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
				if (objTrigger is SetTrigger.GeofenceTrigger &&
					(objTrigger.stringGeofenceId.isBlank() ||
						stringGeoId in TokenKeyHelper.expandGeofenceSelection(objTrigger.stringGeofenceId, listUserTokens))
				) {
					val boolDirMatch = when (objTrigger.transitionMode) {
						GeofenceTransitionMode.ENTER -> boolEntered
						GeofenceTransitionMode.EXIT -> !boolEntered
						GeofenceTransitionMode.BOTH -> true
					}
					if (boolDirMatch) objCtx else null
				} else null
			}
		}
	}

	/**
	 * Dispatches a scheduled exact time or interval alarm trigger.
	 */
	suspend fun onTimeAlarmFired(
		objContext: Context,
		stringTargetSetId: String,
		stringTargetTriggerId: String
	) {
		val objRepo = ActionsRepository.getInstance(objContext)
		objRepo.ensureLoaded()
		if (!objRepo.flowSettings.value.boolMasterEngineEnabled) return

		val objSet = objRepo.flowActionSets.value.find { it.stringId == stringTargetSetId && it.boolIsEnabled } ?: return
		val objTrigger = objSet.listTriggers.filterIsInstance<SetTrigger.TimeScheduleTrigger>()
			.find { it.stringId == stringTargetTriggerId } ?: return

		val listGeofences = objRepo.flowGeofences.value
		val listUserTokens = objRepo.flowUserTokens.value
		if (objSet.listConditions.any { it is SetCondition.GeofenceCondition }) {
			DeviceStateCollector.ensureCachedLocationAvailable(objContext)
		}
		val objState = DeviceStateCollector.refreshDeviceState(objContext)
		val stringTimeOption = if (objTrigger.boolIsInterval) {
			"Every ${objTrigger.intIntervalMinutes}m"
		} else if (objTrigger.stringTimeToken.isNotBlank()) {
			val pairTime = TokenKeyHelper.resolveTimeToken(objTrigger.stringTimeToken, listUserTokens)
			if (pairTime != null) String.format(Locale.US, "%02d:%02d", pairTime.first, pairTime.second)
			else objTrigger.stringTimeToken
		} else {
			String.format(Locale.US, "%02d:%02d", objTrigger.intHour, objTrigger.intMinute)
		}
		val objCtx = enrichWithDeviceState(
			TriggerEventContext(
				stringTriggerType = "Time Schedule",
				stringTriggerSummary = ContextTemplateEngine.getTriggerSummary(objTrigger, listGeofences, listUserTokens),
				stringTriggerOption = stringTimeOption
			),
			objState,
			listGeofences
		)

		if (ConditionEvaluator.evaluateSetConditions(
				objSet = objSet,
				objState = objState,
				listGeofences = listGeofences,
				objEventContext = objCtx,
				boolIgnoreUnsupported = objRepo.flowSettings.value.boolIgnoreUnsupportedConditions,
				listUserTokens = listUserTokens
			)
		) {
			TriggeredExecutionService.enqueueActionSet(objContext, objSet, objCtx)
		}
	}

	/**
	 * Dispatches Screen On / Screen Off events.
	 */
	suspend fun onScreenStateChanged(objContext: Context, boolScreenOn: Boolean) {
		val objBase = TriggerEventContext(
			stringTriggerType = if (boolScreenOn) "Screen On" else "Screen Off",
			stringTriggerSummary = if (boolScreenOn) "Screen Turned On" else "Screen Turned Off",
			stringTriggerOption = if (boolScreenOn) "On" else "Off"
		)
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.ScreenStateTrigger && objTrigger.boolOnScreenOn == boolScreenOn) objCtx else null
		}
	}

	/**
	 * Dispatches Device Unlocked / Device Locked events.
	 */
	suspend fun onDeviceLockChanged(objContext: Context, boolUnlocked: Boolean) {
		val objBase = TriggerEventContext(
			stringTriggerType = if (boolUnlocked) "Device Unlocked" else "Device Locked",
			stringTriggerSummary = if (boolUnlocked) "Device Unlocked" else "Device Locked",
			stringTriggerOption = if (boolUnlocked) "Unlocked" else "Locked"
		)
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.DeviceLockTrigger && objTrigger.boolOnUnlocked == boolUnlocked) objCtx else null
		}
	}

	/**
	 * Dispatches Charger Connected / Disconnected events, exposing the actual live [chargingSource]
	 * (`AC`, `USB`, `WIRELESS`, `DOCK`, or `Unplugged`) in `{trigger_option}` even when the rule is set to `ANY`.
	 */
	suspend fun onChargingStateChanged(
		objContext: Context,
		boolConnected: Boolean,
		chargingSource: ChargingSourceFilter
	) {
		val stringLiveOption = if (boolConnected) chargingSource.name else "Unplugged"
		val objBase = TriggerEventContext(
			stringTriggerType = if (boolConnected) "Charging" else "Discharging",
			stringTriggerSummary = if (boolConnected) "Charger Connected ($stringLiveOption)" else "Charger Disconnected",
			stringTriggerOption = stringLiveOption
		)
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.ChargingStateTrigger && objTrigger.boolOnChargingConnected == boolConnected) {
				val boolSourceOk = !boolConnected ||
					objTrigger.sourceFilter == ChargingSourceFilter.ANY ||
					objTrigger.sourceFilter == chargingSource
				if (boolSourceOk) objCtx else null
			} else null
		}
	}

	/**
	 * Dispatches Battery Level edge crossings (`intPreviousPct` -> `intCurrentPct`).
	 */
	suspend fun onBatteryLevelChanged(objContext: Context, intPreviousPct: Int, intCurrentPct: Int) {
		if (intPreviousPct == intCurrentPct) return
		val objBase = TriggerEventContext(
			stringTriggerType = "Battery Status",
			stringTriggerSummary = "Battery at $intCurrentPct%",
			stringTriggerOption = "$intCurrentPct%",
			stringMatchedValue = "$intCurrentPct%",
			intBatteryPercent = intCurrentPct
		)
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.BatteryStatusTrigger) {
				val intTarget = if (objTrigger.stringBatteryPercentToken.isNotBlank()) {
					val doubleResolved = TokenKeyHelper.resolveNumberToken(objTrigger.stringBatteryPercentToken, listUserTokens)
						?: return@dispatchEvent null
					doubleResolved.toInt().coerceIn(0, 100)
				} else {
					objTrigger.intBatteryPercent
				}
				val boolEdgeHit = when (objTrigger.thresholdOperator) {
					BatteryThresholdOperator.DROPS_AT_OR_BELOW,
					BatteryThresholdOperator.LESS_THAN_OR_EQUAL -> intPreviousPct > intTarget && intCurrentPct <= intTarget
					BatteryThresholdOperator.RISES_AT_OR_ABOVE,
					BatteryThresholdOperator.GREATER_THAN_OR_EQUAL -> intPreviousPct < intTarget && intCurrentPct >= intTarget
					BatteryThresholdOperator.EQUALS -> intCurrentPct == intTarget
				}
				if (boolEdgeHit) {
					objCtx.copy(stringTriggerFilter = "${objTrigger.thresholdOperator.name} $intTarget%")
				} else null
			} else null
		}
	}

	/**
	 * Dispatches Wi-Fi connection / disconnection transitions.
	 */
	suspend fun onWifiChanged(objContext: Context, boolConnected: Boolean, stringSsid: String) {
		val objBase = TriggerEventContext(
			stringTriggerType = if (boolConnected) "Wi-Fi Connected" else "Wi-Fi Disconnected",
			stringTriggerSummary = if (boolConnected) "Wi-Fi Connected ($stringSsid)" else "Wi-Fi Disconnected",
			stringTriggerOption = if (boolConnected) "Connected" else "Disconnected",
			stringTriggerFilter = stringSsid,
			stringTriggerTitle = stringSsid,
			stringWifiSsid = stringSsid
		)
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.WifiTrigger && objTrigger.boolOnConnected == boolConnected) {
				val objMatch = ContextTemplateEngine.evaluateTextMatch(
					stringSsid,
					objTrigger.ssidMatchMode,
					objTrigger.stringSsidFilter,
					listUserTokens
				)
				if (objMatch.boolMatched) objCtx.copy(stringMatchedValue = objMatch.stringPrimaryMatch.ifBlank { stringSsid }) else null
			} else null
		}
	}

	/**
	 * Dispatches Mobile Data connection / disconnection transitions.
	 */
	suspend fun onMobileDataChanged(objContext: Context, boolConnected: Boolean, boolIsRoaming: Boolean) {
		val stringLiveOption = when {
			!boolConnected -> "Disconnected"
			boolIsRoaming -> "Roaming"
			else -> "Not Roaming"
		}
		val objBase = TriggerEventContext(
			stringTriggerType = if (boolConnected) "Mobile Data Connected" else "Mobile Data Disconnected",
			stringTriggerSummary = if (boolConnected) "Mobile Data Connected ($stringLiveOption)" else "Mobile Data Disconnected",
			stringTriggerOption = stringLiveOption
		)
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.MobileDataTrigger && objTrigger.boolOnConnected == boolConnected) {
				if (boolConnected && objTrigger.boolRequireNotRoaming && boolIsRoaming) null else objCtx
			} else null
		}
	}

	/**
	 * Dispatches Bluetooth ACL device connection / disconnection transitions.
	 */
	suspend fun onBluetoothChanged(
		objContext: Context,
		boolConnected: Boolean,
		stringDeviceName: String,
		stringDeviceMac: String
	) {
		val stringDisplay = stringDeviceName.ifBlank { stringDeviceMac }
		val objBase = TriggerEventContext(
			stringTriggerType = if (boolConnected) "Bluetooth Connected" else "Bluetooth Disconnected",
			stringTriggerSummary = if (boolConnected) "BT Connected: $stringDisplay" else "BT Disconnected: $stringDisplay",
			stringTriggerOption = if (boolConnected) "Connected" else "Disconnected",
			stringTriggerFilter = stringDisplay,
			stringTriggerTitle = stringDisplay,
			stringTriggerSource = stringDeviceMac
		)
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.BluetoothTrigger && objTrigger.boolOnConnected == boolConnected) {
				val objNameMatch = ContextTemplateEngine.evaluateTextMatch(
					stringDeviceName,
					objTrigger.deviceMatchMode,
					objTrigger.stringDeviceNameOrMac,
					listUserTokens
				)
				val objMacMatch = ContextTemplateEngine.evaluateTextMatch(
					stringDeviceMac,
					objTrigger.deviceMatchMode,
					objTrigger.stringDeviceNameOrMac,
					listUserTokens
				)
				if (objNameMatch.boolMatched || objMacMatch.boolMatched) objCtx else null
			} else null
		}
	}

	/**
	 * Dispatches Media Session playback start/stop/track-change events.
	 */
	suspend fun onMediaPlaybackEvent(
		objContext: Context,
		boolPlaybackActive: Boolean,
		boolIsTrackChangeOnly: Boolean,
		stringPackage: String,
		stringTitle: String,
		stringArtist: String
	) {
		val stringTrackSummary = listOf(stringTitle, stringArtist).filter { it.isNotBlank() }.joinToString(" - ")
		val objBase = TriggerEventContext(
			stringTriggerType = if (boolPlaybackActive) "Media Playing" else "Media Stopped",
			stringTriggerSummary = if (boolPlaybackActive) "Media Playing ($stringTitle)" else "Media Stopped",
			stringTriggerOption = stringPackage,
			stringTriggerFilter = stringTrackSummary,
			stringTriggerTitle = stringTitle,
			stringTriggerText = stringArtist,
			stringTriggerSource = stringPackage
		)
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.MediaPlaybackTrigger) {
				val boolStateOk = if (boolIsTrackChangeOnly) {
					objTrigger.boolOnTrackChanged && boolPlaybackActive
				} else {
					objTrigger.boolOnPlaybackStarted == boolPlaybackActive
				}
				if (!boolStateOk) return@dispatchEvent null
				val listAllowedMediaPkgs = TokenKeyHelper.expandCommaOrTokenPattern(objTrigger.stringAppPackage, listUserTokens)
				if (listAllowedMediaPkgs.isNotEmpty() && !listAllowedMediaPkgs.any { it.equals(stringPackage, ignoreCase = true) }) {
					return@dispatchEvent null
				}
				val stringCombinedMeta = "$stringTitle $stringArtist".trim()
				val objMatch = ContextTemplateEngine.evaluateTextMatch(
					stringCombinedMeta,
					objTrigger.textMatchMode,
					objTrigger.stringTrackOrArtistFilter,
					listUserTokens
				)
				if (objMatch.boolMatched) {
					objCtx.copy(
						stringMatchedValue = objMatch.stringPrimaryMatch,
						listRegexGroups = objMatch.listCaptureGroups
					)
				} else null
			} else null
		}
	}

	/**
	 * Dispatches Incoming Call ringing events.
	 */
	suspend fun onIncomingCall(
		objContext: Context,
		stringPhoneNumber: String,
		stringContactName: String,
		boolInContacts: Boolean,
		boolIsStarred: Boolean
	) {
		val stringDisplay = stringContactName.ifBlank { stringPhoneNumber.ifBlank { "Unknown" } }
		val stringContactOption = when {
			boolIsStarred -> "Starred"
			boolInContacts -> "In Contacts"
			else -> "Not in Contacts"
		}
		val objBase = TriggerEventContext(
			stringTriggerType = "Incoming Phone Call",
			stringTriggerSummary = "Incoming Call from $stringDisplay",
			stringTriggerOption = stringContactOption,
			stringTriggerFilter = stringDisplay,
			stringTriggerTitle = stringDisplay,
			stringTriggerSource = stringPhoneNumber,
			stringCallerOrSenderNumber = stringPhoneNumber,
			stringContactName = stringContactName,
			boolIsInContacts = boolInContacts,
			boolIsStarredContact = boolIsStarred
		)
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.IncomingCallTrigger &&
				ContextTemplateEngine.matchesContactFilter(
					objTrigger.contactFilterMode,
					stringPhoneNumber,
					boolInContacts,
					boolIsStarred,
					objTrigger.stringNumberOrRegex
				)
			) objCtx else null
		}
	}

	/**
	 * Dispatches Missed / Declined Call events.
	 */
	suspend fun onMissedCall(
		objContext: Context,
		stringPhoneNumber: String,
		stringContactName: String,
		boolInContacts: Boolean,
		boolIsStarred: Boolean,
		boolRejectedByUser: Boolean
	) {
		val stringDisplay = stringContactName.ifBlank { stringPhoneNumber.ifBlank { "Unknown" } }
		val objBase = TriggerEventContext(
			stringTriggerType = "Missed Call",
			stringTriggerSummary = "Missed Call from $stringDisplay",
			stringTriggerOption = if (boolRejectedByUser) "Rejected" else "Missed",
			stringTriggerFilter = stringDisplay,
			stringTriggerTitle = stringDisplay,
			stringTriggerSource = stringPhoneNumber,
			stringCallerOrSenderNumber = stringPhoneNumber,
			stringContactName = stringContactName,
			boolIsInContacts = boolInContacts,
			boolIsStarredContact = boolIsStarred
		)
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.MissedCallTrigger) {
				val boolSubTypeOk = when (objTrigger.missedCallFilter) {
					MissedCallFilter.ANY_UNANSWERED -> true
					MissedCallFilter.MISSED_RANG_OUT_ONLY -> !boolRejectedByUser
					MissedCallFilter.REJECTED_BY_USER_ONLY -> boolRejectedByUser
				}
				if (boolSubTypeOk && ContextTemplateEngine.matchesContactFilter(
						objTrigger.contactFilterMode,
						stringPhoneNumber,
						boolInContacts,
						boolIsStarred,
						objTrigger.stringNumberOrRegex,
						listUserTokens
					)
				) objCtx else null
			} else null
		}
	}

	/**
	 * Dispatches Ongoing / Answered / Outgoing / Ended Call state transitions.
	 */
	suspend fun onOngoingOrEndedCall(
		objContext: Context,
		direction: CallEventDirection,
		stringPhoneNumber: String,
		stringContactName: String,
		boolInContacts: Boolean,
		boolIsStarred: Boolean
	) {
		val stringDisplay = stringContactName.ifBlank { stringPhoneNumber.ifBlank { "Unknown" } }
		val objBase = TriggerEventContext(
			stringTriggerType = "Ongoing Call",
			stringTriggerSummary = "Call ${direction.name}",
			stringTriggerOption = direction.name,
			stringTriggerFilter = stringDisplay,
			stringTriggerTitle = stringDisplay,
			stringTriggerSource = stringPhoneNumber,
			stringCallerOrSenderNumber = stringPhoneNumber,
			stringContactName = stringContactName,
			boolIsInContacts = boolInContacts,
			boolIsStarredContact = boolIsStarred
		)
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.OngoingCallTrigger) {
				val boolDirMatch = when (objTrigger.callDirection) {
					CallEventDirection.ANY_ONGOING -> direction == CallEventDirection.INCOMING_ANSWERED ||
						direction == CallEventDirection.OUTGOING_STARTED
					else -> objTrigger.callDirection == direction
				}
				if (boolDirMatch && ContextTemplateEngine.matchesContactFilter(
						objTrigger.contactFilterMode,
						stringPhoneNumber,
						boolInContacts,
						boolIsStarred,
						objTrigger.stringNumberOrRegex,
						listUserTokens
					)
				) objCtx else null
			} else null
		}
	}

	/**
	 * Dispatches incoming SMS message triggers.
	 */
	suspend fun onSmsReceived(
		objContext: Context,
		stringSender: String,
		stringBody: String,
		stringContactName: String,
		boolInContacts: Boolean,
		boolIsStarred: Boolean
	) {
		val stringDisplay = stringContactName.ifBlank { stringSender }
		val stringContactOption = when {
			boolIsStarred -> "Starred"
			boolInContacts -> "In Contacts"
			else -> "Not in Contacts"
		}
		val objBase = TriggerEventContext(
			stringTriggerType = "SMS Received",
			stringTriggerSummary = "SMS from $stringDisplay",
			stringTriggerOption = stringContactOption,
			stringTriggerTitle = stringDisplay,
			stringTriggerText = stringBody,
			stringTriggerSource = stringSender,
			stringCallerOrSenderNumber = stringSender,
			stringContactName = stringContactName,
			boolIsInContacts = boolInContacts,
			boolIsStarredContact = boolIsStarred
		)
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.SmsReceivedTrigger) {
				val boolSenderOk = ContextTemplateEngine.matchesContactFilter(
					objTrigger.contactFilterMode,
					stringSender,
					boolInContacts,
					boolIsStarred,
					objTrigger.stringSenderFilter,
					listUserTokens
				)
				if (!boolSenderOk) return@dispatchEvent null
				if (ContextTemplateEngine.matchesAnyWildcardExclusion(
						stringBody,
						objTrigger.stringExcludedBodyPatterns,
						objTrigger.boolExcludedBodyCaseSensitive,
						listUserTokens
					)
				) {
					return@dispatchEvent null
				}
				val objBodyMatch = ContextTemplateEngine.evaluateTextMatch(
					stringBody,
					objTrigger.bodyMatchMode,
					objTrigger.stringBodyPattern,
					listUserTokens
				)
				if (objBodyMatch.boolMatched) {
					objCtx.copy(
						stringTriggerFilter = objBodyMatch.stringPrimaryMatch.ifBlank { stringDisplay },
						stringMatchedValue = objBodyMatch.stringPrimaryMatch,
						listRegexGroups = objBodyMatch.listCaptureGroups
					)
				} else null
			} else null
		}
	}

	/**
	 * Dispatches Notification Posted events.
	 */
	suspend fun onNotificationPosted(
		objContext: Context,
		stringPackage: String,
		stringAppName: String,
		stringTitle: String,
		stringBody: String,
		boolIsOngoing: Boolean,
		boolIsGroupSummary: Boolean,
		boolHasProgressBar: Boolean = false
	) {
		val stringResolvedApp = stringAppName.ifBlank { stringPackage }
		val objBase = TriggerEventContext(
			stringTriggerType = "Notification Received",
			stringTriggerSummary = "Notification from $stringResolvedApp",
			stringTriggerOption = stringResolvedApp,
			stringTriggerTitle = stringTitle,
			stringTriggerText = stringBody,
			stringTriggerSource = stringPackage,
			stringTriggerSourceName = stringResolvedApp
		)
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.NotificationReceivedTrigger) {
				if (objTrigger.boolIgnoreOngoing && boolIsOngoing) return@dispatchEvent null
				if (objTrigger.boolIgnoreProgressBar && boolHasProgressBar) return@dispatchEvent null
				if (objTrigger.boolIgnoreGroupSummary && boolIsGroupSummary) return@dispatchEvent null
				if (isPackageExcluded(stringPackage, objTrigger.stringExcludedPackages, listUserTokens)) return@dispatchEvent null
				if (objTrigger.stringPackageFilter.isNotBlank()) {
					val listAllowed = TokenKeyHelper.expandCommaOrTokenPattern(objTrigger.stringPackageFilter, listUserTokens)
					if (listAllowed.isNotEmpty() && !listAllowed.any { it.equals(stringPackage, ignoreCase = true) }) {
						return@dispatchEvent null
					}
				}
				if (ContextTemplateEngine.matchesAnyWildcardExclusion(
						stringTitle,
						objTrigger.stringExcludedTitlePatterns,
						objTrigger.boolExcludedTitleCaseSensitive,
						listUserTokens
					)
				) {
					return@dispatchEvent null
				}
				if (ContextTemplateEngine.matchesAnyWildcardExclusion(
						stringBody,
						objTrigger.stringExcludedBodyPatterns,
						objTrigger.boolExcludedBodyCaseSensitive,
						listUserTokens
					)
				) {
					return@dispatchEvent null
				}
				val objTitleMatch = ContextTemplateEngine.evaluateTextMatch(
					stringTitle,
					objTrigger.titleMatchMode,
					objTrigger.stringTitlePattern,
					listUserTokens
				)
				if (!objTitleMatch.boolMatched) return@dispatchEvent null

				val stringCombinedBody = if (objTrigger.bodyMatchMode == TextMatchMode.OTP_PRESET) {
					"$stringTitle $stringBody".trim()
				} else {
					stringBody
				}
				val objBodyMatch = ContextTemplateEngine.evaluateTextMatch(
					stringCombinedBody,
					objTrigger.bodyMatchMode,
					objTrigger.stringBodyPattern,
					listUserTokens
				)
				if (objBodyMatch.boolMatched) {
					val stringPrimary = objBodyMatch.stringPrimaryMatch.ifBlank { objTitleMatch.stringPrimaryMatch }
					objCtx.copy(
						stringTriggerFilter = stringPrimary.ifBlank { stringTitle },
						stringMatchedValue = stringPrimary,
						listRegexGroups = objBodyMatch.listCaptureGroups.ifEmpty { objTitleMatch.listCaptureGroups }
					)
				} else null
			} else null
		}
	}

	/**
	 * Dispatches Notification Removed / Dismissed events.
	 */
	suspend fun onNotificationDismissed(
		objContext: Context,
		stringPackage: String,
		stringAppName: String,
		stringTitle: String,
		stringBody: String,
		dismissReason: NotificationDismissReason
	) {
		val stringResolvedApp = stringAppName.ifBlank { stringPackage }
		val objBase = TriggerEventContext(
			stringTriggerType = "Notification Dismissed",
			stringTriggerSummary = "Notification Dismissed ($stringResolvedApp)",
			stringTriggerOption = dismissReason.name,
			stringTriggerTitle = stringTitle,
			stringTriggerText = stringBody,
			stringTriggerSource = stringPackage
		)
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.NotificationDismissedTrigger) {
				if (objTrigger.dismissReason != NotificationDismissReason.ANY && objTrigger.dismissReason != dismissReason) {
					return@dispatchEvent null
				}
				if (isPackageExcluded(stringPackage, objTrigger.stringExcludedPackages, listUserTokens)) return@dispatchEvent null
				if (objTrigger.stringPackageFilter.isNotBlank()) {
					val listAllowed = TokenKeyHelper.expandCommaOrTokenPattern(objTrigger.stringPackageFilter, listUserTokens)
					if (listAllowed.isNotEmpty() && !listAllowed.any { it.equals(stringPackage, ignoreCase = true) }) {
						return@dispatchEvent null
					}
				}
				val objTitleMatch = ContextTemplateEngine.evaluateTextMatch(
					stringTitle,
					objTrigger.titleMatchMode,
					objTrigger.stringTitlePattern,
					listUserTokens
				)
				if (!objTitleMatch.boolMatched) return@dispatchEvent null

				val objBodyMatch = ContextTemplateEngine.evaluateTextMatch(
					stringBody,
					objTrigger.bodyMatchMode,
					objTrigger.stringBodyPattern,
					listUserTokens
				)
				if (objBodyMatch.boolMatched) {
					objCtx.copy(
						stringTriggerFilter = objBodyMatch.stringPrimaryMatch.ifBlank { stringTitle },
						stringMatchedValue = objBodyMatch.stringPrimaryMatch,
						listRegexGroups = objBodyMatch.listCaptureGroups
					)
				} else null
			} else null
		}
	}

	/**
	 * Dispatches Device Booted / Rebooted triggers (`ACTION_BOOT_COMPLETED` or first app startup after a new OS boot),
	 * deduplicated via `Settings.Global.BOOT_COUNT` so it fires reliably once per boot even if the device is unlocked
	 * long after boot or an OEM delays `ACTION_BOOT_COMPLETED`.
	 */
	suspend fun onDeviceBooted(objContext: Context) {
		val objAppCtx = objContext.applicationContext
		val objPrefs = objAppCtx.getSharedPreferences("triggered_actions_boot_prefs", Context.MODE_PRIVATE)
		val intCurrentBootCount = runCatching {
			Settings.Global.getInt(objAppCtx.contentResolver, Settings.Global.BOOT_COUNT, -1)
		}.getOrDefault(-1)

		synchronized(this) {
			if (intCurrentBootCount >= 0) {
				val intLastDispatchedBoot = objPrefs.getInt("last_dispatched_boot_count", -1)
				if (intLastDispatchedBoot == intCurrentBootCount) {
					return
				}
				objPrefs.edit().putInt("last_dispatched_boot_count", intCurrentBootCount).apply()
			}
		}

		val objRepo = ActionsRepository.getInstance(objAppCtx)
		objRepo.ensureLoaded()
		if (!objRepo.flowSettings.value.boolMasterEngineEnabled) return

		val listGeofences = objRepo.flowGeofences.value
		val listUserTokens = objRepo.flowUserTokens.value
		val listBootSets = objRepo.flowActionSets.value.filter { objSet ->
			objSet.boolIsEnabled && objSet.listTriggers.any { it is SetTrigger.DeviceBootedTrigger }
		}
		if (listBootSets.isEmpty()) return

		val listImmediateSets = listBootSets.filter { objSet ->
			val objBoot = objSet.listTriggers.filterIsInstance<SetTrigger.DeviceBootedTrigger>().first()
			objBoot.intBootDelaySeconds <= 0
		}
		val listDelayedSets = listBootSets.filter { objSet ->
			val objBoot = objSet.listTriggers.filterIsInstance<SetTrigger.DeviceBootedTrigger>().first()
			objBoot.intBootDelaySeconds > 0
		}

		// Schedule delayed boot sets FIRST so their conditions (Geofence, Wi-Fi, etc.) are evaluated AFTER the boot delay
		for (objSet in listDelayedSets) {
			val objBootTrigger = objSet.listTriggers.filterIsInstance<SetTrigger.DeviceBootedTrigger>().first()
			scheduleBootDelayEvaluation(objAppCtx, objSet.stringId, objBootTrigger.intBootDelaySeconds)
		}

		if (listImmediateSets.isEmpty()) return

		if (listImmediateSets.any { objSet -> objSet.listConditions.any { it is SetCondition.GeofenceCondition } }) {
			DeviceStateCollector.ensureCachedLocationAvailable(objAppCtx)
		}
		val objState = DeviceStateCollector.refreshDeviceState(objAppCtx)

		for (objSet in listImmediateSets) {
			val objCtx = enrichWithDeviceState(
				TriggerEventContext(
					stringTriggerType = "Device Booted",
					stringTriggerSummary = "Device Booted",
					stringTriggerOption = "Boot Completed"
				),
				objState,
				listGeofences
			)
			if (ConditionEvaluator.evaluateSetConditions(
					objSet = objSet,
					objState = objState,
					listGeofences = listGeofences,
					objEventContext = objCtx,
					boolIgnoreUnsupported = objRepo.flowSettings.value.boolIgnoreUnsupportedConditions,
					listUserTokens = listUserTokens
				)
			) {
				TriggeredExecutionService.enqueueActionSet(objAppCtx, objSet, objCtx)
			}
		}
	}

	/**
	 * Evaluates a delayed [SetTrigger.DeviceBootedTrigger] set after its configured post-boot delay has elapsed,
	 * ensuring Wi-Fi, cached/fused location, and system services have settled before checking conditions.
	 *
	 * @param objContext Android context.
	 * @param stringTargetSetId Target ActionSet ID.
	 * @param intBootDelaySeconds Configured post-boot delay in seconds.
	 */
	suspend fun onBootDelayElapsed(
		objContext: Context,
		stringTargetSetId: String,
		intBootDelaySeconds: Int
	) {
		val objAppCtx = objContext.applicationContext
		val objRepo = ActionsRepository.getInstance(objAppCtx)
		objRepo.ensureLoaded()
		if (!objRepo.flowSettings.value.boolMasterEngineEnabled) return

		val objSet = objRepo.flowActionSets.value.find { it.stringId == stringTargetSetId && it.boolIsEnabled } ?: return
		val listGeofences = objRepo.flowGeofences.value
		val listUserTokens = objRepo.flowUserTokens.value

		if (objSet.listConditions.any { it is SetCondition.GeofenceCondition }) {
			DeviceStateCollector.ensureCachedLocationAvailable(objAppCtx)
		}
		val objState = DeviceStateCollector.refreshDeviceState(objAppCtx)
		val objCtx = enrichWithDeviceState(
			TriggerEventContext(
				stringTriggerType = "Device Booted",
				stringTriggerSummary = "Device Booted (+${intBootDelaySeconds}s)",
				stringTriggerOption = "+${intBootDelaySeconds}s"
			),
			objState,
			listGeofences
		)
		if (ConditionEvaluator.evaluateSetConditions(
				objSet = objSet,
				objState = objState,
				listGeofences = listGeofences,
				objEventContext = objCtx,
				boolIgnoreUnsupported = objRepo.flowSettings.value.boolIgnoreUnsupportedConditions,
				listUserTokens = listUserTokens
			)
		) {
			TriggeredExecutionService.enqueueActionSet(objAppCtx, objSet, objCtx)
		}
	}

	private fun scheduleBootDelayEvaluation(
		objAppCtx: Context,
		stringSetId: String,
		intDelaySeconds: Int
	) {
		val objAlarmMgr = objAppCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
		val intentEval = Intent(objAppCtx, AlarmBroadcastReceiver::class.java).apply {
			action = AlarmBroadcastReceiver.ACTION_BOOT_DELAY_EVAL
			putExtra(AlarmBroadcastReceiver.EXTRA_SET_ID, stringSetId)
			putExtra(AlarmBroadcastReceiver.EXTRA_BOOT_DELAY_SECONDS, intDelaySeconds)
		}
		val piEval = PendingIntent.getBroadcast(
			objAppCtx,
			"boot_delay:$stringSetId".hashCode(),
			intentEval,
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
		)
		val longWakeAtMs = System.currentTimeMillis() + (intDelaySeconds.coerceAtLeast(1) * 1000L)
		try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !objAlarmMgr.canScheduleExactAlarms()) {
				objAlarmMgr.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longWakeAtMs, piEval)
			} else {
				objAlarmMgr.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longWakeAtMs, piEval)
			}
		} catch (objException: SecurityException) {
			objAlarmMgr.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longWakeAtMs, piEval)
		}
	}

	/**
	 * Dispatches app install / update / uninstall events (`ACTION_PACKAGE_ADDED`, `ACTION_PACKAGE_REPLACED`, `ACTION_PACKAGE_REMOVED`).
	 */
	suspend fun onAppPackageEvent(
		objContext: Context,
		stringPackageName: String,
		stringAppLabel: String,
		stringEventKind: String
	) {
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		val objBase = TriggerEventContext(
			stringTriggerType = "App Package",
			stringTriggerSummary = "App $stringEventKind: ${stringAppLabel.ifBlank { stringPackageName }}",
			stringTriggerOption = stringEventKind,
			stringTriggerFilter = stringPackageName,
			stringTriggerTitle = stringAppLabel.ifBlank { stringPackageName },
			stringTriggerText = stringPackageName,
			stringTriggerSource = stringPackageName,
			stringTriggerSourceName = stringAppLabel.ifBlank { stringPackageName },
			stringMatchedValue = stringPackageName
		)
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.AppPackageEventTrigger) {
				val boolEventOk = when (stringEventKind) {
					"Installed" -> objTrigger.boolOnInstalled
					"Updated" -> objTrigger.boolOnUpdated
					"Removed" -> objTrigger.boolOnRemoved
					else -> false
				}
				if (!boolEventOk) return@dispatchEvent null
				val boolPkgOk = objTrigger.packageMatchMode == TextMatchMode.ANY ||
					objTrigger.stringPackageFilter.isBlank() ||
					ContextTemplateEngine.evaluateTextMatch(
						stringPackageName,
						objTrigger.packageMatchMode,
						objTrigger.stringPackageFilter,
						listUserTokens
					).boolMatched ||
					ContextTemplateEngine.evaluateTextMatch(
						stringAppLabel,
						objTrigger.packageMatchMode,
						objTrigger.stringPackageFilter,
						listUserTokens
					).boolMatched
				if (boolPkgOk) objCtx else null
			} else null
		}
	}

	/**
	 * Dispatches Do Not Disturb interruption filter changes (`ACTION_INTERRUPTION_FILTER_CHANGED`).
	 */
	suspend fun onDndChanged(objContext: Context, intNewFilter: Int) {
		val stringDndLabel = when (intNewFilter) {
			NotificationManager.INTERRUPTION_FILTER_ALL -> "Off"
			NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "Priority"
			NotificationManager.INTERRUPTION_FILTER_ALARMS -> "Alarms"
			NotificationManager.INTERRUPTION_FILTER_NONE -> "Total Silence"
			else -> "Unknown"
		}
		val objBase = TriggerEventContext(
			stringTriggerType = "Do Not Disturb",
			stringTriggerSummary = "Do Not Disturb -> $stringDndLabel",
			stringTriggerOption = stringDndLabel,
			stringMatchedValue = stringDndLabel,
			stringDeviceDnd = stringDndLabel
		)
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.DndChangedTrigger) {
				if (objTrigger.boolAnyChange) {
					objCtx
				} else {
					val boolMatchesTarget = when (objTrigger.targetMode) {
						DndConditionMode.DND_OFF -> intNewFilter == NotificationManager.INTERRUPTION_FILTER_ALL
						DndConditionMode.ANY_DND_ON -> intNewFilter != NotificationManager.INTERRUPTION_FILTER_ALL &&
							intNewFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
						DndConditionMode.PRIORITY_ONLY -> intNewFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY
						DndConditionMode.ALARMS_ONLY -> intNewFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS
						DndConditionMode.TOTAL_SILENCE -> intNewFilter == NotificationManager.INTERRUPTION_FILTER_NONE
					}
					if (boolMatchesTarget) objCtx else null
				}
			} else null
		}
	}

	/**
	 * Dispatches Screen Brightness changes observed via Settings `ContentObserver`.
	 */
	suspend fun onBrightnessChanged(objContext: Context, intPreviousPct: Int, intCurrentPct: Int) {
		if (intPreviousPct == intCurrentPct) return
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		val objBase = TriggerEventContext(
			stringTriggerType = "Brightness Changed",
			stringTriggerSummary = "Brightness at $intCurrentPct%",
			stringTriggerOption = "$intCurrentPct%",
			stringMatchedValue = "$intCurrentPct%"
		)
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.BrightnessChangedTrigger) {
				if (objTrigger.boolAnyChange) {
					objCtx
				} else {
					val intTarget = if (objTrigger.stringBrightnessPercentToken.isNotBlank()) {
						TokenKeyHelper.resolveNumberToken(objTrigger.stringBrightnessPercentToken, listUserTokens)
							?.toInt()?.coerceIn(0, 100) ?: return@dispatchEvent null
					} else {
						objTrigger.intBrightnessPercent.coerceIn(0, 100)
					}
					val boolHit = when (objTrigger.thresholdOperator) {
						BatteryThresholdOperator.DROPS_AT_OR_BELOW,
						BatteryThresholdOperator.LESS_THAN_OR_EQUAL -> intPreviousPct > intTarget && intCurrentPct <= intTarget
						BatteryThresholdOperator.RISES_AT_OR_ABOVE,
						BatteryThresholdOperator.GREATER_THAN_OR_EQUAL -> intPreviousPct < intTarget && intCurrentPct >= intTarget
						BatteryThresholdOperator.EQUALS -> intCurrentPct == intTarget
					}
					if (boolHit) objCtx.copy(stringTriggerFilter = "${objTrigger.thresholdOperator.name} $intTarget%") else null
				}
			} else null
		}
	}

	/**
	 * Dispatches audio channel volume changes and ringer mode transitions (`Loud` / `Vibrate` / `Silent`).
	 */
	suspend fun onVolumeOrRingerChanged(
		objContext: Context,
		enumChannel: VolumeChannel?,
		intPreviousPct: Int,
		intCurrentPct: Int,
		intRingerMode: Int
	) {
		val listUserTokens = ActionsRepository.getInstance(objContext).flowUserTokens.value
		val stringRingerLabel = when (intRingerMode) {
			AudioManager.RINGER_MODE_NORMAL -> "Loud"
			AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
			AudioManager.RINGER_MODE_SILENT -> "Silent"
			else -> "Unknown"
		}
		val stringChannelLabel = enumChannel?.stringLabel ?: "Ringer Mode"
		val stringSummary = if (enumChannel != null) {
			"${enumChannel.stringLabel} Volume $intCurrentPct% ($stringRingerLabel)"
		} else {
			"Ringer Mode -> $stringRingerLabel"
		}
		val objBase = TriggerEventContext(
			stringTriggerType = "Volume Changed",
			stringTriggerSummary = stringSummary,
			stringTriggerOption = if (enumChannel != null) "$intCurrentPct%" else stringRingerLabel,
			stringTriggerFilter = stringChannelLabel,
			stringMatchedValue = if (enumChannel != null) "$intCurrentPct%" else stringRingerLabel
		)
		dispatchEvent(objContext, objBase) { objTrigger, objCtx ->
			if (objTrigger is SetTrigger.VolumeChangedTrigger) {
				if (objTrigger.ringerModeFilter != RingerModeFilter.ANY &&
					!ConditionEvaluator.matchesRingerMode(objTrigger.ringerModeFilter, intRingerMode)
				) {
					return@dispatchEvent null
				}
				if (enumChannel != null && objTrigger.listChannels.isNotEmpty() && enumChannel !in objTrigger.listChannels) {
					return@dispatchEvent null
				}
				if (enumChannel == null && objTrigger.ringerModeFilter == RingerModeFilter.ANY && objTrigger.listChannels.isNotEmpty()) {
					// Pure ringer mode event when trigger is watching specific channels without a ringer mode filter
					return@dispatchEvent null
				}
				if (objTrigger.boolAnyChange || enumChannel == null) {
					objCtx
				} else {
					val intTarget = if (objTrigger.stringVolumePercentToken.isNotBlank()) {
						TokenKeyHelper.resolveNumberToken(objTrigger.stringVolumePercentToken, listUserTokens)
							?.toInt()?.coerceIn(0, 100) ?: return@dispatchEvent null
					} else {
						objTrigger.intVolumePercent.coerceIn(0, 100)
					}
					val boolHit = when (objTrigger.thresholdOperator) {
						BatteryThresholdOperator.DROPS_AT_OR_BELOW,
						BatteryThresholdOperator.LESS_THAN_OR_EQUAL -> intPreviousPct > intTarget && intCurrentPct <= intTarget
						BatteryThresholdOperator.RISES_AT_OR_ABOVE,
						BatteryThresholdOperator.GREATER_THAN_OR_EQUAL -> intPreviousPct < intTarget && intCurrentPct >= intTarget
						BatteryThresholdOperator.EQUALS -> intCurrentPct == intTarget
					}
					if (boolHit) objCtx else null
				}
			} else null
		}
	}

	/**
	 * Executes a specific [ActionSet] triggered directly from the Android Share Menu.
	 */
	suspend fun onShareMenuTriggered(
		objContext: Context,
		objSet: ActionSet,
		objTrigger: SetTrigger.ShareMenuTrigger,
		stringMimeType: String,
		stringTitle: String,
		stringText: String,
		stringFilePathOrSource: String
	) {
		val objRepo = ActionsRepository.getInstance(objContext)
		objRepo.ensureLoaded()
		val listGeofences = objRepo.flowGeofences.value
		val objState = DeviceStateCollector.refreshDeviceState(objContext)
		val objCtx = enrichWithDeviceState(
			TriggerEventContext(
				stringTriggerType = "Share Menu",
				stringTriggerSummary = "Shared to \"${objTrigger.stringShareLabel.ifBlank { objSet.stringName }}\"",
				stringTriggerOption = objTrigger.stringShareLabel.ifBlank { objSet.stringName },
				stringTriggerFilter = stringMimeType,
				stringTriggerTitle = stringTitle,
				stringTriggerText = stringText,
				stringTriggerSource = stringFilePathOrSource,
				stringMatchedValue = stringFilePathOrSource.ifBlank { stringText }
			),
			objState,
			listGeofences
		)
		if (ConditionEvaluator.evaluateSetConditions(
				objSet = objSet,
				objState = objState,
				listGeofences = listGeofences,
				objEventContext = objCtx,
				boolIgnoreUnsupported = objRepo.flowSettings.value.boolIgnoreUnsupportedConditions,
				listUserTokens = objRepo.flowUserTokens.value
			)
		) {
			TriggeredExecutionService.enqueueActionSet(objContext, objSet, objCtx)
		}
	}

	/**
	 * Checks whether a notification source package matches any entry in a comma/semicolon-separated exclusion list.
	 *
	 * @param stringPackage Incoming notification package name.
	 * @param stringExcludedCsv Comma-, semicolon-, or newline-separated package names to ignore.
	 * @return True if [stringPackage] is excluded.
	 */
	internal fun isPackageExcluded(
		stringPackage: String,
		stringExcludedCsv: String,
		listUserTokens: List<UserToken> = emptyList()
	): Boolean {
		if (stringExcludedCsv.isBlank()) return false
		val listRaw = stringExcludedCsv
			.split(',', ';', '\n')
			.map { it.trim() }
			.filter { it.isNotEmpty() }
		val listExpanded = if (listUserTokens.isNotEmpty()) {
			TokenKeyHelper.expandListEntries(listRaw, listUserTokens)
		} else {
			listRaw
		}
		return listExpanded.any { it.equals(stringPackage, ignoreCase = true) }
	}
}
