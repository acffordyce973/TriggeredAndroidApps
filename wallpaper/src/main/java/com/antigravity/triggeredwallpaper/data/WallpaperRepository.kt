package com.antigravity.triggeredwallpaper.data

import android.content.Context
import com.antigravity.triggeredcore.model.CoreGeofenceData
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.TokenType
import com.antigravity.triggeredcore.model.UserToken
import com.antigravity.triggeredwallpaper.model.AppSettings
import com.antigravity.triggeredwallpaper.model.FolderSet
import com.antigravity.triggeredwallpaper.model.GeofenceArea
import com.antigravity.triggeredwallpaper.model.ImageItem
import com.antigravity.triggeredwallpaper.model.WallpaperTarget
import com.antigravity.triggeredwallpaper.scheduler.WallpaperAlarmScheduler
import com.antigravity.triggeredwallpaper.scheduler.WallpaperGeofenceScheduler
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private data class ExternalGeofenceEnvelope(
	val listGeofences: List<GeofenceArea> = emptyList()
)

@Serializable
data class WallpaperConfigData(
	val listFolderSets: List<FolderSet> = emptyList(),
	val listUserTokens: List<UserToken> = emptyList(),
	val listGeofences: List<GeofenceArea> = emptyList(),
	val objSettings: AppSettings = AppSettings(),
	val stringSourceDeviceId: String = ""
)

class WallpaperRepository private constructor(private val appContext: Context) {

	private val jsonSerializer = Json {
		ignoreUnknownKeys = true
		prettyPrint = true
		encodeDefaults = true
	}

	private val configFile = File(appContext.filesDir, "wallpaper_config.json")
	private val objMutex = Mutex()
	private val repositoryScope = CoroutineScope(Dispatchers.IO)

	private val _flowFolderSets = MutableStateFlow<List<FolderSet>>(emptyList())
	val flowFolderSets: StateFlow<List<FolderSet>> = _flowFolderSets.asStateFlow()

	private val _flowUserTokens = MutableStateFlow<List<UserToken>>(emptyList())
	val flowUserTokens: StateFlow<List<UserToken>> = _flowUserTokens.asStateFlow()

	private val _flowGeofences = MutableStateFlow<List<GeofenceArea>>(emptyList())
	val flowGeofences: StateFlow<List<GeofenceArea>> = _flowGeofences.asStateFlow()

	private val _flowSettings = MutableStateFlow(AppSettings())
	val flowSettings: StateFlow<AppSettings> = _flowSettings.asStateFlow()

	private fun getLocalDeviceId(): String {
		val objPrefs = appContext.getSharedPreferences("triggered_wallpaper_device_prefs", Context.MODE_PRIVATE)
		val stringExisting = objPrefs.getString("device_uuid", null)
		if (!stringExisting.isNullOrBlank()) return stringExisting
		val stringGenerated = UUID.randomUUID().toString()
		objPrefs.edit().putString("device_uuid", stringGenerated).apply()
		return stringGenerated
	}

	private fun normalizeWallpaperConfig(objData: WallpaperConfigData): WallpaperConfigData {
		val listTokens = if (objData.listUserTokens.isNotEmpty()) {
			objData.listUserTokens
		} else {
			val setKeys = mutableSetOf<String>()
			objData.listGeofences.map { objGeo ->
				val stringKey = TokenKeyHelper.generateUniqueKey(objGeo.stringName, setKeys)
				setKeys.add(stringKey)
				UserToken(
					stringId = objGeo.stringId,
					stringKey = stringKey,
					stringDisplayName = objGeo.stringName,
					enumType = TokenType.GEOFENCE,
					objGeofence = CoreGeofenceData(
						doubleLatitude = objGeo.doubleLatitude,
						doubleLongitude = objGeo.doubleLongitude,
						floatRadiusMeters = objGeo.floatRadiusMeters
					)
				)
			}
		}
		return objData.copy(
			listUserTokens = listTokens,
			listGeofences = projectGeofencesFromTokens(listTokens)
		)
	}

