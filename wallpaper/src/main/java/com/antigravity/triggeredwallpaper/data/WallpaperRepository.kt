package com.antigravity.triggeredwallpaper.data

import android.content.Context
import android.util.Log
import com.antigravity.triggeredcore.data.writeAtomicConfig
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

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
	private val objRepositoryScope = CoroutineScope(Dispatchers.IO)

	@Volatile
	private var objCommittedConfig: WallpaperConfigData? = null
	private var boolInitialized = false
	private var boolConfigUnreadable = false
	private val objConfigErrors = MutableSharedFlow<String>(extraBufferCapacity = 1)
	val flowConfigErrors = objConfigErrors.asSharedFlow()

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

	/**
	 * Reads the last committed wallpaper configuration as a single snapshot.
	 *
	 * @return Published configuration, or null before a successful load or commit.
	 */
	internal fun getCommittedConfig(): WallpaperConfigData? = objCommittedConfig

	/**
	 * Builds a snapshot for mutation or export, with this installation's ID.
	 *
	 * @return Current [WallpaperConfigData] or an empty initial snapshot.
	 */
	private fun currentWallpaperSnapshot(): WallpaperConfigData =
		(objCommittedConfig ?: WallpaperConfigData()).copy(stringSourceDeviceId = getLocalDeviceId())

	/**
	 * Inserts or updates a [UserToken] and synchronizes projected geofences and hardware geofence registrations.
	 */
	suspend fun saveUserToken(objToken: UserToken) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val listCurrent = _flowUserTokens.value.toMutableList()
			val intIndex = listCurrent.indexOfFirst { it.stringId == objToken.stringId }
			val objClean = objToken.copy(stringKey = TokenKeyHelper.normalizeTokenKey(objToken.stringKey))
			if (intIndex >= 0) listCurrent[intIndex] = objClean else listCurrent.add(objClean)
			val objUpdated = currentWallpaperSnapshot().copy(listUserTokens = listCurrent, listGeofences = projectGeofencesFromTokens(listCurrent))
			if (!commitConfig(objUpdated)) return@withLock false
			synchronizeGeofences(objUpdated)
			true
		}
	}

	/**
	 * Deletes a [UserToken] by ID and synchronizes projected geofences.
	 */
	suspend fun deleteUserToken(stringTokenId: String) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val listCurrent = _flowUserTokens.value.filterNot { it.stringId == stringTokenId }
			val objUpdated = currentWallpaperSnapshot().copy(listUserTokens = listCurrent, listGeofences = projectGeofencesFromTokens(listCurrent))
			if (!commitConfig(objUpdated)) return@withLock false
			synchronizeGeofences(objUpdated)
			true
		}
	}

	/** Cache entry tied to the resolved folders, so token edits invalidate old scans. */
	private data class ScannedImages(val listFolders: List<String>, val listImages: List<ImageItem>)

	private val mapScannedImages = ConcurrentHashMap<String, ScannedImages>()
	private val mapShuffleQueues = ConcurrentHashMap<Pair<String, WallpaperTarget>, List<ImageItem>>()

	init {
		objRepositoryScope.launch { ensureLoaded() }
	}

	/**
	 * Loads the configuration once before any trigger or mutation can read it.
	 *
	 * @return True if a usable configuration has been published.
	 */
	suspend fun ensureLoaded(): Boolean = withContext(Dispatchers.IO) {
		objMutex.withLock {
			if (boolInitialized) return@withLock objCommittedConfig != null
			boolInitialized = true
			try {
				if (configFile.exists()) {
					val objData = normalizeWallpaperConfig(jsonSerializer.decodeFromString<WallpaperConfigData>(configFile.readText()))
					publishConfig(objData)
				} else {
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
					if (!commitConfig(objInitialData)) return@withLock false
				}
			} catch (objException: Exception) {
				boolConfigUnreadable = true
				Log.e(TAG, "[WallpaperRepository] Error loading configuration - ${objException.javaClass.simpleName}: ${objException.message}")
				objConfigErrors.tryEmit("Could not load the saved configuration. Restore a backup to replace it.")
				return@withLock false
			}
			val objData = objCommittedConfig ?: return@withLock false
			synchronizeGeofences(objData)
			true
		}
	}

	/**
	 * Publishes a persisted configuration and refreshes image caches when folder definitions change.
	 *
	 * @param objData Configuration loaded from disk or just committed.
	 * @return Unit.
	 */
	private fun publishConfig(objData: WallpaperConfigData) {
		val objPrevious = objCommittedConfig
		if (objPrevious == null || objPrevious.listFolderSets != objData.listFolderSets || objPrevious.listUserTokens != objData.listUserTokens) {
			clearImageCache()
		}
		objCommittedConfig = objData
		_flowFolderSets.value = objData.listFolderSets
		_flowUserTokens.value = objData.listUserTokens
		_flowGeofences.value = objData.listGeofences
		_flowSettings.value = objData.objSettings
	}

	/**
	 * Saves and publishes the configuration under the repository mutex.
	 *
	 * @param objData Complete configuration to commit.
	 * @param boolReplaceUnreadable Whether to allow an explicit backup restore over unreadable data.
	 * @return True after successful persistence and publication.
	 */
	private fun commitConfig(objData: WallpaperConfigData, boolReplaceUnreadable: Boolean = false): Boolean {
		if (boolConfigUnreadable && !boolReplaceUnreadable) {
			objConfigErrors.tryEmit("The saved configuration could not be read. Restore a backup to replace it.")
			return false
		}
		try {
			writeAtomicConfig(configFile, jsonSerializer.encodeToString(objData))
		} catch (objException: Exception) {
			Log.e(TAG, "[WallpaperRepository] Error writing configuration - ${objException.javaClass.simpleName}: ${objException.message}")
			objConfigErrors.tryEmit("Could not save the configuration. Your previous settings are still in use.")
			return false
		}
		boolConfigUnreadable = false
		publishConfig(objData)
		return true
	}

	/**
	 * Updates location monitoring after loading or saving a rule configuration.
	 *
	 * @param objData Committed configuration that supplies sets and geofences.
	 * @return Unit. Failures are logged separately from the committed save.
	 */
	private fun synchronizeGeofences(objData: WallpaperConfigData) {
		try {
			WallpaperGeofenceScheduler.synchronizeGeofences(appContext, objData.listGeofences, objData.listFolderSets)
		} catch (objException: Exception) {
			Log.e(TAG, "[WallpaperRepository] Error synchronizing geofences - ${objException.javaClass.simpleName}: ${objException.message}")
		}
	}

	/**
	 * Upserts a Folder Set and restores scheduling from the committed configuration.
	 *
	 * @param objSet Folder Set to save.
	 * @return True if the updated configuration was saved.
	 */
	suspend fun saveFolderSet(objSet: FolderSet) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val objBase = currentWallpaperSnapshot()
			val listCurrent = objBase.listFolderSets.toMutableList()
			val intIndex = listCurrent.indexOfFirst { it.stringId == objSet.stringId }
			if (intIndex >= 0) listCurrent[intIndex] = objSet else listCurrent.add(objSet)
			val objUpdated = objBase.copy(listFolderSets = listCurrent)
			if (!commitConfig(objUpdated)) return@withLock false
			synchronizeGeofences(objUpdated)
			WallpaperAlarmScheduler.scheduleNextAlarm(appContext)
			true
		}
	}

	/**
	 * Deletes a Folder Set and restores scheduling from the committed configuration.
	 *
	 * @param stringSetId ID of the set to remove.
	 * @return True if the updated configuration was saved.
	 */
	suspend fun deleteFolderSet(stringSetId: String) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val objBase = currentWallpaperSnapshot()
			val objUpdated = objBase.copy(listFolderSets = objBase.listFolderSets.filterNot { it.stringId == stringSetId })
			if (!commitConfig(objUpdated)) return@withLock false
			synchronizeGeofences(objUpdated)
			WallpaperAlarmScheduler.scheduleNextAlarm(appContext)
			true
		}
	}

	/**
	 * Upserts a geofence while preserving the rest of the configuration.
	 *
	 * @param objGeofence Geofence to save.
	 * @return True if the updated configuration was saved.
	 */
	suspend fun saveGeofence(objGeofence: GeofenceArea) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val objBase = currentWallpaperSnapshot()
			val listCurrent = objBase.listGeofences.filterNot { it.stringId == objGeofence.stringId } + objGeofence
			val objUpdated = objBase.copy(listGeofences = listCurrent)
			if (!commitConfig(objUpdated)) return@withLock false
			synchronizeGeofences(objUpdated)
			true
		}
	}

	/**
	 * Removes a geofence while preserving the rest of the configuration.
	 *
	 * @param stringGeofenceId Geofence ID to remove.
	 * @return True if the updated configuration was saved.
	 */
	suspend fun deleteGeofence(stringGeofenceId: String) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val objBase = currentWallpaperSnapshot()
			val objUpdated = objBase.copy(listGeofences = objBase.listGeofences.filterNot { it.stringId == stringGeofenceId })
			if (!commitConfig(objUpdated)) return@withLock false
			synchronizeGeofences(objUpdated)
			true
		}
	}

	/**
	 * Persists a settings transformation without overwriting concurrent configuration changes.
	 *
	 * @param transform Function applying the update to the latest settings.
	 * @return True if the update was committed or no change was needed.
	 */
	suspend fun updateAppSettings(transform: (AppSettings) -> AppSettings) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val objBase = currentWallpaperSnapshot()
			val objUpdated = transform(objBase.objSettings)
			objUpdated == objBase.objSettings || commitConfig(objBase.copy(objSettings = objUpdated))
		}
	}

	/**
	 * Serializes the committed configuration for export.
	 *
	 * @return JSON backup of the current wallpaper configuration.
	 */
	fun exportConfigurationJson(): String = jsonSerializer.encodeToString(
		checkNotNull(getCommittedConfig()) { "No saved wallpaper configuration is loaded" }.copy(stringSourceDeviceId = getLocalDeviceId())
	)

	/**
	 * Imports a backup, retaining existing local per-device values when requested.
	 *
	 * @param stringJson JSON backup to decode.
	 * @param boolKeepExistingPerDeviceValues Whether to retain local settings for per-device tokens.
	 * @return True after the imported configuration is committed.
	 */
	suspend fun importConfigurationJson(
		stringJson: String,
		boolKeepExistingPerDeviceValues: Boolean = true
	): Boolean = withContext(Dispatchers.IO) {
		ensureLoaded()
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
				if (!commitConfig(objApplied, boolReplaceUnreadable = true)) return@withLock false
				synchronizeGeofences(objApplied)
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
		ensureLoaded()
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
			val objUpdated = currentWallpaperSnapshot().copy(listGeofences = listMerged)
			if (!commitConfig(objUpdated)) return@withContext -1
			synchronizeGeofences(objUpdated)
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
		ensureLoaded()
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
			val objUpdated = currentWallpaperSnapshot().copy(listUserTokens = listCurrent, listGeofences = projectGeofencesFromTokens(listCurrent))
			if (!commitConfig(objUpdated)) return@withContext -1
			synchronizeGeofences(objUpdated)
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

	/**
	 * Scans the folders currently resolved for a Folder Set.
	 *
	 * @param objSet Folder Set to scan.
	 * @param boolForceRescan Whether to ignore the cached result.
	 * @return Readable images, in stable order for sequential rotation.
	 */
	suspend fun getImagesForSet(objSet: FolderSet, boolForceRescan: Boolean = false): List<ImageItem> = withContext(Dispatchers.IO) {
		val listFolders = TokenKeyHelper.expandListEntries(objSet.listFolderUris, _flowUserTokens.value)
		val objCached = mapScannedImages[objSet.stringId]
		if (!boolForceRescan && objCached?.listFolders == listFolders && objCached.listImages.isNotEmpty()) {
			return@withContext objCached.listImages
		}
		val listImages = listFolders.flatMap { ImageScanner.scanFolderImages(appContext, it) }
			.distinctBy { it.stringUri }
			.filter(::isImageFileAccessible)
			.sortedWith(compareBy<ImageItem> { it.stringDisplayName.lowercase(Locale.ROOT) }.thenBy { it.stringUri })
		mapScannedImages[objSet.stringId] = ScannedImages(listFolders, listImages)
		listImages
	}

	/**
	 * Selects a readable image following the current image for the requested screen.
	 *
	 * @param objSet Folder Set supplying candidate images.
	 * @param wallpaperTarget Screen whose rotation state should advance.
	 * @param stringCurrentUri Currently selected URI, or null when entering a different set.
	 * @return Next image, or null if the set has no readable images.
	 */
	suspend fun selectNextImage(objSet: FolderSet, wallpaperTarget: WallpaperTarget, stringCurrentUri: String?): ImageItem? = withContext(Dispatchers.IO) {
		val listImages = getImagesForSet(objSet)
		if (listImages.isEmpty()) return@withContext null
		val listReadable = listImages.filter(::isImageFileAccessible)
		if (!_flowSettings.value.boolRandomizeImages) {
			val listSequential = if (listReadable.size == listImages.size) listReadable else getImagesForSet(objSet, boolForceRescan = true)
			return@withContext findNextSequentialImage(listSequential, stringCurrentUri)
		}

		val pairKey = objSet.stringId to wallpaperTarget
		val setReadable = listReadable.map { it.stringUri }.toSet()
		val listQueued = mapShuffleQueues[pairKey].orEmpty().filter { it.stringUri in setReadable && it.stringUri != stringCurrentUri }
		if (listQueued.isNotEmpty()) {
			mapShuffleQueues[pairKey] = listQueued.drop(1)
			return@withContext listQueued.first()
		}
		val listShuffled = getImagesForSet(objSet, boolForceRescan = true).shuffled()
		val listNext = if (listShuffled.size > 1 && listShuffled.first().stringUri == stringCurrentUri) {
			listShuffled.drop(1) + listShuffled.first()
		} else {
			listShuffled
		}
		mapShuffleQueues[pairKey] = listNext.drop(1)
		listNext.firstOrNull()
	}

	companion object {
		private const val TAG = "WallpaperRepository"

		/**
		 * Finds the next image in the supplied stable order, wrapping at the end.
		 *
		 * @param listImages Accessible candidates in order.
		 * @param stringCurrentUri URI currently selected for the screen.
		 * @return Next image, or null when the list is empty.
		 */
		internal fun findNextSequentialImage(listImages: List<ImageItem>, stringCurrentUri: String?): ImageItem? {
			val intCurrent = listImages.indexOfFirst { it.stringUri == stringCurrentUri }
			return listImages.getOrNull(intCurrent + 1) ?: listImages.firstOrNull()
		}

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
