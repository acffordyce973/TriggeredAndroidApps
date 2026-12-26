package com.antigravity.triggeredactions.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredactions.data.ExecutionLogStore
import com.antigravity.triggeredactions.engine.ActionExecutor
import com.antigravity.triggeredactions.model.ActionSet
import com.antigravity.triggeredactions.model.ConcurrencyPolicy
import com.antigravity.triggeredactions.model.ExecutionLogEntry
import com.antigravity.triggeredactions.model.SetAction
import com.antigravity.triggeredactions.model.TriggerEventContext
import com.antigravity.triggeredactions.notification.ActionNotificationHelper
import com.antigravity.triggeredactions.receiver.AlarmBroadcastReceiver
import java.io.File
import java.util.UUID
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Persisted continuation checkpoint for multi-minute [SetAction.WaitDelayAction] steps scheduled via AlarmManager.
 */
@Serializable
private data class SuspendedExecutionState(
	val stringToken: String,
	val objActionSet: ActionSet,
	val intNextActionIndex: Int,
	val objEventContext: TriggerEventContext,
	val listCompletedStepLogs: List<String>,
	val boolPriorStepsSuccessful: Boolean = true
)

/**
 * Foreground execution service running ordered [ActionSet] sequences, managing [ConcurrencyPolicy],
 * persisting long wait steps (`> 45s`) to exact alarms, and recording execution logs.
 */
class TriggeredExecutionService : Service() {

	private val objServiceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private val setServiceJobs = mutableSetOf<Job>()
	private var intLatestStartId = 0
	private var boolDestroyed = false

	override fun onBind(objIntent: Intent?): IBinder? = null

	override fun onStartCommand(objIntent: Intent?, intFlags: Int, intStartId: Int): Int {
		intLatestStartId = intStartId
		promoteToForeground("Executing triggered actions...")

		val stringCommand = objIntent?.getStringExtra(EXTRA_COMMAND).orEmpty()
		when (stringCommand) {
			COMMAND_ENQUEUE_SET -> {
				val stringSetJson = objIntent?.getStringExtra(EXTRA_SET_JSON) ?: return checkIdleAndStop()
				val stringCtxJson = objIntent.getStringExtra(EXTRA_CONTEXT_JSON) ?: return checkIdleAndStop()
				try {
					val objSet = ActionsRepository.jsonSerializer.decodeFromString<ActionSet>(stringSetJson)
					val objCtx = ActionsRepository.jsonSerializer.decodeFromString<TriggerEventContext>(stringCtxJson)
					launchSequence(objSet, intStartIndex = 0, objInitialCtx = objCtx, listPriorLogs = emptyList())
				} catch (objException: Exception) {
					Log.e(
						TAG,
						"[TriggeredExecutionService] Error decoding enqueued set - ${objException.javaClass.simpleName}: ${objException.message}"
					)
					checkIdleAndStop()
				}
			}

			COMMAND_RESUME_WAIT -> {
				val stringToken = objIntent?.getStringExtra(EXTRA_RESUME_TOKEN) ?: return checkIdleAndStop()
				val objSuspended = popSuspendedCheckpoint(applicationContext, stringToken)
				if (objSuspended != null) {
					launchSequence(
						objSet = objSuspended.objActionSet,
						intStartIndex = objSuspended.intNextActionIndex,
						objInitialCtx = objSuspended.objEventContext,
						listPriorLogs = objSuspended.listCompletedStepLogs,
						boolPriorStepsSuccessful = objSuspended.boolPriorStepsSuccessful
					)
				} else {
					checkIdleAndStop()
				}
			}

			else -> checkIdleAndStop()
		}

		return START_NOT_STICKY
	}