	private fun projectGeofencesFromTokens(listTokens: List<UserToken>): List<GeofenceArea> {
		return listTokens.mapNotNull { objTok ->
			if (objTok.enumType != TokenType.GEOFENCE || objTok.boolIsUndefined) return@mapNotNull null
			val objGeo = objTok.objGeofence ?: return@mapNotNull null
			GeofenceArea(
				stringId = objTok.stringId,
				stringName = objTok.stringDisplayName,
				doubleLatitude = objGeo.doubleLatitude,
				doubleLongitude = objGeo.doubleLongitude,
				floatRadiusMeters = objGeo.floatRadiusMeters
			)
		}
	}

	private fun currentWallpaperSnapshot(): WallpaperConfigData = WallpaperConfigData(
		listFolderSets = _flowFolderSets.value,
		listUserTokens = _flowUserTokens.value,
		listGeofences = _flowGeofences.value,
		objSettings = _flowSettings.value,
		stringSourceDeviceId = getLocalDeviceId()
	)

	/**
	 * Inserts or updates a [UserToken] and synchronizes projected geofences and hardware geofence registrations.
	 */
	suspend fun saveUserToken(objToken: UserToken) = withContext(Dispatchers.IO) {
		objMutex.withLock {
			val listCurrent = _flowUserTokens.value.toMutableList()
			val intIndex = listCurrent.indexOfFirst { it.stringId == objToken.stringId }
			val objClean = objToken.copy(stringKey = TokenKeyHelper.normalizeTokenKey(objToken.stringKey))
			if (intIndex >= 0) listCurrent[intIndex] = objClean else listCurrent.add(objClean)
			_flowUserTokens.value = listCurrent
			val listProjectedGeos = projectGeofencesFromTokens(listCurrent)
			_flowGeofences.value = listProjectedGeos
			saveConfigInternal(currentWallpaperSnapshot())
			WallpaperGeofenceScheduler.synchronizeGeofences(appContext, listProjectedGeos, _flowFolderSets.value)
		}
	}

	/**
	 * Deletes a [UserToken] by ID and synchronizes projected geofences.
	 */
	suspend fun deleteUserToken(stringTokenId: String) = withContext(Dispatchers.IO) {
		objMutex.withLock {
			val listCurrent = _flowUserTokens.value.filterNot { it.stringId == stringTokenId }
			_flowUserTokens.value = listCurrent
			val listProjectedGeos = projectGeofencesFromTokens(listCurrent)
			_flowGeofences.value = listProjectedGeos
			saveConfigInternal(currentWallpaperSnapshot())
			WallpaperGeofenceScheduler.synchronizeGeofences(appContext, listProjectedGeos, _flowFolderSets.value)
		}
	}

	// In-memory cache of scanned images per folder set and shuffle queues
	private val mapScannedImages = mutableMapOf<String, List<ImageItem>>()
	private val mapShuffleQueues = mutableMapOf<String, MutableList<ImageItem>>()

	init {
		loadConfiguration()
	}

