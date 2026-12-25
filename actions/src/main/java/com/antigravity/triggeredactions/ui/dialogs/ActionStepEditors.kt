package com.antigravity.triggeredactions.ui.dialogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredactions.engine.ActionExecutor
import com.antigravity.triggeredactions.engine.ContextTemplateEngine
import com.antigravity.triggeredactions.model.DiscordMessageFormat
import com.antigravity.triggeredactions.model.DndTargetMode
import com.antigravity.triggeredactions.model.RingerModeFilter
import com.antigravity.triggeredactions.model.SetAction
import com.antigravity.triggeredactions.model.ShareXProfile
import com.antigravity.triggeredactions.model.ShareXUploadMode
import com.antigravity.triggeredactions.model.SmsRecipientMode
import com.antigravity.triggeredactions.model.SoundProfile
import com.antigravity.triggeredactions.model.SystemActivityPreset
import com.antigravity.triggeredactions.model.TokenListWriteOperation
import com.antigravity.triggeredactions.model.VolumeChannel
import com.antigravity.triggeredactions.model.WebhookProfile

/**
 * Modal selector listing all 12 supported sequential Action types.
 * Newly created text-bearing actions start with empty templates so focus-clearing example placeholders are visible immediately.
 */
@Composable
fun AddActionTypeDialog(
	listWebhookProfiles: List<WebhookProfile>,
	listShareXProfiles: List<ShareXProfile>,
	listSoundProfiles: List<SoundProfile> = emptyList(),
	onDismiss: () -> Unit,
	onActionAdded: (SetAction) -> Unit
) {
	val stringDefaultWebhook = listWebhookProfiles.firstOrNull()?.stringId.orEmpty()
	val stringDefaultShareX = listShareXProfiles.firstOrNull()?.stringId.orEmpty()
	val stringDefaultSound = listSoundProfiles.firstOrNull()?.stringId.orEmpty()

	val listOptions: List<Pair<String, () -> SetAction>> = listOf(
		"Make a Sound / Vibrate" to { SetAction.PlaySoundAction(stringSoundProfileId = stringDefaultSound) },
		"Send Notification" to {
			SetAction.SendNotificationAction(
				stringTitleTemplate = "",
				stringMessageTemplate = ""
			)
		},
		"Set Do Not Disturb (DnD)" to { SetAction.SetDndAction() },
		"Change Screen Brightness" to { SetAction.SetBrightnessAction() },
		"Set Channel Volume / Ringer Mode" to { SetAction.SetVolumeAction() },
		"End / Reject Active Phone Call" to { SetAction.EndCallAction() },
		"Send SMS Message" to { SetAction.SendSmsAction() },
		"Send Webhook (Discord / HTTP)" to {
			SetAction.SendWebhookAction(
				stringProfileId = stringDefaultWebhook,
				stringBodyOrMessageTemplate = ""
			)
		},
		"ShareX Compatible Upload (Auto / Text / File)" to {
			SetAction.ShareXUploadAction(
				stringShareXProfileId = stringDefaultShareX,
				uploadMode = ShareXUploadMode.AUTO_DETECT,
				stringTextContentTemplate = "",
				stringTextFileNameTemplate = "",
				stringFilePathOrDirectory = ""
			)
		},
		"Start App" to { SetAction.StartAppAction() },
		"Open URL / File in Default App" to { SetAction.OpenUrlOrFileAction() },
		"Start App Shortcut" to { SetAction.StartAppShortcutAction() },
		"Start App Activity / OS App Settings" to { SetAction.StartAppActivityAction() },
		"Wait / Delay (or Wait Until Call Ends)" to { SetAction.WaitDelayAction() },
		"Set Writable Token Value" to { SetAction.SetTokenAction() }
	)

	AlertDialog(
		onDismissRequest = onDismiss,
		title = { Text("Add Sequential Action", fontWeight = FontWeight.Bold) },
		text = {
			LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
				items(listOptions, key = { it.first }) { (stringLabel, funcFactory) ->
					Text(
						text = stringLabel,
						style = MaterialTheme.typography.bodyLarge,
						modifier = Modifier
							.fillMaxWidth()
							.clickable { onActionAdded(funcFactory()) }
							.padding(vertical = 12.dp, horizontal = 4.dp)
					)
					HorizontalDivider()
				}
			}
		},
		confirmButton = {},
		dismissButton = {
			TextButton(onClick = onDismiss) { Text("Cancel") }
		}
	)
}

