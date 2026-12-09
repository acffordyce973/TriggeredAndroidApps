package com.antigravity.triggeredactions.ui.dialogs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredcore.model.TokenType

private data class TokenDocEntry(
	val stringCategory: String,
	val stringToken: String,
	val stringDescription: String,
	val stringExampleOutput: String
)

private data class TokenTemplateExample(
	val stringTitle: String,
	val stringTemplate: String,
	val stringRenderedPreview: String
)

private enum class TokenRefSortMode(val stringLabel: String) {
	CATEGORY("Category"),
	ALPHA_ASC("A–Z"),
	ALPHA_DESC("Z–A")
}

/**
 * Nearly full-screen modal reference dialog documenting every supported `{context}` token,
 * its live output across triggers, and concrete copyable/insertable template examples.
 *
 * @param onDismiss Dismiss callback.
 * @param onInsertToken Optional callback invoked when the user taps a token pill to insert it directly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TokenReferenceDialog(
	onDismiss: () -> Unit,
	onInsertToken: ((String) -> Unit)? = null
) {
	val objContext = LocalContext.current
	val listCustomTokens by ActionsRepository.getInstance(objContext).flowUserTokens.collectAsStateWithLifecycle()
	var stringSearch by remember { mutableStateOf("") }
	var enumSortMode by remember { mutableStateOf(TokenRefSortMode.CATEGORY) }
	var boolShowSortMenu by remember { mutableStateOf(false) }

	val listCustomEntries = remember(listCustomTokens) {
		listCustomTokens.flatMap { objTok ->
			val stringPerDeviceTag = if (objTok.boolPerDevice) " • Per-Device" else ""
			val objPrimary = TokenDocEntry(
				stringCategory = "Custom Tokens (Your Variables)",
				stringToken = objTok.getPlaceholder(),
				stringDescription = "${objTok.stringDisplayName} (${objTok.enumType.stringLabel}$stringPerDeviceTag)",
				stringExampleOutput = objTok.getDisplaySummary(listCustomTokens)
			)
			if (objTok.enumType == TokenType.GEOFENCE) {
				listOf(
					objPrimary,
					TokenDocEntry(
						stringCategory = "Custom Tokens (Your Variables)",
						stringToken = "{${objTok.stringKey}.lat}",
						stringDescription = "${objTok.stringDisplayName} latitude",
						stringExampleOutput = if (objTok.boolIsUndefined) "[undefined]" else (objTok.objGeofence?.doubleLatitude?.toString() ?: "0.0")
					),
					TokenDocEntry(
						stringCategory = "Custom Tokens (Your Variables)",
						stringToken = "{${objTok.stringKey}.lng}",
						stringDescription = "${objTok.stringDisplayName} longitude",
						stringExampleOutput = if (objTok.boolIsUndefined) "[undefined]" else (objTok.objGeofence?.doubleLongitude?.toString() ?: "0.0")
					)
				)
			} else if (objTok.enumType == TokenType.LIST) {
				listOf(
					objPrimary,
					TokenDocEntry(
						stringCategory = "Custom Tokens (Your Variables)",
						stringToken = "{${objTok.stringKey}.count}",
						stringDescription = "Item count in ${objTok.stringDisplayName}",
						stringExampleOutput = if (objTok.boolIsUndefined) "0" else objTok.listValues.size.toString()
					)
				)
			} else {
				listOf(objPrimary)
			}
		}
	}

	val listBuiltInTokens = remember {
		listOf(
			// App & Set Metadata
			TokenDocEntry(
				"App & Set Metadata",
				"{app_name}",
				"Display name of this application.",
				"\"Triggered Device Actions\""
			),
			TokenDocEntry(
				"App & Set Metadata",
				"{app_version}",
				"Installed version of this application prefixed with 'v'.",
				"\"v1.7.0\""
			),
			TokenDocEntry(
				"App & Set Metadata",
				"{set_name}",
				"Name of the Action Set that is currently executing.",
				"\"Low Battery Alert\", \"Morning Home: Loud & DnD Off\""
			),
			TokenDocEntry(
				"App & Set Metadata",
				"{set_description}",
				"Description configured on the executing Action Set.",
				"\"Sends a Discord warning when battery drops to 20%.\""
			),
			// Trigger Event Details
			TokenDocEntry(
				"Trigger Event",
				"{trigger}",
				"Full human-readable summary of the event that fired.",
				"\"Charger Connected (AC)\", \"Battery at 20%\", \"Notification from Messages\""
			),
			TokenDocEntry(
				"Trigger Event",
				"{trigger_type}",
				"Human-readable category name of the trigger that fired.",
				"\"Geofence Location\", \"Charging\", \"Battery Status\", \"Bluetooth Connected\", \"Incoming Phone Call\", \"Notification Dismissed\""
			),
			TokenDocEntry(
				"Trigger Event",
				"{trigger_option}",
				"Live primary option or sub-state observed when the trigger fired (works even when the rule is set to Any).",
				"Charging: \"AC\", \"USB\", \"WIRELESS\", \"Unplugged\" • Battery: \"20%\" • Geofence: \"Home\" • Mobile Data: \"Not Roaming\" / \"Roaming\" • Notification: \"Messages\" • Dismissed: \"USER_DISMISSED\" • Call: \"Missed\" / \"Rejected\" • Media: \"com.spotify.music\""
			),
			TokenDocEntry(
				"Trigger Event",
				"{trigger_filter}",
				"Live value for the trigger's secondary filter or target.",
				"Wi-Fi: \"HomeWiFi\" • Bluetooth: \"Pixel Buds\" • Geofence: \"Entered\" / \"Exited\" • Calls: \"Alice\" • Media: \"Song - Artist\" • Notification/SMS: matched OTP or title"
			),
			TokenDocEntry(
				"Trigger Event",
				"{trigger_title}",
				"Primary heading or sender of the triggering item.",
				"Notification title, caller/contact name (\"Alice\"), media track title, Wi-Fi SSID, or geofence name."
			),
			TokenDocEntry(
				"Trigger Event",
				"{trigger_text}",
				"Full body text or secondary content of the triggering item.",
				"Full notification body text, incoming SMS message body, or media artist name."
			),
			TokenDocEntry(
				"Trigger Event",
				"{trigger_source}",
				"Technical source identifier for the event.",
				"App package (\"com.google.android.apps.messaging\"), phone number (\"+447700900123\"), or Bluetooth MAC address."
			),
			TokenDocEntry(
				"Trigger Event",
				"{trigger_source:name}",
				"Human-readable app name (or contact name) for {trigger_source} instead of the raw package name. Alias: {trigger_source_name}.",
				"\"Messages\" instead of \"com.google.android.apps.messaging\", or \"WhatsApp\" instead of \"com.whatsapp\"."
			),
			TokenDocEntry(
				"Trigger Event",
				"{trigger_match}",
				"Extracted OTP passcode, regex match, or triggering battery percentage.",
				"\"849201\", \"G4K-912\", \"20%\""
			),
			TokenDocEntry(
				"Trigger Event",
				"{trigger_match_1}..{trigger_match_5}",
				"Individual regex capture groups (1 through 5) when using Regex match mode.",
				"Pattern \"Order #([A-Z0-9-]+)\" -> {trigger_match_1} = \"AZ-99412\""
			),
			// Live Device State
			TokenDocEntry(
				"Live Device State (Works on Any Trigger)",
				"{device_battery}",
				"Current battery percentage of the device.",
				"\"84%\""
			),
			TokenDocEntry(
				"Live Device State (Works on Any Trigger)",
				"{device_charging}",
				"Current power/charger state of the device.",
				"\"AC\", \"USB\", \"WIRELESS\", \"DOCK\", or \"Discharging\""
			),
			TokenDocEntry(
				"Live Device State (Works on Any Trigger)",
				"{device_wifi}",
				"Currently connected Wi-Fi SSID, or \"Disconnected\".",
				"\"HomeWiFi\" or \"Disconnected\""
			),
			TokenDocEntry(
				"Live Device State (Works on Any Trigger)",
				"{device_bt}",
				"Currently connected Bluetooth device name(s), or \"None\".",
				"\"Pixel Buds, Car Audio\" or \"None\""
			),
			TokenDocEntry(
				"Live Device State (Works on Any Trigger)",
				"{device_location}",
				"Active saved geofence name(s) the device is inside, or \"Outside\".",
				"\"Home\" or \"Outside\""
			),
			TokenDocEntry(
				"Live Device State (Works on Any Trigger)",
				"{device_app}",
				"Package name of the currently open foreground app (useful in OS App Info activity actions).",
				"\"com.android.chrome\""
			),
			TokenDocEntry(
				"Live Device State (Works on Any Trigger)",
				"{device_app:name}",
				"Human-readable app name of the currently open foreground app. Alias: {device_app_name}.",
				"\"Chrome\" instead of \"com.android.chrome\""
			),
			TokenDocEntry(
				"Live Device State (Works on Any Trigger)",
				"{device_dnd}",
				"Current Do Not Disturb mode.",
				"\"Off\", \"Priority\", \"Alarms\", \"Total Silence\""
			),
			// Action Output & Timestamps
			TokenDocEntry(
				"Action Output & Time",
				"{action_upload_url}",
				"URL returned by a preceding ShareX Upload action in the same Action Set.",
				"\"https://example.com/Shared/?view=abc123\""
			),
			TokenDocEntry(
				"Action Output & Time",
				"{date}",
				"Current date in ISO format (yyyy-MM-dd).",
				"\"2026-11-29\""
			),
			TokenDocEntry(
				"Action Output & Time",
				"{time}",
				"Current 24-hour clock time (HH:mm:ss).",
				"\"14:35:08\""
			),
			TokenDocEntry(
				"Action Output & Time",
				"{datetime}",
				"Compact filename-safe timestamp (yyyyMMdd_HHmmss).",
				"\"20261129_143508\""
			)
		)
	}

	val listExamples = remember {
		listOf(
			TokenTemplateExample(
				stringTitle = "Plugged In Notification (Any Charger)",
				stringTemplate = "[{set_name}] Plugged into {trigger_option} at {device_battery} ({device_location})",
				stringRenderedPreview = "[Charge Logger] Plugged into AC at 42% (Home)"
			),
			TokenTemplateExample(
				stringTitle = "Low Battery Discord Webhook",
				stringTemplate = "**{set_name}**: {trigger_type} hit **{trigger_option}** (Wi-Fi: {device_wifi}, Power: {device_charging})",
				stringRenderedPreview = "**Low Battery**: Battery Status hit **15%** (Wi-Fi: HomeWiFi, Power: Discharging)"
			),
			TokenTemplateExample(
				stringTitle = "OTP Notification to Discord",
				stringTemplate = "Code: **`{trigger_match}`**\nApp: {trigger_option} — {trigger_title}\n{trigger_text}",
				stringRenderedPreview = "Code: **849201**\nApp: Messages — Steam\nYour Steam Guard code is 849201."
			),
			TokenTemplateExample(
				stringTitle = "Geofence Arrival / Departure Log",
				stringTemplate = "{trigger_filter} **{trigger_option}** at {time} (Battery {device_battery})",
				stringRenderedPreview = "Entered **Home** at 18:12:04 (Battery 67%)"
			)
		)
	}

	val listAllTokens = remember(listCustomEntries, listBuiltInTokens) {
		listCustomEntries + listBuiltInTokens
	}

	val listFiltered = remember(stringSearch, listAllTokens) {
		val stringQuery = stringSearch.trim()
		if (stringQuery.isEmpty()) listAllTokens
		else listAllTokens.filter {
			it.stringToken.contains(stringQuery, ignoreCase = true) ||
				it.stringDescription.contains(stringQuery, ignoreCase = true) ||
				it.stringExampleOutput.contains(stringQuery, ignoreCase = true) ||
				it.stringCategory.contains(stringQuery, ignoreCase = true)
		}
	}

	val mapGrouped = remember(listFiltered, enumSortMode) {
		when (enumSortMode) {
			TokenRefSortMode.CATEGORY -> listFiltered.groupBy { it.stringCategory }
			TokenRefSortMode.ALPHA_ASC -> mapOf(
				"All Tokens (A–Z)" to listFiltered.sortedBy { it.stringToken.lowercase() }
			)
			TokenRefSortMode.ALPHA_DESC -> mapOf(
				"All Tokens (Z–A)" to listFiltered.sortedByDescending { it.stringToken.lowercase() }
			)
		}
	}

	Dialog(
		onDismissRequest = onDismiss,
		properties = DialogProperties(usePlatformDefaultWidth = false)
	) {
		Surface(
			modifier = Modifier.fillMaxSize().padding(12.dp),
			shape = RoundedCornerShape(20.dp),
			color = MaterialTheme.colorScheme.background,
			tonalElevation = 6.dp
		) {
			Scaffold(
				topBar = {
					TopAppBar(
						title = {
							Column {
								Text("Token Reference & Examples", fontWeight = FontWeight.Bold)
								Text(
									text = if (onInsertToken != null) "Tap any token chip to insert it" else "Tap any token chip to copy it",
									style = MaterialTheme.typography.labelSmall,
									color = MaterialTheme.colorScheme.onSurfaceVariant
								)
							}
						},
						actions = {
							IconButton(onClick = onDismiss) {
								Icon(Icons.Default.Close, contentDescription = "Close")
							}
						}
					)
				}
			) { innerPadding ->
				LazyColumn(
					modifier = Modifier.fillMaxSize().padding(innerPadding),
					contentPadding = PaddingValues(16.dp),
					verticalArrangement = Arrangement.spacedBy(12.dp)
				) {
					item(key = "search_bar") {
						Row(
							modifier = Modifier.fillMaxWidth(),
							horizontalArrangement = Arrangement.spacedBy(8.dp),
							verticalAlignment = Alignment.CenterVertically
						) {
							OutlinedTextField(
								value = stringSearch,
								onValueChange = { stringSearch = it },
								placeholder = { Text("Search tokens (e.g. battery, match, wifi)...") },
								leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
								trailingIcon = {
									if (stringSearch.isNotEmpty()) {
										IconButton(onClick = { stringSearch = "" }) {
											Icon(Icons.Default.Clear, contentDescription = "Clear")
										}
									}
								},
								singleLine = true,
								modifier = Modifier.weight(1f)
							)
							Box {
								AssistChip(
									onClick = { boolShowSortMenu = true },
									leadingIcon = {
										Icon(
											Icons.AutoMirrored.Filled.Sort,
											contentDescription = "Sort",
											modifier = Modifier.size(16.dp)
										)
									},
									label = { Text(enumSortMode.stringLabel) }
								)
								DropdownMenu(
									expanded = boolShowSortMenu,
									onDismissRequest = { boolShowSortMenu = false }
								) {
									TokenRefSortMode.entries.forEach { enumMode ->
										DropdownMenuItem(
											text = {
												Text(
													text = enumMode.stringLabel,
													fontWeight = if (enumSortMode == enumMode) FontWeight.Bold else FontWeight.Normal
												)
											},
											onClick = {
												enumSortMode = enumMode
												boolShowSortMenu = false
											}
										)
									}
								}
							}
						}
					}

					mapGrouped.forEach { (stringCategory, listEntries) ->
						item(key = "cat_$stringCategory") {
							Text(
								text = stringCategory,
								style = MaterialTheme.typography.titleMedium,
								fontWeight = FontWeight.Bold,
								color = MaterialTheme.colorScheme.primary,
								modifier = Modifier.padding(top = 4.dp)
							)
						}

						items(listEntries, key = { "tok_${it.stringToken}" }) { objEntry ->
							Card(
								modifier = Modifier.fillMaxWidth(),
								colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
							) {
								Column(
									modifier = Modifier.fillMaxWidth().padding(12.dp),
									verticalArrangement = Arrangement.spacedBy(6.dp)
								) {
									Row(
										modifier = Modifier.fillMaxWidth(),
										horizontalArrangement = Arrangement.SpaceBetween,
										verticalAlignment = Alignment.CenterVertically
									) {
										SuggestionChip(
											onClick = {
												val stringCleanToken = objEntry.stringToken.substringBefore("..")
												if (onInsertToken != null) {
													onInsertToken(stringCleanToken)
													onDismiss()
												} else {
													copyToClipboard(objContext, stringCleanToken)
												}
											},
											label = {
												Text(
													text = objEntry.stringToken,
													fontFamily = FontFamily.Monospace,
													fontWeight = FontWeight.Bold
												)
											},
											colors = SuggestionChipDefaults.suggestionChipColors(
												containerColor = MaterialTheme.colorScheme.primaryContainer
											)
										)
										IconButton(
											onClick = {
												val stringCleanToken = objEntry.stringToken.substringBefore("..")
												copyToClipboard(objContext, stringCleanToken)
											}
										) {
											Icon(Icons.Default.ContentCopy, contentDescription = "Copy Token")
										}
									}
									Text(
										text = objEntry.stringDescription,
										style = MaterialTheme.typography.bodySmall
									)
									Text(
										text = "Example output: ${objEntry.stringExampleOutput}",
										style = MaterialTheme.typography.labelSmall,
										color = MaterialTheme.colorScheme.onSurfaceVariant
									)
								}
							}
						}
					}

					if (stringSearch.isBlank()) {
						item(key = "examples_header") {
							HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
							Text(
								text = "Complete Template Examples",
								style = MaterialTheme.typography.titleMedium,
								fontWeight = FontWeight.Bold,
								color = MaterialTheme.colorScheme.primary
							)
						}

						items(listExamples, key = { "ex_${it.stringTitle}" }) { objEx ->
							Card(
								modifier = Modifier.fillMaxWidth(),
								colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
							) {
								Column(
									modifier = Modifier.fillMaxWidth().padding(12.dp),
									verticalArrangement = Arrangement.spacedBy(6.dp)
								) {
									Row(
										modifier = Modifier.fillMaxWidth(),
										horizontalArrangement = Arrangement.SpaceBetween,
										verticalAlignment = Alignment.CenterVertically
									) {
										Text(
											text = objEx.stringTitle,
											style = MaterialTheme.typography.titleSmall,
											fontWeight = FontWeight.Bold,
											modifier = Modifier.weight(1f)
										)
										IconButton(onClick = { copyToClipboard(objContext, objEx.stringTemplate) }) {
											Icon(Icons.Default.ContentCopy, contentDescription = "Copy Template")
										}
									}
									Text(
										text = objEx.stringTemplate,
										style = MaterialTheme.typography.bodySmall,
										fontFamily = FontFamily.Monospace
									)
									Text(
										text = "Output -> ${objEx.stringRenderedPreview}",
										style = MaterialTheme.typography.labelSmall,
										color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
									)
								}
							}
						}
					}

					item { Spacer(modifier = Modifier.height(16.dp)) }
				}
			}
		}
	}
}

private fun copyToClipboard(objContext: Context, stringValue: String) {
	val objClip = objContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
	objClip?.setPrimaryClip(ClipData.newPlainText("Token", stringValue))
	Toast.makeText(objContext, "Copied $stringValue", Toast.LENGTH_SHORT).show()
}