	fun loadConfiguration() {
		repositoryScope.launch {
			objMutex.withLock {
				try {
					if (configFile.exists()) {
						val stringJson = configFile.readText()
						val objData = normalizeWallpaperConfig(jsonSerializer.decodeFromString<WallpaperConfigData>(stringJson))
						_flowFolderSets.value = objData.listFolderSets
						_flowUserTokens.value = objData.listUserTokens
						_flowGeofences.value = objData.listGeofences
						_flowSettings.value = objData.objSettings
						WallpaperGeofenceScheduler.synchronizeGeofences(appContext, objData.listGeofences, objData.listFolderSets)
					} else {
						// Create initial sample configuration
						val objInitialData = normalizeWallpaperConfig(
							WallpaperConfigData(
								listFolderSets = listOf(
									FolderSet(
										stringId = "sample_default",
										stringName = "All Wallpapers",
										listFolderUris = emptyList(),
										boolQuickTileEnabled = true,
										intIntervalMinutes = 60,
										boolChangeOnRotate = true,
										boolChangeOnFold = true,
										boolChangeOnCharging = false,
										boolChangeOnDoubleTap = true,
										wallpaperTarget = WallpaperTarget.BOTH
									)
								),
								listGeofences = listOf(
									GeofenceArea(
										stringId = "geo_home",
										stringName = "Home",
										doubleLatitude = 37.4220,
										doubleLongitude = -122.0841,
										floatRadiusMeters = 200f
									)
								),
								objSettings = AppSettings()
							)
						)
						saveConfigInternal(objInitialData)
						_flowFolderSets.value = objInitialData.listFolderSets
						_flowUserTokens.value = objInitialData.listUserTokens
						_flowGeofences.value = objInitialData.listGeofences
						_flowSettings.value = objInitialData.objSettings
						WallpaperGeofenceScheduler.synchronizeGeofences(appContext, objInitialData.listGeofences, objInitialData.listFolderSets)
					}
				} catch (e: Exception) {
					e.printStackTrace()
				}
			}
		}
	}

	private fun saveConfigInternal(objData: WallpaperConfigData) {
		try {
			val stringJson = jsonSerializer.encodeToString(objData)
			configFile.writeText(stringJson)
		} catch (e: Exception) {
			e.printStackTrace()
		}
	}

	suspend fun saveFolderSet(objSet: FolderSet) = withContext(Dispatchers.IO) {
		objMutex.withLock {
			val listCurrent = _flowFolderSets.value.toMutableList()
			val intExistingIndex = listCurrent.indexOfFirst { it.stringId == objSet.stringId }
			if (intExistingIndex >= 0) {
				listCurrent[intExistingIndex] = objSet
			} else {
				listCurrent.add(objSet)
			}
			_flowFolderSets.value = listCurrent
			// Invalidate cache for this set
			mapScannedImages.remove(objSet.stringId)
			mapShuffleQueues.remove(objSet.stringId)

			saveConfigInternal(
				WallpaperConfigData(
					listFolderSets = listCurrent,
					listGeofences = _flowGeofences.value,
					objSettings = _flowSettings.value
				)
			)
			WallpaperGeofenceScheduler.synchronizeGeofences(appContext, _flowGeofences.value, listCurrent)
			WallpaperAlarmScheduler.scheduleNextAlarm(appContext)
		}
	}

	suspend fun deleteFolderSet(stringSetId: String) = withContext(Dispatchers.IO) {
		objMutex.withLock {
			val listCurrent = _flowFolderSets.value.filterNot { it.stringId == stringSetId }
			_flowFolderSets.value = listCurrent
			mapScannedImages.remove(stringSetId)
			mapShuffleQueues.remove(stringSetId)

			saveConfigInternal(
				WallpaperConfigData(
					listFolderSets = listCurrent,
					listGeofences = _flowGeofences.value,
					objSettings = _flowSettings.value
				)
			)
			WallpaperGeofenceScheduler.synchronizeGeofences(appContext, _flowGeofences.value, listCurrent)
			WallpaperAlarmScheduler.scheduleNextAlarm(appContext)
		}
	}

	suspend fun saveGeofence(objGeofence: GeofenceArea) = withContext(Dispatchers.IO) {
		objMutex.withLock {
			val listCurrent = _flowGeofences.value.toMutableList()
			val intIndex = listCurrent.indexOfFirst { it.stringId == objGeofence.stringId }
			if (intIndex >= 0) {
				listCurrent[intIndex] = objGeofence
			} else {
				listCurrent.add(objGeofence)
			}
			_flowGeofences.value = listCurrent

			saveConfigInternal(
				WallpaperConfigData(
					listFolderSets = _flowFolderSets.value,
					listGeofences = listCurrent,
					objSettings = _flowSettings.value
				)
			)
			WallpaperGeofenceScheduler.synchronizeGeofences(appContext, listCurrent, _flowFolderSets.value)
		}
	}

