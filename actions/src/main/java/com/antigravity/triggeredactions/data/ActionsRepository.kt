package com.antigravity.triggeredactions.data

import android.content.Context
import android.util.Log
import com.antigravity.triggeredactions.model.ActionSet
import com.antigravity.triggeredactions.model.ActionSetShareEnvelope
import com.antigravity.triggeredactions.model.ActionsConfigData
import com.antigravity.triggeredactions.model.AppRunningCheckMode
import com.antigravity.triggeredactions.model.AppSettings
import com.antigravity.triggeredactions.model.AudioStreamTarget
import com.antigravity.triggeredactions.model.ConditionMatchMode
import com.antigravity.triggeredactions.model.ContactFilterMode
import com.antigravity.triggeredactions.model.DndConditionMode
import com.antigravity.triggeredactions.model.DndTargetMode
import com.antigravity.triggeredactions.model.GeofenceArea
import com.antigravity.triggeredactions.model.GeofenceTransitionMode
import com.antigravity.triggeredactions.model.SetAction
import com.antigravity.triggeredactions.model.SetCondition
import com.antigravity.triggeredactions.model.SetTrigger
import com.antigravity.triggeredactions.model.ShareXProfile
import com.antigravity.triggeredactions.model.SmsRecipientMode
import com.antigravity.triggeredactions.model.SoundProfile
import com.antigravity.triggeredactions.model.SoundSourceMode
import com.antigravity.triggeredactions.model.SystemActivityPreset
import com.antigravity.triggeredactions.model.TextMatchMode
import com.antigravity.triggeredactions.model.WebhookProfile
import com.antigravity.triggeredcore.data.writeAtomicConfig
import com.antigravity.triggeredcore.model.CoreGeofenceData
import com.antigravity.triggeredcore.model.CoreRingtoneType
import com.antigravity.triggeredcore.model.CoreShareXData
import com.antigravity.triggeredcore.model.CoreShareXHttpMethod
import com.antigravity.triggeredcore.model.CoreSoundData
import com.antigravity.triggeredcore.model.CoreSoundSourceType
import com.antigravity.triggeredcore.model.CoreWebhookData
import com.antigravity.triggeredcore.model.CoreWebhookType
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.TokenType
import com.antigravity.triggeredcore.model.UserToken
import java.io.File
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

/**
 * Minimal schema subset allowing direct import of `listGeofences` from a Triggered Live Wallpaper JSON backup.
 */
@Serializable
private data class ExternalGeofenceEnvelope(
	val listGeofences: List<GeofenceArea> = emptyList()
)

/**
 * Thread-safe persistent JSON repository for Action Sets, Geofences, Webhook/ShareX Profiles, and AppSettings.
 */
class ActionsRepository private constructor(private val appContext: Context) {

	private val fileConfig = File(appContext.filesDir, "actions_config.json")
	private val objMutex = Mutex()
	private val objRepositoryScope = CoroutineScope(Dispatchers.IO)

	@Volatile
	private var boolIsInitialized = false
	@Volatile
	private var boolConfigUnreadable = false

	@Volatile
	private var objCommittedConfig = ActionsConfigData()
	private val objConfigErrors = MutableSharedFlow<String>(extraBufferCapacity = 1)
	val flowConfigErrors = objConfigErrors.asSharedFlow()

	private val _flowActionSets = MutableStateFlow<List<ActionSet>>(emptyList())
	val flowActionSets: StateFlow<List<ActionSet>> = _flowActionSets.asStateFlow()

	private val _flowUserTokens = MutableStateFlow<List<UserToken>>(emptyList())
	val flowUserTokens: StateFlow<List<UserToken>> = _flowUserTokens.asStateFlow()

	private val _flowGeofences = MutableStateFlow<List<GeofenceArea>>(emptyList())
	val flowGeofences: StateFlow<List<GeofenceArea>> = _flowGeofences.asStateFlow()

	private val _flowWebhookProfiles = MutableStateFlow<List<WebhookProfile>>(emptyList())
	val flowWebhookProfiles: StateFlow<List<WebhookProfile>> = _flowWebhookProfiles.asStateFlow()

	private val _flowShareXProfiles = MutableStateFlow<List<ShareXProfile>>(emptyList())
	val flowShareXProfiles: StateFlow<List<ShareXProfile>> = _flowShareXProfiles.asStateFlow()

	private val _flowSoundProfiles = MutableStateFlow<List<SoundProfile>>(emptyList())
	val flowSoundProfiles: StateFlow<List<SoundProfile>> = _flowSoundProfiles.asStateFlow()

	private val _flowSettings = MutableStateFlow(AppSettings())
	val flowSettings: StateFlow<AppSettings> = _flowSettings.asStateFlow()

	private var onConfigChangedCallback: ((ActionsConfigData) -> Unit)? = null

	/**
	 * Returns a stable per-install device identifier used to detect cross-device config imports.
	 *
	 * @return Persistent UUID string for this installation.
	 */
	fun getLocalDeviceId(): String {
		val objPrefs = appContext.getSharedPreferences("triggered_actions_device_prefs", Context.MODE_PRIVATE)
		val stringExisting = objPrefs.getString("device_uuid", null)
		if (!stringExisting.isNullOrBlank()) return stringExisting
		val stringGenerated = UUID.randomUUID().toString()
		objPrefs.edit().putString("device_uuid", stringGenerated).apply()
		return stringGenerated
	}

	init {
		objRepositoryScope.launch {
			ensureLoaded()
		}
	}

	/**
	 * Registers a listener invoked whenever sets, geofences, or master settings change so schedulers stay synced.
	 *
	 * @param callback Listener receiving the updated [ActionsConfigData].
	 */
	fun setOnConfigChangedListener(callback: (ActionsConfigData) -> Unit) {
		onConfigChangedCallback = callback
	}

