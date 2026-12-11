package com.antigravity.triggeredwallpaper.ui.main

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
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wallpaper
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.navigation3.runtime.NavKey
import com.antigravity.triggeredcore.model.CoreListItemKind
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.TokenType
import com.antigravity.triggeredcore.model.UserToken
import com.antigravity.triggeredcore.ui.tokens.CoreTokensTab
import com.antigravity.triggeredcore.ui.tokens.SelectiveTokenImportDialog
import com.antigravity.triggeredwallpaper.engine.DeviceStateManager
import com.antigravity.triggeredwallpaper.ui.tabs.ConflictsTab
import com.antigravity.triggeredwallpaper.ui.tabs.FolderSetsTab
import com.antigravity.triggeredwallpaper.ui.tabs.SettingsTab
import com.antigravity.triggeredwallpaper.ui.tabs.StatusTab

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
	onItemClick: ((NavKey) -> Unit)? = null,
	modifier: Modifier = Modifier,
	viewModel: MainScreenViewModel = viewModel()
) {
	val context = LocalContext.current
	val lifecycleOwner = LocalLifecycleOwner.current
	val uiState by viewModel.flowUiState.collectAsStateWithLifecycle()
	var intSelectedTab by rememberSaveable { mutableIntStateOf(0) }
	var intPermCheckTick by remember { mutableIntStateOf(0) }

	DisposableEffect(lifecycleOwner) {
		val observer = LifecycleEventObserver { _, event ->
			if (event == Lifecycle.Event.ON_RESUME) {
				intPermCheckTick++
			}
		}
		lifecycleOwner.lifecycle.addObserver(observer)
		onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
	}

	val intMissingPerms = remember(intPermCheckTick, uiState.objSettings) {
		DeviceStateManager.countMissingCorePermissions(context)
	}

	val intUndefinedTokens = remember(uiState.listUserTokens) {
		uiState.listUserTokens.count { it.boolIsUndefined }
	}

	val setWallpaperSupportedTokenTypes = remember {
		setOf(
			TokenType.GEOFENCE,
			TokenType.LIST,
			TokenType.TEXT,
			TokenType.NUMBER,
			TokenType.TIME,
			TokenType.DATE,
			TokenType.DATETIME,
			TokenType.FILE_PATH
		)
	}
	var listPendingExternalImportTokens by remember { mutableStateOf<List<UserToken>?>(null) }

	val objImportExternalJsonLauncher = rememberLauncherForActivityResult(
		ActivityResultContracts.OpenDocument()
	) { uriPicked ->
		if (uriPicked != null) {
			runCatching {
				val stringJson = context.contentResolver.openInputStream(uriPicked)
					?.bufferedReader()?.use { it.readText() } ?: ""
				val listParsed = TokenKeyHelper.parseTokensFromExternalJson(stringJson, setWallpaperSupportedTokenTypes)
				when {
					listParsed == null -> Toast.makeText(context, "Failed to parse JSON file.", Toast.LENGTH_LONG).show()
					listParsed.isEmpty() -> Toast.makeText(context, "No compatible tokens found in selected file.", Toast.LENGTH_LONG).show()
					else -> listPendingExternalImportTokens = listParsed
				}
			}
		}
	}

	val stringVersionName = remember(context) {
		try {
			val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
			packageInfo.versionName ?: "1.4.0"
		} catch (e: Exception) {
			"1.4.0"
		}
	}

	if (!uiState.boolIsLoading &&
		!uiState.objSettings.boolHasDismissedPermissionsOnboarding &&
		intMissingPerms > 0
	) {
		AlertDialog(
			onDismissRequest = {
				viewModel.updateSettings { it.copy(boolHasDismissedPermissionsOnboarding = true) }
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
					"Welcome to Triggered Live Wallpaper!\n\n" +
						"Before creating wallpaper sets, open the Settings tab to grant All Files Access, Unrestricted Battery, and Background Location ('Allow all the time') so folders, scheduled timers, and geofences work reliably."
				)
			},
			confirmButton = {
				Button(
					onClick = {
						viewModel.updateSettings { it.copy(boolHasDismissedPermissionsOnboarding = true) }
						intSelectedTab = 4
					}
				) {
					Text("Go to Settings")
				}
			},
			dismissButton = {
				TextButton(
					onClick = {
						viewModel.updateSettings { it.copy(boolHasDismissedPermissionsOnboarding = true) }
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
						text = "Triggered Live Wallpaper v$stringVersionName",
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
					icon = { Icon(Icons.Default.Wallpaper, contentDescription = "Status") },
					label = { Text("Status") }
				)
				NavigationBarItem(
					selected = intSelectedTab == 1,
					onClick = { intSelectedTab = 1 },
					icon = { Icon(Icons.Default.Folder, contentDescription = "Sets") },
					label = { Text("Sets") }
				)
				NavigationBarItem(
					selected = intSelectedTab == 2,
					onClick = { intSelectedTab = 2 },
					icon = {
						if (intUndefinedTokens > 0) {
							BadgedBox(badge = {
								Badge { Text(intUndefinedTokens.toString()) }
							}) {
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
						if (uiState.listConflicts.isNotEmpty()) {
							BadgedBox(badge = {
								Badge { Text(uiState.listConflicts.size.toString()) }
							}) {
								Icon(Icons.AutoMirrored.Filled.AltRoute, contentDescription = "Conflicts")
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
							BadgedBox(badge = {
								Badge { Text(intMissingPerms.toString()) }
							}) {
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
		if (uiState.boolIsLoading) {
			Box(
				modifier = Modifier
					.fillMaxSize()
					.padding(innerPadding),
				contentAlignment = Alignment.Center
			) {
				CircularProgressIndicator()
			}
		} else {
			Box(
				modifier = Modifier
					.fillMaxSize()
					.padding(innerPadding)
			) {
				when (intSelectedTab) {
					0 -> StatusTab(
						objSettings = uiState.objSettings,
						listFolderSets = uiState.listFolderSets,
						listGeofences = uiState.listGeofences,
						listUserTokens = uiState.listUserTokens,
						intMissingPermissions = intMissingPerms,
						onTriggerShuffle = { viewModel.triggerNextWallpaper(context) },
						onUpdateSettings = { viewModel.updateSettings(it) },
						onJumpToSettingsTab = { intSelectedTab = 4 }
					)
					1 -> FolderSetsTab(
						listFolderSets = uiState.listFolderSets,
						listGeofences = uiState.listGeofences,
						mapSetImageCounts = uiState.mapSetImageCounts,
						boolExpandDetailsByDefault = uiState.objSettings.boolExpandSetDetailsByDefault,
						onSaveSet = { viewModel.saveFolderSet(it) },
						onDuplicateSet = { viewModel.duplicateFolderSet(it) },
						onDeleteSet = { viewModel.deleteFolderSet(it) },
						onAddFolderUri = { objSet, uri -> viewModel.addFolderToSet(objSet, uri, context) },
						onToggleSetEnabled = { objSet, boolEnabled -> viewModel.toggleFolderSetEnabled(objSet, boolEnabled) }
					)
					2 -> CoreTokensTab(
						listTokens = uiState.listUserTokens,
						setSupportedTypes = setOf(
							TokenType.GEOFENCE,
							TokenType.LIST,
							TokenType.TEXT,
							TokenType.NUMBER,
							TokenType.TIME,
							TokenType.DATE,
							TokenType.DATETIME,
							TokenType.FILE_PATH
						),
						setSupportedListKinds = setOf(
							CoreListItemKind.GEOFENCE,
							CoreListItemKind.FOLDER_URI,
							CoreListItemKind.TEXT
						),
						onSaveToken = { viewModel.saveUserToken(it) },
						onDeleteToken = { viewModel.deleteUserToken(it) },
						onExtraHeaderContent = {
							OutlinedButton(
								onClick = { objImportExternalJsonLauncher.launch(arrayOf("application/json", "*/*")) },
								modifier = Modifier.fillMaxWidth()
							) {
								Icon(Icons.Default.FileDownload, contentDescription = null)
								Spacer(Modifier.width(8.dp))
								Text("Import from Triggered Actions JSON")
							}
						}
					)
					3 -> ConflictsTab(
						listConflicts = uiState.listConflicts,
						listFolderSets = uiState.listFolderSets
					)
					4 -> SettingsTab(
						objSettings = uiState.objSettings,
						listGeofences = uiState.listGeofences,
						listUserTokens = uiState.listUserTokens,
						onUpdateSettings = { viewModel.updateSettings(it) },
						onExportConfig = { viewModel.exportConfiguration(it) },
						onImportConfig = { json, cb -> viewModel.importConfiguration(json, cb) },
						onImportExternalGeofences = { json, cb ->
							val listParsed = TokenKeyHelper.parseTokensFromExternalJson(json, setWallpaperSupportedTokenTypes)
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
			stringSourceLabel = "Triggered Actions JSON",
			listAvailableTokens = listCandidates,
			onDismiss = { listPendingExternalImportTokens = null },
			onConfirmImport = { listSelected ->
				viewModel.importSelectedTokens(listSelected) { intCount ->
					Toast.makeText(context, "Imported $intCount token(s).", Toast.LENGTH_LONG).show()
				}
				listPendingExternalImportTokens = null
			}
		)
	}
}
