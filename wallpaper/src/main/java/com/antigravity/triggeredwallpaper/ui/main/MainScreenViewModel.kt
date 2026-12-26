package com.antigravity.triggeredwallpaper.ui.main

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.antigravity.triggeredcore.model.UserToken
import com.antigravity.triggeredwallpaper.data.WallpaperRepository
import com.antigravity.triggeredwallpaper.engine.ConflictDetector
import com.antigravity.triggeredwallpaper.model.AppSettings
import com.antigravity.triggeredwallpaper.model.ConflictInfo
import com.antigravity.triggeredwallpaper.model.FolderSet
import com.antigravity.triggeredwallpaper.model.GeofenceArea
import com.antigravity.triggeredwallpaper.model.formatBackupFilename
import com.antigravity.triggeredwallpaper.receiver.WallpaperActionReceiver
import com.antigravity.triggeredwallpaper.receiver.WallpaperRefreshTrigger
import com.antigravity.triggeredwallpaper.service.TriggeredWallpaperService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MainUiState(
	val listFolderSets: List<FolderSet> = emptyList(),
	val listUserTokens: List<UserToken> = emptyList(),
	val listGeofences: List<GeofenceArea> = emptyList(),
	val objSettings: AppSettings = AppSettings(),
	val listConflicts: List<ConflictInfo> = emptyList(),
	val mapSetImageCounts: Map<String, Int> = emptyMap(),
	val boolIsLoading: Boolean = false
)

class MainScreenViewModel(application: Application) : AndroidViewModel(application) {

	private val repository = WallpaperRepository.getInstance(application)
	private val _mapImageCounts = MutableStateFlow<Map<String, Int>>(emptyMap())

	val flowUiState: StateFlow<MainUiState> = combine(
		repository.flowFolderSets,
		repository.flowUserTokens,
		repository.flowGeofences,
		repository.flowSettings,
		_mapImageCounts
	) { listSets, listTokens, listGeos, objSettings, mapCounts ->
		val listConflicts = ConflictDetector.detectConflicts(listSets)
		MainUiState(
			listFolderSets = listSets,
			listUserTokens = listTokens,
			listGeofences = listGeos,
			objSettings = objSettings,
			listConflicts = listConflicts,
			mapSetImageCounts = mapCounts,
			boolIsLoading = false
		)
	}.stateIn(
		viewModelScope,
		SharingStarted.WhileSubscribed(5000),
		MainUiState(boolIsLoading = true)
	)

	init {
		viewModelScope.launch {
			combine(repository.flowFolderSets, repository.flowUserTokens) { listSets, _ -> listSets }
				.collect { refreshImageCounts() }
		}
		viewModelScope.launch {
			repository.flowConfigErrors.collect { stringMessage ->
				Toast.makeText(getApplication<Application>(), stringMessage, Toast.LENGTH_LONG).show()
			}
		}
	}

	/**
	 * Recomputes folder counts from the current resolved folder lists.
	 *
	 * @return Unit.
	 */
	fun refreshImageCounts() {
		viewModelScope.launch {
			val listSets = repository.flowFolderSets.value
			val mapCounts = mutableMapOf<String, Int>()
			for (objSet in listSets) {
				val listImages = repository.getImagesForSet(objSet, boolForceRescan = true)
				mapCounts[objSet.stringId] = listImages.size
			}
			_mapImageCounts.value = mapCounts
		}
	}

	fun saveUserToken(objToken: UserToken) {
		viewModelScope.launch { repository.saveUserToken(objToken) }
	}

	fun deleteUserToken(stringTokenId: String) {
		viewModelScope.launch { repository.deleteUserToken(stringTokenId) }
	}

	fun saveFolderSet(objSet: FolderSet) {
		viewModelScope.launch {
			if (repository.saveFolderSet(objSet)) {
				WallpaperActionReceiver.advanceToNextImage(getApplication(), WallpaperRefreshTrigger.CONDITIONS)
			}
		}
	}

	fun toggleFolderSetEnabled(objSet: FolderSet, boolEnabled: Boolean) {
		viewModelScope.launch {
			val objUpdated = objSet.copy(boolIsEnabled = boolEnabled)
			if (repository.saveFolderSet(objUpdated)) {
				WallpaperActionReceiver.advanceToNextImage(getApplication(), WallpaperRefreshTrigger.CONDITIONS)
			}
		}
	}

	fun deleteFolderSet(stringSetId: String) {
		viewModelScope.launch {
			if (repository.deleteFolderSet(stringSetId)) {
				WallpaperActionReceiver.advanceToNextImage(getApplication(), WallpaperRefreshTrigger.CONDITIONS)
			}
		}
	}

