package com.antigravity.triggeredactions.ui.dialogs

import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.antigravity.triggeredactions.engine.ActionExecutor
import com.antigravity.triggeredactions.model.AudioStreamTarget
import com.antigravity.triggeredactions.model.SoundProfile
import com.antigravity.triggeredactions.model.SoundSourceMode
import java.util.UUID

/**
 * Dialog for creating or editing a reusable [SoundProfile] stored in Settings, supporting either a
 * device-picked system sound (Notification, Alarm, Ring, or All) or a direct audio file path with file picker browse.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundProfileDialog(
	objInitialProfile: SoundProfile?,
	onDismiss: () -> Unit,
	onSave: (SoundProfile) -> Unit
) {
	val objContext = LocalContext.current
	var stringName by remember { mutableStateOf(objInitialProfile?.stringName ?: "") }
	var sourceMode by remember { mutableStateOf(objInitialProfile?.sourceMode ?: SoundSourceMode.SYSTEM_RINGTONE) }
	var audioStream by remember { mutableStateOf(objInitialProfile?.audioStream ?: AudioStreamTarget.ALARM) }
	var stringRingtoneUri by remember { mutableStateOf(objInitialProfile?.stringRingtoneUri ?: "") }
	var stringRingtoneTitle by remember { mutableStateOf(objInitialProfile?.stringRingtoneTitle ?: "") }
	var stringCustomFilePath by remember { mutableStateOf(objInitialProfile?.stringCustomFilePath ?: "") }

	@Suppress("DEPRECATION")
	val objRingtoneLauncher = rememberLauncherForActivityResult(
		contract = ActivityResultContracts.StartActivityForResult()
	) { objResult ->
		val uriPicked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			objResult.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
		} else {
			objResult.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
		}
		if (uriPicked != null) {
			stringRingtoneUri = uriPicked.toString()
			stringRingtoneTitle = runCatching {
				RingtoneManager.getRingtone(objContext, uriPicked)?.getTitle(objContext).orEmpty()
			}.getOrDefault("")
		}
	}

	val objFileBrowseLauncher = rememberLauncherForActivityResult(
		contract = ActivityResultContracts.OpenDocument()
	) { uriPicked ->
		if (uriPicked != null) {
			val stringDirectPath = resolveDirectStoragePath(uriPicked)
			if (stringDirectPath != null) {
				stringCustomFilePath = stringDirectPath
			} else {
				runCatching {
					objContext.contentResolver.takePersistableUriPermission(
						uriPicked,
						Intent.FLAG_GRANT_READ_URI_PERMISSION
					)
				}
				stringCustomFilePath = uriPicked.toString()
			}
		}
	}

	val objPreviewProfile = SoundProfile(
		stringId = objInitialProfile?.stringId ?: "preview",
		stringName = stringName.ifBlank { "Sound" },
		sourceMode = sourceMode,
		audioStream = audioStream,
		stringRingtoneUri = stringRingtoneUri,
		stringRingtoneTitle = stringRingtoneTitle,
		stringCustomFilePath = stringCustomFilePath
	)
	val boolIsValidOnDevice = remember(objPreviewProfile) {
		ActionExecutor.isSoundProfileValidOnDevice(objContext, objPreviewProfile)
	}

	AlertDialog(
		onDismissRequest = onDismiss,
		title = {
			Text(
				text = if (objInitialProfile == null) "Add Sound Profile" else "Edit Sound Profile",
				fontWeight = FontWeight.Bold
			)
		},
		text = {
			Column(
				modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
				verticalArrangement = Arrangement.spacedBy(12.dp)
			) {
				OutlinedTextField(
					value = stringName,
					onValueChange = { stringName = it },
					label = { Text("Sound Name") },
					placeholder = { Text("e.g. Urgent Alert or Gentle Chime") },
					singleLine = true,
					modifier = Modifier.fillMaxWidth()
				)

				Text("Sound Source:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					FilterChip(
						selected = sourceMode == SoundSourceMode.SYSTEM_RINGTONE,
						onClick = { sourceMode = SoundSourceMode.SYSTEM_RINGTONE },
						label = { Text("System Sound") }
					)
					FilterChip(
						selected = sourceMode == SoundSourceMode.FILE_PATH,
						onClick = { sourceMode = SoundSourceMode.FILE_PATH },
						label = { Text("Direct File Path") }
					)
				}

				Text("Sound Type / Audio Stream:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
				FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
					AudioStreamTarget.entries.forEach { stream ->
						FilterChip(
							selected = audioStream == stream,
							onClick = { audioStream = stream },
							label = { Text(stream.name) }
						)
					}
				}

				if (sourceMode == SoundSourceMode.SYSTEM_RINGTONE) {
					val stringCurrentLabel = when {
						stringRingtoneUri.isBlank() -> "Device Default (${audioStream.name})"
						stringRingtoneTitle.isNotBlank() -> stringRingtoneTitle
						else -> stringRingtoneUri.substringAfterLast('/')
					}
					Text(
						text = "Selected: $stringCurrentLabel",
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.primary,
						fontWeight = FontWeight.SemiBold
					)

					if (!boolIsValidOnDevice) {
						Card(
							colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
							modifier = Modifier.fillMaxWidth()
						) {
							Row(
								modifier = Modifier.padding(10.dp),
								verticalAlignment = Alignment.CenterVertically
							) {
								Icon(
									Icons.Default.Warning,
									contentDescription = null,
									tint = MaterialTheme.colorScheme.error,
									modifier = Modifier.size(20.dp)
								)
								Spacer(modifier = Modifier.width(8.dp))
								Text(
									text = "This system sound is not available on this device (common when synced from another device). Pick a new sound below or switch to Device Default.",
									style = MaterialTheme.typography.bodySmall,
									color = MaterialTheme.colorScheme.onErrorContainer
								)
							}
						}
					}

					Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
						Button(
							onClick = {
								val intPickerType = when (audioStream) {
									AudioStreamTarget.ALARM -> RingtoneManager.TYPE_ALARM
									AudioStreamTarget.NOTIFICATION -> RingtoneManager.TYPE_NOTIFICATION
									AudioStreamTarget.RING -> RingtoneManager.TYPE_RINGTONE
									AudioStreamTarget.MEDIA -> RingtoneManager.TYPE_ALL
								}
								val intentRing = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
									putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, intPickerType)
									putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
									putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
									if (stringRingtoneUri.isNotBlank() && boolIsValidOnDevice) {
										putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(stringRingtoneUri))
									}
								}
								objRingtoneLauncher.launch(intentRing)
							},
							modifier = Modifier.weight(1f)
						) {
							Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
							Spacer(modifier = Modifier.width(4.dp))
							Text("Pick System Sound")
						}
					}

					if (stringRingtoneUri.isNotBlank()) {
						OutlinedButton(
							onClick = {
								stringRingtoneUri = ""
								stringRingtoneTitle = ""
							},
							modifier = Modifier.fillMaxWidth()
						) {
							Text("Use Portable Device Default")
						}
					}
				} else {
					Row(
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(8.dp),
						modifier = Modifier.fillMaxWidth()
					) {
						OutlinedTextField(
							value = stringCustomFilePath,
							onValueChange = { stringCustomFilePath = it },
							label = { Text("Audio File Path") },
							placeholder = { Text("/storage/emulated/0/Alarms/alert.mp3") },
							singleLine = true,
							modifier = Modifier.weight(1f)
						)
						OutlinedButton(onClick = { objFileBrowseLauncher.launch(arrayOf("audio/*")) }) {
							Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
							Spacer(modifier = Modifier.width(4.dp))
							Text("Browse")
						}
					}

					if (stringCustomFilePath.isNotBlank() && !boolIsValidOnDevice) {
						Card(
							colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
							modifier = Modifier.fillMaxWidth()
						) {
							Row(
								modifier = Modifier.padding(10.dp),
								verticalAlignment = Alignment.CenterVertically
							) {
								Icon(
									Icons.Default.Warning,
									contentDescription = null,
									tint = MaterialTheme.colorScheme.error,
									modifier = Modifier.size(20.dp)
								)
								Spacer(modifier = Modifier.width(8.dp))
								Text(
									text = "Audio file not found or unreadable at this path on this device. Browse to select a valid file or grant All Files Access.",
									style = MaterialTheme.typography.bodySmall,
									color = MaterialTheme.colorScheme.onErrorContainer
								)
							}
						}
					}
				}
			}
		},
		confirmButton = {
			Button(
				onClick = {
					onSave(
						SoundProfile(
							stringId = objInitialProfile?.stringId ?: UUID.randomUUID().toString(),
							stringName = stringName.trim().ifBlank {
								if (sourceMode == SoundSourceMode.SYSTEM_RINGTONE) {
									stringRingtoneTitle.ifBlank { "${audioStream.name} Sound" }
								} else {
									stringCustomFilePath.substringAfterLast('/').ifBlank { "Custom Audio" }
								}
							},
							sourceMode = sourceMode,
							audioStream = audioStream,
							stringRingtoneUri = if (sourceMode == SoundSourceMode.SYSTEM_RINGTONE) stringRingtoneUri.trim() else "",
							stringRingtoneTitle = if (sourceMode == SoundSourceMode.SYSTEM_RINGTONE) stringRingtoneTitle.trim() else "",
							stringCustomFilePath = if (sourceMode == SoundSourceMode.FILE_PATH) stringCustomFilePath.trim() else ""
						)
					)
				}
			) {
				Text("Save Sound")
			}
		},
		dismissButton = {
			TextButton(onClick = onDismiss) { Text("Cancel") }
		}
	)
}

/**
 * Attempts to convert a primary external storage `DocumentsContract` URI (e.g. `primary:Alarms/alert.mp3`)
 * into a portable direct filesystem path (`/storage/emulated/0/Alarms/alert.mp3`) that works identically across devices.
 *
 * @param uriDocument Document URI returned by `ActivityResultContracts.OpenDocument`.
 * @return Resolved direct filesystem path, or `null` if the URI belongs to a non-primary provider.
 */
private fun resolveDirectStoragePath(uriDocument: Uri): String? {
	return runCatching {
		if (uriDocument.authority == "com.android.externalstorage.documents") {
			val stringDocId = DocumentsContract.getDocumentId(uriDocument)
			val listParts = stringDocId.split(":", limit = 2)
			if (listParts.size == 2 && listParts[0].equals("primary", ignoreCase = true)) {
				val stringBase = Environment.getExternalStorageDirectory().absolutePath
				val stringRel = listParts[1].trimStart('/')
				if (stringRel.isNotEmpty()) "$stringBase/$stringRel" else stringBase
			} else {
				null
			}
		} else {
			null
		}
	}.getOrNull()
}