/**
 * Renders inline parameters, focus-clearing example placeholders, step ordering arrows,
 * token reference info popup, and placeholder variable chips for a single [SetAction].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActionStepEditorCard(
	intStepNumber: Int,
	intTotalSteps: Int,
	objAction: SetAction,
	listWebhookProfiles: List<WebhookProfile>,
	listShareXProfiles: List<ShareXProfile>,
	listSoundProfiles: List<SoundProfile> = emptyList(),
	onMoveUp: () -> Unit,
	onMoveDown: () -> Unit,
	onUpdate: (SetAction) -> Unit,
	onDelete: () -> Unit
) {
	val objContext = LocalContext.current
	val listAllUserTokens by ActionsRepository.getInstance(objContext).flowUserTokens.collectAsStateWithLifecycle()
	var boolShowAppPicker by remember { mutableStateOf(false) }
	var boolShowActivityPicker by remember { mutableStateOf(false) }
	var boolShowShortcutPicker by remember { mutableStateOf(false) }
	var boolShowTokenGuide by remember { mutableStateOf(false) }
	var funcTokenInsertCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }

	Card(
		modifier = Modifier.fillMaxWidth(),
		colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
	) {
		Column(
			modifier = Modifier.fillMaxWidth().padding(12.dp),
			verticalArrangement = Arrangement.spacedBy(8.dp)
		) {
			Row(
				modifier = Modifier.fillMaxWidth(),
				horizontalArrangement = Arrangement.SpaceBetween,
				verticalAlignment = Alignment.CenterVertically
			) {
				Text(
					text = "$intStepNumber. ${ContextTemplateEngine.getActionSummary(objAction, listSoundProfiles)}",
					style = MaterialTheme.typography.titleSmall,
					fontWeight = FontWeight.Bold,
					modifier = Modifier.weight(1f)
				)
				IconButton(onClick = onMoveUp, enabled = intStepNumber > 1) {
					Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up")
				}
				IconButton(onClick = onMoveDown, enabled = intStepNumber < intTotalSteps) {
					Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down")
				}
				IconButton(onClick = onDelete) {
					Icon(Icons.Default.Delete, contentDescription = "Delete Step", tint = MaterialTheme.colorScheme.error)
				}
			}

			when (objAction) {
				is SetAction.PlaySoundAction -> {
					Text("Sound Profile:", style = MaterialTheme.typography.labelMedium)
					if (listSoundProfiles.isEmpty()) {
						Text(
							"Add reusable Sound Profiles in Settings -> Sound Profiles so your rules stay portable across devices.",
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.error
						)
					} else {
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							listSoundProfiles.forEach { objSound ->
								FilterChip(
									selected = objAction.stringSoundProfileId == objSound.stringId,
									onClick = {
										onUpdate(
											objAction.copy(
												stringSoundProfileId = objSound.stringId,
												audioStream = objSound.audioStream
											)
										)
									},
									label = { Text(objSound.stringName) }
								)
							}
						}
						val objSelectedSound = listSoundProfiles.find { it.stringId == objAction.stringSoundProfileId }
						if (objSelectedSound != null && !ActionExecutor.isSoundProfileValidOnDevice(objContext, objSelectedSound)) {
							Text(
								"Warning: '${objSelectedSound.stringName}' is unavailable on this device. Open Settings -> Sound Profiles to re-select it.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.error
							)
						}
					}
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween
					) {
						Text("Vibrate")
						Switch(
							checked = objAction.boolVibrate,
							onCheckedChange = { onUpdate(objAction.copy(boolVibrate = it)) }
						)
					}
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text("Respect Do Not Disturb / Silent Mode")
							Text(
								"Skips audible playback while Do Not Disturb, Silent, or Vibrate-only mode is active.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Switch(
							checked = objAction.boolRespectDndAndSilent,
							onCheckedChange = { onUpdate(objAction.copy(boolRespectDndAndSilent = it)) }
						)
					}
				}

				is SetAction.SendNotificationAction -> {
					PlaceholderHintTextField(
						stringValue = objAction.stringTitleTemplate,
						onValueChange = { onUpdate(objAction.copy(stringTitleTemplate = it)) },
						stringLabel = "Notification Title",
						stringExampleHint = "e.g. {set_name}: {trigger_type}",
						boolSingleLine = true
					)
					PlaceholderHintTextField(
						stringValue = objAction.stringMessageTemplate,
						onValueChange = { onUpdate(objAction.copy(stringMessageTemplate = it)) },
						stringLabel = "Notification Message",
						stringExampleHint = "e.g. {trigger} ({trigger_option}) • Battery {device_battery}",
						intMinLines = 2
					)
					val funcInsert: (String) -> Unit = { token ->
						onUpdate(objAction.copy(stringMessageTemplate = objAction.stringMessageTemplate + token))
					}
					VariableTokenInsertRow(
						onInsertToken = funcInsert,
						onOpenTokenGuide = {
							funcTokenInsertCallback = funcInsert
							boolShowTokenGuide = true
						}
					)
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
						Text("High Priority Heads-Up")
						Switch(
							checked = objAction.boolHighPriority,
							onCheckedChange = { onUpdate(objAction.copy(boolHighPriority = it)) }
						)
					}
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
						Text("Include 'Copy {trigger_match}' Button")
						Switch(
							checked = objAction.boolAddCopyMatchButton,
							onCheckedChange = { onUpdate(objAction.copy(boolAddCopyMatchButton = it)) }
						)
					}
					PlaceholderHintTextField(
						stringValue = objAction.stringNotificationIdKey,
						onValueChange = { onUpdate(objAction.copy(stringNotificationIdKey = it)) },
						stringLabel = "Notification ID (Optional — Overwrite)",
						stringExampleHint = "e.g. device_mode (blank = stack new each time)",
						boolSingleLine = true
					)
					Text(
						text = "Use the same Notification ID across one or more sets (supports {tokens}) to replace/overwrite existing notifications instead of stacking.",
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				}

				is SetAction.SetDndAction -> {
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						DndTargetMode.entries.forEach { dnd ->
							FilterChip(
								selected = objAction.targetMode == dnd,
								onClick = { onUpdate(objAction.copy(targetMode = dnd)) },
								label = { Text(dnd.name) }
							)
						}
					}
					if (objAction.targetMode == DndTargetMode.OFF_ALLOW_ALL) {
						Row(
							modifier = Modifier.fillMaxWidth(),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.SpaceBetween
						) {
							Column(modifier = Modifier.weight(1f)) {
								Text("Also Set Ringer Mode to Loud (Normal)", fontWeight = FontWeight.SemiBold)
								Text(
									"Ensures the phone switches out of Vibrate/Silent into audible Loud mode when disabling DnD.",
									style = MaterialTheme.typography.bodySmall,
									color = MaterialTheme.colorScheme.onSurfaceVariant
								)
							}
							Switch(
								checked = objAction.boolSetRingerLoudWhenOff,
								onCheckedChange = { onUpdate(objAction.copy(boolSetRingerLoudWhenOff = it)) }
							)
						}
					}
				}

				is SetAction.SetBrightnessAction -> {
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween
					) {
						Text("Adaptive / Auto Brightness", fontWeight = FontWeight.SemiBold)
						Switch(
							checked = objAction.boolAutoBrightness,
							onCheckedChange = { onUpdate(objAction.copy(boolAutoBrightness = it)) }
						)
					}
					if (!objAction.boolAutoBrightness) {
						BatteryPercentWithTokenEditor(
							stringLabel = "Screen Brightness (%)",
							intPercent = objAction.intBrightnessPercent,
							stringTokenRef = objAction.stringBrightnessPercentToken,
							listAllTokens = listAllUserTokens,
							intMinValue = 0,
							intMaxValue = 100,
							onPercentChanged = { intPct ->
								onUpdate(objAction.copy(intBrightnessPercent = intPct, stringBrightnessPercentToken = ""))
							},
							onTokenChanged = { stringTok ->
								onUpdate(objAction.copy(stringBrightnessPercentToken = stringTok))
							}
						)
						if (objAction.stringBrightnessPercentToken.isBlank()) {
							Slider(
								value = objAction.intBrightnessPercent.toFloat(),
								onValueChange = { floatVal ->
									onUpdate(objAction.copy(intBrightnessPercent = floatVal.toInt().coerceIn(0, 100)))
								},
								valueRange = 0f..100f,
								modifier = Modifier.fillMaxWidth()
							)
							FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
								listOf(10, 25, 50, 75, 100).forEach { intPreset ->
									FilterChip(
										selected = objAction.intBrightnessPercent == intPreset,
										onClick = { onUpdate(objAction.copy(intBrightnessPercent = intPreset)) },
										label = { Text("$intPreset%") }
									)
								}
							}
						}
					}
				}

				is SetAction.SetVolumeAction -> {
					Text("Ringer Mode Override (Optional):", style = MaterialTheme.typography.labelMedium)
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						RingerModeFilter.entries.forEach { enumMode ->
							FilterChip(
								selected = objAction.ringerModeTarget == enumMode,
								onClick = { onUpdate(objAction.copy(ringerModeTarget = enumMode)) },
								label = { Text(if (enumMode == RingerModeFilter.ANY) "Unchanged" else enumMode.stringLabel, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween
					) {
						Text("Set Specific Channel Volume", fontWeight = FontWeight.SemiBold)
						Switch(
							checked = objAction.boolChangeChannelVolume,
							onCheckedChange = { onUpdate(objAction.copy(boolChangeChannelVolume = it)) }
						)
					}
					if (objAction.boolChangeChannelVolume) {
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							VolumeChannel.entries.forEach { enumCh ->
								FilterChip(
									selected = objAction.channel == enumCh,
									onClick = { onUpdate(objAction.copy(channel = enumCh)) },
									label = { Text(enumCh.stringLabel, style = MaterialTheme.typography.labelSmall) }
								)
							}
						}
						BatteryPercentWithTokenEditor(
							stringLabel = "${objAction.channel.stringLabel} Volume (%)",
							intPercent = objAction.intVolumePercent,
							stringTokenRef = objAction.stringVolumePercentToken,
							listAllTokens = listAllUserTokens,
							intMinValue = 0,
							intMaxValue = 100,
							onPercentChanged = { intPct ->
								onUpdate(objAction.copy(intVolumePercent = intPct, stringVolumePercentToken = ""))
							},
							onTokenChanged = { stringTok ->
								onUpdate(objAction.copy(stringVolumePercentToken = stringTok))
							}
						)
						if (objAction.stringVolumePercentToken.isBlank()) {
							Slider(
								value = objAction.intVolumePercent.toFloat(),
								onValueChange = { floatVal ->
									onUpdate(objAction.copy(intVolumePercent = floatVal.toInt().coerceIn(0, 100)))
								},
								valueRange = 0f..100f,
								modifier = Modifier.fillMaxWidth()
							)
						}
					}
				}

				is SetAction.EndCallAction -> {
					Text(
						"Ends/declines the active or ringing phone call via TelecomManager (ideal before opening a temporary DnD callback window).",
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				}

				is SetAction.SendSmsAction -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objAction.recipientMode == SmsRecipientMode.TRIGGER_CALLER_OR_SENDER,
							onClick = { onUpdate(objAction.copy(recipientMode = SmsRecipientMode.TRIGGER_CALLER_OR_SENDER)) },
							label = { Text("Trigger Caller / Sender") }
						)
						FilterChip(
							selected = objAction.recipientMode == SmsRecipientMode.CUSTOM_NUMBER,
							onClick = { onUpdate(objAction.copy(recipientMode = SmsRecipientMode.CUSTOM_NUMBER)) },
							label = { Text("Custom Number") }
						)
					}
					if (objAction.recipientMode == SmsRecipientMode.CUSTOM_NUMBER) {
						PlaceholderHintTextField(
							stringValue = objAction.stringCustomPhoneNumber,
							onValueChange = { onUpdate(objAction.copy(stringCustomPhoneNumber = it)) },
							stringLabel = "Recipient Phone Number",
							stringExampleHint = "e.g. +447700900123 or {trigger_source}",
							boolSingleLine = true
						)
					}
					PlaceholderHintTextField(
						stringValue = objAction.stringMessageTemplate,
						onValueChange = { onUpdate(objAction.copy(stringMessageTemplate = it)) },
						stringLabel = "SMS Message Body",
						stringExampleHint = "e.g. My phone is in DnD. Call again within 20s and it will ring.",
						intMinLines = 2
					)
					val funcInsert: (String) -> Unit = { token ->
						onUpdate(objAction.copy(stringMessageTemplate = objAction.stringMessageTemplate + token))
					}
					VariableTokenInsertRow(
						onInsertToken = funcInsert,
						onOpenTokenGuide = {
							funcTokenInsertCallback = funcInsert
							boolShowTokenGuide = true
						}
					)
				}

				is SetAction.SendWebhookAction -> {
					if (listWebhookProfiles.isNotEmpty()) {
						Text("Saved Webhook Profile:", style = MaterialTheme.typography.labelMedium)
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							FilterChip(
								selected = objAction.stringProfileId.isBlank(),
								onClick = { onUpdate(objAction.copy(stringProfileId = "")) },
								label = { Text("Custom URL") }
							)
							listWebhookProfiles.forEach { prof ->
								FilterChip(
									selected = objAction.stringProfileId == prof.stringId,
									onClick = {
										onUpdate(
											objAction.copy(
												stringProfileId = prof.stringId,
												boolIsDiscordFormat = prof.boolIsDiscord
											)
										)
									},
									label = { Text(prof.stringName) }
								)
							}
						}
					}
					if (objAction.stringProfileId.isBlank()) {
						PlaceholderHintTextField(
							stringValue = objAction.stringCustomUrl,
							onValueChange = { onUpdate(objAction.copy(stringCustomUrl = it)) },
							stringLabel = "Webhook URL",
							stringExampleHint = "e.g. https://discord.com/api/webhooks/123456/token",
							boolSingleLine = true
						)
						Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
							Text("Format as Discord Webhook")
							Switch(
								checked = objAction.boolIsDiscordFormat,
								onCheckedChange = { onUpdate(objAction.copy(boolIsDiscordFormat = it)) }
							)
						}
					}
					if (objAction.boolIsDiscordFormat) {
						Text("Discord Output Format:", style = MaterialTheme.typography.labelMedium)
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							DiscordMessageFormat.entries.forEach { enumFormat ->
								FilterChip(
									selected = objAction.discordFormat == enumFormat,
									onClick = { onUpdate(objAction.copy(discordFormat = enumFormat)) },
									label = { Text(enumFormat.stringLabel, style = MaterialTheme.typography.labelSmall) }
								)
							}
						}
						if (objAction.discordFormat != DiscordMessageFormat.EMBED) {
							Text(
								text = "Sends as regular Discord message text so <@user> / <@&role> pings trigger notifications.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						PlaceholderHintTextField(
							stringValue = objAction.stringDiscordEmbedTitle,
							onValueChange = { onUpdate(objAction.copy(stringDiscordEmbedTitle = it)) },
							stringLabel = "Discord Title (Optional)",
							stringExampleHint = "e.g. {set_name} — {trigger_option}",
							boolSingleLine = true
						)
						PlaceholderHintTextField(
							stringValue = objAction.stringDiscordFooter,
							onValueChange = { onUpdate(objAction.copy(stringDiscordFooter = it)) },
							stringLabel = "Discord Footer (Optional)",
							stringExampleHint = if (objAction.discordFormat == DiscordMessageFormat.EMBED) {
								"Blank = YYYY-MM-DD HH:MM:SS (supports {tokens})"
							} else {
								"Added in italics below message (supports {tokens})"
							},
							boolSingleLine = true
						)
						if (objAction.discordFormat == DiscordMessageFormat.EMBED) {
							PlaceholderHintTextField(
								stringValue = objAction.stringDiscordThumbnailUrl,
								onValueChange = { onUpdate(objAction.copy(stringDiscordThumbnailUrl = it)) },
								stringLabel = "Embed Thumbnail URL (Top-Right, Optional)",
								stringExampleHint = "e.g. https://example.com/icon.png or {action_upload_url}",
								boolSingleLine = true
							)
						}
					}
					PlaceholderHintTextField(
						stringValue = objAction.stringBodyOrMessageTemplate,
						onValueChange = { onUpdate(objAction.copy(stringBodyOrMessageTemplate = it)) },
						stringLabel = if (objAction.boolIsDiscordFormat) "Discord Message Content" else "HTTP Request Body",
						stringExampleHint = if (objAction.boolIsDiscordFormat) {
							"e.g. Code: **`{trigger_match}`**\nSource: {trigger_title} — {trigger_text}"
						} else {
							"e.g. {\"set\": \"{set_name}\", \"event\": \"{trigger}\", \"battery\": \"{device_battery}\"}"
						},
						intMinLines = 2
					)
					val funcInsert: (String) -> Unit = { token ->
						onUpdate(objAction.copy(stringBodyOrMessageTemplate = objAction.stringBodyOrMessageTemplate + token))
					}
					VariableTokenInsertRow(
						onInsertToken = funcInsert,
						onOpenTokenGuide = {
							funcTokenInsertCallback = funcInsert
							boolShowTokenGuide = true
						}
					)
				}

				is SetAction.ShareXUploadAction -> {
					Text("ShareX (.sxcu) Uploader Profile:", style = MaterialTheme.typography.labelMedium)
					if (listShareXProfiles.isEmpty()) {
						Text(
							"Add or import a .sxcu uploader profile in the Settings tab first.",
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.error
						)
					} else {
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							listShareXProfiles.forEach { prof ->
								FilterChip(
									selected = objAction.stringShareXProfileId == prof.stringId,
									onClick = { onUpdate(objAction.copy(stringShareXProfileId = prof.stringId)) },
									label = { Text(prof.stringName) }
								)
							}
						}
					}
					val enumCurrentMode = objAction.resolveEffectiveUploadMode()
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						ShareXUploadMode.entries.forEach { enumMode ->
							FilterChip(
								selected = enumCurrentMode == enumMode,
								onClick = {
									onUpdate(
										objAction.copy(
											uploadMode = enumMode,
											boolUploadFile = enumMode == ShareXUploadMode.FILE
										)
									)
								},
								label = { Text(enumMode.stringLabel, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					if (enumCurrentMode == ShareXUploadMode.AUTO_DETECT) {
						Text(
							text = "Automatically uploads as a File if {trigger_source} (or the optional File Path below) points to a real file (image, video, audio, archive, PDF); otherwise uploads as Text using {trigger_text}.",
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.onSurfaceVariant
						)
					}
					if (enumCurrentMode == ShareXUploadMode.TEXT || enumCurrentMode == ShareXUploadMode.AUTO_DETECT) {
						PlaceholderHintTextField(
							stringValue = objAction.stringTextFileNameTemplate,
							onValueChange = { onUpdate(objAction.copy(stringTextFileNameTemplate = it)) },
							stringLabel = if (enumCurrentMode == ShareXUploadMode.AUTO_DETECT) "Text Fallback Filename (Optional)" else "Filename",
							stringExampleHint = "e.g. snippet_{datetime}.txt",
							boolSingleLine = true
						)
						PlaceholderHintTextField(
							stringValue = objAction.stringTextContentTemplate,
							onValueChange = { onUpdate(objAction.copy(stringTextContentTemplate = it)) },
							stringLabel = if (enumCurrentMode == ShareXUploadMode.AUTO_DETECT) "Text Content Fallback (Blank = {trigger_text})" else "Text Content to Upload",
							stringExampleHint = "e.g. {trigger_text}",
							intMinLines = 2
						)
						val funcInsert: (String) -> Unit = { token ->
							onUpdate(objAction.copy(stringTextContentTemplate = objAction.stringTextContentTemplate + token))
						}
						VariableTokenInsertRow(
							onInsertToken = funcInsert,
							onOpenTokenGuide = {
								funcTokenInsertCallback = funcInsert
								boolShowTokenGuide = true
							}
						)
					}
					if (enumCurrentMode == ShareXUploadMode.FILE || enumCurrentMode == ShareXUploadMode.AUTO_DETECT) {
						PlaceholderHintTextField(
							stringValue = objAction.stringFilePathOrDirectory,
							onValueChange = { onUpdate(objAction.copy(stringFilePathOrDirectory = it)) },
							stringLabel = if (enumCurrentMode == ShareXUploadMode.AUTO_DETECT) "File Path Override (Blank = {trigger_source})" else "File Path or Folder Path",
							stringExampleHint = "e.g. {trigger_source} or /storage/emulated/0/Pictures/Screenshots",
							boolSingleLine = true
						)
						Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
							Text("Pick Latest File in Folder")
							Switch(
								checked = objAction.boolPickLatestFileInDir,
								onCheckedChange = { onUpdate(objAction.copy(boolPickLatestFileInDir = it)) }
							)
						}
					}
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
						Text("Copy Returned URL to Clipboard")
						Switch(
							checked = objAction.boolCopyUrlToClipboard,
							onCheckedChange = { onUpdate(objAction.copy(boolCopyUrlToClipboard = it)) }
						)
					}
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
						Text("Show Upload Status Notification")
						Switch(
							checked = objAction.boolNotifyOnComplete,
							onCheckedChange = { onUpdate(objAction.copy(boolNotifyOnComplete = it)) }
						)
					}
				}

				is SetAction.StartAppAction -> {
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						PlaceholderHintTextField(
							stringValue = objAction.stringPackageName,
							onValueChange = { onUpdate(objAction.copy(stringPackageName = it)) },
							stringLabel = "Package Name",
							stringExampleHint = "e.g. com.android.deskclock",
							boolSingleLine = true,
							modifier = Modifier.weight(1f)
						)
						OutlinedButton(onClick = { boolShowAppPicker = true }) { Text("Pick App") }
					}
					if (boolShowAppPicker) {
						InstalledAppPickerDialog(
							boolLaunchableOnly = true,
							onDismiss = { boolShowAppPicker = false },
							onAppSelected = {
								onUpdate(objAction.copy(stringPackageName = it.stringPackageName))
								boolShowAppPicker = false
							}
						)
					}
				}

				is SetAction.StartAppShortcutAction -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						OutlinedButton(onClick = { boolShowAppPicker = true }) { Text("1. Filter App") }
						OutlinedButton(onClick = { boolShowShortcutPicker = true }) { Text("2. Pick Shortcut") }
					}
					PlaceholderHintTextField(
						stringValue = objAction.stringShortcutLabel,
						onValueChange = { onUpdate(objAction.copy(stringShortcutLabel = it)) },
						stringLabel = "Shortcut Label",
						stringExampleHint = "e.g. New Alarm",
						boolSingleLine = true
					)
					PlaceholderHintTextField(
						stringValue = objAction.stringIntentUri,
						onValueChange = { onUpdate(objAction.copy(stringIntentUri = it)) },
						stringLabel = "Shortcut Intent URI",
						stringExampleHint = "e.g. intent:#Intent;component=com.example/.MainActivity;end",
						boolSingleLine = true
					)
					if (boolShowAppPicker) {
						InstalledAppPickerDialog(
							onDismiss = { boolShowAppPicker = false },
							onAppSelected = {
								onUpdate(objAction.copy(stringPackageName = it.stringPackageName))
								boolShowAppPicker = false
								boolShowShortcutPicker = true
							}
						)
					}
					if (boolShowShortcutPicker) {
						AppShortcutPickerDialog(
							stringPackageName = objAction.stringPackageName,
							onDismiss = { boolShowShortcutPicker = false },
							onShortcutSelected = { sc ->
								onUpdate(
									objAction.copy(
										stringPackageName = sc.stringPackageName,
										stringShortcutLabel = sc.stringLabel,
										stringIntentUri = sc.stringIntentUri
									)
								)
								boolShowShortcutPicker = false
							}
						)
					}
				}

				is SetAction.StartAppActivityAction -> {
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						SystemActivityPreset.entries.forEach { preset ->
							FilterChip(
								selected = objAction.systemPreset == preset,
								onClick = { onUpdate(objAction.copy(systemPreset = preset)) },
								label = { Text(preset.name, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}

					if (objAction.systemPreset == SystemActivityPreset.APP_DETAILS_SETTINGS ||
						objAction.systemPreset == SystemActivityPreset.NONE_CUSTOM_COMPONENT ||
						objAction.systemPreset == SystemActivityPreset.CUSTOM_URI_DEEPLINK
					) {
						Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
							PlaceholderHintTextField(
								stringValue = objAction.stringTargetPackage,
								onValueChange = { onUpdate(objAction.copy(stringTargetPackage = it)) },
								stringLabel = "Target Package (or {device_app})",
								stringExampleHint = "e.g. {device_app} or com.android.chrome",
								boolSingleLine = true,
								modifier = Modifier.weight(1f)
							)
							OutlinedButton(onClick = { boolShowAppPicker = true }) { Text("Pick App") }
						}
					}

					if (objAction.systemPreset == SystemActivityPreset.NONE_CUSTOM_COMPONENT) {
						Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
							PlaceholderHintTextField(
								stringValue = objAction.stringActivityClassName,
								onValueChange = { onUpdate(objAction.copy(stringActivityClassName = it)) },
								stringLabel = "Activity Class Name",
								stringExampleHint = "e.g. com.example.app.SettingsActivity",
								boolSingleLine = true,
								modifier = Modifier.weight(1f)
							)
							if (objAction.stringTargetPackage.isNotBlank()) {
								OutlinedButton(onClick = { boolShowActivityPicker = true }) { Text("Browse") }
							}
						}
					}

					if (objAction.systemPreset == SystemActivityPreset.CUSTOM_URI_DEEPLINK) {
						PlaceholderHintTextField(
							stringValue = objAction.stringCustomDataUri,
							onValueChange = { onUpdate(objAction.copy(stringCustomDataUri = it)) },
							stringLabel = "Deep Link / Data URI",
							stringExampleHint = "e.g. https://example.com/?code={trigger_match}",
							boolSingleLine = true
						)
						OutlinedButton(
							onClick = {
								funcTokenInsertCallback = { token ->
									onUpdate(objAction.copy(stringCustomDataUri = objAction.stringCustomDataUri + token))
								}
								boolShowTokenGuide = true
							}
						) {
							Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
							Spacer(modifier = Modifier.width(6.dp))
							Text("Token Guide & Examples")
						}
					}

					if (boolShowAppPicker) {
						InstalledAppPickerDialog(
							onDismiss = { boolShowAppPicker = false },
							onAppSelected = {
								onUpdate(objAction.copy(stringTargetPackage = it.stringPackageName))
								boolShowAppPicker = false
							}
						)
					}
					if (boolShowActivityPicker) {
						ExportedActivityPickerDialog(
							stringPackageName = objAction.stringTargetPackage,
							onDismiss = { boolShowActivityPicker = false },
							onActivitySelected = { act ->
								onUpdate(objAction.copy(stringActivityClassName = act.stringClassName))
								boolShowActivityPicker = false
							}
						)
					}
				}

				is SetAction.WaitDelayAction -> {
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text("Wait Until Phone Call Ends First", fontWeight = FontWeight.SemiBold)
							Text(
								"Pauses until active/ringing call returns to IDLE before starting the delay countdown.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Switch(
							checked = objAction.boolWaitUntilCallEndsFirst,
							onCheckedChange = { onUpdate(objAction.copy(boolWaitUntilCallEndsFirst = it)) }
						)
					}
					BatteryPercentWithTokenEditor(
						stringLabel = "Delay Seconds",
						intPercent = objAction.intDelaySeconds,
						stringTokenRef = objAction.stringDelaySecondsToken,
						listAllTokens = listAllUserTokens,
						intMinValue = 0,
						intMaxValue = 86400,
						stringUnitSuffix = "s",
						onPercentChanged = { intSecs ->
							onUpdate(objAction.copy(intDelaySeconds = intSecs, stringDelaySecondsToken = ""))
						},
						onTokenChanged = { stringTok ->
							onUpdate(objAction.copy(stringDelaySecondsToken = stringTok))
						}
					)
				}

				is SetAction.SetTokenAction -> {
					val listWritableTokens = listAllUserTokens.filter { it.boolIsWritable && it.supportsActionWrite() }
					val objSelectedToken = listWritableTokens.find {
						it.stringKey.equals(
							com.antigravity.triggeredcore.model.TokenKeyHelper.normalizeTokenKey(objAction.stringTokenKey),
							ignoreCase = true
						)
					}
					Text("Target Writable Token:", style = MaterialTheme.typography.labelMedium)
					if (listWritableTokens.isEmpty()) {
						Text(
							text = "No writable tokens found. Open the Tokens tab, edit a token, and enable 'Writable by Actions' to allow Action Sets to update it.",
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.error
						)
					} else {
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
							listWritableTokens.forEach { objTok ->
								val boolSel = objSelectedToken?.stringKey == objTok.stringKey
								FilterChip(
									selected = boolSel,
									onClick = { onUpdate(objAction.copy(stringTokenKey = objTok.stringKey)) },
									label = { Text("${objTok.stringDisplayName} ({${objTok.stringKey}})") }
								)
							}
						}
					}
					if (objSelectedToken?.enumType == com.antigravity.triggeredcore.model.TokenType.LIST) {
						Text("List Update Mode:", style = MaterialTheme.typography.labelMedium)
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							TokenListWriteOperation.entries.forEach { enumOp ->
								FilterChip(
									selected = objAction.listWriteOperation == enumOp,
									onClick = { onUpdate(objAction.copy(listWriteOperation = enumOp)) },
									label = { Text(enumOp.stringLabel, style = MaterialTheme.typography.labelSmall) }
								)
							}
						}
					}
					PlaceholderHintTextField(
						stringValue = objAction.stringValueTemplate,
						onValueChange = { onUpdate(objAction.copy(stringValueTemplate = it)) },
						stringLabel = when (objSelectedToken?.enumType) {
							com.antigravity.triggeredcore.model.TokenType.NUMBER -> "New Numeric Value (supports {tokens})"
							com.antigravity.triggeredcore.model.TokenType.TIME -> "New Time HH:mm (supports {tokens})"
							com.antigravity.triggeredcore.model.TokenType.DATE -> "New Date yyyy-MM-dd (supports {tokens})"
							com.antigravity.triggeredcore.model.TokenType.DATETIME -> "New Date & Time (supports {tokens})"
							com.antigravity.triggeredcore.model.TokenType.LIST -> "Item(s), comma-separated (supports {tokens})"
							else -> "New Value (supports {tokens})"
						},
						stringExampleHint = when (objSelectedToken?.enumType) {
							com.antigravity.triggeredcore.model.TokenType.NUMBER -> "e.g. 80 or {device_battery}"
							com.antigravity.triggeredcore.model.TokenType.TIME -> "e.g. 08:30 or {time}"
							com.antigravity.triggeredcore.model.TokenType.DATE -> "e.g. {date}"
							com.antigravity.triggeredcore.model.TokenType.LIST -> "e.g. {trigger_source:name}"
							else -> "e.g. {trigger_source:name} at {time}"
						},
						boolSingleLine = false,
						intMinLines = 2
					)
					val funcInsert: (String) -> Unit = { token ->
						onUpdate(objAction.copy(stringValueTemplate = objAction.stringValueTemplate + token))
					}
					VariableTokenInsertRow(
						onInsertToken = funcInsert,
						onOpenTokenGuide = {
							funcTokenInsertCallback = funcInsert
							boolShowTokenGuide = true
						}
					)
				}

				is SetAction.OpenUrlOrFileAction -> {
					PlaceholderHintTextField(
						stringValue = objAction.stringTargetTemplate,
						onValueChange = { onUpdate(objAction.copy(stringTargetTemplate = it)) },
						stringLabel = "URL, URI, or Local File Path",
						stringExampleHint = "e.g. https://acf.me.uk, {action_upload_url}, or {trigger_source}",
						boolSingleLine = true
					)
					val funcInsert: (String) -> Unit = { token ->
						onUpdate(objAction.copy(stringTargetTemplate = objAction.stringTargetTemplate + token))
					}
					VariableTokenInsertRow(
						onInsertToken = funcInsert,
						onOpenTokenGuide = {
							funcTokenInsertCallback = funcInsert
							boolShowTokenGuide = true
						}
					)
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text("Always Show App Chooser")
							Text(
								"When off, opens directly in the default browser or file handler app.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Switch(
							checked = objAction.boolShowChooser,
							onCheckedChange = { onUpdate(objAction.copy(boolShowChooser = it)) }
						)
					}
				}
			}
		}
	}

	if (boolShowTokenGuide) {
		TokenReferenceDialog(
			onDismiss = { boolShowTokenGuide = false },
			onInsertToken = funcTokenInsertCallback
		)
	}
}

/**
 * Reusable [OutlinedTextField] showing an action-specific example placeholder when empty and unfocused;
 * tapping the field immediately clears the placeholder so the user has a clean input surface.
 */