	suspend fun deleteGeofence(stringGeofenceId: String) = withContext(Dispatchers.IO) {
		objMutex.withLock {
			val listCurrent = _flowGeofences.value.filterNot { it.stringId == stringGeofenceId }
			_flowGeofences.value = listCurrent

			saveConfigInternal(
				WallpaperConfigData(
					listFolderSets = _flowFolderSets.value,
					listGeofences = listCurrent,
					objSettings = _flowSettings.value
				)
			)
			WallpaperGeofenceScheduler.synchronizeGeofences(appContext, listCurrent, _flowFolderSets.value)
		}
	}

	suspend fun updateAppSettings(transform: (AppSettings) -> AppSettings) = withContext(Dispatchers.IO) {
		objMutex.withLock {
			val objUpdated = transform(_flowSettings.value)
			if (objUpdated == _flowSettings.value) {
				return@withContext
			}
			_flowSettings.value = objUpdated
			saveConfigInternal(
				WallpaperConfigData(
					listFolderSets = _flowFolderSets.value,
					listGeofences = _flowGeofences.value,
					objSettings = objUpdated
				)
			)
		}
	}

	fun exportConfigurationJson(): String {
		return jsonSerializer.encodeToString(currentWallpaperSnapshot())
	}

	suspend fun importConfigurationJson(
		stringJson: String,
		boolKeepExistingPerDeviceValues: Boolean = true
	): Boolean = withContext(Dispatchers.IO) {
		objMutex.withLock {
			try {
				val objRaw = jsonSerializer.decodeFromString<WallpaperConfigData>(stringJson)
				val objNormalized = normalizeWallpaperConfig(objRaw)
				val boolSameDevice = objRaw.stringSourceDeviceId.isNotBlank() &&
					objRaw.stringSourceDeviceId == getLocalDeviceId()
				val listMergedTokens = TokenKeyHelper.applyPerDeviceImport(
					listImported = objNormalized.listUserTokens,
					listExistingLocal = _flowUserTokens.value,
					boolSameDevice = boolSameDevice,
					boolKeepExistingLocalValues = boolKeepExistingPerDeviceValues
				)
				val listProjectedGeos = projectGeofencesFromTokens(listMergedTokens)
				val listMergedFolderSets = preserveLocalFolderSetEnabledStates(
					listImported = objNormalized.listFolderSets,
					listExistingLocal = _flowFolderSets.value
				)
				val objApplied = objNormalized.copy(
					listFolderSets = listMergedFolderSets,
					listUserTokens = listMergedTokens,
					listGeofences = listProjectedGeos,
					stringSourceDeviceId = getLocalDeviceId()
				)
				_flowFolderSets.value = objApplied.listFolderSets
				_flowUserTokens.value = listMergedTokens
				_flowGeofences.value = listProjectedGeos
				_flowSettings.value = objApplied.objSettings
				saveConfigInternal(objApplied)
				clearImageCache()
				WallpaperGeofenceScheduler.synchronizeGeofences(appContext, listProjectedGeos, objApplied.listFolderSets)
				WallpaperAlarmScheduler.scheduleNextAlarm(appContext)
				true
			} catch (e: Exception) {
				e.printStackTrace()
				false
			}
		}
	}