	fun addFolderToSet(objSet: FolderSet, uriFolder: Uri, context: Context) {
		try {
			context.contentResolver.takePersistableUriPermission(
				uriFolder,
				Intent.FLAG_GRANT_READ_URI_PERMISSION
			)
		} catch (e: Exception) {
			e.printStackTrace()
		}

		val stringUri = uriFolder.toString()
		if (!objSet.listFolderUris.contains(stringUri)) {
			val listUpdatedUris = objSet.listFolderUris + stringUri
			val objUpdatedSet = objSet.copy(listFolderUris = listUpdatedUris)
			saveFolderSet(objUpdatedSet)
		}
	}

	fun removeFolderFromSet(objSet: FolderSet, stringFolderUri: String) {
		val listUpdatedUris = objSet.listFolderUris.filterNot { it == stringFolderUri }
		val objUpdatedSet = objSet.copy(listFolderUris = listUpdatedUris)
		saveFolderSet(objUpdatedSet)
	}

	fun saveGeofence(objGeofence: GeofenceArea) {
		viewModelScope.launch {
			repository.saveGeofence(objGeofence)
		}
	}

	fun deleteGeofence(stringGeofenceId: String) {
		viewModelScope.launch {
			repository.deleteGeofence(stringGeofenceId)
		}
	}

	fun duplicateFolderSet(objSet: FolderSet) {
		viewModelScope.launch {
			val objDuplicated = objSet.copy(
				stringId = java.util.UUID.randomUUID().toString(),
				stringName = "${objSet.stringName} (Copy)"
			)
			repository.saveFolderSet(objDuplicated)
		}
	}

	fun exportConfiguration(onResult: (fileExported: java.io.File?) -> Unit) {
		viewModelScope.launch {
			try {
				if (!repository.ensureLoaded()) {
					onResult(null)
					return@launch
				}
				val stringJson = repository.exportConfigurationJson()
				val fileDownloadDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
				if (!fileDownloadDir.exists()) fileDownloadDir.mkdirs()
				val objSettings = repository.flowSettings.value
				val stringFilename = formatBackupFilename(objSettings.stringBackupFilenameTemplate)
				val fileExport = java.io.File(fileDownloadDir, stringFilename)
				fileExport.writeText(stringJson)
				onResult(fileExport)
			} catch (e: Exception) {
				e.printStackTrace()
				onResult(null)
			}
		}
	}

	fun importConfiguration(stringJson: String, onResult: (Boolean) -> Unit) {
		viewModelScope.launch {
			val boolSuccess = repository.importConfigurationJson(stringJson)
			if (boolSuccess) {
				WallpaperActionReceiver.advanceToNextImage(getApplication(), WallpaperRefreshTrigger.CONDITIONS)
			}
			onResult(boolSuccess)
		}
	}

	/**
	 * Imports `listGeofences` from a Triggered Device Actions (or compatible) JSON backup.
	 *
	 * @param stringJson Raw JSON backup contents.
	 * @param onResult Callback receiving the count of imported geofences (or `-1` on parse error).
	 */
	fun importGeofencesFromExternalBackup(stringJson: String, onResult: (Int) -> Unit) {
		viewModelScope.launch {
			val intCount = repository.importGeofencesFromExternalJson(stringJson)
			onResult(intCount)
		}
	}

	/**
	 * Imports a user-selected subset of [UserToken]s from an external Triggered app JSON backup.
	 */
	fun importSelectedTokens(listTokens: List<UserToken>, onResult: (Int) -> Unit) {
		viewModelScope.launch {
			val intCount = repository.importSelectedTokens(listTokens)
			onResult(intCount)
		}
	}

	/**
	 * Applies a settings edit and re-evaluates screens when targeting changes.
	 *
	 * @param transform Function updating the current persisted settings.
	 * @return Unit.
	 */
	fun updateSettings(transform: (AppSettings) -> AppSettings) {
		viewModelScope.launch {
			val objBefore = repository.flowSettings.value
			if (repository.updateAppSettings(transform)) {
				val objAfter = repository.flowSettings.value
				if (objBefore.boolSeparateHomeAndLock != objAfter.boolSeparateHomeAndLock ||
					objBefore.boolQuickTileActive != objAfter.boolQuickTileActive) {
					WallpaperActionReceiver.advanceToNextImage(getApplication(), WallpaperRefreshTrigger.CONDITIONS)
				}
			}
		}
	}

	fun triggerNextWallpaper(context: Context) {
		viewModelScope.launch {
			WallpaperActionReceiver.advanceToNextImage(context)
		}
	}
}
