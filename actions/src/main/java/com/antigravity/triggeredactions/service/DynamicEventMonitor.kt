package com.antigravity.triggeredactions.service

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import com.antigravity.triggeredactions.engine.DeviceStateCollector
import com.antigravity.triggeredactions.engine.TriggerDispatcher
import com.antigravity.triggeredactions.model.ChargingSourceFilter
import com.antigravity.triggeredactions.model.VolumeChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Singleton runtime registrar for dynamic-only Android broadcasts (`SCREEN_ON/OFF`, `USER_PRESENT`,
 * `POWER_CONNECTED/DISCONNECTED`, `BATTERY_CHANGED`) and [ConnectivityManager.NetworkCallback] events.
 * Reference-guarded so hosting inside both NotificationListenerService and TriggeredMonitorService never duplicates events.
 */
object DynamicEventMonitor {

	private const val TAG = "DynamicEventMonitor"
	private const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
	private const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
	private const val EXTRA_VOLUME_STREAM_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE"
	private const val EXTRA_PREV_VOLUME_STREAM_VALUE = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE"

	private val objScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	@Volatile
	private var boolIsRegistered = false

	private var intLastBatteryPct: Int = -1
	private var intLastBrightnessPct: Int = -1
	private var intLastDndFilter: Int = -1
	private var intLastRingerMode: Int = -1
	private var boolLastWifiConnected: Boolean? = null
	private var stringLastWifiSsid: String = ""
	private var boolLastCellularConnected: Boolean? = null
	private var boolLastDeviceUnlocked: Boolean? = null
	private var objBrightnessObserver: ContentObserver? = null