	/**
	 * Merges `listGeofences` from an external JSON backup (such as Triggered Device Actions exports).
	 *
	 * @param stringJson Raw JSON text containing `listGeofences`.
	 * @return Number of geofences imported/updated, or `-1` on parse error.
	 */
	suspend fun importGeofencesFromExternalJson(stringJson: String): Int = withContext(Dispatchers.IO) {
		objMutex.withLock {
			val objEnvelope = try {
				jsonSerializer.decodeFromString<ExternalGeofenceEnvelope>(stringJson)
			} catch (objException: Exception) {
				objException.printStackTrace()
				return@withContext -1
			}

			if (objEnvelope.listGeofences.isEmpty()) return@withContext 0

			val listMerged = _flowGeofences.value.toMutableList()
			for (objGeo in objEnvelope.listGeofences) {
				val intExisting = listMerged.indexOfFirst {
					it.stringId == objGeo.stringId || it.stringName.equals(objGeo.stringName, ignoreCase = true)
				}
				if (intExisting >= 0) {
					listMerged[intExisting] = objGeo
				} else {
					listMerged.add(objGeo)
				}
			}
			_flowGeofences.value = listMerged
			saveConfigInternal(
				WallpaperConfigData(
					listFolderSets = _flowFolderSets.value,
					listGeofences = listMerged,
					objSettings = _flowSettings.value
				)
			)
			WallpaperGeofenceScheduler.synchronizeGeofences(appContext, listMerged, _flowFolderSets.value)
			objEnvelope.listGeofences.size
		}
	}

	/**
	 * Merges a user-selected list of [UserToken]s from an external Triggered app JSON backup.
	 *
	 * @param listSelectedTokens Tokens chosen by the user in the selective import dialog.
	 * @return Number of tokens imported/updated.
	 */
	suspend fun importSelectedTokens(listSelectedTokens: List<UserToken>): Int = withContext(Dispatchers.IO) {
		if (listSelectedTokens.isEmpty()) return@withContext 0
		objMutex.withLock {
			val listCurrent = _flowUserTokens.value.toMutableList()
			val listProcessed = TokenKeyHelper.applyPerDeviceImport(
				listImported = listSelectedTokens,
				listExistingLocal = listCurrent,
				boolSameDevice = false,
				boolKeepExistingLocalValues = true
			)
			for (objTok in listProcessed) {
				val stringNormKey = TokenKeyHelper.normalizeTokenKey(objTok.stringKey)
				val intExisting = listCurrent.indexOfFirst {
					it.stringId == objTok.stringId || TokenKeyHelper.normalizeTokenKey(it.stringKey) == stringNormKey
				}
				val objClean = objTok.copy(stringKey = stringNormKey)
				if (intExisting >= 0) {
					listCurrent[intExisting] = objClean.copy(stringId = listCurrent[intExisting].stringId)
				} else {
					listCurrent.add(objClean)
				}
			}
			_flowUserTokens.value = listCurrent
			val listProjectedGeos = projectGeofencesFromTokens(listCurrent)
			_flowGeofences.value = listProjectedGeos
			saveConfigInternal(
				WallpaperConfigData(
					listFolderSets = _flowFolderSets.value,
					listUserTokens = listCurrent,
					listGeofences = listProjectedGeos,
					objSettings = _flowSettings.value,
					stringSourceDeviceId = getLocalDeviceId()
				)
			)
			WallpaperGeofenceScheduler.synchronizeGeofences(appContext, listProjectedGeos, _flowFolderSets.value)
			listSelectedTokens.size
		}
	}

	fun clearImageCache() {
		mapScannedImages.clear()
		mapShuffleQueues.clear()
	}

	fun isImageFileAccessible(objImage: ImageItem): Boolean {
		return try {
			val stringUri = objImage.stringUri
			if (stringUri.startsWith("file://") || stringUri.startsWith("/")) {
				val filePhysical = ImageScanner.resolvePhysicalFile(stringUri)
					?: File(android.net.Uri.parse(stringUri).path ?: stringUri)
				filePhysical.exists() && filePhysical.canRead() && filePhysical.length() > 0L
			} else {
				val uri = android.net.Uri.parse(stringUri)
				appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
			}
		} catch (e: Exception) {
			false
		}
	}