@Composable
private fun PlaceholderHintTextField(
	stringValue: String,
	onValueChange: (String) -> Unit,
	stringLabel: String,
	stringExampleHint: String,
	modifier: Modifier = Modifier.fillMaxWidth(),
	boolSingleLine: Boolean = false,
	intMinLines: Int = 1,
	keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
	var boolIsFocused by remember { mutableStateOf(false) }

	OutlinedTextField(
		value = stringValue,
		onValueChange = onValueChange,
		label = { Text(stringLabel) },
		placeholder = {
			if (!boolIsFocused) {
				Text(
					text = stringExampleHint,
					color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
				)
			}
		},
		singleLine = boolSingleLine,
		minLines = intMinLines,
		keyboardOptions = keyboardOptions,
		modifier = modifier.onFocusChanged { objFocus ->
			boolIsFocused = objFocus.isFocused
		}
	)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VariableTokenInsertRow(
	onInsertToken: (String) -> Unit,
	onOpenTokenGuide: () -> Unit
) {
	val listTokens = listOf(
		"{set_name}",
		"{set_description}",
		"{trigger}",
		"{trigger_type}",
		"{trigger_option}",
		"{trigger_filter}",
		"{trigger_title}",
		"{trigger_text}",
		"{trigger_source}",
		"{trigger_source:name}",
		"{trigger_match}",
		"{device_battery}",
		"{device_charging}",
		"{device_wifi}",
		"{device_bt}",
		"{device_location}",
		"{device_app}",
		"{device_dnd}",
		"{action_upload_url}",
		"{datetime}"
	)
	Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			horizontalArrangement = Arrangement.SpaceBetween,
			verticalAlignment = Alignment.CenterVertically
		) {
			Text(
				text = "Insert Token:",
				style = MaterialTheme.typography.labelMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant
			)
			TextButton(onClick = onOpenTokenGuide) {
				Icon(Icons.Default.Info, contentDescription = "Token Guide", modifier = Modifier.size(16.dp))
				Spacer(modifier = Modifier.width(4.dp))
				Text("Token Guide & Examples", style = MaterialTheme.typography.labelMedium)
			}
		}
		FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
			listTokens.forEach { stringToken ->
				SuggestionChip(
					onClick = { onInsertToken(stringToken) },
					label = { Text(stringToken, style = MaterialTheme.typography.labelSmall) }
				)
			}
		}
	}
}