	private val objBroadcastReceiver = object : BroadcastReceiver() {
		override fun onReceive(objContext: Context, objIntent: Intent) {
			val stringAction = objIntent.action ?: return
			val objAppCtx = objContext.applicationContext
			when (stringAction) {
				Intent.ACTION_SCREEN_ON -> {
					DeviceStateCollector.refreshDeviceState(objAppCtx)
					objScope.launch {
						TriggerDispatcher.onScreenStateChanged(objAppCtx, boolScreenOn = true)
					}
				}
				Intent.ACTION_SCREEN_OFF -> {
					DeviceStateCollector.refreshDeviceState(objAppCtx)
					objScope.launch {
						TriggerDispatcher.onScreenStateChanged(objAppCtx, boolScreenOn = false)
						// Check immediate or delayed keyguard lock after screen turns off
						delay(1200L)
						val objKeyguard = objAppCtx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
						val boolLockedNow = objKeyguard?.isDeviceLocked == true
						if (boolLockedNow && boolLastDeviceUnlocked != false) {
							boolLastDeviceUnlocked = false
							DeviceStateCollector.refreshDeviceState(objAppCtx)
							TriggerDispatcher.onDeviceLockChanged(objAppCtx, boolUnlocked = false)
						}
					}
				}
				Intent.ACTION_USER_PRESENT -> {
					boolLastDeviceUnlocked = true
					DeviceStateCollector.refreshDeviceState(objAppCtx)
					objScope.launch {
						TriggerDispatcher.onDeviceLockChanged(objAppCtx, boolUnlocked = true)
					}
				}
				Intent.ACTION_POWER_CONNECTED -> {
					val objState = DeviceStateCollector.refreshDeviceState(objAppCtx)
					objScope.launch {
						TriggerDispatcher.onChargingStateChanged(objAppCtx, boolConnected = true, objState.chargingSource)
					}
				}
				Intent.ACTION_POWER_DISCONNECTED -> {
					DeviceStateCollector.refreshDeviceState(objAppCtx)
					objScope.launch {
						TriggerDispatcher.onChargingStateChanged(objAppCtx, boolConnected = false, ChargingSourceFilter.ANY)
					}
				}
				Intent.ACTION_BATTERY_CHANGED -> {
					val intLevel = objIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
					val intScale = objIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
					if (intLevel >= 0 && intScale > 0) {
						val intPct = (intLevel * 100) / intScale
						val intPrev = intLastBatteryPct
						intLastBatteryPct = intPct
						if (intPrev in 0..100 && intPrev != intPct) {
							objScope.launch {
								TriggerDispatcher.onBatteryLevelChanged(objAppCtx, intPrev, intPct)
							}
						}
					}
				}
				NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> {
					val objNotifMgr = objAppCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
					val intNewFilter = objNotifMgr?.currentInterruptionFilter ?: return
					if (intLastDndFilter != intNewFilter) {
						intLastDndFilter = intNewFilter
						DeviceStateCollector.refreshDeviceState(objAppCtx)
						objScope.launch {
							TriggerDispatcher.onDndChanged(objAppCtx, intNewFilter)
						}
					}
				}
				AudioManager.RINGER_MODE_CHANGED_ACTION -> {
					val objAudioMgr = objAppCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
					val intNewMode = objAudioMgr.ringerMode
					if (intLastRingerMode != -1 && intLastRingerMode != intNewMode) {
						intLastRingerMode = intNewMode
						DeviceStateCollector.refreshDeviceState(objAppCtx)
						objScope.launch {
							TriggerDispatcher.onVolumeOrRingerChanged(
								objContext = objAppCtx,
								enumChannel = null,
								intPreviousPct = -1,
								intCurrentPct = -1,
								intRingerMode = intNewMode
							)
						}
					} else {
						intLastRingerMode = intNewMode
					}
				}
				ACTION_VOLUME_CHANGED -> {
					val intStream = objIntent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1)
					val enumChannel = DeviceStateCollector.fromAndroidStreamType(intStream) ?: return
					val objAudioMgr = objAppCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
					val intMax = objAudioMgr.getStreamMaxVolume(intStream).coerceAtLeast(1)
					val intVal = objIntent.getIntExtra(EXTRA_VOLUME_STREAM_VALUE, -1)
					val intPrevVal = objIntent.getIntExtra(EXTRA_PREV_VOLUME_STREAM_VALUE, -1)
					if (intVal >= 0 && intVal != intPrevVal) {
						val intCurPct = ((intVal * 100) / intMax).coerceIn(0, 100)
						val intPrevPct = if (intPrevVal >= 0) ((intPrevVal * 100) / intMax).coerceIn(0, 100) else intCurPct
						val intMode = objAudioMgr.ringerMode
						DeviceStateCollector.refreshDeviceState(objAppCtx)
						objScope.launch {
							TriggerDispatcher.onVolumeOrRingerChanged(
								objContext = objAppCtx,
								enumChannel = enumChannel,
								intPreviousPct = intPrevPct,
								intCurrentPct = intCurPct,
								intRingerMode = intMode
							)
						}
					}
				}
			}
		}
	}

	private val objPackageReceiver = object : BroadcastReceiver() {
		override fun onReceive(objContext: Context, objIntent: Intent) {
			val stringAction = objIntent.action ?: return
			val stringPkg = objIntent.data?.schemeSpecificPart ?: return
			val boolReplacing = objIntent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
			val stringEventKind = when (stringAction) {
				Intent.ACTION_PACKAGE_ADDED -> if (boolReplacing) return else "Installed"
				Intent.ACTION_PACKAGE_REPLACED -> "Updated"
				Intent.ACTION_PACKAGE_REMOVED -> if (boolReplacing) return else "Removed"
				else -> return
			}
			val objAppCtx = objContext.applicationContext
			val stringAppLabel = runCatching {
				val objInfo = objAppCtx.packageManager.getApplicationInfo(stringPkg, 0)
				objAppCtx.packageManager.getApplicationLabel(objInfo).toString()
			}.getOrDefault(stringPkg)
			objScope.launch {
				TriggerDispatcher.onAppPackageEvent(objAppCtx, stringPkg, stringAppLabel, stringEventKind)
			}
		}
	}

	private var objNetworkCallback: ConnectivityManager.NetworkCallback? = null

	/**
	 * Ensures dynamic broadcast receivers and network callbacks are actively registered on the application context.
	 *
	 * @param objContext Android context.
	 */
	@Synchronized
	fun ensureRegistered(objContext: Context) {
		if (boolIsRegistered) return
		val objAppCtx = objContext.applicationContext

		try {
			val objInitialState = DeviceStateCollector.refreshDeviceState(objAppCtx)
			intLastBatteryPct = objInitialState.intBatteryPercent
			intLastBrightnessPct = objInitialState.intBrightnessPercent
			intLastDndFilter = objInitialState.intDndFilter
			intLastRingerMode = objInitialState.intRingerMode
			boolLastWifiConnected = objInitialState.boolWifiConnected
			stringLastWifiSsid = objInitialState.stringWifiSsid
			boolLastCellularConnected = objInitialState.boolMobileDataConnected
			boolLastDeviceUnlocked = objInitialState.boolDeviceUnlocked

			val objFilter = IntentFilter().apply {
				addAction(Intent.ACTION_SCREEN_ON)
				addAction(Intent.ACTION_SCREEN_OFF)
				addAction(Intent.ACTION_USER_PRESENT)
				addAction(Intent.ACTION_POWER_CONNECTED)
				addAction(Intent.ACTION_POWER_DISCONNECTED)
				addAction(Intent.ACTION_BATTERY_CHANGED)
				addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
				addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
				addAction(ACTION_VOLUME_CHANGED)
			}
			val objPkgFilter = IntentFilter().apply {
				addAction(Intent.ACTION_PACKAGE_ADDED)
				addAction(Intent.ACTION_PACKAGE_REPLACED)
				addAction(Intent.ACTION_PACKAGE_REMOVED)
				addDataScheme("package")
			}
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
				objAppCtx.registerReceiver(objBroadcastReceiver, objFilter, Context.RECEIVER_EXPORTED)
				objAppCtx.registerReceiver(objPackageReceiver, objPkgFilter, Context.RECEIVER_EXPORTED)
			} else {
				objAppCtx.registerReceiver(objBroadcastReceiver, objFilter)
				objAppCtx.registerReceiver(objPackageReceiver, objPkgFilter)
			}

			val objBrightObs = object : ContentObserver(Handler(Looper.getMainLooper())) {
				override fun onChange(boolSelfChange: Boolean) {
					val intNewPct = runCatching {
						val intRaw = Settings.System.getInt(objAppCtx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
						((intRaw.coerceIn(0, 255) * 100) / 255).coerceIn(0, 100)
					}.getOrDefault(intLastBrightnessPct)
					val intPrev = intLastBrightnessPct
					intLastBrightnessPct = intNewPct
					if (intPrev in 0..100 && intPrev != intNewPct) {
						DeviceStateCollector.refreshDeviceState(objAppCtx)
						objScope.launch {
							TriggerDispatcher.onBrightnessChanged(objAppCtx, intPrev, intNewPct)
						}
					}
				}
			}
			objAppCtx.contentResolver.registerContentObserver(
				Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
				false,
				objBrightObs
			)
			objBrightnessObserver = objBrightObs

			registerConnectivityCallback(objAppCtx)
			boolIsRegistered = true
		} catch (objException: Exception) {
			Log.e(
				TAG,
				"[DynamicEventMonitor] Error registering dynamic monitors - ${objException.javaClass.simpleName}: ${objException.message}"
			)
		}
	}

	private fun registerConnectivityCallback(objAppCtx: Context) {
		val objConnMgr = objAppCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
		val intFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO
		} else 0

		val objCallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && intFlags != 0) {
			object : ConnectivityManager.NetworkCallback(intFlags) {
				override fun onCapabilitiesChanged(objNetwork: Network, objCaps: NetworkCapabilities) {
					handleConnectivityEvaluation(objAppCtx, objCaps)
				}
				override fun onLost(objNetwork: Network) {
					handleConnectivityEvaluation(objAppCtx, null)
				}
			}
		} else {
			object : ConnectivityManager.NetworkCallback() {
				override fun onCapabilitiesChanged(objNetwork: Network, objCaps: NetworkCapabilities) {
					handleConnectivityEvaluation(objAppCtx, objCaps)
				}
				override fun onLost(objNetwork: Network) {
					handleConnectivityEvaluation(objAppCtx, null)
				}
			}
		}

		val objReq = NetworkRequest.Builder()
			.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
			.build()
		objConnMgr.registerNetworkCallback(objReq, objCallback)
		objNetworkCallback = objCallback
	}

	private fun handleConnectivityEvaluation(objAppCtx: Context, objIncomingCaps: NetworkCapabilities?) {
		// Fast-path: check transport changes directly from NetworkCapabilities to avoid running heavy
		// DeviceStateCollector.refreshDeviceState() on frequent Wi-Fi RSSI / bandwidth ticks.
		val objConnMgr = objAppCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
		val objCaps = objIncomingCaps ?: objConnMgr?.getNetworkCapabilities(objConnMgr.activeNetwork)
		val boolWifiNow = objCaps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
		val boolCellNow = objCaps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
		val boolRoamingNow = objCaps != null && !objCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
		val stringCallbackSsid = if (boolWifiNow) {
			(objCaps?.transportInfo as? WifiInfo)?.ssid?.let { DeviceStateCollector.cleanWifiSsid(it) }.orEmpty()
		} else {
			""
		}

		val boolWifiChanged = boolLastWifiConnected != null && (
			boolLastWifiConnected != boolWifiNow ||
				(boolWifiNow && stringCallbackSsid.isNotBlank() && stringCallbackSsid != stringLastWifiSsid)
			)
		val boolCellChanged = boolLastCellularConnected != null && boolLastCellularConnected != boolCellNow

		if (!boolWifiChanged && !boolCellChanged) {
			boolLastWifiConnected = boolWifiNow
			if (boolWifiNow && stringCallbackSsid.isNotBlank()) stringLastWifiSsid = stringCallbackSsid
			if (!boolWifiNow) stringLastWifiSsid = ""
			boolLastCellularConnected = boolCellNow
			return
		}

		val objState = DeviceStateCollector.refreshDeviceState(objAppCtx)
		val stringEffectiveSsid = stringCallbackSsid.ifBlank { objState.stringWifiSsid }

		if (boolWifiChanged) {
			boolLastWifiConnected = boolWifiNow
			stringLastWifiSsid = if (boolWifiNow) stringEffectiveSsid else ""
			objScope.launch {
				TriggerDispatcher.onWifiChanged(objAppCtx, boolWifiNow, stringEffectiveSsid)
			}
		} else {
			boolLastWifiConnected = boolWifiNow
			stringLastWifiSsid = if (boolWifiNow) stringEffectiveSsid else ""
		}

		if (boolCellChanged) {
			boolLastCellularConnected = boolCellNow
			objScope.launch {
				TriggerDispatcher.onMobileDataChanged(objAppCtx, boolCellNow, boolRoamingNow)
			}
		} else {
			boolLastCellularConnected = boolCellNow
		}
	}

	/**
	 * Unregisters dynamic receivers and network callbacks when monitoring is completely shut down.
	 *
	 * @param objContext Android context.
	 */
	@Synchronized
	fun unregisterAll(objContext: Context) {
		if (!boolIsRegistered) return
		val objAppCtx = objContext.applicationContext
		runCatching { objAppCtx.unregisterReceiver(objBroadcastReceiver) }
		runCatching { objAppCtx.unregisterReceiver(objPackageReceiver) }
		objBrightnessObserver?.let { objObs ->
			runCatching { objAppCtx.contentResolver.unregisterContentObserver(objObs) }
		}
		objBrightnessObserver = null
		objNetworkCallback?.let { objCb ->
			val objConnMgr = objAppCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
			runCatching { objConnMgr?.unregisterNetworkCallback(objCb) }
		}
		objNetworkCallback = null
		boolIsRegistered = false
	}
}