	suspend fun getImagesForSet(objSet: FolderSet, boolForceRescan: Boolean = false): List<ImageItem> = withContext(Dispatchers.IO) {
		if (!boolForceRescan) {
			val listCached = mapScannedImages[objSet.stringId]
			if (!listCached.isNullOrEmpty()) {
				return@withContext listCached
			}
		}

		val listFound = mutableListOf<ImageItem>()
		val listResolvedFolderUris = TokenKeyHelper.expandListEntries(objSet.listFolderUris, _flowUserTokens.value)
		for (stringUri in listResolvedFolderUris) {
			val listFolderImages = ImageScanner.scanFolderImages(appContext, stringUri)
			listFound.addAll(listFolderImages)
		}

		val listValid = listFound.filter { isImageFileAccessible(it) }
		mapScannedImages[objSet.stringId] = listValid
		return@withContext listValid
	}

	suspend fun selectNextImage(objSet: FolderSet): ImageItem? = withContext(Dispatchers.IO) {
		val listImages = getImagesForSet(objSet)
		if (listImages.isEmpty()) {
			return@withContext null
		}

		val boolRandomize = _flowSettings.value.boolRandomizeImages
		if (!boolRandomize) {
			for (objCandidate in listImages) {
				if (isImageFileAccessible(objCandidate)) {
					return@withContext objCandidate
				}
			}
			val listFresh = getImagesForSet(objSet, boolForceRescan = true)
			return@withContext listFresh.firstOrNull { isImageFileAccessible(it) }
		}

		var queue = mapShuffleQueues[objSet.stringId]
		if (queue == null || queue.isEmpty()) {
			val listShuffled = listImages.filter { isImageFileAccessible(it) }.shuffled().toMutableList()
			mapShuffleQueues[objSet.stringId] = listShuffled
			queue = listShuffled
		}

		while (queue.isNotEmpty()) {
			val objCandidate = queue.removeAt(0)
			if (isImageFileAccessible(objCandidate)) {
				return@withContext objCandidate
			}
		}

		// Queue exhausted or all candidates were deleted; perform fresh scan
		val listFresh = getImagesForSet(objSet, boolForceRescan = true)
		val listFreshValid = listFresh.filter { isImageFileAccessible(it) }.shuffled().toMutableList()
		if (listFreshValid.isNotEmpty()) {
			val objSelected = listFreshValid.removeAt(0)
			mapShuffleQueues[objSet.stringId] = listFreshValid
			return@withContext objSelected
		}

		return@withContext null
	}

	companion object {
		@Volatile
		private var instance: WallpaperRepository? = null

		fun getInstance(context: Context): WallpaperRepository {
			return instance ?: synchronized(this) {
				instance ?: WallpaperRepository(context.applicationContext).also { instance = it }
			}
		}

		/**
		 * Preserves each existing local [FolderSet]'s enabled/disabled state when importing a configuration,
		 * while overwriting all other fields from [listImported] and keeping imported defaults for brand-new sets.
		 *
		 * @param listImported Folder Sets decoded from the imported configuration JSON.
		 * @param listExistingLocal Current local Folder Sets on this device.
		 * @return Imported Folder Sets with local `boolIsEnabled` preserved for any matching existing sets.
		 */
		fun preserveLocalFolderSetEnabledStates(
			listImported: List<FolderSet>,
			listExistingLocal: List<FolderSet>
		): List<FolderSet> {
			if (listExistingLocal.isEmpty()) return listImported
			val mapExistingById = listExistingLocal.associate { it.stringId to it.boolIsEnabled }
			val mapExistingByName = listExistingLocal.associate { it.stringName.trim().lowercase() to it.boolIsEnabled }
			return listImported.map { objSet ->
				val boolLocalEnabled = mapExistingById[objSet.stringId]
					?: mapExistingByName[objSet.stringName.trim().lowercase()]
				if (boolLocalEnabled != null) objSet.copy(boolIsEnabled = boolLocalEnabled) else objSet
			}
		}
	}
}