	/**
	 * Guarantees that persistent configuration has been loaded from disk before background receivers evaluate rules.
	 */
	suspend fun ensureLoaded() = withContext(Dispatchers.IO) {
		if (boolIsInitialized) return@withContext
		objMutex.withLock {
			if (boolIsInitialized) return@withLock
			try {
				if (fileConfig.exists()) {
					val stringJson = fileConfig.readText()
					val objLoaded = jsonSerializer.decodeFromString<ActionsConfigData>(stringJson)
					publishConfig(normalizeAndMigrateConfig(objLoaded))
				} else {
					commitConfig(normalizeAndMigrateConfig(buildDefaultSampleConfiguration()), boolNotifySchedulers = false)
				}
				boolIsInitialized = true
			} catch (objException: Exception) {
				Log.e(
					TAG,
					"[ActionsRepository] Error loading config from ${fileConfig.absolutePath} - ${objException.javaClass.simpleName}: ${objException.message}"
				)
				boolConfigUnreadable = true
				boolIsInitialized = true
				objConfigErrors.tryEmit("Could not load the saved configuration. Restore a backup to replace it.")
			}
		}
	}

	/**
	 * Publishes a committed configuration to the repository's public flows.
	 *
	 * @param objData Previously normalized and committed configuration.
	 * @return Unit.
	 */
	private fun publishConfig(objData: ActionsConfigData) {
		objCommittedConfig = objData
		_flowActionSets.value = objData.listActionSets
		_flowUserTokens.value = objData.listUserTokens
		_flowGeofences.value = objData.listGeofences
		_flowWebhookProfiles.value = objData.listWebhookProfiles
		_flowShareXProfiles.value = objData.listShareXProfiles
		_flowSoundProfiles.value = objData.listSoundProfiles
		_flowSettings.value = objData.objSettings
	}

	/**
	 * Reads the last committed configuration as a single snapshot for background scheduling.
	 *
	 * @return Published configuration after initialization.
	 */
	internal fun getCommittedConfig(): ActionsConfigData = objCommittedConfig

	/**
	 * Returns the committed snapshot stamped with this installation's ID.
	 *
	 * @return Complete [ActionsConfigData] for export or constructing an update.
	 */
	private fun currentSnapshot(): ActionsConfigData = objCommittedConfig.copy(stringSourceDeviceId = getLocalDeviceId())

	/**
	 * Updates token values and all projections in an immutable configuration.
	 *
	 * @param objData Base configuration.
	 * @param listTokens Replacement list of user tokens.
	 * @return Configuration containing the replacement tokens and their projected profiles.
	 */
	private fun updateTokenProjections(objData: ActionsConfigData, listTokens: List<UserToken>): ActionsConfigData {
		return objData.copy(
			listUserTokens = listTokens,
			listGeofences = projectGeofencesFromTokens(listTokens),
			listSoundProfiles = projectSoundsFromTokens(listTokens),
			listWebhookProfiles = projectWebhooksFromTokens(listTokens),
			listShareXProfiles = projectShareXFromTokens(listTokens)
		)
	}


	// ---- Unified User Tokens CRUD ----

