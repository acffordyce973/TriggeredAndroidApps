package com.antigravity.triggeredactions.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.antigravity.triggeredactions.data.ActionsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Quick Settings Tile providing a 1-tap toggle to pause or resume the master Triggered Actions engine.
 */
class TriggeredQuickTileService : TileService() {

	private val objScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

	override fun onStartListening() {
		super.onStartListening()
		objScope.launch {
			val objRepo = ActionsRepository.getInstance(applicationContext)
			objRepo.ensureLoaded()
			refreshTileVisual(objRepo.flowSettings.value.boolMasterEngineEnabled)
		}
	}

	/**
	 * Toggles the master engine and displays the persisted state.
	 *
	 * @return Unit.
	 */
	override fun onClick() {
		super.onClick()
		objScope.launch {
			val objRepo = ActionsRepository.getInstance(applicationContext)
			objRepo.ensureLoaded()
			val boolSaved = objRepo.updateAppSettings { it.copy(boolMasterEngineEnabled = !it.boolMasterEngineEnabled) }
			if (!boolSaved) {
				android.widget.Toast.makeText(applicationContext, "Could not save engine state", android.widget.Toast.LENGTH_LONG).show()
			}
			refreshTileVisual(objRepo.flowSettings.value.boolMasterEngineEnabled)
		}
	}

	private fun refreshTileVisual(boolActive: Boolean) {
		val objTile = qsTile ?: return
		objTile.state = if (boolActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
		objTile.subtitle = if (boolActive) "Active" else "Paused"
		objTile.updateTile()
	}
}
