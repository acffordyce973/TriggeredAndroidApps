package com.antigravity.triggeredactions.ui.tabs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredactions.engine.ContextTemplateEngine
import com.antigravity.triggeredactions.model.ActionSet
import com.antigravity.triggeredactions.model.GeofenceArea
import com.antigravity.triggeredactions.model.SetAction
import com.antigravity.triggeredactions.model.SetCondition
import com.antigravity.triggeredactions.model.SetTrigger
import com.antigravity.triggeredactions.model.ShareXProfile
import com.antigravity.triggeredactions.model.SoundProfile
import com.antigravity.triggeredactions.model.WebhookProfile
import com.antigravity.triggeredactions.ui.dialogs.ActionSetEditorDialog
import com.antigravity.triggeredcore.model.UserToken

/**
 * Sets tab mirroring Triggered Live Wallpaper's `FolderSetsTab` with search, category filter chips,
 * collapsible A–Z sorted Action Set cards, 1-tap manual Test Run, Duplicate, Edit, Delete, and Enable toggles.
 */
@Composable
fun ActionSetsTab(
	listActionSets: List<ActionSet>,
	listGeofences: List<GeofenceArea>,
	listWebhookProfiles: List<WebhookProfile>,
	listShareXProfiles: List<ShareXProfile>,
	listSoundProfiles: List<SoundProfile> = emptyList(),
	listUserTokens: List<UserToken> = emptyList(),
	boolExpandDetailsByDefault: Boolean = false,
	onSaveSet: (ActionSet) -> Unit,
	onDuplicateSet: (ActionSet) -> Unit,
	onDeleteSet: (String) -> Unit,
	onToggleEnabled: (ActionSet, Boolean) -> Unit,
	onTestRunSet: (ActionSet) -> Unit,
	onExportSetJson: (ActionSet) -> String = { ActionsRepository.exportActionSetToJson(it) },
	onImportSetsJson: (String, (Int) -> Unit) -> Unit = { _, cb -> cb(-1) }
) {
	val objContext = LocalContext.current
	var boolShowEditor by remember { mutableStateOf(false) }
	var objEditingSet by remember { mutableStateOf<ActionSet?>(null) }
	var objConfirmDeleteSet by remember { mutableStateOf<ActionSet?>(null) }
	var pairExportSetJson by remember { mutableStateOf<Pair<String, String>?>(null) }
	var boolShowImportDialog by remember { mutableStateOf(false) }
	var stringSearchQuery by remember { mutableStateOf("") }
	var stringSelectedFilter by remember { mutableStateOf("All") }

	val listFilterOptions = listOf(
		"All",
		"Enabled Only",
		"Disabled Only",
		"Phone Calls",
		"SMS",
		"Notifications",
		"Geofence",
		"Device Boot",
		"Charging / Battery",
		"Wi-Fi / Data / BT",
		"Webhooks / ShareX",
		"DnD Control",
		"Brightness",
		"App Launch"
	)

	val listDisplaySets = remember(listActionSets, stringSearchQuery, stringSelectedFilter) {
		listActionSets
			.filter { objSet ->
				if (stringSearchQuery.isBlank()) true
				else objSet.stringName.contains(stringSearchQuery.trim(), ignoreCase = true) ||
					objSet.stringDescription.contains(stringSearchQuery.trim(), ignoreCase = true)
			}
			.filter { objSet ->
				when (stringSelectedFilter) {
					"Enabled Only" -> objSet.boolIsEnabled
					"Disabled Only" -> !objSet.boolIsEnabled
					"Phone Calls" -> objSet.listTriggers.any {
						it is SetTrigger.IncomingCallTrigger || it is SetTrigger.MissedCallTrigger || it is SetTrigger.OngoingCallTrigger
					} || objSet.listActions.any { it is SetAction.EndCallAction }
					"SMS" -> objSet.listTriggers.any { it is SetTrigger.SmsReceivedTrigger } ||
						objSet.listActions.any { it is SetAction.SendSmsAction }
					"Notifications" -> objSet.listTriggers.any {
						it is SetTrigger.NotificationReceivedTrigger || it is SetTrigger.NotificationDismissedTrigger
					}
					"Geofence" -> objSet.listTriggers.any { it is SetTrigger.GeofenceTrigger } ||
						objSet.listConditions.any { it is SetCondition.GeofenceCondition }
					"Device Boot" -> objSet.listTriggers.any { it is SetTrigger.DeviceBootedTrigger }
					"Charging / Battery" -> objSet.listTriggers.any {
						it is SetTrigger.ChargingStateTrigger || it is SetTrigger.BatteryStatusTrigger
					}
					"Wi-Fi / Data / BT" -> objSet.listTriggers.any {
						it is SetTrigger.WifiTrigger || it is SetTrigger.MobileDataTrigger || it is SetTrigger.BluetoothTrigger
					}
					"Webhooks / ShareX" -> objSet.listActions.any {
						it is SetAction.SendWebhookAction || it is SetAction.ShareXUploadAction
					}
					"DnD Control" -> objSet.listActions.any { it is SetAction.SetDndAction }
					"Brightness" -> objSet.listActions.any { it is SetAction.SetBrightnessAction }
					"App Launch" -> objSet.listActions.any {
						it is SetAction.StartAppAction || it is SetAction.StartAppShortcutAction || it is SetAction.StartAppActivityAction
					}
					else -> true
				}
			}
			.sortedBy { it.stringName.lowercase() }
	}

	Scaffold(
		floatingActionButton = {
			FloatingActionButton(
				onClick = {
					objEditingSet = null
					boolShowEditor = true
				},
				containerColor = MaterialTheme.colorScheme.primaryContainer,
				contentColor = MaterialTheme.colorScheme.onPrimaryContainer
			) {
				Icon(Icons.Default.Add, contentDescription = "Add Action Set")
			}
		}
	) { innerPadding ->
		if (listActionSets.isEmpty()) {
			Column(
				modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
				horizontalAlignment = Alignment.CenterHorizontally,
				verticalArrangement = Arrangement.Center
			) {
				Icon(
					Icons.Default.Bolt,
					contentDescription = null,
					modifier = Modifier.size(64.dp),
					tint = MaterialTheme.colorScheme.primary
				)
				Spacer(modifier = Modifier.height(16.dp))
				Text("No Action Sets Yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
				Spacer(modifier = Modifier.height(8.dp))
				Text(
					"Create your first Action Set to combine triggers, AND/OR conditions, and sequential actions.",
					style = MaterialTheme.typography.bodyMedium,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
				Spacer(modifier = Modifier.height(20.dp))
				Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
					Button(onClick = {
						objEditingSet = null
						boolShowEditor = true
					}) {
						Icon(Icons.Default.Add, contentDescription = null)
						Spacer(modifier = Modifier.width(6.dp))
						Text("Create Set")
					}
					OutlinedButton(onClick = { boolShowImportDialog = true }) {
						Icon(Icons.Default.FileDownload, contentDescription = null)
						Spacer(modifier = Modifier.width(6.dp))
						Text("Import JSON")
					}
				}
			}
		} else {
			LazyColumn(
				modifier = Modifier
					.fillMaxSize()
					.padding(innerPadding)
					.padding(horizontal = 16.dp, vertical = 8.dp),
				verticalArrangement = Arrangement.spacedBy(12.dp)
			) {
				item {
					OutlinedTextField(
						value = stringSearchQuery,
						onValueChange = { stringSearchQuery = it },
						placeholder = { Text("Search sets by name or description...") },
						leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
						trailingIcon = {
							if (stringSearchQuery.isNotEmpty()) {
								IconButton(onClick = { stringSearchQuery = "" }) {
									Icon(Icons.Default.Clear, contentDescription = "Clear")
								}
							}
						},
						singleLine = true,
						modifier = Modifier.fillMaxWidth()
					)
				}

				item {
					LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
						items(listFilterOptions) { stringFilter ->
							FilterChip(
								selected = stringSelectedFilter == stringFilter,
								onClick = { stringSelectedFilter = stringFilter },
								label = { Text(stringFilter, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
				}

				item {
					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.SpaceBetween,
						verticalAlignment = Alignment.CenterVertically
					) {
						Text(
							text = "${listDisplaySets.size} set(s) (A–Z)",
							style = MaterialTheme.typography.labelMedium,
							color = MaterialTheme.colorScheme.onSurfaceVariant,
							fontWeight = FontWeight.SemiBold
						)
						OutlinedButton(onClick = { boolShowImportDialog = true }) {
							Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
							Spacer(modifier = Modifier.width(6.dp))
							Text("Import Set", style = MaterialTheme.typography.labelMedium)
						}
					}
				}

				items(listDisplaySets, key = { it.stringId }) { objSet ->
					ActionSetCard(
						objSet = objSet,
						listGeofences = listGeofences,
						listSoundProfiles = listSoundProfiles,
						listUserTokens = listUserTokens,
						boolExpandDetailsByDefault = boolExpandDetailsByDefault,
						onTestRun = {
							onTestRunSet(objSet)
							Toast.makeText(objContext, "Running \"${objSet.stringName}\"...", Toast.LENGTH_SHORT).show()
						},
						onExport = {
							pairExportSetJson = objSet.stringName to onExportSetJson(objSet)
						},
						onEdit = {
							objEditingSet = objSet
							boolShowEditor = true
						},
						onDuplicate = { onDuplicateSet(objSet) },
						onDelete = { objConfirmDeleteSet = objSet },
						onToggleEnabled = { onToggleEnabled(objSet, it) }
					)
				}

				item { Spacer(modifier = Modifier.height(72.dp)) }
			}
		}
	}

	if (boolShowEditor) {
		ActionSetEditorDialog(
			objInitialSet = objEditingSet,
			listGeofences = listGeofences,
			listWebhookProfiles = listWebhookProfiles,
			listShareXProfiles = listShareXProfiles,
			listSoundProfiles = listSoundProfiles,
			onDismiss = { boolShowEditor = false },
			onSave = { objSaved ->
				onSaveSet(objSaved)
				boolShowEditor = false
			}
		)
	}

	objConfirmDeleteSet?.let { objTarget ->
		AlertDialog(
			onDismissRequest = { objConfirmDeleteSet = null },
			title = { Text("Delete \"${objTarget.stringName}\"?") },
			text = {
				Text("Are you sure you want to delete this Action Set? This action cannot be undone.")
			},
			confirmButton = {
				TextButton(
					onClick = {
						onDeleteSet(objTarget.stringId)
						objConfirmDeleteSet = null
					}
				) {
					Text("Delete", color = MaterialTheme.colorScheme.error)
				}
			},
			dismissButton = {
				TextButton(onClick = { objConfirmDeleteSet = null }) {
					Text("Cancel")
				}
			}
		)
	}

	pairExportSetJson?.let { (stringSetName, stringJson) ->
		ExportActionSetDialog(
			stringSetName = stringSetName,
			stringJson = stringJson,
			onDismiss = { pairExportSetJson = null }
		)
	}

	if (boolShowImportDialog) {
		ImportActionSetsDialog(
			onDismiss = { boolShowImportDialog = false },
			onImportJson = { stringRaw ->
				onImportSetsJson(stringRaw) { intCount ->
					val stringMsg = when {
						intCount < 0 -> "Invalid Action Set JSON. Check syntax and try again."
						intCount == 0 -> "No Action Sets found in JSON."
						else -> "Imported $intCount Action Set(s)."
					}
					Toast.makeText(objContext, stringMsg, Toast.LENGTH_LONG).show()
					if (intCount > 0) {
						boolShowImportDialog = false
					}
				}
			}
		)
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionSetCard(
	objSet: ActionSet,
	listGeofences: List<GeofenceArea>,
	listSoundProfiles: List<SoundProfile> = emptyList(),
	listUserTokens: List<UserToken> = emptyList(),
	boolExpandDetailsByDefault: Boolean,
	onTestRun: () -> Unit,
	onExport: () -> Unit,
	onEdit: () -> Unit,
	onDuplicate: () -> Unit,
	onDelete: () -> Unit,
	onToggleEnabled: (Boolean) -> Unit
) {
	var boolExpanded by remember(objSet.stringId, boolExpandDetailsByDefault) {
		mutableStateOf(boolExpandDetailsByDefault)
	}

	Card(
		modifier = Modifier.fillMaxWidth(),
		shape = RoundedCornerShape(16.dp),
		colors = CardDefaults.cardColors(
			containerColor = if (objSet.boolIsEnabled) MaterialTheme.colorScheme.surfaceVariant
			else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
		)
	) {
		Column(
			modifier = Modifier.fillMaxWidth().padding(16.dp),
			verticalArrangement = Arrangement.spacedBy(8.dp)
		) {
			Row(
				modifier = Modifier.fillMaxWidth(),
				horizontalArrangement = Arrangement.SpaceBetween,
				verticalAlignment = Alignment.CenterVertically
			) {
				Column(
					modifier = Modifier
						.weight(1f)
						.clickable { boolExpanded = !boolExpanded }
				) {
					Row(
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(4.dp)
					) {
						Text(
							text = objSet.stringName,
							style = MaterialTheme.typography.titleMedium,
							fontWeight = FontWeight.Bold,
							modifier = Modifier.weight(1f, fill = false)
						)
						Icon(
							imageVector = if (boolExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
							contentDescription = if (boolExpanded) "Collapse Details" else "Expand Details",
							tint = MaterialTheme.colorScheme.onSurfaceVariant,
							modifier = Modifier.size(22.dp)
						)
					}
					if (objSet.stringDescription.isNotBlank()) {
						Text(
							text = objSet.stringDescription,
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.onSurfaceVariant
						)
					}
					if (!objSet.boolIsEnabled) {
						Surface(
							shape = RoundedCornerShape(6.dp),
							color = MaterialTheme.colorScheme.errorContainer,
							modifier = Modifier.padding(top = 4.dp)
						) {
							Text(
								text = "DISABLED",
								style = MaterialTheme.typography.labelSmall,
								color = MaterialTheme.colorScheme.onErrorContainer,
								fontWeight = FontWeight.Bold,
								modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
							)
						}
					}
				}
				Spacer(modifier = Modifier.width(8.dp))
				Switch(checked = objSet.boolIsEnabled, onCheckedChange = onToggleEnabled)
			}

			Row(
				modifier = Modifier.fillMaxWidth(),
				horizontalArrangement = Arrangement.End
			) {
				IconButton(onClick = onTestRun) {
					Icon(Icons.Default.PlayArrow, contentDescription = "Test Run", tint = MaterialTheme.colorScheme.tertiary)
				}
				IconButton(onClick = onExport) {
					Icon(Icons.Default.Share, contentDescription = "Export Set JSON", tint = MaterialTheme.colorScheme.primary)
				}
				IconButton(onClick = onDuplicate) {
					Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate", tint = MaterialTheme.colorScheme.secondary)
				}
				IconButton(onClick = onEdit) {
					Icon(Icons.Default.Edit, contentDescription = "Edit", tint = MaterialTheme.colorScheme.primary)
				}
				IconButton(onClick = onDelete) {
					Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
				}
			}

			AnimatedVisibility(visible = boolExpanded) {
				Column(
					modifier = Modifier.fillMaxWidth(),
					verticalArrangement = Arrangement.spacedBy(8.dp)
				) {
					Text("Triggers (OR):", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
						if (objSet.listTriggers.isEmpty()) {
							SuggestionChip(onClick = {}, label = { Text("Manual Only") })
						} else {
							objSet.listTriggers.forEach { trig ->
								SuggestionChip(
									onClick = {},
									label = { Text(ContextTemplateEngine.getTriggerSummary(trig, listGeofences, listUserTokens)) },
									colors = SuggestionChipDefaults.suggestionChipColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
								)
							}
						}
					}

					Text(
						text = "Conditions (${objSet.conditionMatchMode.name}):",
						style = MaterialTheme.typography.labelSmall,
						fontWeight = FontWeight.Bold
					)
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
						if (objSet.listConditions.isEmpty()) {
							SuggestionChip(onClick = {}, label = { Text("Always (Unconditional)") })
						} else {
							objSet.listConditions.forEach { cond ->
								SuggestionChip(
									onClick = {},
									label = { Text(ContextTemplateEngine.getConditionSummary(cond, listGeofences, listUserTokens)) }
								)
							}
						}
					}

					Text("Actions (${objSet.listActions.size}):", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
						objSet.listActions.forEachIndexed { intIdx, act ->
							SuggestionChip(
								onClick = {},
								label = { Text("${intIdx + 1}. ${ContextTemplateEngine.getActionSummary(act, listSoundProfiles)}") },
								colors = SuggestionChipDefaults.suggestionChipColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
							)
						}
					}
				}
			}
		}
	}
}


// ---- Export & Import Action Set JSON Dialogs ----

/**
 * Displays a single [ActionSet]'s portable JSON export with one-tap Copy and Share Text actions.
 */
@Composable
private fun ExportActionSetDialog(
	stringSetName: String,
	stringJson: String,
	onDismiss: () -> Unit
) {
	val objContext = LocalContext.current
	AlertDialog(
		onDismissRequest = onDismiss,
		properties = DialogProperties(usePlatformDefaultWidth = false),
		modifier = Modifier.fillMaxWidth(0.95f).padding(vertical = 16.dp),
		title = { Text("Export \"$stringSetName\"", fontWeight = FontWeight.Bold) },
		text = {
			Column(
				modifier = Modifier.fillMaxWidth(),
				verticalArrangement = Arrangement.spacedBy(10.dp)
			) {
				Text(
					text = "Copy or share this JSON to back up this set, share it with others, or paste it into an AI assistant to customize or generate similar sets.",
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
				Surface(
					shape = RoundedCornerShape(10.dp),
					color = MaterialTheme.colorScheme.surfaceVariant,
					modifier = Modifier
						.fillMaxWidth()
						.heightIn(max = 320.dp)
				) {
					Text(
						text = stringJson,
						style = MaterialTheme.typography.bodySmall,
						fontFamily = FontFamily.Monospace,
						modifier = Modifier
							.verticalScroll(rememberScrollState())
							.padding(12.dp)
					)
				}
			}
		},
		confirmButton = {
			Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
				OutlinedButton(
					onClick = {
						val objClip = objContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
						objClip?.setPrimaryClip(ClipData.newPlainText("Action Set JSON", stringJson))
						Toast.makeText(objContext, "Copied set JSON to clipboard", Toast.LENGTH_SHORT).show()
					}
				) {
					Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
					Spacer(modifier = Modifier.width(6.dp))
					Text("Copy")
				}
				Button(
					onClick = {
						val intentShare = Intent(Intent.ACTION_SEND).apply {
							type = "text/plain"
							putExtra(Intent.EXTRA_SUBJECT, "Triggered Device Actions Set: $stringSetName")
							putExtra(Intent.EXTRA_TEXT, stringJson)
						}
						objContext.startActivity(Intent.createChooser(intentShare, "Share Action Set JSON"))
					}
				) {
					Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
					Spacer(modifier = Modifier.width(6.dp))
					Text("Share")
				}
			}
		},
		dismissButton = {
			TextButton(onClick = onDismiss) { Text("Close") }
		}
	)
}

/**
 * Dialog allowing the user to import one or more [ActionSet] definitions by pasting JSON text
 * (including AI-generated JSON) or selecting a `.json` file.
 */
@Composable
private fun ImportActionSetsDialog(
	onDismiss: () -> Unit,
	onImportJson: (String) -> Unit
) {
	val objContext = LocalContext.current
	var stringJsonInput by remember { mutableStateOf("") }

	val objFilePickerLauncher = rememberLauncherForActivityResult(
		ActivityResultContracts.OpenDocument()
	) { uriPicked ->
		if (uriPicked != null) {
			runCatching {
				val stringRead = objContext.contentResolver.openInputStream(uriPicked)
					?.bufferedReader()?.use { it.readText() }.orEmpty()
				if (stringRead.isNotBlank()) {
					stringJsonInput = stringRead
				}
			}.onFailure { objEx ->
				Toast.makeText(objContext, "Failed to read file: ${objEx.message}", Toast.LENGTH_LONG).show()
			}
		}
	}

	AlertDialog(
		onDismissRequest = onDismiss,
		properties = DialogProperties(usePlatformDefaultWidth = false),
		modifier = Modifier.fillMaxWidth(0.95f).padding(vertical = 16.dp),
		title = { Text("Import Action Set(s)", fontWeight = FontWeight.Bold) },
		text = {
			Column(
				modifier = Modifier.fillMaxWidth(),
				verticalArrangement = Arrangement.spacedBy(10.dp)
			) {
				Text(
					text = "Paste an exported Action Set JSON envelope, a single ActionSet object, or a JSON array of sets — or pick a .json file.",
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
				Row(
					modifier = Modifier.fillMaxWidth(),
					horizontalArrangement = Arrangement.spacedBy(8.dp)
				) {
					OutlinedButton(
						onClick = {
							val objClip = objContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
							val stringClip = objClip?.primaryClip?.getItemAt(0)?.coerceToText(objContext)?.toString().orEmpty()
							if (stringClip.isNotBlank()) {
								stringJsonInput = stringClip
							} else {
								Toast.makeText(objContext, "Clipboard is empty", Toast.LENGTH_SHORT).show()
							}
						},
						modifier = Modifier.weight(1f)
					) {
						Text("Paste Clipboard")
					}
					OutlinedButton(
						onClick = { objFilePickerLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
						modifier = Modifier.weight(1f)
					) {
						Text("Load .json File")
					}
				}
				OutlinedTextField(
					value = stringJsonInput,
					onValueChange = { stringJsonInput = it },
					label = { Text("Action Set JSON") },
					placeholder = { Text("{\"listActionSets\": [ ... ]}") },
					minLines = 6,
					maxLines = 12,
					modifier = Modifier.fillMaxWidth()
				)
			}
		},
		confirmButton = {
			Button(
				enabled = stringJsonInput.isNotBlank(),
				onClick = { onImportJson(stringJsonInput) }
			) {
				Text("Import")
			}
		},
		dismissButton = {
			TextButton(onClick = onDismiss) { Text("Cancel") }
		}
	)
}
