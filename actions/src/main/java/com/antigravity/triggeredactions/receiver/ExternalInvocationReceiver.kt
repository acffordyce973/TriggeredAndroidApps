package com.antigravity.triggeredactions.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.antigravity.triggeredactions.engine.TriggerDispatcher
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Receives authenticated requests from automation tools using a device-local access key. */
class ExternalInvocationReceiver : BroadcastReceiver() {

	/**
	 * Checks the access key and dispatches an eligible external request.
	 *
	 * @param objContext Receiver context.
	 * @param objIntent External invocation broadcast with its key and set selector.
	 * @return Unit. Requests without valid device authorization are discarded.
	 */
	override fun onReceive(objContext: Context, objIntent: Intent) {
		if (objIntent.action != ACTION_EXTERNAL_TRIGGER) return
		val objPending = goAsync()
		val objApp = objContext.applicationContext
		CoroutineScope(Dispatchers.IO).launch {
			try {
				val stringKey = objApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return@launch
				val stringSuppliedKey = objIntent.getStringExtra("access_key") ?: return@launch
				if (stringSuppliedKey.length != stringKey.length ||
					!MessageDigest.isEqual(stringKey.toByteArray(), stringSuppliedKey.toByteArray())) return@launch
				TriggerDispatcher.dispatchExternalInvocation(
					objApp, objIntent.getStringExtra("set_id").orEmpty(), objIntent.getStringExtra("set_name").orEmpty()
				)
			} catch (objException: Exception) {
				Log.e(TAG, "[ExternalInvocationReceiver] Error dispatching external request - ${objException.javaClass.simpleName}: ${objException.message}")
			} finally {
				objPending.finish()
			}
		}
	}

	companion object {
		const val ACTION_EXTERNAL_TRIGGER = "com.antigravity.triggeredactions.ACTION_EXTERNAL_TRIGGER"
		private const val TAG = "ExternalInvocationReceiver"
		private const val PREFS = "external_invocation"
		private const val KEY = "access_key"

		/**
		 * Returns the current local key or generates one at the user's request.
		 *
		 * @param objContext Android context.
		 * @return Access key, or null if it could not be saved.
		 */
		@Synchronized
		fun getOrCreateAccessKey(objContext: Context): String? {
			val objPrefs = objContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
			objPrefs.getString(KEY, null)?.let { return it }
			val stringKey = UUID.randomUUID().toString()
			return stringKey.takeIf { objPrefs.edit().putString(KEY, it).commit() }
		}

		/**
		 * Revokes the local access key so existing callers must be reauthorized.
		 *
		 * @param objContext Android context.
		 * @return True if the revocation was saved.
		 */
		@Synchronized
		fun resetAccessKey(objContext: Context): Boolean {
			return objContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).commit()
		}
	}
}
