package com.antigravity.triggeredwallpaper.ui.tabs

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.TokenType
import com.antigravity.triggeredcore.model.UserToken
import com.antigravity.triggeredwallpaper.model.AppSettings
import com.antigravity.triggeredwallpaper.model.GeofenceArea
import com.antigravity.triggeredwallpaper.model.OverlayPosition
import com.antigravity.triggeredwallpaper.model.formatBackupFilename
import com.antigravity.triggeredwallpaper.notification.WallpaperNotificationManager
import java.io.File

/**
 * Settings tab for Triggered Live Wallpaper matching the unified 4-section layout:
 * 1. Permissions & System Access (un-granted on top, granted collapsed)
 * 2. Tokens & Variables shortcut card
 * 3. Backup & Restore
 * 4. App Settings (Wallpaper Preferences)
 */
@Composable
fun SettingsTab(
	objSettings: AppSettings,
	listGeofences: List<GeofenceArea>,
	listUserTokens: List<UserToken> = emptyList(),
	onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
	onExportConfig: ((File?) -> Unit) -> Unit = {},
	onImportConfig: (String, (Boolean) -> Unit) -> Unit = { _, _ -> },
	onImportExternalGeofences: (String, (Int) -> Unit) -> Unit = { _, _ -> },
	onJumpToTokensTab: () -> Unit = {}
) {
	val context = LocalContext.current
	val lifecycleOwner = LocalLifecycleOwner.current
	var intPermRefreshTick by remember { mutableIntStateOf(0) }
	var boolExpandGrantedPerms by remember { mutableStateOf(false) }
	var boolShowPositionTokenPicker by remember { mutableStateOf(false) }
	var boolShowOffsetTokenPicker by remember { mutableStateOf(false) }

	DisposableEffect(lifecycleOwner) {
		val observer = LifecycleEventObserver { _, event ->
			if (event == Lifecycle.Event.ON_RESUME) {
				intPermRefreshTick++
			}
		}
		lifecycleOwner.lifecycle.addObserver(observer)
		onDispose {
			lifecycleOwner.lifecycle.removeObserver(observer)
		}
	}

	val backgroundLocationLauncher = rememberLauncherForActivityResult(
		contract = ActivityResultContracts.RequestPermission()
	) { intPermRefreshTick++ }

	val locationPermissionLauncher = rememberLauncherForActivityResult(
		contract = ActivityResultContracts.RequestMultiplePermissions()
	) { mapResults ->
		val boolGranted = mapResults[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
			mapResults[Manifest.permission.ACCESS_COARSE_LOCATION] == true
		intPermRefreshTick++
		if (boolGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			val boolHasBg = context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
			if (!boolHasBg) {
				backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
			}
		}
	}

	val importFileLauncher = rememberLauncherForActivityResult(
		contract = ActivityResultContracts.GetContent()
	) { uriResult ->
		if (uriResult != null) {
			try {
				val inputStream = context.contentResolver.openInputStream(uriResult)
				val stringContent = inputStream?.bufferedReader()?.use { it.readText() }
				if (!stringContent.isNullOrBlank()) {
					onImportConfig(stringContent) { boolSuccess ->
						if (boolSuccess) {
							Toast.makeText(context, "Configuration imported successfully!", Toast.LENGTH_SHORT).show()
						} else {
							Toast.makeText(context, "Failed to parse imported configuration.", Toast.LENGTH_LONG).show()
						}
					}
				}
			} catch (e: Exception) {
				Toast.makeText(context, "Error importing config: ${e.message}", Toast.LENGTH_LONG).show()
			}
		}
	}

	val importExternalGeofencesLauncher = rememberLauncherForActivityResult(
		contract = ActivityResultContracts.GetContent()
	) { uriResult ->
		if (uriResult != null) {
			try {
				val stringContent = context.contentResolver.openInputStream(uriResult)?.bufferedReader()?.use { it.readText() }
				if (!stringContent.isNullOrBlank()) {
					onImportExternalGeofences(stringContent) { intCount ->
						val stringMsg = if (intCount >= 0) {
							"Imported $intCount token(s)!"
						} else {
							"Could not parse tokens from JSON."
						}
						Toast.makeText(context, stringMsg, Toast.LENGTH_SHORT).show()
					}
				}
			} catch (e: Exception) {
				Toast.makeText(context, "Error importing tokens: ${e.message}", Toast.LENGTH_LONG).show()
			}
		}
	}

	// Live permission flags refreshed on ON_RESUME and after runtime prompts
	val boolHasAllFilesAccess = remember(intPermRefreshTick) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			Environment.isExternalStorageManager()
		} else {
			true
		}
	}
	val boolIgnoringOptimizations = remember(intPermRefreshTick) {
		val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
		powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
	}
	val boolFineLocationGranted = remember(intPermRefreshTick) {
		context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
			context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
	}
	val boolBackgroundLocationGranted = remember(intPermRefreshTick) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
		} else {
			true
		}
	}
	val boolAllLocationGranted = boolFineLocationGranted && boolBackgroundLocationGranted

	val listAllPermissions = listOf(
		WallpaperPermissionItem(
			stringKey = "all_files",
			stringTitle = "All Files Access (Direct Storage)",
			stringDescription = "Grants direct filesystem access so wallpapers load smoothly without Storage Access Framework (SAF) prompts.",
			boolGranted = boolHasAllFilesAccess,
			stringButtonText = "Grant All Files Access",
			onGrantClick = {
				try {
					if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
						val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
							data = Uri.parse("package:${context.packageName}")
						}
						context.startActivity(intent)
					}
				} catch (e: Exception) {
					context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
				}
			}
		),
		WallpaperPermissionItem(
			stringKey = "battery",
			stringTitle = "Unrestricted Background Mode (Battery Optimization)",
			stringDescription = "Allows scheduled and contextual wallpaper changes to run reliably during deep sleep and Doze mode.",
			boolGranted = boolIgnoringOptimizations,
			stringButtonText = "Disable Battery Optimization",
			onGrantClick = {
				try {
					val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
						data = Uri.parse("package:${context.packageName}")
					}
					context.startActivity(intent)
				} catch (e: Exception) {
					context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
				}
			}
		),
		WallpaperPermissionItem(
			stringKey = "location",
			stringTitle = "Background Location ('Allow all the time')",
			stringDescription = if (boolFineLocationGranted && !boolBackgroundLocationGranted) {
				"Foreground location is granted. Select 'Allow all the time' so geofences trigger wallpapers while your screen is locked."
			} else {
				"Required for geofence triggers and conditions to detect entering or leaving saved locations."
			},
			boolGranted = boolAllLocationGranted,
			stringButtonText = if (!boolFineLocationGranted) "Grant Location Access" else "Request 'Allow all the time'",
			onGrantClick = {
				if (!boolFineLocationGranted) {
					locationPermissionLauncher.launch(
						arrayOf(
							Manifest.permission.ACCESS_FINE_LOCATION,
							Manifest.permission.ACCESS_COARSE_LOCATION
						)
					)
				} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
					backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
				}
			}
		)
	)
	val listPendingPerms = listAllPermissions.filter { !it.boolGranted }
	val listGrantedPerms = listAllPermissions.filter { it.boolGranted }

	LazyColumn(
		modifier = Modifier
			.fillMaxSize()
			.padding(16.dp),
		verticalArrangement = Arrangement.spacedBy(14.dp)
	) {
		// 1. Permissions & System Access (Un-granted on top, Granted collapsed below)
		item {
			Text(
				text = "Permissions & System Access",
				style = MaterialTheme.typography.titleMedium,
				fontWeight = FontWeight.Bold
			)
		}

		items(listPendingPerms, key = { "pending_${it.stringKey}" }) { objPerm ->
			WallpaperPermissionCard(
				stringTitle = objPerm.stringTitle,
				stringDescription = objPerm.stringDescription,
				boolGranted = false,
				stringButtonText = objPerm.stringButtonText,
				onGrantClick = objPerm.onGrantClick
			)
		}

		if (listGrantedPerms.isNotEmpty()) {
			item {
				val stringHeaderTitle = if (listPendingPerms.isEmpty()) {
					"All Permissions Granted (${listGrantedPerms.size})"
				} else {
					"Granted Permissions (${listGrantedPerms.size})"
				}
				Card(
					modifier = Modifier
						.fillMaxWidth()
						.clickable { boolExpandGrantedPerms = !boolExpandGrantedPerms },
					colors = CardDefaults.cardColors(containerColor = Color(0xFF1B3D2F))
				) {
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.padding(horizontal = 14.dp, vertical = 12.dp),
						horizontalArrangement = Arrangement.SpaceBetween,
						verticalAlignment = Alignment.CenterVertically
					) {
						Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
							Icon(
								imageVector = Icons.Default.CheckCircle,
								contentDescription = null,
								tint = Color(0xFF4CAF50),
								modifier = Modifier.size(22.dp)
							)
							Spacer(modifier = Modifier.width(8.dp))
							Column {
								Text(
									text = stringHeaderTitle,
									style = MaterialTheme.typography.titleSmall,
									fontWeight = FontWeight.Bold,
									color = Color.White
								)
								Text(
									text = if (boolExpandGrantedPerms) "Tap to collapse" else "Tap to view granted permissions",
									style = MaterialTheme.typography.bodySmall,
									color = Color(0xFFB5E4CC)
								)
							}
						}
						Icon(
							imageVector = if (boolExpandGrantedPerms) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
							contentDescription = if (boolExpandGrantedPerms) "Collapse" else "Expand",
							tint = Color.White
						)
					}
				}
			}

			if (boolExpandGrantedPerms) {
				items(listGrantedPerms, key = { "granted_${it.stringKey}" }) { objPerm ->
					WallpaperPermissionCard(
						stringTitle = objPerm.stringTitle,
						stringDescription = objPerm.stringDescription,
						boolGranted = true,
						stringButtonText = objPerm.stringButtonText,
						onGrantClick = objPerm.onGrantClick
					)
				}
			}
		}

		// 2. Tokens & Variables Shortcut Card
		item {
			Text(
				text = "Tokens & Variables",
				style = MaterialTheme.typography.titleMedium,
				fontWeight = FontWeight.Bold
			)
		}

		item {
			Card(
				modifier = Modifier.fillMaxWidth(),
				colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f))
			) {
				Column(
					modifier = Modifier.padding(16.dp),
					verticalArrangement = Arrangement.spacedBy(8.dp)
				) {
					Text(
						text = "Geofences, Times, Folders & Custom Tokens",
						style = MaterialTheme.typography.titleSmall,
						fontWeight = FontWeight.Bold
					)
					Text(
						text = "Manage all geofence locations, time/date tokens, folder groups, and per-device variables in the dedicated Tokens tab (${listGeofences.size} geofence(s), ${listUserTokens.size} total token(s)).",
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSecondaryContainer
					)
					Button(
						onClick = onJumpToTokensTab,
						modifier = Modifier.fillMaxWidth()
					) {
						Text("Open Tokens Tab")
					}
				}
			}
		}

		// 3. Backup & Restore
		item {
			Text(
				text = "Backup & Restore",
				style = MaterialTheme.typography.titleMedium,
				fontWeight = FontWeight.Bold
			)
		}

		item {
			Card(
				modifier = Modifier.fillMaxWidth(),
				colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
			) {
				Column(
					modifier = Modifier
						.fillMaxWidth()
						.padding(16.dp),
					verticalArrangement = Arrangement.spacedBy(10.dp)
				) {
					Text(
						text = "Export your sets, rules, tokens, geofences, and preferences to a JSON backup file to share across devices.",
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
					OutlinedTextField(
						value = objSettings.stringBackupFilenameTemplate,
						onValueChange = { stringNewVal ->
							onUpdateSettings { it.copy(stringBackupFilenameTemplate = stringNewVal) }
						},
						label = { Text("Backup Filename Template") },
						placeholder = { Text("TriggeredWallpaper or Config_{yyyyMMdd_HHmmss}") },
						singleLine = true,
						modifier = Modifier.fillMaxWidth()
					)
					Text(
						text = "Preview: ${formatBackupFilename(objSettings.stringBackupFilenameTemplate)}",
						style = MaterialTheme.typography.labelSmall,
						color = MaterialTheme.colorScheme.primary,
						fontWeight = FontWeight.SemiBold
					)
					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.spacedBy(8.dp)
					) {
						Button(
							onClick = {
								onExportConfig { fileExported ->
									if (fileExported != null && fileExported.exists()) {
										Toast.makeText(context, "Saved to Downloads: ${fileExported.name}", Toast.LENGTH_SHORT).show()
										try {
											val uriFile = FileProvider.getUriForFile(
												context,
												"${context.packageName}.fileprovider",
												fileExported
											)
											val shareIntent = Intent(Intent.ACTION_SEND).apply {
												type = "application/json"
												putExtra(Intent.EXTRA_STREAM, uriFile)
												addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
											}
											context.startActivity(Intent.createChooser(shareIntent, "Share Configuration"))
										} catch (e: Exception) {
											e.printStackTrace()
										}
									} else {
										Toast.makeText(context, "Failed to export configuration", Toast.LENGTH_SHORT).show()
									}
								}
							},
							modifier = Modifier.weight(1f)
						) {
							Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
							Spacer(modifier = Modifier.width(6.dp))
							Text("Export")
						}

						OutlinedButton(
							onClick = { importFileLauncher.launch("application/json") },
							modifier = Modifier.weight(1f)
						) {
							Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
							Spacer(modifier = Modifier.width(6.dp))
							Text("Import")
						}
					}

					OutlinedButton(
						onClick = { importExternalGeofencesLauncher.launch("application/json") },
						modifier = Modifier.fillMaxWidth()
					) {
						Text("Import from Triggered Actions JSON")
					}
				}
			}
		}

		// 4. App Settings (Wallpaper Preferences)
		item {
			Text(
				text = "App Settings",
				style = MaterialTheme.typography.titleMedium,
				fontWeight = FontWeight.Bold
			)
		}

		item {
			Card(
				modifier = Modifier.fillMaxWidth(),
				colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
			) {
				Column(
					modifier = Modifier
						.fillMaxWidth()
						.padding(16.dp),
					verticalArrangement = Arrangement.spacedBy(16.dp)
				) {
					// Separate Home and Lock Screen
					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.SpaceBetween,
						verticalAlignment = Alignment.CenterVertically
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text("Separate Home & Lock Screens", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
							Text(
								"Home screen and lock screen can use completely independent folder sets and rules.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Spacer(modifier = Modifier.width(12.dp))
						Switch(
							checked = objSettings.boolSeparateHomeAndLock,
							onCheckedChange = { boolNewVal ->
								onUpdateSettings { it.copy(boolSeparateHomeAndLock = boolNewVal) }
							}
						)
					}

					HorizontalDivider()

					// Expand Folder Set Details by Default Toggle
					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.SpaceBetween,
						verticalAlignment = Alignment.CenterVertically
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text("Expand Folder Set Details by Default", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
							Text(
								"When off, Folder Set cards show only name, target, counts, toggle, and quick buttons until tapped to expand.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Spacer(modifier = Modifier.width(12.dp))
						Switch(
							checked = objSettings.boolExpandSetDetailsByDefault,
							onCheckedChange = { boolNewVal ->
								onUpdateSettings { it.copy(boolExpandSetDetailsByDefault = boolNewVal) }
							}
						)
					}

					HorizontalDivider()

					// Ignore Unsupported Conditions & Triggers Toggle
					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.SpaceBetween,
						verticalAlignment = Alignment.CenterVertically
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text("Ignore Unsupported Conditions", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
							Text(
								"When enabled, conditions this device cannot fulfill (such as fold state on non-foldable devices) are automatically ignored. Ideal for syncing configs across devices.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Spacer(modifier = Modifier.width(12.dp))
						Switch(
							checked = objSettings.boolIgnoreUnsupportedConditions,
							onCheckedChange = { boolNewVal ->
								onUpdateSettings { it.copy(boolIgnoreUnsupportedConditions = boolNewVal) }
							}
						)
					}

					HorizontalDivider()

					// Quick Settings Tile Active Override Toggle
					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.SpaceBetween,
						verticalAlignment = Alignment.CenterVertically
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text("Quick Settings Tile Override Active", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
							Text(
								"When active, the set marked with Quick Tile trigger is forced regardless of all other conditions and triggers.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Spacer(modifier = Modifier.width(12.dp))
						Switch(
							checked = objSettings.boolQuickTileActive,
							onCheckedChange = { boolNewVal ->
								onUpdateSettings { it.copy(boolQuickTileActive = boolNewVal) }
							}
						)
					}

					HorizontalDivider()

					// Show Path & File Name Label & Position / Offset
					Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
						Row(
							modifier = Modifier.fillMaxWidth(),
							horizontalArrangement = Arrangement.SpaceBetween,
							verticalAlignment = Alignment.CenterVertically
						) {
							Column(modifier = Modifier.weight(1f)) {
								Text("Show Image Path & Name Overlay", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
								Text(
									"Displays a pill label overlay with the folder path and image name.",
									style = MaterialTheme.typography.bodySmall,
									color = MaterialTheme.colorScheme.onSurfaceVariant
								)
							}
							Spacer(modifier = Modifier.width(12.dp))
							Switch(
								checked = objSettings.boolShowLabelOverlay,
								onCheckedChange = { boolNewVal ->
									onUpdateSettings { it.copy(boolShowLabelOverlay = boolNewVal) }
								}
							)
						}

						if (objSettings.boolShowLabelOverlay) {
							Row(
								modifier = Modifier.fillMaxWidth(),
								horizontalArrangement = Arrangement.SpaceBetween,
								verticalAlignment = Alignment.CenterVertically
							) {
								Text("Overlay Position", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
								TextButton(onClick = { boolShowPositionTokenPicker = true }) {
									Text(if (objSettings.stringOverlayPositionToken.isNotBlank()) "Change Token" else "Use Token")
								}
							}
							if (objSettings.stringOverlayPositionToken.isNotBlank()) {
								val objPosTok = TokenKeyHelper.findTokenByReference(objSettings.stringOverlayPositionToken, listUserTokens)
								val effectivePos = objSettings.resolveEffectiveOverlayPosition(listUserTokens)
								val stringPosStatus = when {
									objPosTok == null -> "${objSettings.stringOverlayPositionToken} (missing — fallback: ${objSettings.overlayPosition.name})"
									objPosTok.boolIsUndefined -> "${objSettings.stringOverlayPositionToken} (${TokenKeyHelper.UNDEFINED_PLACEHOLDER} — fallback: ${objSettings.overlayPosition.name})"
									else -> "${objSettings.stringOverlayPositionToken} -> ${effectivePos.name.lowercase().replaceFirstChar { it.uppercase() }}"
								}
								Row(
									modifier = Modifier.fillMaxWidth(),
									horizontalArrangement = Arrangement.SpaceBetween,
									verticalAlignment = Alignment.CenterVertically
								) {
									Text(
										text = stringPosStatus,
										style = MaterialTheme.typography.bodySmall,
										color = if (objPosTok == null || objPosTok.boolIsUndefined) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
										fontWeight = FontWeight.SemiBold,
										modifier = Modifier.weight(1f)
									)
									IconButton(onClick = { onUpdateSettings { it.copy(stringOverlayPositionToken = "") } }) {
										Icon(Icons.Default.Close, contentDescription = "Clear token", modifier = Modifier.size(18.dp))
									}
								}
							} else {
								Row(
									modifier = Modifier.fillMaxWidth(),
									horizontalArrangement = Arrangement.spacedBy(8.dp)
								) {
									listOf(
										OverlayPosition.BOTTOM to "Bottom",
										OverlayPosition.CENTER to "Center",
										OverlayPosition.TOP to "Top"
									).forEach { (pos, stringLabel) ->
										FilterChip(
											selected = objSettings.overlayPosition == pos,
											onClick = {
												onUpdateSettings { it.copy(overlayPosition = pos) }
											},
											label = { Text(stringLabel) }
										)
									}
								}
							}

							Row(
								modifier = Modifier.fillMaxWidth(),
								horizontalArrangement = Arrangement.SpaceBetween,
								verticalAlignment = Alignment.CenterVertically
							) {
								val intEffectiveOffset = objSettings.resolveEffectiveOverlayOffsetDp(listUserTokens)
								Text(
									text = if (objSettings.stringOverlayOffsetToken.isNotBlank()) {
										"Vertical Offset: $intEffectiveOffset dp (Token)"
									} else {
										"Vertical Offset: ${objSettings.intOverlayVerticalOffsetDp} dp"
									},
									style = MaterialTheme.typography.labelMedium,
									fontWeight = FontWeight.SemiBold,
									modifier = Modifier.weight(1f)
								)
								if (objSettings.stringOverlayOffsetToken.isBlank() && objSettings.intOverlayVerticalOffsetDp != 0) {
									IconButton(onClick = {
										onUpdateSettings { it.copy(intOverlayVerticalOffsetDp = 0) }
									}) {
										Icon(Icons.Default.RestartAlt, contentDescription = "Reset offset", modifier = Modifier.size(18.dp))
									}
								}
								TextButton(onClick = { boolShowOffsetTokenPicker = true }) {
									Text(if (objSettings.stringOverlayOffsetToken.isNotBlank()) "Change Token" else "Use Token")
								}
							}
							if (objSettings.stringOverlayOffsetToken.isNotBlank()) {
								val objOffTok = TokenKeyHelper.findTokenByReference(objSettings.stringOverlayOffsetToken, listUserTokens)
								val doubleResolved = TokenKeyHelper.resolveNumberToken(objSettings.stringOverlayOffsetToken, listUserTokens)
								val stringOffStatus = when {
									objOffTok == null -> "${objSettings.stringOverlayOffsetToken} (missing — fallback: ${objSettings.intOverlayVerticalOffsetDp} dp)"
									objOffTok.boolIsUndefined -> "${objSettings.stringOverlayOffsetToken} (${TokenKeyHelper.UNDEFINED_PLACEHOLDER} — fallback: ${objSettings.intOverlayVerticalOffsetDp} dp)"
									doubleResolved == null -> "${objSettings.stringOverlayOffsetToken} (invalid number — fallback: ${objSettings.intOverlayVerticalOffsetDp} dp)"
									else -> "${objSettings.stringOverlayOffsetToken} -> ${doubleResolved.toInt().coerceIn(-150, 300)} dp"
								}
								Row(
									modifier = Modifier.fillMaxWidth(),
									horizontalArrangement = Arrangement.SpaceBetween,
									verticalAlignment = Alignment.CenterVertically
								) {
									Text(
										text = stringOffStatus,
										style = MaterialTheme.typography.bodySmall,
										color = if (doubleResolved == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
										fontWeight = FontWeight.SemiBold,
										modifier = Modifier.weight(1f)
									)
									IconButton(onClick = { onUpdateSettings { it.copy(stringOverlayOffsetToken = "") } }) {
										Icon(Icons.Default.Close, contentDescription = "Clear token", modifier = Modifier.size(18.dp))
									}
								}
							} else {
								Slider(
									value = objSettings.intOverlayVerticalOffsetDp.toFloat(),
									onValueChange = { floatVal ->
										onUpdateSettings { it.copy(intOverlayVerticalOffsetDp = floatVal.toInt()) }
									},
									valueRange = -150f..300f,
									modifier = Modifier.fillMaxWidth()
								)
							}
						}
					}

					HorizontalDivider()

					// Randomize Images
					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.SpaceBetween,
						verticalAlignment = Alignment.CenterVertically
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text("Randomize Image Selection", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
							Text(
								"Shuffles images non-repeating within the active folder set.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Spacer(modifier = Modifier.width(12.dp))
						Switch(
							checked = objSettings.boolRandomizeImages,
							onCheckedChange = { boolNewVal ->
								onUpdateSettings { it.copy(boolRandomizeImages = boolNewVal) }
							}
						)
					}

					HorizontalDivider()

					// Persistent Quick-Action Notification
					val contextTab = LocalContext.current
					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.SpaceBetween,
						verticalAlignment = Alignment.CenterVertically
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text("Persistent Quick-Action Notification", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
							Text(
								"Displays an ongoing status notification with buttons to open the current image in an external app or skip to the next image.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Spacer(modifier = Modifier.width(12.dp))
						Switch(
							checked = objSettings.boolShowPersistentNotification,
							onCheckedChange = { boolNewVal ->
								onUpdateSettings { it.copy(boolShowPersistentNotification = boolNewVal) }
								if (boolNewVal) {
									WallpaperNotificationManager.showOrUpdateNotification(contextTab)
								} else {
									WallpaperNotificationManager.cancelNotification(contextTab)
								}
							}
						)
					}
				}
			}
		}
	}
	if (boolShowPositionTokenPicker) {
		OverlayTokenPickerDialog(
			stringTitle = "Select Overlay Position Token (Text)",
			stringEmptyHint = "No Text tokens found. Create a Text token in the Tokens tab (e.g. {overlay_position} = \"top\", \"center\", or \"bottom\") with Per-Device enabled.",
			listTokens = listUserTokens.filter { it.enumType == TokenType.TEXT },
			stringClearLabel = "Use Fixed Position",
			onSelectToken = { stringRef ->
				onUpdateSettings { it.copy(stringOverlayPositionToken = stringRef) }
				boolShowPositionTokenPicker = false
			},
			onDismiss = { boolShowPositionTokenPicker = false }
		)
	}

	if (boolShowOffsetTokenPicker) {
		OverlayTokenPickerDialog(
			stringTitle = "Select Overlay Offset Token (Number)",
			stringEmptyHint = "No Number tokens found. Create a Number token in the Tokens tab (e.g. {overlay_offset} = 45, range -150..300) with Per-Device enabled.",
			listTokens = listUserTokens.filter { it.enumType == TokenType.NUMBER },
			stringClearLabel = "Use Manual Slider",
			onSelectToken = { stringRef ->
				onUpdateSettings { it.copy(stringOverlayOffsetToken = stringRef) }
				boolShowOffsetTokenPicker = false
			},
			onDismiss = { boolShowOffsetTokenPicker = false }
		)
	}
}

@Composable
private fun OverlayTokenPickerDialog(
	stringTitle: String,
	stringEmptyHint: String,
	listTokens: List<UserToken>,
	stringClearLabel: String,
	onSelectToken: (String) -> Unit,
	onDismiss: () -> Unit
) {
	AlertDialog(
		onDismissRequest = onDismiss,
		title = { Text(stringTitle, fontWeight = FontWeight.Bold) },
		text = {
			Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
				if (listTokens.isEmpty()) {
					Text(
						text = stringEmptyHint,
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				} else {
					listTokens.forEach { objTok ->
						val stringValueLabel = if (objTok.boolIsUndefined) {
							TokenKeyHelper.UNDEFINED_PLACEHOLDER
						} else {
							objTok.stringTextValue.ifBlank { "(empty)" }
						}
						Card(
							modifier = Modifier
								.fillMaxWidth()
								.clickable { onSelectToken(objTok.getPlaceholder()) },
							colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
						) {
							Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
								Text(
									text = objTok.stringDisplayName + if (objTok.boolPerDevice) " • Per-Device" else "",
									style = MaterialTheme.typography.titleSmall,
									fontWeight = FontWeight.Bold
								)
								Text(
									text = "${objTok.getPlaceholder()} = $stringValueLabel",
									style = MaterialTheme.typography.bodySmall,
									color = if (objTok.boolIsUndefined) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
								)
							}
						}
					}
				}
			}
		},
		confirmButton = {
			TextButton(onClick = { onSelectToken("") }) {
				Text(stringClearLabel)
			}
		},
		dismissButton = {
			TextButton(onClick = onDismiss) {
				Text("Cancel")
			}
		}
	)
}

private data class WallpaperPermissionItem(
	val stringKey: String,
	val stringTitle: String,
	val stringDescription: String,
	val boolGranted: Boolean,
	val stringButtonText: String,
	val onGrantClick: () -> Unit
)

@Composable
private fun WallpaperPermissionCard(
	stringTitle: String,
	stringDescription: String,
	boolGranted: Boolean,
	stringButtonText: String,
	onGrantClick: () -> Unit
) {
	Card(
		modifier = Modifier.fillMaxWidth(),
		colors = CardDefaults.cardColors(
			containerColor = if (boolGranted) Color(0xFF1B3D2F) else MaterialTheme.colorScheme.surfaceVariant
		)
	) {
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.padding(14.dp),
			verticalArrangement = Arrangement.spacedBy(8.dp)
		) {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Icon(
					imageVector = if (boolGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
					contentDescription = null,
					tint = if (boolGranted) Color(0xFF4CAF50) else MaterialTheme.colorScheme.primary,
					modifier = Modifier.size(22.dp)
				)
				Spacer(modifier = Modifier.width(8.dp))
				Text(
					text = stringTitle,
					style = MaterialTheme.typography.titleSmall,
					fontWeight = FontWeight.Bold,
					color = if (boolGranted) Color.White else MaterialTheme.colorScheme.onSurface
				)
			}
			Text(
				text = stringDescription,
				style = MaterialTheme.typography.bodySmall,
				color = if (boolGranted) Color(0xFFB5E4CC) else MaterialTheme.colorScheme.onSurfaceVariant
			)
			if (!boolGranted) {
				Button(onClick = onGrantClick, modifier = Modifier.fillMaxWidth()) {
					Text(stringButtonText)
				}
			}
		}
	}
}