	private fun promoteToForeground(stringSummary: String) {
		try {
			val objNotif = ActionNotificationHelper.buildExecutionNotification(this, stringSummary)
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
				startForeground(
					ActionNotificationHelper.NOTIFICATION_ID_EXECUTION,
					objNotif,
					ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
				)
			} else {
				startForeground(ActionNotificationHelper.NOTIFICATION_ID_EXECUTION, objNotif)
			}
		} catch (objException: Exception) {
			Log.e(
				TAG,
				"[TriggeredExecutionService] Error starting foreground execution - ${objException.javaClass.simpleName}: ${objException.message}"
			)
		}
	}

	/**
	 * Registers a service-owned sequence on the main thread before starting it.
	 *
	 * @param objSet Action Set to execute.
	 * @param intStartIndex First step to run.
	 * @param objInitialCtx Context for the first step.
	 * @param listPriorLogs Completed step summaries from a continuation.
	 * @param boolPriorStepsSuccessful Whether all previously completed steps succeeded.
	 * @return Unit.
	 */
	private fun launchSequence(
		objSet: ActionSet,
		intStartIndex: Int,
		objInitialCtx: TriggerEventContext,
		listPriorLogs: List<String>,
		boolPriorStepsSuccessful: Boolean = true
	) {
		val objJob = registerSequence(
			objServiceScope, applicationContext, objSet, intStartIndex, objInitialCtx, listPriorLogs,
			boolPriorStepsSuccessful,
			onStep = { intStep -> promoteToForeground("${objSet.stringName} (${intStep + 1}/${objSet.listActions.size})") },
			onFinished = { objFinished ->
				setServiceJobs.remove(objFinished)
				if (!boolDestroyed) checkIdleAndStop()
			}
		)
		if (objJob != null) {
			setServiceJobs.add(objJob)
		} else {
			checkIdleAndStop()
		}
	}

	/**
	 * Stops the foreground service when no sequence remains registered.
	 *
	 * @return Android service restart policy.
	 */
	private fun checkIdleAndStop(): Int {
		if (setServiceJobs.isEmpty() && stopSelfResult(intLatestStartId)) {
			stopForeground(STOP_FOREGROUND_REMOVE)
		}
		return START_NOT_STICKY
	}

	/**
	 * Cancels service-owned jobs when Android destroys the service.
	 *
	 * @return Unit.
	 */
	override fun onDestroy() {
		boolDestroyed = true
		objServiceScope.cancel()
		super.onDestroy()
	}

	companion object {
		private const val TAG = "TriggeredExecService"
		private const val EXTRA_COMMAND = "extra_command"
		private const val COMMAND_ENQUEUE_SET = "cmd_enqueue_set"
		private const val COMMAND_RESUME_WAIT = "cmd_resume_wait"
		private const val EXTRA_SET_JSON = "extra_set_json"
		private const val EXTRA_CONTEXT_JSON = "extra_context_json"
		private const val EXTRA_RESUME_TOKEN = "extra_resume_token"
		private val objCheckpointLock = Any()
		private val objMainHandler = Handler(Looper.getMainLooper())
		private val mapRunningJobs = mutableMapOf<String, Job>()
		private val objFallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

		/**
		 * Starts [TriggeredExecutionService] to execute [objSet] with [objEventContext].
		 * Falls back to direct coroutine execution if Android blocks background `startForegroundService`
		 * (e.g. `ForegroundServiceStartNotAllowedException` during boot or alarm delivery).
		 *
		 * @param objContext Android context.
		 * @param objSet Matched [ActionSet].
		 * @param objEventContext Trigger context payload.
		 */
		fun enqueueActionSet(
			objContext: Context,
			objSet: ActionSet,
			objEventContext: TriggerEventContext
		) {
			val objAppCtx = objContext.applicationContext
			try {
				val intentExec = Intent(objAppCtx, TriggeredExecutionService::class.java).apply {
					putExtra(EXTRA_COMMAND, COMMAND_ENQUEUE_SET)
					putExtra(EXTRA_SET_JSON, ActionsRepository.jsonSerializer.encodeToString(objSet))
					putExtra(EXTRA_CONTEXT_JSON, ActionsRepository.jsonSerializer.encodeToString(objEventContext))
				}
				objAppCtx.startForegroundService(intentExec)
			} catch (objException: Exception) {
				Log.w(
					TAG,
					"[TriggeredExecutionService] startForegroundService blocked for ${objSet.stringName} - ${objException.javaClass.simpleName}: ${objException.message}; using direct fallback"
				)
				executeSequenceDirectlyFallback(objAppCtx, objSet, 0, objEventContext, emptyList())
			}
		}

		/**
		 * Resumes a previously suspended long-wait sequence upon exact alarm wakeup.
		 * Falls back to direct coroutine execution if `startForegroundService` is restricted.
		 *
		 * @param objContext Android context.
		 * @param stringToken Checkpoint token.
		 */
		fun resumeSuspendedWait(objContext: Context, stringToken: String) {
			val objAppCtx = objContext.applicationContext
			try {
				val intentResume = Intent(objAppCtx, TriggeredExecutionService::class.java).apply {
					putExtra(EXTRA_COMMAND, COMMAND_RESUME_WAIT)
					putExtra(EXTRA_RESUME_TOKEN, stringToken)
				}
				objAppCtx.startForegroundService(intentResume)
			} catch (objException: Exception) {
				Log.w(
					TAG,
					"[TriggeredExecutionService] startForegroundService blocked resuming wait $stringToken - ${objException.javaClass.simpleName}: ${objException.message}; using direct fallback"
				)
				val objSuspended = popSuspendedCheckpoint(objAppCtx, stringToken) ?: return
				executeSequenceDirectlyFallback(
					objAppCtx,
					objSuspended.objActionSet,
					objSuspended.intNextActionIndex,
					objSuspended.objEventContext,
					objSuspended.listCompletedStepLogs,
					objSuspended.boolPriorStepsSuccessful
				)
			}
		}

		/**
		 * Runs a sequence in the process when Android restricts foreground service startup.
		 *
		 * @param objAppCtx Android application context.
		 * @param objSet Action Set to execute.
		 * @param intStartIndex First step to run.
		 * @param objInitialCtx Context for the first step.
		 * @param listPriorLogs Completed step summaries from a continuation.
		 * @param boolPriorStepsSuccessful Whether all prior steps succeeded.
		 * @return Unit.
		 */
		private fun executeSequenceDirectlyFallback(
			objAppCtx: Context,
			objSet: ActionSet,
			intStartIndex: Int,
			objInitialCtx: TriggerEventContext,
			listPriorLogs: List<String>,
			boolPriorStepsSuccessful: Boolean = true
		) {
			objMainHandler.post {
				registerSequence(objFallbackScope, objAppCtx, objSet, intStartIndex, objInitialCtx, listPriorLogs, boolPriorStepsSuccessful)
			}
		}

		/**
		 * Registers a job before execution on the main thread, for foreground and fallback callers.
		 *
		 * @param objScope Lifecycle scope that owns the job.
		 * @param objContext Application context.
		 * @param objSet Action Set to execute.
		 * @param intStartIndex First step to run.
		 * @param objInitialCtx Context for the first step.
		 * @param listPriorLogs Summaries of completed steps.
		 * @param boolPriorStepsSuccessful Whether all prior steps succeeded.
		 * @param onStep Progress callback receiving the zero-based step index.
		 * @param onFinished Main-thread callback receiving the completed job.
		 * @return Registered job, or null if the concurrency policy skipped it.
		 */
		private fun registerSequence(
			objScope: CoroutineScope,
			objContext: Context,
			objSet: ActionSet,
			intStartIndex: Int,
			objInitialCtx: TriggerEventContext,
			listPriorLogs: List<String>,
			boolPriorStepsSuccessful: Boolean,
			onStep: (Int) -> Unit = {},
			onFinished: (Job) -> Unit = {}
		): Job? {
			val stringJobKey = when (objSet.concurrencyPolicy) {
				ConcurrencyPolicy.SKIP_IF_RUNNING -> {
					if (mapRunningJobs[objSet.stringId]?.isCompleted == false && intStartIndex == 0) return null
					objSet.stringId
				}
				ConcurrencyPolicy.RESTART_SEQUENCE -> objSet.stringId
				ConcurrencyPolicy.RUN_PARALLEL -> "${objSet.stringId}:${UUID.randomUUID()}"
			}
			val objJob = objScope.launch(start = CoroutineStart.LAZY) {
				executeSequence(objContext, objSet, intStartIndex, objInitialCtx, listPriorLogs, boolPriorStepsSuccessful, onStep)
			}
			val objPrevious = mapRunningJobs.put(stringJobKey, objJob)
			objJob.invokeOnCompletion {
				objMainHandler.post {
					if (mapRunningJobs[stringJobKey] === objJob) mapRunningJobs.remove(stringJobKey)
					onFinished(objJob)
				}
			}
			if (objSet.concurrencyPolicy == ConcurrencyPolicy.RESTART_SEQUENCE) objPrevious?.cancel()
			objJob.start()
			return objJob
		}

		/**
		 * Executes and logs a sequence, using alarms only for resolved delays over 45 seconds.
		 *
		 * @param objContext Application context.
		 * @param objSet Action Set to execute.
		 * @param intStartIndex First step to run.
		 * @param objInitialCtx Context for the first step.
		 * @param listPriorLogs Completed step summaries from a continuation.
		 * @param boolPriorStepsSuccessful Whether all prior steps succeeded.
		 * @param onStep Callback receiving the zero-based index about to run.
		 * @return Unit after completion or scheduling the next continuation.
		 * @throws CancellationException If execution is cancelled.
		 */
		private suspend fun executeSequence(
			objContext: Context,
			objSet: ActionSet,
			intStartIndex: Int,
			objInitialCtx: TriggerEventContext,
			listPriorLogs: List<String>,
			boolPriorStepsSuccessful: Boolean,
			onStep: (Int) -> Unit
		) {
			val objRepo = ActionsRepository.getInstance(objContext)
			objRepo.ensureLoaded()
			val listStepLogs = listPriorLogs.toMutableList()
			var objRunningCtx = objInitialCtx
			var boolAllOk = boolPriorStepsSuccessful
			try {
				for (intIdx in intStartIndex until objSet.listActions.size) {
					onStep(intIdx)
					val objAction = objSet.listActions[intIdx]
					val objOutcome = if (objAction is SetAction.WaitDelayAction) {
						val intDelay = ActionExecutor.resolveWaitSeconds(objAction, objRepo.flowUserTokens.value)
						if (intDelay != null && intDelay > 45) {
							if (objAction.boolWaitUntilCallEndsFirst) {
								ActionExecutor.waitForPhoneCallIdle(objContext, objAction.intMaxCallWaitSeconds)
							}
							listStepLogs.add("Scheduled wakeful wait (${intDelay}s)")
							scheduleAlarmContinuation(objContext, objSet, intIdx + 1, intDelay, objRunningCtx, listStepLogs, boolAllOk)
							return
						}
						ActionExecutor.executeInlineWait(objContext, objAction, objRunningCtx, intDelay)
					} else {
						ActionExecutor.executeSingleAction(
							objContext, objAction, objRunningCtx, objSet.stringId, objSet.stringName, objSet.stringDescription
						)
					}
					objRunningCtx = objOutcome.objUpdatedContext
					listStepLogs.add(objOutcome.stringStepSummary)
					boolAllOk = boolAllOk && objOutcome.boolSuccess
				}
			} catch (objCancel: CancellationException) {
				throw objCancel
			} catch (objException: Exception) {
				Log.e(TAG, "[TriggeredExecutionService] Error executing sequence - ${objException.javaClass.simpleName}: ${objException.message}")
				listStepLogs.add("Sequence could not complete.")
				boolAllOk = false
			}
			ExecutionLogStore.getInstance(objContext).appendLogEntry(
				ExecutionLogEntry(
					stringSetId = objSet.stringId,
					stringSetName = objSet.stringName,
					stringTriggerSummary = objInitialCtx.stringTriggerSummary,
					boolSuccess = boolAllOk,
					listStepLogs = listStepLogs
				),
				intMaxEntries = objRepo.flowSettings.value.intMaxLogEntries
			)
		}

		/**
		 * Saves the sequence checkpoint and schedules resumption after a long delay.
		 *
		 * @param objContext Application context.
		 * @param objSet Action Set being executed.
		 * @param intNextIndex First step to resume.
		 * @param intDelaySeconds Resolved wait duration.
		 * @param objCtx Current event context.
		 * @param listLogs Completed step summaries.
		 * @param boolPriorStepsSuccessful Whether completed steps succeeded.
		 * @return Unit.
		 * @throws IllegalStateException If the alarm service is unavailable.
		 * @throws java.io.IOException If a checkpoint cannot be saved.
		 */
		private fun scheduleAlarmContinuation(
			objContext: Context,
			objSet: ActionSet,
			intNextIndex: Int,
			intDelaySeconds: Int,
			objCtx: TriggerEventContext,
			listLogs: List<String>,
			boolPriorStepsSuccessful: Boolean
		) {
			val stringToken = UUID.randomUUID().toString()
			val objCheckpoint = SuspendedExecutionState(
				stringToken = stringToken,
				objActionSet = objSet,
				intNextActionIndex = intNextIndex,
				objEventContext = objCtx,
				listCompletedStepLogs = listLogs,
				boolPriorStepsSuccessful = boolPriorStepsSuccessful
			)
			synchronized(objCheckpointLock) {
				val dirWaits = File(objContext.filesDir, "pending_waits").apply { mkdirs() }
				File(dirWaits, "$stringToken.json").writeText(
					ActionsRepository.jsonSerializer.encodeToString(objCheckpoint)
				)
			}

			val objAlarmMgr = objContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: error("Alarm service is unavailable")
			val intentResume = Intent(objContext, AlarmBroadcastReceiver::class.java).apply {
				action = AlarmBroadcastReceiver.ACTION_RESUME_WAIT
				putExtra(AlarmBroadcastReceiver.EXTRA_EXECUTION_TOKEN, stringToken)
			}
			val piResume = PendingIntent.getBroadcast(
				objContext,
				stringToken.hashCode(),
				intentResume,
				PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
			)
			val longWakeAtMs = System.currentTimeMillis() + (intDelaySeconds * 1000L)
			try {
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !objAlarmMgr.canScheduleExactAlarms()) {
					objAlarmMgr.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longWakeAtMs, piResume)
				} else {
					objAlarmMgr.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longWakeAtMs, piResume)
				}
			} catch (objException: SecurityException) {
				objAlarmMgr.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, longWakeAtMs, piResume)
			}
		}

		private fun popSuspendedCheckpoint(objContext: Context, stringToken: String): SuspendedExecutionState? {
			synchronized(objCheckpointLock) {
				val fileTarget = File(File(objContext.filesDir, "pending_waits"), "$stringToken.json")
				if (!fileTarget.exists()) return null
				return try {
					val stringJson = fileTarget.readText()
					fileTarget.delete()
					ActionsRepository.jsonSerializer.decodeFromString<SuspendedExecutionState>(stringJson)
				} catch (objException: Exception) {
					fileTarget.delete()
					null
				}
			}
		}
	}
}