	/**
	 * Inserts or updates a [UserToken] and synchronizes all projected typed profile lists and schedulers.
	 *
	 * @param objToken User token to save.
	 * @return True if the configuration was saved.
	 */
	suspend fun saveUserToken(objToken: UserToken) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val listCurrent = _flowUserTokens.value.toMutableList()
			val intIndex = listCurrent.indexOfFirst { it.stringId == objToken.stringId }
			val objClean = objToken.copy(stringKey = TokenKeyHelper.normalizeTokenKey(objToken.stringKey))
			if (intIndex >= 0) {
				listCurrent[intIndex] = objClean
			} else {
				listCurrent.add(objClean)
			}
			commitConfig(updateTokenProjections(currentSnapshot(), listCurrent))
		}
	}

	/**
	 * Safely updates a writable [UserToken]'s value at runtime (used by `SetAction.SetTokenAction`).
	 * Refuses to modify tokens that are missing, unsupported for mutation, or not marked `boolIsWritable`.
	 *
	 * @param stringTokenKeyOrRef Token key (`my_token`) or placeholder (`{my_token}`).
	 * @param stringRenderedValue Rendered value string to apply.
	 * @param listWriteOperation How to update `TokenType.LIST` tokens (`REPLACE`, `APPEND`, or `REMOVE`).
	 * @return Pair of `(boolSuccess, stringMessageOrError)`.
	 */
	suspend fun updateWritableTokenValue(
		stringTokenKeyOrRef: String,
		stringRenderedValue: String,
		listWriteOperation: com.antigravity.triggeredactions.model.TokenListWriteOperation =
			com.antigravity.triggeredactions.model.TokenListWriteOperation.REPLACE
	): Pair<Boolean, String> = withContext(Dispatchers.IO) {
		ensureLoaded()
		val stringCleanKey = TokenKeyHelper.normalizeTokenKey(stringTokenKeyOrRef)
		if (stringCleanKey.isBlank()) {
			return@withContext false to "No target token selected."
		}

		objMutex.withLock {
			val listCurrent = _flowUserTokens.value.toMutableList()
			val intIndex = listCurrent.indexOfFirst { it.stringKey.equals(stringCleanKey, ignoreCase = true) }
			if (intIndex < 0) {
				return@withLock false to "Token '{$stringCleanKey}' not found."
			}
			val objExisting = listCurrent[intIndex]
			if (!objExisting.boolIsWritable) {
				return@withLock false to "Token '{$stringCleanKey}' is not marked as Writable."
			}
			if (!objExisting.supportsActionWrite()) {
				return@withLock false to "Token type '${objExisting.enumType.stringLabel}' cannot be modified by Set Token."
			}

			val objUpdatedToken = when (objExisting.enumType) {
				TokenType.NUMBER -> {
					val stringTrimmed = stringRenderedValue.trim()
					if (stringTrimmed.toDoubleOrNull() == null) {
						return@withLock false to "Value '$stringTrimmed' is not a valid number for '{$stringCleanKey}'."
					}
					objExisting.copy(stringTextValue = stringTrimmed, boolIsUndefined = false)
				}
				TokenType.LIST -> {
					val listIncoming = stringRenderedValue
						.split(',', '\n')
						.map { it.trim() }
						.filter { it.isNotEmpty() }
					val listNewValues = when (listWriteOperation) {
						com.antigravity.triggeredactions.model.TokenListWriteOperation.REPLACE -> listIncoming.distinct()
						com.antigravity.triggeredactions.model.TokenListWriteOperation.APPEND -> (objExisting.listValues + listIncoming).distinct()
						com.antigravity.triggeredactions.model.TokenListWriteOperation.REMOVE -> objExisting.listValues.filterNot { it in listIncoming }
					}
					objExisting.copy(listValues = listNewValues, boolIsUndefined = false)
				}
				else -> {
					objExisting.copy(stringTextValue = stringRenderedValue.trim(), boolIsUndefined = false)
				}
			}

			listCurrent[intIndex] = objUpdatedToken
			val boolSaved = commitConfig(updateTokenProjections(currentSnapshot(), listCurrent))
			if (boolSaved) {
				true to "Set {$stringCleanKey} = ${objUpdatedToken.getDisplaySummary(listCurrent)}"
			} else {
				false to "Could not save token {$stringCleanKey}."
			}
		}
	}

	/**
	 * Deletes a [UserToken] by its ID and synchronizes projected profile lists and schedulers.
	 *
	 * @param stringTokenId Target token identifier.
	 * @return True if the configuration was saved.
	 */
	suspend fun deleteUserToken(stringTokenId: String) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val listRemaining = _flowUserTokens.value.filterNot { it.stringId == stringTokenId }
			commitConfig(updateTokenProjections(currentSnapshot(), listRemaining))
		}
	}

	/**
	 * Commits a configuration under the repository mutex before publishing it or updating schedulers.
	 *
	 * @param objData Next complete configuration.
	 * @param boolNotifySchedulers Whether to synchronize automation after the commit.
	 * @param boolReplaceUnreadable Whether a user-requested full restore may replace unreadable data.
	 * @return True if the new configuration was written and published.
	 */
	private fun commitConfig(
		objData: ActionsConfigData, boolNotifySchedulers: Boolean = true, boolReplaceUnreadable: Boolean = false
	): Boolean {
		if (boolConfigUnreadable && !boolReplaceUnreadable) {
			objConfigErrors.tryEmit("The saved configuration could not be read. Restore a backup to replace it.")
			return false
		}
		try {
			writeAtomicConfig(fileConfig, jsonSerializer.encodeToString(objData))
		} catch (objException: Exception) {
			Log.e(TAG, "[ActionsRepository] Error writing configuration - ${objException.javaClass.simpleName}: ${objException.message}")
			objConfigErrors.tryEmit("Could not save the configuration. Your previous settings are still in use.")
			return false
		}
		boolConfigUnreadable = false
		publishConfig(objData)
		if (boolNotifySchedulers) {
			try {
				onConfigChangedCallback?.invoke(objData)
			} catch (objException: Exception) {
				Log.e(TAG, "[ActionsRepository] Error synchronizing saved configuration - ${objException.javaClass.simpleName}: ${objException.message}")
			}
		}
		return true
	}


	// ---- Action Sets CRUD ----

	/**
	 * Inserts or updates an [ActionSet] and persists configuration.
	 *
	 * @param objSet Action set to save.
	 * @return True if the configuration was saved.
	 */
	suspend fun saveActionSet(objSet: ActionSet) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val listCurrent = _flowActionSets.value.toMutableList()
			val intIndex = listCurrent.indexOfFirst { it.stringId == objSet.stringId }
			if (intIndex >= 0) {
				listCurrent[intIndex] = objSet
			} else {
				listCurrent.add(objSet)
			}
			commitConfig(currentSnapshot().copy(listActionSets = listCurrent))
		}
	}

	/**
	 * Deletes an [ActionSet] by its ID and persists configuration.
	 *
	 * @param stringSetId Target set identifier.
	 * @return True if the configuration was saved.
	 */
	suspend fun deleteActionSet(stringSetId: String) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			commitConfig(currentSnapshot().copy(listActionSets = _flowActionSets.value.filterNot { it.stringId == stringSetId }))
		}
	}


	// ---- Geofences CRUD ----

	/**
	 * Inserts or updates a [GeofenceArea] and persists configuration.
	 *
	 * @param objGeofence Geofence area to save.
	 * @return True if the configuration was saved.
	 */
	suspend fun saveGeofence(objGeofence: GeofenceArea) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val listCurrent = _flowGeofences.value.toMutableList()
			val intIndex = listCurrent.indexOfFirst { it.stringId == objGeofence.stringId }
			if (intIndex >= 0) {
				listCurrent[intIndex] = objGeofence
			} else {
				listCurrent.add(objGeofence)
			}
			commitConfig(currentSnapshot().copy(listGeofences = listCurrent))
		}
	}

	/**
	 * Deletes a [GeofenceArea] by its ID.
	 *
	 * @param stringGeofenceId Target geofence identifier.
	 * @return True if the configuration was saved.
	 */
	suspend fun deleteGeofence(stringGeofenceId: String) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			commitConfig(currentSnapshot().copy(listGeofences = _flowGeofences.value.filterNot { it.stringId == stringGeofenceId }))
		}
	}


	// ---- Webhook & ShareX Profiles CRUD ----

	/**
	 * Inserts or updates a [WebhookProfile].
	 *
	 * @param objProfile Webhook profile to persist.
	 * @return True if the configuration was saved.
	 */
	suspend fun saveWebhookProfile(objProfile: WebhookProfile) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val listCurrent = _flowWebhookProfiles.value.toMutableList()
			val intIndex = listCurrent.indexOfFirst { it.stringId == objProfile.stringId }
			if (intIndex >= 0) listCurrent[intIndex] = objProfile else listCurrent.add(objProfile)
			commitConfig(currentSnapshot().copy(listWebhookProfiles = listCurrent), boolNotifySchedulers = false)
		}
	}

	/**
	 * Deletes a [WebhookProfile] by ID.
	 *
	 * @param stringProfileId Target webhook profile ID.
	 * @return True if the configuration was saved.
	 */
	suspend fun deleteWebhookProfile(stringProfileId: String) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			commitConfig(currentSnapshot().copy(listWebhookProfiles = _flowWebhookProfiles.value.filterNot { it.stringId == stringProfileId }), boolNotifySchedulers = false)
		}
	}

	/**
	 * Inserts or updates a [ShareXProfile].
	 *
	 * @param objProfile ShareX uploader profile to persist.
	 * @return True if the configuration was saved.
	 */
	suspend fun saveShareXProfile(objProfile: ShareXProfile) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val listCurrent = _flowShareXProfiles.value.toMutableList()
			val intIndex = listCurrent.indexOfFirst { it.stringId == objProfile.stringId }
			if (intIndex >= 0) listCurrent[intIndex] = objProfile else listCurrent.add(objProfile)
			commitConfig(currentSnapshot().copy(listShareXProfiles = listCurrent), boolNotifySchedulers = false)
		}
	}

	/**
	 * Deletes a [ShareXProfile] by ID.
	 *
	 * @param stringProfileId Target ShareX profile ID.
	 * @return True if the configuration was saved.
	 */
	suspend fun deleteShareXProfile(stringProfileId: String) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			commitConfig(currentSnapshot().copy(listShareXProfiles = _flowShareXProfiles.value.filterNot { it.stringId == stringProfileId }), boolNotifySchedulers = false)
		}
	}

	/**
	 * Inserts or updates a [SoundProfile].
	 *
	 * @param objProfile Sound profile to persist.
	 * @return True if the configuration was saved.
	 */
	suspend fun saveSoundProfile(objProfile: SoundProfile) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val listCurrent = _flowSoundProfiles.value.toMutableList()
			val intIndex = listCurrent.indexOfFirst { it.stringId == objProfile.stringId }
			if (intIndex >= 0) listCurrent[intIndex] = objProfile else listCurrent.add(objProfile)
			commitConfig(currentSnapshot().copy(listSoundProfiles = listCurrent), boolNotifySchedulers = false)
		}
	}

	/**
	 * Deletes a [SoundProfile] by ID.
	 *
	 * @param stringProfileId Target sound profile ID.
	 * @return True if the configuration was saved.
	 */
	suspend fun deleteSoundProfile(stringProfileId: String) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			commitConfig(currentSnapshot().copy(listSoundProfiles = _flowSoundProfiles.value.filterNot { it.stringId == stringProfileId }), boolNotifySchedulers = false)
		}
	}

	/**
	 * Atomically transforms and persists [AppSettings].
	 *
	 * @param transform Pure function producing updated [AppSettings].
	 * @return True if the configuration was saved.
	 */
	suspend fun updateAppSettings(transform: (AppSettings) -> AppSettings) = withContext(Dispatchers.IO) {
		ensureLoaded()
		objMutex.withLock {
			val objUpdatedSettings = transform(_flowSettings.value)
			if (objUpdatedSettings == _flowSettings.value) return@withContext true
			commitConfig(currentSnapshot().copy(objSettings = objUpdatedSettings))
		}
	}


	// ---- Export & Import (Full Config + Triggered Live Wallpaper Geofences) ----

	/**
	 * Serializes the complete configuration to pretty-printed JSON, optionally redacting webhook/ShareX secrets.
	 *
	 * @param boolIncludeSecrets Optional override for the committed backup settings.
	 * @return Serialized JSON string.
	 */
	fun exportConfigurationJson(boolIncludeSecrets: Boolean? = null): String {
		val objSnapshot = currentSnapshot()
		check(!boolConfigUnreadable) { "The saved configuration could not be read" }
		return jsonSerializer.encodeToString(prepareActionsConfigExport(objSnapshot, boolIncludeSecrets ?: objSnapshot.objSettings.boolIncludeSecretsInBackup))
	}

	/**
	 * Imports a full Triggered Actions JSON backup, applying per-device token rules and syncing schedulers.
	 *
	 * @param stringJson Raw JSON text to decode.
	 * @param boolKeepExistingPerDeviceValues Whether to keep local values for already-configured per-device tokens.
	 * @return True if import succeeded, false if JSON was invalid or the configuration could not be saved.
	 */
	suspend fun importConfigurationJson(
		stringJson: String,
		boolKeepExistingPerDeviceValues: Boolean = true
	): Boolean = withContext(Dispatchers.IO) {
		ensureLoaded()
		val objRawImported = try {
			jsonSerializer.decodeFromString<ActionsConfigData>(stringJson)
		} catch (objException: Exception) {
			Log.e(
				TAG,
				"[ActionsRepository] Error decoding imported configuration JSON - ${objException.javaClass.simpleName}: ${objException.message}"
			)
			return@withContext false
		}

		val objNormalized = normalizeAndMigrateConfig(objRawImported)
		val boolSameDevice = objRawImported.stringSourceDeviceId.isNotBlank() &&
			objRawImported.stringSourceDeviceId == getLocalDeviceId()

		objMutex.withLock {
			val listMergedTokens = TokenKeyHelper.applyPerDeviceImport(
				listImported = objNormalized.listUserTokens,
				listExistingLocal = _flowUserTokens.value,
				boolSameDevice = boolSameDevice,
				boolKeepExistingLocalValues = boolKeepExistingPerDeviceValues
			)
			val listMergedSets = preserveLocalActionSetEnabledStates(
				listImported = objNormalized.listActionSets,
				listExistingLocal = _flowActionSets.value
			)
			val objApplied = objNormalized.copy(
				listActionSets = listMergedSets.map { it.copy(boolAllowExternalInvocation = false) },
				listUserTokens = listMergedTokens,
				listGeofences = projectGeofencesFromTokens(listMergedTokens),
				listSoundProfiles = projectSoundsFromTokens(listMergedTokens),
				listWebhookProfiles = projectWebhooksFromTokens(listMergedTokens),
				listShareXProfiles = projectShareXFromTokens(listMergedTokens),
				stringSourceDeviceId = getLocalDeviceId()
			)
			commitConfig(normalizeAndMigrateConfig(objApplied), boolReplaceUnreadable = true)
		}
	}

	/**
	 * Merges `listGeofences` (or `listUserTokens` of type `GEOFENCE`) from any compatible JSON backup
	 * (including Triggered Live Wallpaper exports).
	 *
	 * @param stringJson Raw JSON text containing `listGeofences`.
	 * @return Number of geofences imported/updated, or `-1` if parsing or saving failed.
	 */
	suspend fun importGeofencesFromExternalJson(stringJson: String): Int = withContext(Dispatchers.IO) {
		ensureLoaded()
		val objEnvelope = try {
			jsonSerializer.decodeFromString<ExternalGeofenceEnvelope>(stringJson)
		} catch (objException: Exception) {
			Log.e(
				TAG,
				"[ActionsRepository] Error decoding geofences JSON - ${objException.javaClass.simpleName}: ${objException.message}"
			)
			return@withContext -1
		}

		if (objEnvelope.listGeofences.isEmpty()) return@withContext 0

		objMutex.withLock {
			val listTokens = _flowUserTokens.value.toMutableList()
			val setExistingKeys = listTokens.map { TokenKeyHelper.normalizeTokenKey(it.stringKey) }.toMutableSet()
			for (objGeo in objEnvelope.listGeofences) {
				val intExisting = listTokens.indexOfFirst {
					it.enumType == TokenType.GEOFENCE &&
						(it.stringId == objGeo.stringId || it.stringDisplayName.equals(objGeo.stringName, ignoreCase = true))
				}
				if (intExisting >= 0) {
					val objPrev = listTokens[intExisting]
					listTokens[intExisting] = objPrev.copy(
						stringDisplayName = objGeo.stringName,
						boolIsUndefined = false,
						objGeofence = CoreGeofenceData(
							doubleLatitude = objGeo.doubleLatitude,
							doubleLongitude = objGeo.doubleLongitude,
							floatRadiusMeters = objGeo.floatRadiusMeters
						)
					)
				} else {
					val stringKey = TokenKeyHelper.generateUniqueKey(objGeo.stringName, setExistingKeys)
					setExistingKeys.add(stringKey)
					listTokens.add(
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
					)
				}
			}
			if (commitConfig(updateTokenProjections(currentSnapshot(), listTokens))) objEnvelope.listGeofences.size else -1
		}
	}

	/**
	 * Merges a user-selected list of [UserToken]s (e.g. from [com.antigravity.triggeredcore.ui.tokens.SelectiveTokenImportDialog])
	 * into the repository, updating existing tokens with matching ID/key or appending new ones.
	 *
	 * @param listSelectedTokens Tokens chosen by the user to import.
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
			if (commitConfig(updateTokenProjections(currentSnapshot(), listCurrent))) listSelectedTokens.size else -1
		}
	}

	/**
	 * Exports a single [ActionSet] as a clean, shareable JSON [ActionSetShareEnvelope].
	 *
	 * @param objSet Target Action Set to export.
	 * @return Pretty-printed JSON string suitable for sharing or AI editing.
	 */
	fun exportSingleActionSetJson(objSet: ActionSet): String {
		return exportActionSetToJson(prepareActionSetExport(objSet, _flowSettings.value.boolIncludeSecretsInBackup))
	}

	/**
	 * Imports one or more [ActionSet] definitions from a shared or AI-generated JSON string.
	 * Accepts an [ActionSetShareEnvelope], a single bare [ActionSet] JSON object, or a JSON array of [ActionSet]s.
	 * Imported sets receive fresh UUIDs so existing sets are never accidentally overwritten.
	 * Any optional `listReferencedTokens` not yet defined locally are also merged (applying cross-device per-device rules).
	 *
	 * @param stringJson Raw JSON text.
	 * @return Number of Action Sets imported, or `-1` if parsing or saving failed.
	 */
	suspend fun importActionSetsJson(stringJson: String): Int = withContext(Dispatchers.IO) {
		ensureLoaded()
		val objParsed = parseActionSetsShareJson(stringJson) ?: return@withContext -1
		if (objParsed.listActionSets.isEmpty()) return@withContext 0

		objMutex.withLock {
			val listCurrentSets = _flowActionSets.value.toMutableList()
			for (objImportedSet in objParsed.listActionSets) {
				val objCleanSet = objImportedSet.copy(
					stringId = UUID.randomUUID().toString(),
					stringName = objImportedSet.stringName.ifBlank { "Imported Action Set" },
					boolAllowExternalInvocation = false
				)
				listCurrentSets.add(objCleanSet)
			}
			var objUpdated = currentSnapshot().copy(listActionSets = listCurrentSets)

			if (objParsed.listReferencedTokens.isNotEmpty()) {
				val listExistingTokens = _flowUserTokens.value
				val setExistingKeys = listExistingTokens.map { TokenKeyHelper.normalizeTokenKey(it.stringKey) }.toSet()
				val listNewCandidates = objParsed.listReferencedTokens.filter {
					TokenKeyHelper.normalizeTokenKey(it.stringKey) !in setExistingKeys
				}
				if (listNewCandidates.isNotEmpty()) {
					val listProcessedNew = TokenKeyHelper.applyPerDeviceImport(
						listImported = listNewCandidates,
						listExistingLocal = listExistingTokens,
						boolSameDevice = false,
						boolKeepExistingLocalValues = true
					)
					objUpdated = updateTokenProjections(objUpdated, listExistingTokens + listProcessedNew)
				}
			}

			if (commitConfig(objUpdated)) objParsed.listActionSets.size else -1
		}
	}


	// ---- Built-In Disabled Example Action Sets ----

	companion object {
		private const val TAG = "ActionsRepository"

		val jsonSerializer = Json {
			ignoreUnknownKeys = true
			prettyPrint = true
			encodeDefaults = true
			classDiscriminator = "type"
		}

		/**
		 * Serializes a single [ActionSet] into a portable [ActionSetShareEnvelope] JSON string.
		 *
		 * @param objSet Action set to export.
		 * @param listReferencedTokens Optional referenced custom tokens to bundle.
		 * @return Pretty-printed JSON string.
		 */
		fun exportActionSetToJson(
			objSet: ActionSet,
			listReferencedTokens: List<UserToken> = emptyList()
		): String {
			val objEnvelope = ActionSetShareEnvelope(
				listActionSets = listOf(objSet.copy(boolAllowExternalInvocation = false)),
				listReferencedTokens = listReferencedTokens
			)
			return jsonSerializer.encodeToString(objEnvelope)
		}

		/**
		 * Parses a shared or AI-authored Action Set JSON payload into an [ActionSetShareEnvelope].
		 * Accepts:
		 * 1. An [ActionSetShareEnvelope] (`{ "listActionSets": [...] }`)
		 * 2. A JSON array of [ActionSet]s (`[ { "stringName": "..." }, ... ]`)
		 * 3. A single bare [ActionSet] JSON object (`{ "stringName": "..." }`)
		 *
		 * @param stringRawJson Raw JSON text (optional markdown code fences are automatically stripped).
		 * @return Parsed [ActionSetShareEnvelope], or null if invalid JSON.
		 */
		fun parseActionSetsShareJson(stringRawJson: String): ActionSetShareEnvelope? {
			var stringTrimmed = stringRawJson.trim()
			if (stringTrimmed.startsWith("```")) {
				stringTrimmed = stringTrimmed
					.removePrefix("```json")
					.removePrefix("```JSON")
					.removePrefix("```")
					.trim()
				if (stringTrimmed.endsWith("```")) {
					stringTrimmed = stringTrimmed.removeSuffix("```").trim()
				}
			}
			if (stringTrimmed.isEmpty()) return null

			// 1. JSON array of ActionSet
			if (stringTrimmed.startsWith("[")) {
				return runCatching {
					val listSets = jsonSerializer.decodeFromString<List<ActionSet>>(stringTrimmed)
					ActionSetShareEnvelope(listActionSets = listSets)
				}.getOrNull()
			}

			// 2. ActionSetShareEnvelope (or full ActionsConfigData with listActionSets)
			val objEnvelope = runCatching {
				jsonSerializer.decodeFromString<ActionSetShareEnvelope>(stringTrimmed)
			}.getOrNull()
			if (objEnvelope != null && objEnvelope.listActionSets.isNotEmpty()) {
				return objEnvelope
			}

			// 3. Single bare ActionSet object
			return runCatching {
				val objSingle = jsonSerializer.decodeFromString<ActionSet>(stringTrimmed)
				ActionSetShareEnvelope(listActionSets = listOf(objSingle))
			}.getOrNull()
		}

		@Volatile
		private var objInstance: ActionsRepository? = null

		/**
		 * Returns the singleton [ActionsRepository] instance.
		 *
		 * @param objContext Android context.
		 * @return Singleton [ActionsRepository].
		 */
		fun getInstance(objContext: Context): ActionsRepository {
			return objInstance ?: synchronized(this) {
				objInstance ?: ActionsRepository(objContext.applicationContext).also { objInstance = it }
			}
		}

		/**
		 * Migrates legacy typed lists (`listGeofences`, `listSoundProfiles`, `listWebhookProfiles`, `listShareXProfiles`)
		 * into the unified `listUserTokens` list if `listUserTokens` is empty, then keeps all typed projections synced.
		 *
		 * @param objData Loaded or imported [ActionsConfigData].
		 * @return Normalized [ActionsConfigData] with synchronized `listUserTokens` and typed projections.
		 */
		fun normalizeAndMigrateConfig(objData: ActionsConfigData): ActionsConfigData {
			val listTokens = if (objData.listUserTokens.isNotEmpty()) {
				objData.listUserTokens
			} else {
				val listMigrated = mutableListOf<UserToken>()
				val setUsedKeys = mutableSetOf<String>()

				for (objGeo in objData.listGeofences) {
					val stringKey = TokenKeyHelper.generateUniqueKey(objGeo.stringName, setUsedKeys)
					setUsedKeys.add(stringKey)
					listMigrated.add(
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
					)
				}

				for (objSnd in objData.listSoundProfiles) {
					val stringKey = TokenKeyHelper.generateUniqueKey(objSnd.stringName, setUsedKeys)
					setUsedKeys.add(stringKey)
					listMigrated.add(
						UserToken(
							stringId = objSnd.stringId,
							stringKey = stringKey,
							stringDisplayName = objSnd.stringName,
							enumType = TokenType.SOUND,
							boolPerDevice = objSnd.sourceMode == SoundSourceMode.SYSTEM_RINGTONE,
							objSound = CoreSoundData(
								enumSourceType = if (objSnd.sourceMode == SoundSourceMode.FILE_PATH) {
									CoreSoundSourceType.FILE_PATH
								} else {
									CoreSoundSourceType.SYSTEM_RINGTONE
								},
								enumRingtoneType = when (objSnd.audioStream) {
									AudioStreamTarget.ALARM -> CoreRingtoneType.ALARM
									AudioStreamTarget.RING -> CoreRingtoneType.RINGTONE
									AudioStreamTarget.MEDIA -> CoreRingtoneType.MEDIA
									AudioStreamTarget.NOTIFICATION -> CoreRingtoneType.NOTIFICATION
								},
								stringUriOrPath = if (objSnd.sourceMode == SoundSourceMode.FILE_PATH) {
									objSnd.stringCustomFilePath
								} else {
									objSnd.stringRingtoneUri
								},
								stringSourceLabel = objSnd.stringRingtoneTitle.ifBlank {
									objSnd.stringCustomFilePath.substringAfterLast('/')
								}
							)
						)
					)
				}

				for (objWh in objData.listWebhookProfiles) {
					val stringKey = TokenKeyHelper.generateUniqueKey(objWh.stringName, setUsedKeys)
					setUsedKeys.add(stringKey)
					listMigrated.add(
						UserToken(
							stringId = objWh.stringId,
							stringKey = stringKey,
							stringDisplayName = objWh.stringName,
							enumType = TokenType.WEBHOOK,
							objWebhook = CoreWebhookData(
								enumType = if (objWh.boolIsDiscord) CoreWebhookType.DISCORD else CoreWebhookType.GENERIC_HTTP,
								stringUrl = objWh.stringUrl,
								stringDefaultUsername = objWh.stringDiscordUsername.ifBlank { "Triggered Actions" },
								mapHeaders = objWh.mapHeaders
							)
						)
					)
				}

				for (objSx in objData.listShareXProfiles) {
					val stringKey = TokenKeyHelper.generateUniqueKey(objSx.stringName, setUsedKeys)
					setUsedKeys.add(stringKey)
					listMigrated.add(
						UserToken(
							stringId = objSx.stringId,
							stringKey = stringKey,
							stringDisplayName = objSx.stringName,
							enumType = TokenType.SHAREX,
							objShareX = CoreShareXData(
								stringRequestUrl = objSx.stringRequestUrl,
								enumMethod = if (objSx.stringRequestMethod.equals("PUT", ignoreCase = true)) {
									CoreShareXHttpMethod.PUT
								} else {
									CoreShareXHttpMethod.POST
								},
								stringFileFormName = objSx.stringFileFormName,
								mapHeaders = objSx.mapHeaders,
								mapArguments = objSx.mapArguments,
								stringResponseUrlPath = objSx.stringUrlTemplate
							)
						)
					)
				}

				listMigrated
			}

			return objData.copy(
				listUserTokens = listTokens,
				listGeofences = projectGeofencesFromTokens(listTokens),
				listSoundProfiles = projectSoundsFromTokens(listTokens),
				listWebhookProfiles = projectWebhooksFromTokens(listTokens),
				listShareXProfiles = projectShareXFromTokens(listTokens)
			)
		}

		/**
		 * Projects active [GeofenceArea] records from [TokenType.GEOFENCE] user tokens.
		 */
		fun projectGeofencesFromTokens(listTokens: List<UserToken>): List<GeofenceArea> {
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
		 * Projects [SoundProfile] records from [TokenType.SOUND] user tokens.
		 */
		fun projectSoundsFromTokens(listTokens: List<UserToken>): List<SoundProfile> {
			return listTokens.mapNotNull { objTok ->
				if (objTok.enumType != TokenType.SOUND) return@mapNotNull null
				val objSnd = objTok.objSound ?: CoreSoundData()
				val boolFile = objSnd.enumSourceType == CoreSoundSourceType.FILE_PATH
				SoundProfile(
					stringId = objTok.stringId,
					stringName = objTok.stringDisplayName,
					sourceMode = if (boolFile) SoundSourceMode.FILE_PATH else SoundSourceMode.SYSTEM_RINGTONE,
					audioStream = when (objSnd.enumRingtoneType) {
						CoreRingtoneType.ALARM -> AudioStreamTarget.ALARM
						CoreRingtoneType.RINGTONE -> AudioStreamTarget.RING
						CoreRingtoneType.MEDIA -> AudioStreamTarget.MEDIA
						CoreRingtoneType.NOTIFICATION -> AudioStreamTarget.NOTIFICATION
					},
					stringRingtoneUri = if (!boolFile && !objTok.boolIsUndefined) objSnd.stringUriOrPath else "",
					stringRingtoneTitle = if (!objTok.boolIsUndefined) objSnd.stringSourceLabel else TokenKeyHelper.UNDEFINED_PLACEHOLDER,
					stringCustomFilePath = if (boolFile && !objTok.boolIsUndefined) objSnd.stringUriOrPath else ""
				)
			}
		}

		/**
		 * Projects [WebhookProfile] records from [TokenType.WEBHOOK] user tokens.
		 */
		fun projectWebhooksFromTokens(listTokens: List<UserToken>): List<WebhookProfile> {
			return listTokens.mapNotNull { objTok ->
				if (objTok.enumType != TokenType.WEBHOOK) return@mapNotNull null
				val objWh = objTok.objWebhook ?: CoreWebhookData()
				WebhookProfile(
					stringId = objTok.stringId,
					stringName = objTok.stringDisplayName,
					stringUrl = if (objTok.boolIsUndefined) "" else objWh.stringUrl,
					boolIsDiscord = objWh.enumType == CoreWebhookType.DISCORD,
					mapHeaders = if (objTok.boolIsUndefined) emptyMap() else objWh.mapHeaders,
					stringDiscordUsername = objWh.stringDefaultUsername
				)
			}
		}

		/**
		 * Projects [ShareXProfile] records from [TokenType.SHAREX] user tokens.
		 */
		fun projectShareXFromTokens(listTokens: List<UserToken>): List<ShareXProfile> {
			return listTokens.mapNotNull { objTok ->
				if (objTok.enumType != TokenType.SHAREX) return@mapNotNull null
				val objSx = objTok.objShareX ?: CoreShareXData()
				ShareXProfile(
					stringId = objTok.stringId,
					stringName = objTok.stringDisplayName,
					stringRequestMethod = objSx.enumMethod.name,
					stringRequestUrl = if (objTok.boolIsUndefined) "" else objSx.stringRequestUrl,
					mapHeaders = if (objTok.boolIsUndefined) emptyMap() else objSx.mapHeaders,
					stringFileFormName = objSx.stringFileFormName,
					mapArguments = if (objTok.boolIsUndefined) emptyMap() else objSx.mapArguments,
					stringUrlTemplate = objSx.stringResponseUrlPath.ifBlank { "{response}" }
				)
			}
		}

		/**
		 * Builds the initial out-of-the-box configuration containing a default Home geofence and
		 * 6 pre-built starter templates (disabled by default until customized and enabled by the user).
		 *
		 * @return Default [ActionsConfigData].
		 */
		fun buildDefaultSampleConfiguration(): ActionsConfigData {
			val stringHomeGeoId = "geo_home"
			val objHomeGeo = GeofenceArea(
				stringId = stringHomeGeoId,
				stringName = "Home",
				doubleLatitude = 51.5074,
				doubleLongitude = -0.1278,
				floatRadiusMeters = 200f
			)

			val listStarterSets = listOf(
				ActionSet(
					stringId = "template_dnd_callback",
					stringName = "DnD Repeat-Caller Breakthrough",
					stringDescription = "On missed call from a known contact while DnD is on: texts caller, opens a 20s DnD-off window so a callback rings, then restores DnD.",
					boolIsEnabled = false,
					listTriggers = listOf(
						SetTrigger.MissedCallTrigger(
							contactFilterMode = ContactFilterMode.IN_CONTACTS
						)
					),
					conditionMatchMode = ConditionMatchMode.ALL_AND,
					listConditions = listOf(
						SetCondition.DndStatusCondition(dndConditionMode = DndConditionMode.ANY_DND_ON)
					),
					listActions = listOf(
						SetAction.SendSmsAction(
							recipientMode = SmsRecipientMode.TRIGGER_CALLER_OR_SENDER,
							stringMessageTemplate = "My device is currently in Do Not Disturb. Call again within 20 seconds and it will ring.",
							intRecipientCooldownSeconds = 60
						),
						SetAction.SetDndAction(
							targetMode = DndTargetMode.OFF_ALLOW_ALL,
							boolSetRingerLoudWhenOff = true
						),
						SetAction.WaitDelayAction(intDelaySeconds = 20, boolWaitUntilCallEndsFirst = false),
						SetAction.SetDndAction(targetMode = DndTargetMode.PRIORITY_ONLY)
					)
				),
				ActionSet(
					stringId = "template_morning_home_loud",
					stringName = "Morning Home: Loud & DnD Off",
					stringDescription = "At 08:00 whilst inside the Home geofence, disables Do Not Disturb and sets the ringer to Loud.",
					boolIsEnabled = false,
					listTriggers = listOf(
						SetTrigger.TimeScheduleTrigger(
							boolIsInterval = false,
							intHour = 8,
							intMinute = 0
						)
					),
					conditionMatchMode = ConditionMatchMode.ALL_AND,
					listConditions = listOf(
						SetCondition.GeofenceCondition(stringGeofenceId = stringHomeGeoId, boolInside = true)
					),
					listActions = listOf(
						SetAction.SetDndAction(
							targetMode = DndTargetMode.OFF_ALLOW_ALL,
							boolSetRingerLoudWhenOff = true
						)
					)
				),
				ActionSet(
					stringId = "template_night_dnd_on",
					stringName = "Night: Do Not Disturb On",
					stringDescription = "At 22:00 every night regardless of location, enables Do Not Disturb.",
					boolIsEnabled = false,
					listTriggers = listOf(
						SetTrigger.TimeScheduleTrigger(
							boolIsInterval = false,
							intHour = 22,
							intMinute = 0
						)
					),
					conditionMatchMode = ConditionMatchMode.ALL_AND,
					listConditions = emptyList(),
					listActions = listOf(
						SetAction.SetDndAction(targetMode = DndTargetMode.PRIORITY_ONLY)
					)
				),
				ActionSet(
					stringId = "template_charge_home_open_app",
					stringName = "Plug In at Home -> Open App",
					stringDescription = "Opens a chosen app automatically when plugging in power inside the Home geofence.",
					boolIsEnabled = false,
					listTriggers = listOf(
						SetTrigger.ChargingStateTrigger(boolOnChargingConnected = true)
					),
					conditionMatchMode = ConditionMatchMode.ALL_AND,
					listConditions = listOf(
						SetCondition.GeofenceCondition(stringGeofenceId = stringHomeGeoId, boolInside = true)
					),
					listActions = listOf(
						SetAction.StartAppAction(stringPackageName = "com.android.deskclock")
					)
				),
				ActionSet(
					stringId = "template_unplug_home_app_settings",
					stringName = "Unplug at Home -> App Info Settings",
					stringDescription = "When unplugging from power at Home while the target app is open, opens its OS App Info page to Force Stop or Clear Cache.",
					boolIsEnabled = false,
					listTriggers = listOf(
						SetTrigger.ChargingStateTrigger(boolOnChargingConnected = false)
					),
					conditionMatchMode = ConditionMatchMode.ALL_AND,
					listConditions = listOf(
						SetCondition.GeofenceCondition(stringGeofenceId = stringHomeGeoId, boolInside = true),
						SetCondition.AppRunningCondition(
							stringPackageName = "com.android.chrome",
							checkMode = AppRunningCheckMode.RECENT_FOREGROUND,
							intRecentWindowSeconds = 20
						)
					),
					listActions = listOf(
						SetAction.StartAppActivityAction(
							systemPreset = SystemActivityPreset.APP_DETAILS_SETTINGS,
							stringTargetPackage = "com.android.chrome"
						)
					)
				),
				ActionSet(
					stringId = "template_otp_discord_webhook",
					stringName = "Forward OTP Notification to Discord",
					stringDescription = "Detects one-time passcodes in incoming notifications (excluding Discord) and forwards the extracted code via Discord webhook.",
					boolIsEnabled = false,
					listTriggers = listOf(
						SetTrigger.NotificationReceivedTrigger(
							stringExcludedPackages = "com.discord",
							bodyMatchMode = TextMatchMode.OTP_PRESET
						)
					),
					conditionMatchMode = ConditionMatchMode.ALL_AND,
					listConditions = emptyList(),
					listActions = listOf(
						SetAction.SendWebhookAction(
							boolIsDiscordFormat = true,
							stringDiscordEmbedTitle = "OTP Code from {trigger_option}",
							stringBodyOrMessageTemplate = "Code: **`{trigger_match}`**\nSource: {trigger_title} — {trigger_text}"
						)
					)
				)
			)

			return ActionsConfigData(
				listActionSets = listStarterSets,
				listGeofences = listOf(objHomeGeo),
				objSettings = AppSettings()
			)
		}

		/**
		 * Preserves each existing local [ActionSet]'s enabled/disabled state when importing a configuration,
		 * while overwriting all other fields from [listImported] and keeping imported defaults for brand-new sets.
		 *
		 * @param listImported Action Sets decoded from the imported configuration JSON.
		 * @param listExistingLocal Current local Action Sets on this device.
		 * @return Imported Action Sets with local `boolIsEnabled` preserved for any matching existing sets.
		 */
		fun preserveLocalActionSetEnabledStates(
			listImported: List<ActionSet>,
			listExistingLocal: List<ActionSet>
		): List<ActionSet> {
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
