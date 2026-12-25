package com.antigravity.triggeredactions.ui.dialogs

import android.app.TimePickerDialog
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.antigravity.triggeredactions.engine.ContextTemplateEngine
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredactions.model.AppRunningCheckMode
import com.antigravity.triggeredcore.model.CoreListItemKind
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.TokenType
import com.antigravity.triggeredcore.model.UserToken
import com.antigravity.triggeredactions.model.BatteryThresholdOperator
import com.antigravity.triggeredactions.model.CallEventDirection
import com.antigravity.triggeredactions.model.ChargingSourceFilter
import com.antigravity.triggeredactions.model.ContactFilterMode
import com.antigravity.triggeredactions.model.DndConditionMode
import com.antigravity.triggeredactions.model.GeofenceArea
import com.antigravity.triggeredactions.model.GeofenceTransitionMode
import com.antigravity.triggeredactions.model.MissedCallFilter
import com.antigravity.triggeredactions.model.NotificationDismissReason
import com.antigravity.triggeredactions.model.RingerModeFilter
import com.antigravity.triggeredactions.model.SetCondition
import com.antigravity.triggeredactions.model.SetTrigger
import com.antigravity.triggeredactions.model.ShareContentType
import com.antigravity.triggeredactions.model.TextMatchMode
import com.antigravity.triggeredactions.model.VolumeChannel
import java.util.Locale


// ---- Add Trigger & Add Condition Modals ----

/**
 * Modal selector listing all 17 supported trigger types.
 */
