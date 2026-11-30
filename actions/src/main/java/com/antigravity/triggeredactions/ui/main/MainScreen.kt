package com.antigravity.triggeredactions.ui.main

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.antigravity.triggeredactions.data.InstalledAppsRepository
import com.antigravity.triggeredcore.model.CoreListItemKind
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.antigravity.triggeredactions.engine.ActionExecutor
import com.antigravity.triggeredactions.engine.DeviceStateCollector
import com.antigravity.triggeredactions.ui.tabs.ActionSetsTab
import com.antigravity.triggeredactions.ui.tabs.RulesAuditTab
import com.antigravity.triggeredactions.ui.tabs.SettingsTab
import com.antigravity.triggeredactions.ui.tabs.StatusTab
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.TokenType
import com.antigravity.triggeredcore.model.UserToken
import com.antigravity.triggeredcore.ui.tokens.CoreTokensTab
import com.antigravity.triggeredcore.ui.tokens.SelectiveTokenImportDialog

/**
 * Root 5-tab Material 3 scaffold (`Status`, `Sets`, `Tokens`, `Rules`, `Settings`),
 * including first-launch permissions onboarding guidance and undefined-token badges.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
	modifier: Modifier = Modifier,
	objViewModel: MainViewModel = viewModel()
) {
	val objContext = LocalContext.current
	val objLifecycleOwner = LocalLifecycleOwner.current
	val objUiState by objViewModel.flowUiState.collectAsStateWithLifecycle()
	var intSelectedTab by rememberSaveable { mutableIntStateOf(0) }
	var intPermCheckTick by remember { mutableIntStateOf(0) }
	var listInstalledAppPairs by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

	LaunchedEffect(objContext) {
		listInstalledAppPairs = InstalledAppsRepository.getInstalledApps(objContext)
			.map { it.stringAppLabel to it.stringPackageName }
	}

	DisposableEffect(objLifecycleOwner) {
		val objObserver = LifecycleEventObserver { _, event ->
			if (event == Lifecycle.Event.ON_RESUME) {
				intPermCheckTick++
			}
		}
		objLifecycleOwner.lifecycle.addObserver(objObserver)
		onDispose { objLifecycleOwner.lifecycle.removeObserver(objObserver) }
	}

	val intMissingPerms = remember(intPermCheckTick, objUiState.objSettings) {
		DeviceStateCollector.countMissingCorePermissions(objContext)
	}

	val isTokenValidOnThisDevice: (UserToken) -> Boolean = remember(objContext, objUiState.listSoundProfiles) {
		{ objToken ->
			if (objToken.boolIsUndefined) {
				false
			} else if (objToken.enumType == TokenType.SOUND) {
				val objSnd = objUiState.listSoundProfiles.find { it.stringId == objToken.stringId }
				objSnd == null || ActionExecutor.isSoundProfileValidOnDevice(objContext, objSnd)
			} else {
				true
			}
		}
	}

	val intTokensNeedingAttention = remember(objUiState.listUserTokens, objUiState.listSoundProfiles) {
		objUiState.listUserTokens.count { !isTokenValidOnThisDevice(it) }
	}

	var listPendingExternalImportTokens by remember { mutableStateOf<List<UserToken>?>(null) }

	val objImportExternalJsonLauncher = rememberLauncherForActivityResult(
		ActivityResultContracts.OpenDocument()
	) { uriPicked ->
		if (uriPicked != null) {
			runCatching {
				val stringJson = objContext.contentResolver.openInputStream(uriPicked)
					?.bufferedReader()?.use { it.readText() } ?: ""
				val listParsed = TokenKeyHelper.parseTokensFromExternalJson(stringJson, TokenType.entries.toSet())
				when {
					listParsed == null -> Toast.makeText(objContext, "Failed to parse JSON file.", Toast.LENGTH_LONG).show()
					listParsed.isEmpty() -> Toast.makeText(objContext, "No tokens found in selected file.", Toast.LENGTH_LONG).show()
					else -> listPendingExternalImportTokens = listParsed
				}
			}
		}
	}

	val stringVersionName = remember(objContext) {
		runCatching {
			objContext.packageManager.getPackageInfo(objContext.packageName, 0).versionName ?: "1.6.0"
		}.getOrDefault("1.6.0")
	}

	if (!objUiState.boolIsLoading &&
		!objUiState.objSettings.boolHasDismissedPermissionsOnboarding &&
		intMissingPerms > 0
	) {
		AlertDialog(
			onDismissRequest = {
				objViewModel.updateSettings { it.copy(boolHasDismissedPermissionsOnboarding = true) }
			},
			icon = {
				Icon(
					Icons.Default.Settings,
					contentDescription = null,
					tint = MaterialTheme.colorScheme.primary
				)
			},
			title = {
				Text("Enable Permissions in Settings", fontWeight = FontWeight.Bold)
			},
			text = {
				Text(
					"Welcome to Triggered Actions!\n\n" +
						"Before enabling Action Sets, open the Settings tab to grant the Android permissions required by your triggers and actions (such as Do Not Disturb Access, Notification Listener, Phone/SMS, Background Location, and Modify System Settings).\n\n" +
						"Tip: On Android 13+, if Notification Access or SMS toggles say 'Restricted setting', tap 'Open App Info' at the top of Settings -> ⋮ -> 'Allow restricted settings'."
				)
			},
			confirmButton = {
				Button(
					onClick = {
						objViewModel.updateSettings { it.copy(boolHasDismissedPermissionsOnboarding = true) }
						intSelectedTab = 4
					}
				) {
					Text("Go to Settings")
				}
			},
			dismissButton = {
				TextButton(
					onClick = {
						objViewModel.updateSettings { it.copy(boolHasDismissedPermissionsOnboarding = true) }
					}
				) {
					Text("Later")
				}
			}
		)
	}

	Scaffold(
		modifier = modifier,
		topBar = {
			TopAppBar(
				title = {
					Text(
						text = "Triggered Device Actions v$stringVersionName",
						style = MaterialTheme.typography.titleLarge,
						fontWeight = FontWeight.Bold
					)
				},
				colors = TopAppBarDefaults.topAppBarColors(
					containerColor = MaterialTheme.colorScheme.surface
				)
			)
		},
		bottomBar = {
			NavigationBar {
				NavigationBarItem(
					selected = intSelectedTab == 0,
					onClick = { intSelectedTab = 0 },
					icon = { Icon(Icons.Default.Dashboard, contentDescription = "Status") },
					label = { Text("Status") }
				)
				NavigationBarItem(
					selected = intSelectedTab == 1,
					onClick = { intSelectedTab = 1 },
					icon = { Icon(Icons.Default.Bolt, contentDescription = "Sets") },
					label = { Text("Sets") }
				)
				NavigationBarItem(
					selected = intSelectedTab == 2,
					onClick = { intSelectedTab = 2 },
					icon = {
						if (intTokensNeedingAttention > 0) {
							BadgedBox(
								badge = { Badge { Text(intTokensNeedingAttention.toString()) } }
							) {
								Icon(Icons.Default.DataObject, contentDescription = "Tokens")
							}
						} else {
							Icon(Icons.Default.DataObject, contentDescription = "Tokens")
						}
					},
					label = { Text("Tokens") }
				)
				NavigationBarItem(
					selected = intSelectedTab == 3,
					onClick = { intSelectedTab = 3 },
					icon = {
						if (objUiState.listAuditIssues.isNotEmpty()) {
							BadgedBox(
								badge = { Badge { Text(objUiState.listAuditIssues.size.toString()) } }
							) {
								Icon(Icons.AutoMirrored.Filled.AltRoute, contentDescription = "Rules")
							}
						} else {
							Icon(Icons.AutoMirrored.Filled.AltRoute, contentDescription = "Rules")
						}
					},
					label = { Text("Rules") }
				)
				NavigationBarItem(
					selected = intSelectedTab == 4,
					onClick = { intSelectedTab = 4 },
					icon = {
						if (intMissingPerms > 0) {
							BadgedBox(
								badge = { Badge { Text(intMissingPerms.toString()) } }
							) {
								Icon(Icons.Default.Settings, contentDescription = "Settings")
							}
						} else {
							Icon(Icons.Default.Settings, contentDescription = "Settings")
						}
					},
					label = { Text("Settings") }
				)
			}
		}
	) { innerPadding ->
		if (objUiState.boolIsLoading) {
			Box(
				modifier = Modifier.fillMaxSize().padding(innerPadding),
				contentAlignment = Alignment.Center
			) {
				CircularProgressIndicator()
			}
		} else {
			Box(
				modifier = Modifier.fillMaxSize().padding(innerPadding)
			) {
				when (intSelectedTab) {
					0 -> StatusTab(
						objSettings = objUiState.objSettings,
						objLiveState = objUiState.objLiveState,
						listActionSets = objUiState.listActionSets,
						listGeofences = objUiState.listGeofences,
						listAuditIssues = objUiState.listAuditIssues,
						listExecutionLogs = objUiState.listExecutionLogs,
						intMissingPermissions = intMissingPerms,
						onToggleMasterEngine = { boolVal ->
							objViewModel.updateSettings { it.copy(boolMasterEngineEnabled = boolVal) }
						},
						onRefreshState = {
							objViewModel.refreshLiveDeviceState()
							intPermCheckTick++
						},
						onClearLogs = { objViewModel.clearExecutionLogs() },
						onJumpToRulesTab = { intSelectedTab = 3 },
						onJumpToSettingsTab = { intSelectedTab = 4 }
					)

					1 -> ActionSetsTab(
						listActionSets = objUiState.listActionSets,
						listGeofences = objUiState.listGeofences,
						listWebhookProfiles = objUiState.listWebhookProfiles,
						listShareXProfiles = objUiState.listShareXProfiles,
						listSoundProfiles = objUiState.listSoundProfiles,
						listUserTokens = objUiState.listUserTokens,
						boolExpandDetailsByDefault = objUiState.objSettings.boolExpandSetDetailsByDefault,
						onSaveSet = { objViewModel.saveActionSet(it) },
						onDuplicateSet = { objViewModel.duplicateActionSet(it) },
						onDeleteSet = { objViewModel.deleteActionSet(it) },
						onToggleEnabled = { objSet, boolEnabled -> objViewModel.toggleActionSetEnabled(objSet, boolEnabled) },
						onTestRunSet = { objViewModel.testRunActionSet(it) },
						onExportSetJson = { objViewModel.exportSingleActionSetJson(it) },
						onImportSetsJson = { stringJson, cb -> objViewModel.importActionSets(stringJson, cb) }
					)

					2 -> CoreTokensTab(
						listTokens = objUiState.listUserTokens,
						setSupportedTypes = TokenType.entries.toSet(),
						setSupportedListKinds = setOf(
							CoreListItemKind.TEXT,
							CoreListItemKind.APP_PACKAGE,
							CoreListItemKind.PHONE_NUMBER,
							CoreListItemKind.GEOFENCE
						),
						listInstalledApps = listInstalledAppPairs,
						isTokenValidOnDevice = isTokenValidOnThisDevice,
						onSaveToken = { objViewModel.saveUserToken(it) },
						onDeleteToken = { objViewModel.deleteUserToken(it) },
						onExtraHeaderContent = {
							OutlinedButton(
								onClick = { objImportExternalJsonLauncher.launch(arrayOf("application/json", "*/*")) },
								modifier = Modifier.fillMaxWidth()
							) {
								Icon(Icons.Default.FileDownload, contentDescription = null)
								Spacer(Modifier.width(8.dp))
								Text("Import from Triggered Wallpaper JSON")
							}
						}
					)

					3 -> RulesAuditTab(
						listAuditIssues = objUiState.listAuditIssues,
						listActionSets = objUiState.listActionSets
					)

					4 -> SettingsTab(
						objSettings = objUiState.objSettings,
						listGeofences = objUiState.listGeofences,
						listWebhookProfiles = objUiState.listWebhookProfiles,
						listShareXProfiles = objUiState.listShareXProfiles,
						listSoundProfiles = objUiState.listSoundProfiles,
						onUpdateSettings = { objViewModel.updateSettings(it) },
						onSaveGeofence = { objViewModel.saveGeofence(it) },
						onDeleteGeofence = { objViewModel.deleteGeofence(it) },
						onSaveWebhook = { objViewModel.saveWebhookProfile(it) },
						onDeleteWebhook = { objViewModel.deleteWebhookProfile(it) },
						onSaveShareX = { objViewModel.saveShareXProfile(it) },
						onDeleteShareX = { objViewModel.deleteShareXProfile(it) },
						onSaveSound = { objViewModel.saveSoundProfile(it) },
						onDeleteSound = { objViewModel.deleteSoundProfile(it) },
						onExportConfig = { objViewModel.exportConfiguration(it) },
						onImportConfig = { json, cb -> objViewModel.importConfiguration(json, true, cb) },
						onImportTlwGeofences = { json, cb ->
							val listParsed = TokenKeyHelper.parseTokensFromExternalJson(json, TokenType.entries.toSet())
							if (listParsed == null) {
								cb(-1)
							} else if (listParsed.isEmpty()) {
								cb(0)
							} else {
								listPendingExternalImportTokens = listParsed
							}
						},
						onJumpToTokensTab = { intSelectedTab = 2 }
					)
				}
			}
		}
	}

	listPendingExternalImportTokens?.let { listCandidates ->
		SelectiveTokenImportDialog(
			stringSourceLabel = "Triggered Wallpaper JSON",
			listAvailableTokens = listCandidates,
			onDismiss = { listPendingExternalImportTokens = null },
			onConfirmImport = { listSelected ->
				objViewModel.importSelectedTokens(listSelected) { intCount ->
					Toast.makeText(objContext, "Imported $intCount token(s).", Toast.LENGTH_LONG).show()
				}
				listPendingExternalImportTokens = null
			}
		)
	}
}
