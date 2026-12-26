package com.antigravity.triggeredwallpaper.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.antigravity.triggeredwallpaper.data.WallpaperRepository
import com.antigravity.triggeredwallpaper.scheduler.WallpaperAlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Restores wallpaper schedules after system changes and handles due alarm deliveries. */
class WallpaperAlarmReceiver : BroadcastReceiver() {

	/**
	 * Re-evaluates schedules only after the repository has loaded from disk.
	 *
	 * @param objContext Receiver context.
	 * @param objIntent Internal alarm or system event.
	 * @return Unit.
	 */
	override fun onReceive(objContext: Context, objIntent: Intent) {
		when (objIntent.action) {
			Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
			"android.intent.action.QUICKBOOT_POWERON", Intent.ACTION_TIME_CHANGED,
			Intent.ACTION_TIMEZONE_CHANGED, WallpaperAlarmScheduler.ACTION_ALARM_TRIGGER -> Unit
			else -> return
		}
		val objPending = goAsync()
		val objApp = objContext.applicationContext
		CoroutineScope(Dispatchers.IO).launch {
			try {
				if (WallpaperRepository.getInstance(objApp).ensureLoaded()) {
					WallpaperActionReceiver.advanceToNextImage(objApp, WallpaperRefreshTrigger.SCHEDULED)
				}
			} catch (objException: Exception) {
				Log.e("WallpaperAlarmReceiver", "[WallpaperAlarmReceiver] Error handling wallpaper schedule - ${objException.javaClass.simpleName}: ${objException.message}")
			} finally {
				objPending.finish()
			}
		}
	}
}