@Composable
fun AddTriggerTypeDialog(
	listGeofences: List<GeofenceArea>,
	onDismiss: () -> Unit,
	onTriggerAdded: (SetTrigger) -> Unit
) {
	val stringDefaultGeoId = listGeofences.firstOrNull()?.stringId.orEmpty()
	val listOptions: List<Pair<String, () -> SetTrigger>> = listOf(
		"Geofence Location (Enter / Exit)" to { SetTrigger.GeofenceTrigger(stringGeofenceId = stringDefaultGeoId) },
		"Time (Clock Schedule or Interval)" to { SetTrigger.TimeScheduleTrigger() },
		"Device Booted (Power On / Restart)" to { SetTrigger.DeviceBootedTrigger() },
		"Device Unlocked / Locked" to { SetTrigger.DeviceLockTrigger(boolOnUnlocked = true) },
		"Screen On / Off" to { SetTrigger.ScreenStateTrigger(boolOnScreenOn = true) },
		"Wi-Fi Connected / Disconnected" to { SetTrigger.WifiTrigger(boolOnConnected = true) },
		"Mobile Data Connected / Disconnected" to { SetTrigger.MobileDataTrigger(boolOnConnected = true) },
		"Bluetooth Connected / Disconnected" to { SetTrigger.BluetoothTrigger(boolOnConnected = true) },
		"Media Playing / Stopped / Track Change" to { SetTrigger.MediaPlaybackTrigger(boolOnPlaybackStarted = true) },
		"Incoming Phone Call" to { SetTrigger.IncomingCallTrigger() },
		"Missed Call" to { SetTrigger.MissedCallTrigger() },
		"Ongoing / Answered / Ended Call" to { SetTrigger.OngoingCallTrigger() },
		"SMS Received" to { SetTrigger.SmsReceivedTrigger() },
		"Battery Level Threshold" to { SetTrigger.BatteryStatusTrigger() },
		"Charging / Discharging (Plug / Unplug)" to { SetTrigger.ChargingStateTrigger(boolOnChargingConnected = true) },
		"Notification Received (Regex / OTP)" to { SetTrigger.NotificationReceivedTrigger() },
		"Notification Dismissed" to { SetTrigger.NotificationDismissedTrigger() },
		"App Installed / Updated / Removed" to { SetTrigger.AppPackageEventTrigger() },
		"Do Not Disturb (DnD) Changed" to { SetTrigger.DndChangedTrigger() },
		"Screen Brightness Changed" to { SetTrigger.BrightnessChangedTrigger() },
		"Volume / Ringer Mode Changed" to { SetTrigger.VolumeChangedTrigger() },
		"Android Share Menu (Custom Action)" to { SetTrigger.ShareMenuTrigger() }
	)

	AlertDialog(
		onDismissRequest = onDismiss,
		title = { Text("Add Trigger", fontWeight = FontWeight.Bold) },
		text = {
			LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
				items(listOptions, key = { it.first }) { (stringLabel, funcFactory) ->
					Text(
						text = stringLabel,
						style = MaterialTheme.typography.bodyLarge,
						modifier = Modifier
							.fillMaxWidth()
							.clickable { onTriggerAdded(funcFactory()) }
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
 * Modal selector listing all 13 supported condition types.
 */
@Composable
fun AddConditionTypeDialog(
	listGeofences: List<GeofenceArea>,
	onDismiss: () -> Unit,
	onConditionAdded: (SetCondition) -> Unit
) {
	val stringDefaultGeoId = listGeofences.firstOrNull()?.stringId.orEmpty()
	val listOptions: List<Pair<String, () -> SetCondition>> = listOf(
		"Geofence (Inside / Outside)" to { SetCondition.GeofenceCondition(stringGeofenceId = stringDefaultGeoId) },
		"Time Window / Days / Months" to { SetCondition.TimeCondition() },
		"Device Unlocked or Locked" to { SetCondition.DeviceUnlockedCondition() },
		"Screen On or Off" to { SetCondition.ScreenStateCondition() },
		"Wi-Fi State & SSID" to { SetCondition.WifiCondition() },
		"Mobile Data State" to { SetCondition.MobileDataCondition() },
		"Bluetooth State & Device" to { SetCondition.BluetoothCondition() },
		"Media Playing or Not" to { SetCondition.MediaPlayingCondition() },
		"Ongoing Call State" to { SetCondition.OngoingCallCondition() },
		"Do Not Disturb (DnD) Status" to { SetCondition.DndStatusCondition() },
		"Battery Level" to { SetCondition.BatteryStatusCondition() },
		"Charging / Discharging State" to { SetCondition.ChargingCondition() },
		"App Running / Open" to { SetCondition.AppRunningCondition() },
		"Volume Level / Ringer Mode" to { SetCondition.VolumeStatusCondition() }
	)

	AlertDialog(
		onDismissRequest = onDismiss,
		title = { Text("Add Condition", fontWeight = FontWeight.Bold) },
		text = {
			LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
				items(listOptions, key = { it.first }) { (stringLabel, funcFactory) ->
					Text(
						text = stringLabel,
						style = MaterialTheme.typography.bodyLarge,
						modifier = Modifier
							.fillMaxWidth()
							.clickable { onConditionAdded(funcFactory()) }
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


// ---- Inline Trigger Refinement Card ----

/**
 * Renders refinement controls for any [SetTrigger] subclass.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TriggerEditorCard(
	objTrigger: SetTrigger,
	listGeofences: List<GeofenceArea>,
	onUpdate: (SetTrigger) -> Unit,
	onDelete: () -> Unit
) {
	val objContext = LocalContext.current
	val listAllUserTokens by ActionsRepository.getInstance(objContext).flowUserTokens.collectAsStateWithLifecycle()
	var boolShowAppPicker by remember { mutableStateOf(false) }
	var boolShowExcludeAppPicker by remember { mutableStateOf(false) }
	var boolShowBtPicker by remember { mutableStateOf(false) }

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
					text = ContextTemplateEngine.getTriggerSummary(objTrigger, listGeofences, listAllUserTokens),
					style = MaterialTheme.typography.titleSmall,
					fontWeight = FontWeight.Bold,
					modifier = Modifier.weight(1f)
				)
				IconButton(onClick = onDelete) {
					Icon(Icons.Default.Delete, contentDescription = "Remove Trigger", tint = MaterialTheme.colorScheme.error)
				}
			}

			when (objTrigger) {
				is SetTrigger.GeofenceTrigger -> {
					val listGeoListTokens by ActionsRepository.getInstance(LocalContext.current)
						.flowUserTokens.collectAsStateWithLifecycle()
					val listGeoGroups = remember(listGeoListTokens) {
						listGeoListTokens.filter { it.enumType == TokenType.LIST && it.enumListItemKind == CoreListItemKind.GEOFENCE }
					}
					Text("Location:", style = MaterialTheme.typography.labelMedium)
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						FilterChip(
							selected = objTrigger.stringGeofenceId.isBlank(),
							onClick = { onUpdate(objTrigger.copy(stringGeofenceId = "")) },
							label = { Text("Any") }
						)
						listGeofences.forEach { objGeo ->
							FilterChip(
								selected = objTrigger.stringGeofenceId == objGeo.stringId,
								onClick = { onUpdate(objTrigger.copy(stringGeofenceId = objGeo.stringId)) },
								label = { Text(objGeo.stringName) }
							)
						}
						listGeoGroups.forEach { objGroup ->
							FilterChip(
								selected = objTrigger.stringGeofenceId == objGroup.stringId ||
									objTrigger.stringGeofenceId == objGroup.getPlaceholder(),
								onClick = { onUpdate(objTrigger.copy(stringGeofenceId = objGroup.stringId)) },
								label = { Text("${objGroup.stringDisplayName} (${objGroup.getPlaceholder()})") }
							)
						}
					}
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						GeofenceTransitionMode.entries.forEach { mode ->
							FilterChip(
								selected = objTrigger.transitionMode == mode,
								onClick = { onUpdate(objTrigger.copy(transitionMode = mode)) },
								label = { Text(mode.name) }
							)
						}
					}
				}

				is SetTrigger.TimeScheduleTrigger -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = !objTrigger.boolIsInterval,
							onClick = { onUpdate(objTrigger.copy(boolIsInterval = false)) },
							label = { Text("Exact Time") }
						)
						FilterChip(
							selected = objTrigger.boolIsInterval,
							onClick = { onUpdate(objTrigger.copy(boolIsInterval = true)) },
							label = { Text("Every N Minutes") }
						)
					}
					if (objTrigger.boolIsInterval) {
						OutlinedTextField(
							value = objTrigger.intIntervalMinutes.toString(),
							onValueChange = { stringVal ->
								val intMins = stringVal.filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 10080) ?: 15
								onUpdate(objTrigger.copy(intIntervalMinutes = intMins))
							},
							label = { Text("Interval (Minutes)") },
							keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
							singleLine = true,
							modifier = Modifier.fillMaxWidth()
						)
					} else {
						var boolShowTimeTokenPicker by remember { mutableStateOf(false) }
						val pairResolved = if (objTrigger.stringTimeToken.isNotBlank()) {
							TokenKeyHelper.resolveTimeToken(objTrigger.stringTimeToken, listAllUserTokens)
						} else null

						Row(
							modifier = Modifier.fillMaxWidth(),
							horizontalArrangement = Arrangement.spacedBy(8.dp),
							verticalAlignment = Alignment.CenterVertically
						) {
							OutlinedButton(
								onClick = {
									TimePickerDialog(
										objContext,
										{ _, intH, intM ->
											onUpdate(objTrigger.copy(intHour = intH, intMinute = intM, stringTimeToken = ""))
										},
										pairResolved?.first ?: objTrigger.intHour,
										pairResolved?.second ?: objTrigger.intMinute,
										true
									).show()
								},
								modifier = Modifier.weight(1f)
							) {
								Text(
									if (objTrigger.stringTimeToken.isNotBlank()) {
										val stringSuffix = if (pairResolved != null) {
											String.format(Locale.US, " (%02d:%02d)", pairResolved.first, pairResolved.second)
										} else {
											" (${TokenKeyHelper.UNDEFINED_PLACEHOLDER})"
										}
										"Time: ${objTrigger.stringTimeToken}$stringSuffix"
									} else {
										String.format(Locale.US, "Pick Time: %02d:%02d", objTrigger.intHour, objTrigger.intMinute)
									}
								)
							}
							OutlinedButton(onClick = { boolShowTimeTokenPicker = true }) {
								Text("Token")
							}
						}
						if (objTrigger.stringTimeToken.isNotBlank() && pairResolved == null) {
							Text(
								text = "Warning: ${objTrigger.stringTimeToken} is ${TokenKeyHelper.UNDEFINED_PLACEHOLDER} on this device. Configure it in the Tokens tab.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.error
							)
						}
						if (boolShowTimeTokenPicker) {
							TimeTokenPickerDialog(
								listAllTokens = listAllUserTokens,
								stringCurrentToken = objTrigger.stringTimeToken,
								onDismiss = { boolShowTimeTokenPicker = false },
								onSelectToken = { stringTok ->
									onUpdate(objTrigger.copy(stringTimeToken = stringTok))
									boolShowTimeTokenPicker = false
								}
							)
						}
						DayOfWeekChips(
							listSelected = objTrigger.listDaysOfWeek,
							onChanged = { onUpdate(objTrigger.copy(listDaysOfWeek = it)) }
						)
					}
				}

				is SetTrigger.DeviceLockTrigger -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objTrigger.boolOnUnlocked,
							onClick = { onUpdate(objTrigger.copy(boolOnUnlocked = true)) },
							label = { Text("Device Unlocked") }
						)
						FilterChip(
							selected = !objTrigger.boolOnUnlocked,
							onClick = { onUpdate(objTrigger.copy(boolOnUnlocked = false)) },
							label = { Text("Device Locked") }
						)
					}
				}

				is SetTrigger.ScreenStateTrigger -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objTrigger.boolOnScreenOn,
							onClick = { onUpdate(objTrigger.copy(boolOnScreenOn = true)) },
							label = { Text("Screen On") }
						)
						FilterChip(
							selected = !objTrigger.boolOnScreenOn,
							onClick = { onUpdate(objTrigger.copy(boolOnScreenOn = false)) },
							label = { Text("Screen Off") }
						)
					}
				}

				is SetTrigger.WifiTrigger -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objTrigger.boolOnConnected,
							onClick = { onUpdate(objTrigger.copy(boolOnConnected = true)) },
							label = { Text("Connected") }
						)
						FilterChip(
							selected = !objTrigger.boolOnConnected,
							onClick = { onUpdate(objTrigger.copy(boolOnConnected = false)) },
							label = { Text("Disconnected") }
						)
					}
					TextMatchEditorRow(
						stringLabel = "SSID Filter (Optional)",
						matchMode = objTrigger.ssidMatchMode,
						stringPattern = objTrigger.stringSsidFilter,
						onChanged = { mode, pat -> onUpdate(objTrigger.copy(ssidMatchMode = mode, stringSsidFilter = pat)) }
					)
				}

				is SetTrigger.MobileDataTrigger -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objTrigger.boolOnConnected,
							onClick = { onUpdate(objTrigger.copy(boolOnConnected = true)) },
							label = { Text("Connected") }
						)
						FilterChip(
							selected = !objTrigger.boolOnConnected,
							onClick = { onUpdate(objTrigger.copy(boolOnConnected = false)) },
							label = { Text("Disconnected") }
						)
					}
					if (objTrigger.boolOnConnected) {
						Row(verticalAlignment = Alignment.CenterVertically) {
							Text("Require Not Roaming", modifier = Modifier.weight(1f))
							Switch(
								checked = objTrigger.boolRequireNotRoaming,
								onCheckedChange = { onUpdate(objTrigger.copy(boolRequireNotRoaming = it)) }
							)
						}
					}
				}

				is SetTrigger.BluetoothTrigger -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objTrigger.boolOnConnected,
							onClick = { onUpdate(objTrigger.copy(boolOnConnected = true)) },
							label = { Text("Connected") }
						)
						FilterChip(
							selected = !objTrigger.boolOnConnected,
							onClick = { onUpdate(objTrigger.copy(boolOnConnected = false)) },
							label = { Text("Disconnected") }
						)
						OutlinedButton(onClick = { boolShowBtPicker = true }) {
							Text("Pick Paired BT")
						}
					}
					TextMatchEditorRow(
						stringLabel = "Device Name or MAC",
						matchMode = objTrigger.deviceMatchMode,
						stringPattern = objTrigger.stringDeviceNameOrMac,
						onChanged = { mode, pat -> onUpdate(objTrigger.copy(deviceMatchMode = mode, stringDeviceNameOrMac = pat)) }
					)
					if (boolShowBtPicker) {
						PairedBluetoothPickerDialog(
							onDismiss = { boolShowBtPicker = false },
							onDevicePicked = { stringDev ->
								onUpdate(objTrigger.copy(deviceMatchMode = TextMatchMode.EQUALS, stringDeviceNameOrMac = stringDev))
								boolShowBtPicker = false
							}
						)
					}
				}

				is SetTrigger.MediaPlaybackTrigger -> {
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						FilterChip(
							selected = objTrigger.boolOnPlaybackStarted && !objTrigger.boolOnTrackChanged,
							onClick = { onUpdate(objTrigger.copy(boolOnPlaybackStarted = true, boolOnTrackChanged = false)) },
							label = { Text("Playback Started") }
						)
						FilterChip(
							selected = !objTrigger.boolOnPlaybackStarted && !objTrigger.boolOnTrackChanged,
							onClick = { onUpdate(objTrigger.copy(boolOnPlaybackStarted = false, boolOnTrackChanged = false)) },
							label = { Text("Playback Stopped") }
						)
						FilterChip(
							selected = objTrigger.boolOnTrackChanged,
							onClick = { onUpdate(objTrigger.copy(boolOnPlaybackStarted = true, boolOnTrackChanged = true)) },
							label = { Text("Track Changed") }
						)
					}
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						OutlinedTextField(
							value = objTrigger.stringAppPackage,
							onValueChange = { onUpdate(objTrigger.copy(stringAppPackage = it)) },
							label = { Text("Media App Package (Blank = Any)") },
							singleLine = true,
							modifier = Modifier.weight(1f)
						)
						OutlinedButton(onClick = { boolShowAppPicker = true }) { Text("Pick") }
					}
					TextMatchEditorRow(
						stringLabel = "Track / Artist Filter",
						matchMode = objTrigger.textMatchMode,
						stringPattern = objTrigger.stringTrackOrArtistFilter,
						onChanged = { mode, pat -> onUpdate(objTrigger.copy(textMatchMode = mode, stringTrackOrArtistFilter = pat)) }
					)
					if (boolShowAppPicker) {
						InstalledAppPickerDialog(
							onDismiss = { boolShowAppPicker = false },
							onAppSelected = {
								onUpdate(objTrigger.copy(stringAppPackage = it.stringPackageName))
								boolShowAppPicker = false
							}
						)
					}
				}

				is SetTrigger.IncomingCallTrigger -> {
					ContactFilterEditor(
						mode = objTrigger.contactFilterMode,
						stringPattern = objTrigger.stringNumberOrRegex,
						onChanged = { m, p -> onUpdate(objTrigger.copy(contactFilterMode = m, stringNumberOrRegex = p)) }
					)
				}

				is SetTrigger.MissedCallTrigger -> {
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						MissedCallFilter.entries.forEach { mf ->
							FilterChip(
								selected = objTrigger.missedCallFilter == mf,
								onClick = { onUpdate(objTrigger.copy(missedCallFilter = mf)) },
								label = { Text(mf.name, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					ContactFilterEditor(
						mode = objTrigger.contactFilterMode,
						stringPattern = objTrigger.stringNumberOrRegex,
						onChanged = { m, p -> onUpdate(objTrigger.copy(contactFilterMode = m, stringNumberOrRegex = p)) }
					)
				}

				is SetTrigger.OngoingCallTrigger -> {
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						CallEventDirection.entries.forEach { dir ->
							FilterChip(
								selected = objTrigger.callDirection == dir,
								onClick = { onUpdate(objTrigger.copy(callDirection = dir)) },
								label = { Text(dir.name, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					ContactFilterEditor(
						mode = objTrigger.contactFilterMode,
						stringPattern = objTrigger.stringNumberOrRegex,
						onChanged = { m, p -> onUpdate(objTrigger.copy(contactFilterMode = m, stringNumberOrRegex = p)) }
					)
				}

				is SetTrigger.SmsReceivedTrigger -> {
					ContactFilterEditor(
						mode = objTrigger.contactFilterMode,
						stringPattern = objTrigger.stringSenderFilter,
						onChanged = { m, p -> onUpdate(objTrigger.copy(contactFilterMode = m, stringSenderFilter = p)) }
					)
					TextMatchEditorRow(
						stringLabel = "SMS Message Body Filter",
						matchMode = objTrigger.bodyMatchMode,
						stringPattern = objTrigger.stringBodyPattern,
						boolShowOtpPreset = true,
						onChanged = { mode, pat -> onUpdate(objTrigger.copy(bodyMatchMode = mode, stringBodyPattern = pat)) }
					)
					WildcardExclusionListEditor(
						stringLabel = "Exclude Messages (Wildcard List)",
						stringPlaceholder = "e.g. *order*, *deal*, *unsubscribe* or {list_token}",
						stringPatterns = objTrigger.stringExcludedBodyPatterns,
						boolCaseSensitive = objTrigger.boolExcludedBodyCaseSensitive,
						listAllUserTokens = listAllUserTokens,
						onPatternsChanged = { onUpdate(objTrigger.copy(stringExcludedBodyPatterns = it)) },
						onCaseSensitiveChanged = { onUpdate(objTrigger.copy(boolExcludedBodyCaseSensitive = it)) }
					)
				}

				is SetTrigger.BatteryStatusTrigger -> {
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						listOf(
							BatteryThresholdOperator.DROPS_AT_OR_BELOW,
							BatteryThresholdOperator.RISES_AT_OR_ABOVE,
							BatteryThresholdOperator.EQUALS
						).forEach { op ->
							FilterChip(
								selected = objTrigger.thresholdOperator == op,
								onClick = { onUpdate(objTrigger.copy(thresholdOperator = op)) },
								label = { Text(op.name, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					BatteryPercentWithTokenEditor(
						stringLabel = "Battery Percentage (%)",
						intPercent = objTrigger.intBatteryPercent,
						stringTokenRef = objTrigger.stringBatteryPercentToken,
						listAllTokens = listAllUserTokens,
						onPercentChanged = { intPct ->
							onUpdate(objTrigger.copy(intBatteryPercent = intPct, stringBatteryPercentToken = ""))
						},
						onTokenChanged = { stringTok ->
							onUpdate(objTrigger.copy(stringBatteryPercentToken = stringTok))
						}
					)
				}

				is SetTrigger.ChargingStateTrigger -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objTrigger.boolOnChargingConnected,
							onClick = { onUpdate(objTrigger.copy(boolOnChargingConnected = true)) },
							label = { Text("Plugged In") }
						)
						FilterChip(
							selected = !objTrigger.boolOnChargingConnected,
							onClick = { onUpdate(objTrigger.copy(boolOnChargingConnected = false)) },
							label = { Text("Unplugged") }
						)
					}
					if (objTrigger.boolOnChargingConnected) {
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							ChargingSourceFilter.entries.forEach { src ->
								FilterChip(
									selected = objTrigger.sourceFilter == src,
									onClick = { onUpdate(objTrigger.copy(sourceFilter = src)) },
									label = { Text(src.name) }
								)
							}
						}
					}
				}

				is SetTrigger.NotificationReceivedTrigger -> {
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						OutlinedTextField(
							value = objTrigger.stringPackageFilter,
							onValueChange = { onUpdate(objTrigger.copy(stringPackageFilter = it)) },
							label = { Text("Source App Package (Blank = Any)") },
							singleLine = true,
							modifier = Modifier.weight(1f)
						)
						OutlinedButton(onClick = { boolShowAppPicker = true }) { Text("Pick") }
					}
					ExcludedAppsEditorRow(
						stringExcludedCsv = objTrigger.stringExcludedPackages,
						onPickExcludeApp = { boolShowExcludeAppPicker = true },
						onChanged = { onUpdate(objTrigger.copy(stringExcludedPackages = it)) }
					)
					TextMatchEditorRow(
						stringLabel = "Notification Body Match",
						matchMode = objTrigger.bodyMatchMode,
						stringPattern = objTrigger.stringBodyPattern,
						boolShowOtpPreset = true,
						onChanged = { mode, pat -> onUpdate(objTrigger.copy(bodyMatchMode = mode, stringBodyPattern = pat)) }
					)
					TextMatchEditorRow(
						stringLabel = "Notification Title Match",
						matchMode = objTrigger.titleMatchMode,
						stringPattern = objTrigger.stringTitlePattern,
						onChanged = { mode, pat -> onUpdate(objTrigger.copy(titleMatchMode = mode, stringTitlePattern = pat)) }
					)
					WildcardExclusionListEditor(
						stringLabel = "Exclude Titles (Wildcard List)",
						stringPlaceholder = "e.g. *deal*, *gift* or {list_token}",
						stringPatterns = objTrigger.stringExcludedTitlePatterns,
						boolCaseSensitive = objTrigger.boolExcludedTitleCaseSensitive,
						listAllUserTokens = listAllUserTokens,
						onPatternsChanged = { onUpdate(objTrigger.copy(stringExcludedTitlePatterns = it)) },
						onCaseSensitiveChanged = { onUpdate(objTrigger.copy(boolExcludedTitleCaseSensitive = it)) }
					)
					WildcardExclusionListEditor(
						stringLabel = "Exclude Messages (Wildcard List)",
						stringPlaceholder = "e.g. *order*, *promo* or {list_token}",
						stringPatterns = objTrigger.stringExcludedBodyPatterns,
						boolCaseSensitive = objTrigger.boolExcludedBodyCaseSensitive,
						listAllUserTokens = listAllUserTokens,
						onPatternsChanged = { onUpdate(objTrigger.copy(stringExcludedBodyPatterns = it)) },
						onCaseSensitiveChanged = { onUpdate(objTrigger.copy(boolExcludedBodyCaseSensitive = it)) }
					)
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text("Ignore Ongoing Notifications")
							Text(
								"Skips persistent/foreground-service notifications.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Switch(
							checked = objTrigger.boolIgnoreOngoing,
							onCheckedChange = { onUpdate(objTrigger.copy(boolIgnoreOngoing = it)) }
						)
					}
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text("Ignore Progress Bar Notifications")
							Text(
								"Skips download, sync, or upload notifications showing a progress bar.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Switch(
							checked = objTrigger.boolIgnoreProgressBar,
							onCheckedChange = { onUpdate(objTrigger.copy(boolIgnoreProgressBar = it)) }
						)
					}
					if (boolShowAppPicker) {
						InstalledAppPickerDialog(
							onDismiss = { boolShowAppPicker = false },
							onAppSelected = {
								onUpdate(objTrigger.copy(stringPackageFilter = it.stringPackageName))
								boolShowAppPicker = false
							}
						)
					}
					if (boolShowExcludeAppPicker) {
						InstalledAppPickerDialog(
							onDismiss = { boolShowExcludeAppPicker = false },
							onAppSelected = {
								onUpdate(
									objTrigger.copy(
										stringExcludedPackages = appendPackageToCsv(
											objTrigger.stringExcludedPackages,
											it.stringPackageName
										)
									)
								)
								boolShowExcludeAppPicker = false
							}
						)
					}
				}

				is SetTrigger.NotificationDismissedTrigger -> {
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						NotificationDismissReason.entries.forEach { r ->
							FilterChip(
								selected = objTrigger.dismissReason == r,
								onClick = { onUpdate(objTrigger.copy(dismissReason = r)) },
								label = { Text(r.name, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						OutlinedTextField(
							value = objTrigger.stringPackageFilter,
							onValueChange = { onUpdate(objTrigger.copy(stringPackageFilter = it)) },
							label = { Text("Source App Package (Blank = Any)") },
							singleLine = true,
							modifier = Modifier.weight(1f)
						)
						OutlinedButton(onClick = { boolShowAppPicker = true }) { Text("Pick") }
					}
					ExcludedAppsEditorRow(
						stringExcludedCsv = objTrigger.stringExcludedPackages,
						onPickExcludeApp = { boolShowExcludeAppPicker = true },
						onChanged = { onUpdate(objTrigger.copy(stringExcludedPackages = it)) }
					)
					if (boolShowAppPicker) {
						InstalledAppPickerDialog(
							onDismiss = { boolShowAppPicker = false },
							onAppSelected = {
								onUpdate(objTrigger.copy(stringPackageFilter = it.stringPackageName))
								boolShowAppPicker = false
							}
						)
					}
					if (boolShowExcludeAppPicker) {
						InstalledAppPickerDialog(
							onDismiss = { boolShowExcludeAppPicker = false },
							onAppSelected = {
								onUpdate(
									objTrigger.copy(
										stringExcludedPackages = appendPackageToCsv(
											objTrigger.stringExcludedPackages,
											it.stringPackageName
										)
									)
								)
								boolShowExcludeAppPicker = false
							}
						)
					}
				}

				is SetTrigger.DeviceBootedTrigger -> {
					Text(
						"Runs automatically after the device powers on or finishes rebooting.",
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
					OutlinedTextField(
						value = objTrigger.intBootDelaySeconds.toString(),
						onValueChange = { s ->
							val intSecs = s.filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 3600) ?: 0
							onUpdate(objTrigger.copy(intBootDelaySeconds = intSecs))
						},
						label = { Text("Optional Post-Boot Delay (Seconds)") },
						keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
						singleLine = true,
						modifier = Modifier.fillMaxWidth()
					)
				}

				is SetTrigger.AppPackageEventTrigger -> {
					Text("Trigger on:", style = MaterialTheme.typography.labelMedium)
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						FilterChip(
							selected = objTrigger.boolOnInstalled,
							onClick = { onUpdate(objTrigger.copy(boolOnInstalled = !objTrigger.boolOnInstalled)) },
							label = { Text("Installed") }
						)
						FilterChip(
							selected = objTrigger.boolOnUpdated,
							onClick = { onUpdate(objTrigger.copy(boolOnUpdated = !objTrigger.boolOnUpdated)) },
							label = { Text("Updated") }
						)
						FilterChip(
							selected = objTrigger.boolOnRemoved,
							onClick = { onUpdate(objTrigger.copy(boolOnRemoved = !objTrigger.boolOnRemoved)) },
							label = { Text("Removed") }
						)
					}
					TextMatchEditorRow(
						stringLabel = "Package or App Name Filter (Optional)",
						matchMode = objTrigger.packageMatchMode,
						stringPattern = objTrigger.stringPackageFilter,
						onChanged = { mode, pat -> onUpdate(objTrigger.copy(packageMatchMode = mode, stringPackageFilter = pat)) }
					)
				}

				is SetTrigger.DndChangedTrigger -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objTrigger.boolAnyChange,
							onClick = { onUpdate(objTrigger.copy(boolAnyChange = true)) },
							label = { Text("Any DnD Change") }
						)
						FilterChip(
							selected = !objTrigger.boolAnyChange,
							onClick = { onUpdate(objTrigger.copy(boolAnyChange = false)) },
							label = { Text("Specific State") }
						)
					}
					if (!objTrigger.boolAnyChange) {
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							DndConditionMode.entries.forEach { mode ->
								FilterChip(
									selected = objTrigger.targetMode == mode,
									onClick = { onUpdate(objTrigger.copy(targetMode = mode)) },
									label = { Text(mode.name, style = MaterialTheme.typography.labelSmall) }
								)
							}
						}
					}
				}

				is SetTrigger.BrightnessChangedTrigger -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objTrigger.boolAnyChange,
							onClick = { onUpdate(objTrigger.copy(boolAnyChange = true)) },
							label = { Text("Any Brightness Change") }
						)
						FilterChip(
							selected = !objTrigger.boolAnyChange,
							onClick = { onUpdate(objTrigger.copy(boolAnyChange = false)) },
							label = { Text("Threshold %") }
						)
					}
					if (!objTrigger.boolAnyChange) {
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							listOf(
								BatteryThresholdOperator.DROPS_AT_OR_BELOW,
								BatteryThresholdOperator.RISES_AT_OR_ABOVE,
								BatteryThresholdOperator.EQUALS
							).forEach { op ->
								FilterChip(
									selected = objTrigger.thresholdOperator == op,
									onClick = { onUpdate(objTrigger.copy(thresholdOperator = op)) },
									label = { Text(op.name, style = MaterialTheme.typography.labelSmall) }
								)
							}
						}
						BatteryPercentWithTokenEditor(
							stringLabel = "Brightness (%)",
							intPercent = objTrigger.intBrightnessPercent,
							stringTokenRef = objTrigger.stringBrightnessPercentToken,
							listAllTokens = listAllUserTokens,
							onPercentChanged = { intPct ->
								onUpdate(objTrigger.copy(intBrightnessPercent = intPct, stringBrightnessPercentToken = ""))
							},
							onTokenChanged = { stringTok ->
								onUpdate(objTrigger.copy(stringBrightnessPercentToken = stringTok))
							}
						)
					}
				}

				is SetTrigger.VolumeChangedTrigger -> {
					Text("Audio Channels (multi-select; none = Any):", style = MaterialTheme.typography.labelMedium)
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						VolumeChannel.entries.forEach { enumCh ->
							val boolSelected = enumCh in objTrigger.listChannels
							FilterChip(
								selected = boolSelected,
								onClick = {
									val listNext = if (boolSelected) objTrigger.listChannels - enumCh else objTrigger.listChannels + enumCh
									onUpdate(objTrigger.copy(listChannels = listNext))
								},
								label = { Text(enumCh.stringLabel, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					Text("Ringer Mode Filter:", style = MaterialTheme.typography.labelMedium)
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						RingerModeFilter.entries.forEach { enumMode ->
							FilterChip(
								selected = objTrigger.ringerModeFilter == enumMode,
								onClick = { onUpdate(objTrigger.copy(ringerModeFilter = enumMode)) },
								label = { Text(enumMode.stringLabel, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objTrigger.boolAnyChange,
							onClick = { onUpdate(objTrigger.copy(boolAnyChange = true)) },
							label = { Text("Any Volume Change") }
						)
						FilterChip(
							selected = !objTrigger.boolAnyChange,
							onClick = { onUpdate(objTrigger.copy(boolAnyChange = false)) },
							label = { Text("Threshold %") }
						)
					}
					if (!objTrigger.boolAnyChange) {
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							listOf(
								BatteryThresholdOperator.DROPS_AT_OR_BELOW,
								BatteryThresholdOperator.RISES_AT_OR_ABOVE,
								BatteryThresholdOperator.EQUALS
							).forEach { op ->
								FilterChip(
									selected = objTrigger.thresholdOperator == op,
									onClick = { onUpdate(objTrigger.copy(thresholdOperator = op)) },
									label = { Text(op.name, style = MaterialTheme.typography.labelSmall) }
								)
							}
						}
						BatteryPercentWithTokenEditor(
							stringLabel = "Volume (%)",
							intPercent = objTrigger.intVolumePercent,
							stringTokenRef = objTrigger.stringVolumePercentToken,
							listAllTokens = listAllUserTokens,
							onPercentChanged = { intPct ->
								onUpdate(objTrigger.copy(intVolumePercent = intPct, stringVolumePercentToken = ""))
							},
							onTokenChanged = { stringTok ->
								onUpdate(objTrigger.copy(stringVolumePercentToken = stringTok))
							}
						)
					}
				}

				is SetTrigger.ShareMenuTrigger -> {
					OutlinedTextField(
						value = objTrigger.stringShareLabel,
						onValueChange = { onUpdate(objTrigger.copy(stringShareLabel = it)) },
						label = { Text("Share Menu Action Name") },
						placeholder = { Text("e.g. Upload to Server") },
						singleLine = true,
						modifier = Modifier.fillMaxWidth()
					)
					Text("Accepted Share Content Types:", style = MaterialTheme.typography.labelMedium)
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						ShareContentType.entries.forEach { enumType ->
							val boolSelected = enumType in objTrigger.listAcceptedTypes
							FilterChip(
								selected = boolSelected,
								onClick = {
									val listNext = when {
										enumType == ShareContentType.ANY -> listOf(ShareContentType.ANY)
										boolSelected -> {
											val listRemoved = objTrigger.listAcceptedTypes - enumType
											if (listRemoved.isEmpty()) listOf(ShareContentType.ANY) else listRemoved
										}
										else -> (objTrigger.listAcceptedTypes - ShareContentType.ANY) + enumType
									}
									onUpdate(objTrigger.copy(listAcceptedTypes = listNext))
								},
								label = { Text(enumType.stringLabel, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					Text(
						text = "Appears in Android's Share Sheet under Triggered Device Actions. Shared file paths are exposed as {trigger_source} and shared text as {trigger_text}.",
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				}
			}
		}
	}
}


// ---- Inline Condition Refinement Card ----

/**
 * Renders refinement controls and `NOT` inversion toggle for any [SetCondition] subclass.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConditionEditorCard(
	objCondition: SetCondition,
	listGeofences: List<GeofenceArea>,
	onUpdate: (SetCondition) -> Unit,
	onDelete: () -> Unit
) {
	val objContext = LocalContext.current
	val listAllUserTokens by ActionsRepository.getInstance(objContext).flowUserTokens.collectAsStateWithLifecycle()
	var boolShowAppPicker by remember { mutableStateOf(false) }
	var boolShowExcludeAppPicker by remember { mutableStateOf(false) }
	var boolShowBtPicker by remember { mutableStateOf(false) }

	fun toggleInvert(boolInv: Boolean): SetCondition = when (objCondition) {
		is SetCondition.GeofenceCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.TimeCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.DeviceUnlockedCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.ScreenStateCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.WifiCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.MobileDataCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.BluetoothCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.MediaPlayingCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.OngoingCallCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.DndStatusCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.BatteryStatusCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.ChargingCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.AppRunningCondition -> objCondition.copy(boolInvert = boolInv)
		is SetCondition.VolumeStatusCondition -> objCondition.copy(boolInvert = boolInv)
	}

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
					text = ContextTemplateEngine.getConditionSummary(objCondition, listGeofences, listAllUserTokens),
					style = MaterialTheme.typography.titleSmall,
					fontWeight = FontWeight.Bold,
					modifier = Modifier.weight(1f)
				)
				FilterChip(
					selected = objCondition.boolInvert,
					onClick = { onUpdate(toggleInvert(!objCondition.boolInvert)) },
					label = { Text("NOT", style = MaterialTheme.typography.labelSmall) }
				)
				Spacer(modifier = Modifier.width(4.dp))
				IconButton(onClick = onDelete) {
					Icon(Icons.Default.Delete, contentDescription = "Remove Condition", tint = MaterialTheme.colorScheme.error)
				}
			}

			when (objCondition) {
				is SetCondition.GeofenceCondition -> {
					val listGeoListTokens by ActionsRepository.getInstance(LocalContext.current)
						.flowUserTokens.collectAsStateWithLifecycle()
					val listGeoGroups = remember(listGeoListTokens) {
						listGeoListTokens.filter { it.enumType == TokenType.LIST && it.enumListItemKind == CoreListItemKind.GEOFENCE }
					}
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objCondition.boolInside,
							onClick = { onUpdate(objCondition.copy(boolInside = true)) },
							label = { Text("Inside") }
						)
						FilterChip(
							selected = !objCondition.boolInside,
							onClick = { onUpdate(objCondition.copy(boolInside = false)) },
							label = { Text("Outside") }
						)
					}
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						FilterChip(
							selected = objCondition.stringGeofenceId.isBlank(),
							onClick = { onUpdate(objCondition.copy(stringGeofenceId = "")) },
							label = { Text("Any") }
						)
						listGeofences.forEach { objGeo ->
							FilterChip(
								selected = objCondition.stringGeofenceId == objGeo.stringId,
								onClick = { onUpdate(objCondition.copy(stringGeofenceId = objGeo.stringId)) },
								label = { Text(objGeo.stringName) }
							)
						}
						listGeoGroups.forEach { objGroup ->
							FilterChip(
								selected = objCondition.stringGeofenceId == objGroup.stringId ||
									objCondition.stringGeofenceId == objGroup.getPlaceholder(),
								onClick = { onUpdate(objCondition.copy(stringGeofenceId = objGroup.stringId)) },
								label = { Text("${objGroup.stringDisplayName} (${objGroup.getPlaceholder()})") }
							)
						}
					}
					if (objCondition.stringGeofenceId.isBlank()) {
						Text(
							text = if (objCondition.boolInside) {
								"Matches when inside any saved geofence location."
							} else {
								"Matches when outside all saved geofence locations."
							},
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.onSurfaceVariant
						)
					}
				}

				is SetCondition.TimeCondition -> {
					var boolShowStartTokenPicker by remember { mutableStateOf(false) }
					var boolShowEndTokenPicker by remember { mutableStateOf(false) }
					val pairStartResolved = if (objCondition.stringStartTimeToken.isNotBlank()) {
						TokenKeyHelper.resolveTimeToken(objCondition.stringStartTimeToken, listAllUserTokens)
					} else null
					val pairEndResolved = if (objCondition.stringEndTimeToken.isNotBlank()) {
						TokenKeyHelper.resolveTimeToken(objCondition.stringEndTimeToken, listAllUserTokens)
					} else null

					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.spacedBy(8.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						OutlinedButton(
							onClick = {
								TimePickerDialog(
									objContext,
									{ _, intH, intM ->
										onUpdate(objCondition.copy(intStartHour = intH, intStartMinute = intM, stringStartTimeToken = ""))
									},
									pairStartResolved?.first ?: objCondition.intStartHour,
									pairStartResolved?.second ?: objCondition.intStartMinute,
									true
								).show()
							},
							modifier = Modifier.weight(1f)
						) {
							Text(
								if (objCondition.stringStartTimeToken.isNotBlank()) {
									val stringDetail = if (pairStartResolved != null) {
										String.format(Locale.US, " (%02d:%02d)", pairStartResolved.first, pairStartResolved.second)
									} else {
										" (${TokenKeyHelper.UNDEFINED_PLACEHOLDER})"
									}
									"Start: ${objCondition.stringStartTimeToken}$stringDetail"
								} else {
									String.format(Locale.US, "Start %02d:%02d", objCondition.intStartHour, objCondition.intStartMinute)
								}
							)
						}
						OutlinedButton(onClick = { boolShowStartTokenPicker = true }) {
							Text("Token")
						}
					}

					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.spacedBy(8.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						OutlinedButton(
							onClick = {
								TimePickerDialog(
									objContext,
									{ _, intH, intM ->
										onUpdate(objCondition.copy(intEndHour = intH, intEndMinute = intM, stringEndTimeToken = ""))
									},
									pairEndResolved?.first ?: objCondition.intEndHour,
									pairEndResolved?.second ?: objCondition.intEndMinute,
									true
								).show()
							},
							modifier = Modifier.weight(1f)
						) {
							Text(
								if (objCondition.stringEndTimeToken.isNotBlank()) {
									val stringDetail = if (pairEndResolved != null) {
										String.format(Locale.US, " (%02d:%02d)", pairEndResolved.first, pairEndResolved.second)
									} else {
										" (${TokenKeyHelper.UNDEFINED_PLACEHOLDER})"
									}
									"End: ${objCondition.stringEndTimeToken}$stringDetail"
								} else {
									String.format(Locale.US, "End %02d:%02d", objCondition.intEndHour, objCondition.intEndMinute)
								}
							)
						}
						OutlinedButton(onClick = { boolShowEndTokenPicker = true }) {
							Text("Token")
						}
					}

					if ((objCondition.stringStartTimeToken.isNotBlank() && pairStartResolved == null) ||
						(objCondition.stringEndTimeToken.isNotBlank() && pairEndResolved == null)
					) {
						Text(
							text = "Warning: One or more time tokens are ${TokenKeyHelper.UNDEFINED_PLACEHOLDER} on this device.",
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.error
						)
					}

					if (boolShowStartTokenPicker) {
						TimeTokenPickerDialog(
							listAllTokens = listAllUserTokens,
							stringCurrentToken = objCondition.stringStartTimeToken,
							onDismiss = { boolShowStartTokenPicker = false },
							onSelectToken = { stringTok ->
								onUpdate(objCondition.copy(stringStartTimeToken = stringTok))
								boolShowStartTokenPicker = false
							}
						)
					}
					if (boolShowEndTokenPicker) {
						TimeTokenPickerDialog(
							listAllTokens = listAllUserTokens,
							stringCurrentToken = objCondition.stringEndTimeToken,
							onDismiss = { boolShowEndTokenPicker = false },
							onSelectToken = { stringTok ->
								onUpdate(objCondition.copy(stringEndTimeToken = stringTok))
								boolShowEndTokenPicker = false
							}
						)
					}
					DayOfWeekChips(
						listSelected = objCondition.listDaysOfWeek,
						onChanged = { onUpdate(objCondition.copy(listDaysOfWeek = it)) }
					)
				}

				is SetCondition.DeviceUnlockedCondition -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objCondition.boolRequireUnlocked,
							onClick = { onUpdate(objCondition.copy(boolRequireUnlocked = true)) },
							label = { Text("Unlocked") }
						)
						FilterChip(
							selected = !objCondition.boolRequireUnlocked,
							onClick = { onUpdate(objCondition.copy(boolRequireUnlocked = false)) },
							label = { Text("Locked") }
						)
					}
				}

				is SetCondition.ScreenStateCondition -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objCondition.boolRequireScreenOn,
							onClick = { onUpdate(objCondition.copy(boolRequireScreenOn = true)) },
							label = { Text("Screen On") }
						)
						FilterChip(
							selected = !objCondition.boolRequireScreenOn,
							onClick = { onUpdate(objCondition.copy(boolRequireScreenOn = false)) },
							label = { Text("Screen Off") }
						)
					}
				}

				is SetCondition.WifiCondition -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objCondition.boolRequireConnected,
							onClick = { onUpdate(objCondition.copy(boolRequireConnected = true)) },
							label = { Text("Connected") }
						)
						FilterChip(
							selected = !objCondition.boolRequireConnected,
							onClick = { onUpdate(objCondition.copy(boolRequireConnected = false)) },
							label = { Text("Disconnected") }
						)
					}
					if (objCondition.boolRequireConnected) {
						TextMatchEditorRow(
							stringLabel = "SSID Filter",
							matchMode = objCondition.ssidMatchMode,
							stringPattern = objCondition.stringSsidFilter,
							onChanged = { m, p -> onUpdate(objCondition.copy(ssidMatchMode = m, stringSsidFilter = p)) }
						)
					}
				}

				is SetCondition.MobileDataCondition -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objCondition.boolRequireConnected,
							onClick = { onUpdate(objCondition.copy(boolRequireConnected = true)) },
							label = { Text("Connected") }
						)
						FilterChip(
							selected = !objCondition.boolRequireConnected,
							onClick = { onUpdate(objCondition.copy(boolRequireConnected = false)) },
							label = { Text("Disconnected") }
						)
					}
				}

				is SetCondition.BluetoothCondition -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objCondition.boolRequireConnected,
							onClick = { onUpdate(objCondition.copy(boolRequireConnected = true)) },
							label = { Text("Connected") }
						)
						FilterChip(
							selected = !objCondition.boolRequireConnected,
							onClick = { onUpdate(objCondition.copy(boolRequireConnected = false)) },
							label = { Text("Disconnected") }
						)
						OutlinedButton(onClick = { boolShowBtPicker = true }) { Text("Pick BT") }
					}
					TextMatchEditorRow(
						stringLabel = "Bluetooth Device Name / MAC",
						matchMode = objCondition.deviceMatchMode,
						stringPattern = objCondition.stringDeviceNameOrMac,
						onChanged = { m, p -> onUpdate(objCondition.copy(deviceMatchMode = m, stringDeviceNameOrMac = p)) }
					)
					if (boolShowBtPicker) {
						PairedBluetoothPickerDialog(
							onDismiss = { boolShowBtPicker = false },
							onDevicePicked = {
								onUpdate(objCondition.copy(deviceMatchMode = TextMatchMode.EQUALS, stringDeviceNameOrMac = it))
								boolShowBtPicker = false
							}
						)
					}
				}

				is SetCondition.MediaPlayingCondition -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objCondition.boolRequirePlaying,
							onClick = { onUpdate(objCondition.copy(boolRequirePlaying = true)) },
							label = { Text("Playing") }
						)
						FilterChip(
							selected = !objCondition.boolRequirePlaying,
							onClick = { onUpdate(objCondition.copy(boolRequirePlaying = false)) },
							label = { Text("Not Playing") }
						)
					}
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						OutlinedTextField(
							value = objCondition.stringAppPackage,
							onValueChange = { onUpdate(objCondition.copy(stringAppPackage = it)) },
							label = { Text("Media App Package (Optional)") },
							singleLine = true,
							modifier = Modifier.weight(1f)
						)
						OutlinedButton(onClick = { boolShowAppPicker = true }) { Text("Pick") }
					}
					if (boolShowAppPicker) {
						InstalledAppPickerDialog(
							onDismiss = { boolShowAppPicker = false },
							onAppSelected = {
								onUpdate(objCondition.copy(stringAppPackage = it.stringPackageName))
								boolShowAppPicker = false
							}
						)
					}
				}

				is SetCondition.OngoingCallCondition -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objCondition.boolRequireInCall,
							onClick = { onUpdate(objCondition.copy(boolRequireInCall = true)) },
							label = { Text("In Active Call") }
						)
						FilterChip(
							selected = !objCondition.boolRequireInCall,
							onClick = { onUpdate(objCondition.copy(boolRequireInCall = false)) },
							label = { Text("Idle (No Call)") }
						)
					}
				}

				is SetCondition.DndStatusCondition -> {
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						DndConditionMode.entries.forEach { dndMode ->
							FilterChip(
								selected = objCondition.dndConditionMode == dndMode,
								onClick = { onUpdate(objCondition.copy(dndConditionMode = dndMode)) },
								label = { Text(dndMode.name, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
				}

				is SetCondition.BatteryStatusCondition -> {
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						listOf(
							BatteryThresholdOperator.LESS_THAN_OR_EQUAL,
							BatteryThresholdOperator.GREATER_THAN_OR_EQUAL,
							BatteryThresholdOperator.EQUALS
						).forEach { op ->
							FilterChip(
								selected = objCondition.thresholdOperator == op,
								onClick = { onUpdate(objCondition.copy(thresholdOperator = op)) },
								label = { Text(op.name, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					BatteryPercentWithTokenEditor(
						stringLabel = "Battery %",
						intPercent = objCondition.intBatteryPercent,
						stringTokenRef = objCondition.stringBatteryPercentToken,
						listAllTokens = listAllUserTokens,
						onPercentChanged = { intPct ->
							onUpdate(objCondition.copy(intBatteryPercent = intPct, stringBatteryPercentToken = ""))
						},
						onTokenChanged = { stringTok ->
							onUpdate(objCondition.copy(stringBatteryPercentToken = stringTok))
						}
					)
				}

				is SetCondition.ChargingCondition -> {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						FilterChip(
							selected = objCondition.boolRequireCharging,
							onClick = { onUpdate(objCondition.copy(boolRequireCharging = true)) },
							label = { Text("Charging") }
						)
						FilterChip(
							selected = !objCondition.boolRequireCharging,
							onClick = { onUpdate(objCondition.copy(boolRequireCharging = false)) },
							label = { Text("Discharging") }
						)
					}
					if (objCondition.boolRequireCharging) {
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							ChargingSourceFilter.entries.forEach { src ->
								FilterChip(
									selected = objCondition.sourceFilter == src,
									onClick = { onUpdate(objCondition.copy(sourceFilter = src)) },
									label = { Text(src.name) }
								)
							}
						}
					}
				}

				is SetCondition.AppRunningCondition -> {
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						OutlinedTextField(
							value = objCondition.stringPackageName,
							onValueChange = { onUpdate(objCondition.copy(stringPackageName = it)) },
							label = { Text("Target App Package") },
							singleLine = true,
							modifier = Modifier.weight(1f)
						)
						OutlinedButton(onClick = { boolShowAppPicker = true }) { Text("Pick App") }
					}
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						AppRunningCheckMode.entries.forEach { mode ->
							FilterChip(
								selected = objCondition.checkMode == mode,
								onClick = { onUpdate(objCondition.copy(checkMode = mode)) },
								label = { Text(mode.name, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					if (boolShowAppPicker) {
						InstalledAppPickerDialog(
							onDismiss = { boolShowAppPicker = false },
							onAppSelected = {
								onUpdate(objCondition.copy(stringPackageName = it.stringPackageName))
								boolShowAppPicker = false
							}
						)
					}
				}

				is SetCondition.VolumeStatusCondition -> {
					Text("Ringer Mode:", style = MaterialTheme.typography.labelMedium)
					FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						RingerModeFilter.entries.forEach { enumMode ->
							FilterChip(
								selected = objCondition.ringerModeFilter == enumMode,
								onClick = { onUpdate(objCondition.copy(ringerModeFilter = enumMode)) },
								label = { Text(enumMode.stringLabel, style = MaterialTheme.typography.labelSmall) }
							)
						}
					}
					Row(
						modifier = Modifier.fillMaxWidth(),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween
					) {
						Text("Check Channel Volume %")
						Switch(
							checked = objCondition.boolCheckVolumePercent,
							onCheckedChange = { onUpdate(objCondition.copy(boolCheckVolumePercent = it)) }
						)
					}
					if (objCondition.boolCheckVolumePercent) {
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							VolumeChannel.entries.forEach { enumCh ->
								FilterChip(
									selected = objCondition.channel == enumCh,
									onClick = { onUpdate(objCondition.copy(channel = enumCh)) },
									label = { Text(enumCh.stringLabel, style = MaterialTheme.typography.labelSmall) }
								)
							}
						}
						FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							listOf(
								BatteryThresholdOperator.LESS_THAN_OR_EQUAL,
								BatteryThresholdOperator.GREATER_THAN_OR_EQUAL,
								BatteryThresholdOperator.EQUALS
							).forEach { op ->
								FilterChip(
									selected = objCondition.thresholdOperator == op,
									onClick = { onUpdate(objCondition.copy(thresholdOperator = op)) },
									label = { Text(op.name, style = MaterialTheme.typography.labelSmall) }
								)
							}
						}
						BatteryPercentWithTokenEditor(
							stringLabel = "${objCondition.channel.stringLabel} Volume (%)",
							intPercent = objCondition.intVolumePercent,
							stringTokenRef = objCondition.stringVolumePercentToken,
							listAllTokens = listAllUserTokens,
							intMinValue = 0,
							intMaxValue = 100,
							onPercentChanged = { intPct ->
								onUpdate(objCondition.copy(intVolumePercent = intPct, stringVolumePercentToken = ""))
							},
							onTokenChanged = { stringTok ->
								onUpdate(objCondition.copy(stringVolumePercentToken = stringTok))
							}
						)
					}
				}
			}
		}
	}
}


// ---- Shared Sub-Widgets ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextMatchEditorRow(
	stringLabel: String,
	matchMode: TextMatchMode,
	stringPattern: String,
	boolShowOtpPreset: Boolean = false,
	onChanged: (TextMatchMode, String) -> Unit
) {
	val listModes = remember(boolShowOtpPreset) {
		if (boolShowOtpPreset) TextMatchMode.entries else TextMatchMode.entries.filterNot { it == TextMatchMode.OTP_PRESET }
	}
	Text(stringLabel, style = MaterialTheme.typography.labelMedium)
	FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		listModes.forEach { mode ->
			FilterChip(
				selected = matchMode == mode,
				onClick = { onChanged(mode, stringPattern) },
				label = { Text(mode.name, style = MaterialTheme.typography.labelSmall) }
			)
		}
	}
	if (matchMode != TextMatchMode.ANY && matchMode != TextMatchMode.OTP_PRESET) {
		val listAllTokens by ActionsRepository.getInstance(LocalContext.current)
			.flowUserTokens.collectAsStateWithLifecycle()
		val listTextListTokens = remember(listAllTokens) {
			listAllTokens.filter { it.enumType == TokenType.LIST && it.enumListItemKind == CoreListItemKind.TEXT }
		}
		OutlinedTextField(
			value = stringPattern,
			onValueChange = { onChanged(matchMode, it) },
			label = { Text("Pattern (${matchMode.name}) or {list_token}") },
			singleLine = true,
			modifier = Modifier.fillMaxWidth()
		)
		if (listTextListTokens.isNotEmpty()) {
			FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
				listTextListTokens.forEach { objListTok ->
					FilterChip(
						selected = stringPattern.contains(objListTok.getPlaceholder(), ignoreCase = true),
						onClick = {
							onChanged(matchMode, appendPackageToCsv(stringPattern, objListTok.getPlaceholder()))
						},
						label = { Text("+ ${objListTok.getPlaceholder()}", style = MaterialTheme.typography.labelSmall) }
					)
				}
			}
		}
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WildcardExclusionListEditor(
	stringLabel: String,
	stringPlaceholder: String,
	stringPatterns: String,
	boolCaseSensitive: Boolean,
	listAllUserTokens: List<UserToken>,
	onPatternsChanged: (String) -> Unit,
	onCaseSensitiveChanged: (Boolean) -> Unit
) {
	val listTextListTokens = remember(listAllUserTokens) {
		listAllUserTokens.filter { it.enumType == TokenType.LIST && it.enumListItemKind == CoreListItemKind.TEXT }
	}
	Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
		OutlinedTextField(
			value = stringPatterns,
			onValueChange = onPatternsChanged,
			label = { Text(stringLabel) },
			placeholder = { Text(stringPlaceholder) },
			supportingText = {
				Text("Comma-separated phrases with * wildcard support (e.g. *deal*, *gift*) or {list_token}.")
			},
			singleLine = false,
			maxLines = 3,
			modifier = Modifier.fillMaxWidth()
		)
		if (listTextListTokens.isNotEmpty()) {
			FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
				listTextListTokens.forEach { objListTok ->
					val stringPh = objListTok.getPlaceholder()
					FilterChip(
						selected = stringPatterns.contains(stringPh, ignoreCase = true),
						onClick = { onPatternsChanged(appendPackageToCsv(stringPatterns, stringPh)) },
						label = { Text("+ $stringPh", style = MaterialTheme.typography.labelSmall) }
					)
				}
			}
		}
		Row(
			modifier = Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.SpaceBetween
		) {
			Text(
				text = "Case-Sensitive Exclusion",
				style = MaterialTheme.typography.bodySmall,
				color = MaterialTheme.colorScheme.onSurfaceVariant
			)
			Switch(
				checked = boolCaseSensitive,
				onCheckedChange = onCaseSensitiveChanged
			)
		}
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContactFilterEditor(
	mode: ContactFilterMode,
	stringPattern: String,
	onChanged: (ContactFilterMode, String) -> Unit
) {
	FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		ContactFilterMode.entries.forEach { cf ->
			FilterChip(
				selected = mode == cf,
				onClick = { onChanged(cf, stringPattern) },
				label = { Text(cf.name, style = MaterialTheme.typography.labelSmall) }
			)
		}
	}
	if (mode == ContactFilterMode.SPECIFIC_NUMBERS_OR_REGEX) {
		OutlinedTextField(
			value = stringPattern,
			onValueChange = { onChanged(mode, it) },
			label = { Text("Numbers (comma-separated) or re:<regex>") },
			singleLine = true,
			modifier = Modifier.fillMaxWidth()
		)
	}
}

private fun appendPackageToCsv(stringCurrentCsv: String, stringNewPackage: String): String {
	val listExisting = stringCurrentCsv
		.split(',', ';')
		.map { it.trim() }
		.filter { it.isNotEmpty() }
	if (listExisting.any { it.equals(stringNewPackage, ignoreCase = true) }) {
		return listExisting.joinToString(", ")
	}
	return (listExisting + stringNewPackage).joinToString(", ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExcludedAppsEditorRow(
	stringExcludedCsv: String,
	onPickExcludeApp: () -> Unit,
	onChanged: (String) -> Unit
) {
	val listAllTokens by ActionsRepository.getInstance(LocalContext.current)
		.flowUserTokens.collectAsStateWithLifecycle()
	val listAppListTokens = remember(listAllTokens) {
		listAllTokens.filter { it.enumType == TokenType.LIST && it.enumListItemKind == CoreListItemKind.APP_PACKAGE }
	}
	val listExcluded = remember(stringExcludedCsv) {
		stringExcludedCsv
			.split(',', ';')
			.map { it.trim() }
			.filter { it.isNotEmpty() }
	}
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		OutlinedTextField(
			value = stringExcludedCsv,
			onValueChange = onChanged,
			label = { Text("Excluded Apps or {list_token} (e.g. {otp_excluded_apps})") },
			singleLine = true,
			modifier = Modifier.weight(1f)
		)
		OutlinedButton(onClick = onPickExcludeApp) { Text("Exclude App") }
	}
	if (listAppListTokens.isNotEmpty()) {
		FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			listAppListTokens.forEach { objListTok ->
				val stringPh = objListTok.getPlaceholder()
				val boolIncluded = listExcluded.any { it.equals(stringPh, ignoreCase = true) }
				FilterChip(
					selected = boolIncluded,
					onClick = {
						if (!boolIncluded) {
							onChanged(appendPackageToCsv(stringExcludedCsv, stringPh))
						}
					},
					label = { Text("+ $stringPh (${objListTok.listValues.size})", style = MaterialTheme.typography.labelSmall) }
				)
			}
		}
	}
	if (listExcluded.isNotEmpty()) {
		FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			listExcluded.forEach { stringPkg ->
				FilterChip(
					selected = true,
					onClick = {
						val listRemaining = listExcluded.filterNot { it.equals(stringPkg, ignoreCase = true) }
						onChanged(listRemaining.joinToString(", "))
					},
					label = { Text("✕ $stringPkg", style = MaterialTheme.typography.labelSmall) }
				)
			}
		}
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayOfWeekChips(
	listSelected: List<Int>,
	onChanged: (List<Int>) -> Unit
) {
	val listDays = listOf(1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat", 7 to "Sun")
	FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
		listDays.forEach { (intDay, stringShort) ->
			val boolActive = listSelected.contains(intDay)
			FilterChip(
				selected = boolActive,
				onClick = {
					val listNext = if (boolActive) listSelected - intDay else (listSelected + intDay).sorted()
					onChanged(listNext)
				},
				label = { Text(stringShort, style = MaterialTheme.typography.labelSmall) }
			)
		}
	}
}

/**
 * Inline Battery percentage editor with a side-by-side Token selector button for [TokenType.NUMBER] tokens,
 * displaying live resolution status and clear warnings when a per-device token is `[undefined]`.
 */
@Composable
internal fun BatteryPercentWithTokenEditor(
	stringLabel: String,
	intPercent: Int,
	stringTokenRef: String,
	listAllTokens: List<UserToken>,
	intMinValue: Int = 0,
	intMaxValue: Int = 100,
	stringUnitSuffix: String = "%",
	onPercentChanged: (Int) -> Unit,
	onTokenChanged: (String) -> Unit
) {
	var boolShowTokenPicker by remember { mutableStateOf(false) }
	val boolUsingToken = stringTokenRef.isNotBlank()
	val objMatchedToken = remember(stringTokenRef, listAllTokens) {
		if (boolUsingToken) TokenKeyHelper.findTokenByReference(stringTokenRef, listAllTokens) else null
	}
	val doubleResolved = remember(stringTokenRef, listAllTokens) {
		if (boolUsingToken) TokenKeyHelper.resolveNumberToken(stringTokenRef, listAllTokens) else null
	}
	val boolTokenError = boolUsingToken && doubleResolved == null

	Row(
		modifier = Modifier.fillMaxWidth(),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		OutlinedTextField(
			value = if (boolUsingToken) stringTokenRef else intPercent.toString(),
			onValueChange = { stringVal ->
				if (!boolUsingToken) {
					val intPct = stringVal.filter { it.isDigit() }.toIntOrNull()?.coerceIn(intMinValue, intMaxValue) ?: intMinValue
					onPercentChanged(intPct)
				}
			},
			readOnly = boolUsingToken,
			label = { Text(stringLabel) },
			trailingIcon = if (boolUsingToken) {
				{
					IconButton(onClick = { onTokenChanged("") }) {
						Icon(Icons.Default.Clear, contentDescription = "Use fixed number")
					}
				}
			} else null,
			supportingText = if (boolUsingToken) {
				{
					when {
						doubleResolved != null -> Text("Resolved on this device: ${doubleResolved.toInt()}$stringUnitSuffix")
						objMatchedToken?.boolIsUndefined == true -> Text(
							"Per-device token is ${TokenKeyHelper.UNDEFINED_PLACEHOLDER} — configure it in the Tokens tab.",
							color = MaterialTheme.colorScheme.error
						)
						else -> Text(
							"Token not found or not a valid number — rule will not match until defined.",
							color = MaterialTheme.colorScheme.error
						)
					}
				}
			} else null,
			isError = boolTokenError,
			keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
			singleLine = true,
			modifier = Modifier.weight(1f)
		)
		OutlinedButton(onClick = { boolShowTokenPicker = true }) {
			Text("Token")
		}
	}

	if (boolShowTokenPicker) {
		val listNumberTokens = remember(listAllTokens) {
			listAllTokens.filter { it.enumType == TokenType.NUMBER }
		}
		AlertDialog(
			onDismissRequest = { boolShowTokenPicker = false },
			title = { Text("Select Number Token", fontWeight = FontWeight.Bold) },
			text = {
				Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
					if (listNumberTokens.isEmpty()) {
						Text(
							text = "No Number tokens created yet. Create a Number token (e.g. {max_battery}) in the Tokens tab first.",
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.onSurfaceVariant
						)
					} else {
						LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
							items(listNumberTokens, key = { it.stringId }) { objTok ->
								val stringValLabel = if (objTok.boolIsUndefined) {
									TokenKeyHelper.UNDEFINED_PLACEHOLDER
								} else {
									objTok.stringTextValue.ifBlank { "0" }
								}
								Column(
									modifier = Modifier
										.fillMaxWidth()
										.clickable {
											onTokenChanged(objTok.getPlaceholder())
											boolShowTokenPicker = false
										}
										.padding(vertical = 10.dp, horizontal = 4.dp)
								) {
									Text(
										text = "${objTok.stringDisplayName} (${objTok.getPlaceholder()})",
										style = MaterialTheme.typography.bodyLarge,
										fontWeight = FontWeight.SemiBold
									)
									Text(
										text = "Current value: $stringValLabel" + if (objTok.boolPerDevice) " • Per-Device" else "",
										style = MaterialTheme.typography.bodySmall,
										color = if (objTok.boolIsUndefined) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
									)
								}
								HorizontalDivider()
							}
						}
					}
				}
			},
			confirmButton = {
				if (boolUsingToken) {
					TextButton(
						onClick = {
							onTokenChanged("")
							boolShowTokenPicker = false
						}
					) {
						Text("Use Fixed Number")
					}
				}
			},
			dismissButton = {
				TextButton(onClick = { boolShowTokenPicker = false }) {
					Text("Cancel")
				}
			}
		)
	}
}

/**
 * Picker dialog for selecting a [TokenType.TIME] token (e.g. `{time_day_start}`) or clearing back to a fixed clock time.
 */
@Composable
private fun TimeTokenPickerDialog(
	listAllTokens: List<UserToken>,
	stringCurrentToken: String,
	onDismiss: () -> Unit,
	onSelectToken: (String) -> Unit
) {
	val listTimeTokens = remember(listAllTokens) {
		listAllTokens.filter { it.enumType == TokenType.TIME }
	}
	AlertDialog(
		onDismissRequest = onDismiss,
		title = { Text("Select Time Token", fontWeight = FontWeight.Bold) },
		text = {
			Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
				if (listTimeTokens.isEmpty()) {
					Text(
						text = "No Time tokens created yet. Create a Time token (e.g. {time_day_start}) in the Tokens tab first.",
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				} else {
					LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
						items(listTimeTokens, key = { it.stringId }) { objTok ->
							val stringValLabel = if (objTok.boolIsUndefined) {
								TokenKeyHelper.UNDEFINED_PLACEHOLDER
							} else {
								objTok.stringTextValue.ifBlank { "(unset)" }
							}
							Column(
								modifier = Modifier
									.fillMaxWidth()
									.clickable { onSelectToken(objTok.getPlaceholder()) }
									.padding(vertical = 10.dp, horizontal = 4.dp)
							) {
								Text(
									text = "${objTok.stringDisplayName} (${objTok.getPlaceholder()})",
									style = MaterialTheme.typography.bodyLarge,
									fontWeight = FontWeight.SemiBold
								)
								Text(
									text = "Current value: $stringValLabel" + if (objTok.boolPerDevice) " • Per-Device" else "",
									style = MaterialTheme.typography.bodySmall,
									color = if (objTok.boolIsUndefined) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
								)
							}
							HorizontalDivider()
						}
					}
				}
			}
		},
		confirmButton = {
			if (stringCurrentToken.isNotBlank()) {
				TextButton(onClick = { onSelectToken("") }) {
					Text("Use Fixed Time")
				}
			}
		},
		dismissButton = {
			TextButton(onClick = onDismiss) {
				Text("Cancel")
			}
		}
	)
}
