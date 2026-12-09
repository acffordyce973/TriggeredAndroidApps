package com.antigravity.triggeredcore.ui.tokens

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import java.util.Calendar
import java.util.Locale
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Webhook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.ui.state.ToggleableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.antigravity.triggeredcore.model.CoreGeofenceData
import com.antigravity.triggeredcore.model.CoreListItemKind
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
import com.antigravity.triggeredcore.ui.components.InteractiveGeofenceMap
import com.antigravity.triggeredcore.ui.components.PlaceholderHintTextField
import com.google.android.gms.location.LocationServices
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

// ---- Token Sort Options ----

/**
 * Ordering options for the shared Tokens & Variables tab.
 */
enum class TokenSortOption(val stringLabel: String) {
	NAME_ASC("Name (A–Z)"),
	NAME_DESC("Name (Z–A)"),
	KEY_ASC("Key (A–Z)"),
	TYPE_THEN_NAME("Type"),
	NEEDS_SETUP_FIRST("Needs Setup First")
}


// ---- Tokens Tab ----

/**
 * Shared Tokens & Variables management tab supporting typed, reusable `{token}` definitions
 * with optional per-device scoping (`[undefined]` on cross-device import).
 *
 * @param listTokens Current list of user-defined tokens.
 * @param setSupportedTypes Token types enabled by the host app (e.g. all 7 for Actions, Geofence/Text/Number/FilePath for Wallpaper).
 * @param isTokenValidOnDevice Optional validator returning false when a token (such as a system sound URI) is missing on the current device.
 * @param onSaveToken Invoked when a token is created or edited.
 * @param onDeleteToken Invoked when a token is deleted by `stringId`.
 * @param onExtraHeaderContent Optional extra composable rendered above the token list (e.g. cross-app geofence import button).
 */
@Composable
fun CoreTokensTab(
	listTokens: List<UserToken>,
	setSupportedTypes: Set<TokenType> = TokenType.entries.toSet(),
	setSupportedListKinds: Set<CoreListItemKind> = CoreListItemKind.entries.toSet(),
	listInstalledApps: List<Pair<String, String>> = emptyList(),
	isTokenValidOnDevice: (UserToken) -> Boolean = { !it.boolIsUndefined },
	onSaveToken: (UserToken) -> Unit,
	onDeleteToken: (String) -> Unit,
	onExtraHeaderContent: (@Composable () -> Unit)? = null
) {
	var enumSelectedFilter by remember { mutableStateOf<TokenType?>(null) }
	var boolFilterNeedsAttention by remember { mutableStateOf(false) }
	var enumSortOption by remember { mutableStateOf(TokenSortOption.NAME_ASC) }
	var boolShowSortMenu by remember { mutableStateOf(false) }
	var objEditingToken by remember { mutableStateOf<UserToken?>(null) }
	var boolShowCreateDialog by remember { mutableStateOf(false) }
	var objConfirmDelete by remember { mutableStateOf<UserToken?>(null) }

	val listAttentionTokens = remember(listTokens) {
		listTokens.filter { it.boolIsUndefined || !isTokenValidOnDevice(it) }
	}

	val listFilteredTokens = remember(listTokens, enumSelectedFilter, boolFilterNeedsAttention, enumSortOption) {
		val listFiltered = listTokens.filter { objToken ->
			val boolTypeOk = enumSelectedFilter == null || objToken.enumType == enumSelectedFilter
			val boolAttentionOk = !boolFilterNeedsAttention || objToken.boolIsUndefined || !isTokenValidOnDevice(objToken)
			boolTypeOk && boolAttentionOk
		}
		when (enumSortOption) {
			TokenSortOption.NAME_ASC -> listFiltered.sortedBy { it.stringDisplayName.lowercase(Locale.US) }
			TokenSortOption.NAME_DESC -> listFiltered.sortedByDescending { it.stringDisplayName.lowercase(Locale.US) }
			TokenSortOption.KEY_ASC -> listFiltered.sortedBy { it.stringKey.lowercase(Locale.US) }
			TokenSortOption.TYPE_THEN_NAME -> listFiltered.sortedWith(
				compareBy<UserToken> { it.enumType.stringLabel }.thenBy { it.stringDisplayName.lowercase(Locale.US) }
			)
			TokenSortOption.NEEDS_SETUP_FIRST -> listFiltered.sortedWith(
				compareByDescending<UserToken> { it.boolIsUndefined || !isTokenValidOnDevice(it) }
					.thenBy { it.stringDisplayName.lowercase(Locale.US) }
			)
		}
	}

	Scaffold(
		floatingActionButton = {
			FloatingActionButton(onClick = { boolShowCreateDialog = true }) {
				Icon(Icons.Default.Add, contentDescription = "Add Token")
			}
		}
	) { objPadding ->
		LazyColumn(
			modifier = Modifier
				.fillMaxSize()
				.padding(objPadding),
			contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
			verticalArrangement = Arrangement.spacedBy(12.dp)
		) {
			item(key = "tokens_header") {
				Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
					Row(
						modifier = Modifier.fillMaxWidth(),
						horizontalArrangement = Arrangement.SpaceBetween,
						verticalAlignment = Alignment.CenterVertically
					) {
						Text(
							text = "Tokens & Variables",
							style = MaterialTheme.typography.titleLarge,
							fontWeight = FontWeight.Bold
						)
						Box {
							AssistChip(
								onClick = { boolShowSortMenu = true },
								leadingIcon = {
									Icon(
										Icons.AutoMirrored.Filled.Sort,
										contentDescription = "Sort Tokens",
										modifier = Modifier.size(16.dp)
									)
								},
								label = { Text(enumSortOption.stringLabel) }
							)
							DropdownMenu(
								expanded = boolShowSortMenu,
								onDismissRequest = { boolShowSortMenu = false }
							) {
								TokenSortOption.entries.forEach { enumOption ->
									DropdownMenuItem(
										text = {
											Text(
												text = enumOption.stringLabel,
												fontWeight = if (enumSortOption == enumOption) FontWeight.Bold else FontWeight.Normal
											)
										},
										onClick = {
											enumSortOption = enumOption
											boolShowSortMenu = false
										}
									)
								}
							}
						}
					}
					Text(
						text = "Define reusable {tokens} for Geofences, Time/Date, Sounds, Webhooks, ShareX, Text, Numbers, Paths, and Token Groups. Mark a token as Per-Device to reset it to [undefined] when importing onto a new device.",
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				}
			}

			if (listAttentionTokens.isNotEmpty()) {
				item(key = "tokens_attention_banner") {
					Card(
						colors = CardDefaults.cardColors(
							containerColor = MaterialTheme.colorScheme.errorContainer
						),
						modifier = Modifier.fillMaxWidth()
					) {
						Column(
							modifier = Modifier.padding(14.dp),
							verticalArrangement = Arrangement.spacedBy(6.dp)
						) {
							Row(
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(8.dp)
							) {
								Icon(
									Icons.Default.Warning,
									contentDescription = null,
									tint = MaterialTheme.colorScheme.onErrorContainer
								)
								Text(
									text = "${listAttentionTokens.size} token(s) need configuration on this device",
									style = MaterialTheme.typography.titleSmall,
									fontWeight = FontWeight.SemiBold,
									color = MaterialTheme.colorScheme.onErrorContainer
								)
							}
							Text(
								text = listAttentionTokens.joinToString(", ") { it.getPlaceholder() },
								style = MaterialTheme.typography.bodySmall,
								fontFamily = FontFamily.Monospace,
								color = MaterialTheme.colorScheme.onErrorContainer
							)
							Text(
								text = "Tap Edit on each highlighted token below to set its value for this device.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onErrorContainer
							)
						}
					}
				}
			}

			if (onExtraHeaderContent != null) {
				item(key = "tokens_extra_header") {
					onExtraHeaderContent()
				}
			}

			item(key = "tokens_filter_chips") {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.horizontalScroll(rememberScrollState()),
					horizontalArrangement = Arrangement.spacedBy(8.dp)
				) {
					FilterChip(
						selected = enumSelectedFilter == null && !boolFilterNeedsAttention,
						onClick = {
							enumSelectedFilter = null
							boolFilterNeedsAttention = false
						},
						label = { Text("All (${listTokens.size})") }
					)
					if (listAttentionTokens.isNotEmpty()) {
						FilterChip(
							selected = boolFilterNeedsAttention,
							onClick = { boolFilterNeedsAttention = !boolFilterNeedsAttention },
							label = { Text("Needs Setup (${listAttentionTokens.size})") }
						)
					}
					TokenType.entries.filter { it in setSupportedTypes }.forEach { enumType ->
						val intCount = listTokens.count { it.enumType == enumType }
						FilterChip(
							selected = enumSelectedFilter == enumType,
							onClick = {
								enumSelectedFilter = if (enumSelectedFilter == enumType) null else enumType
							},
							label = { Text("${enumType.stringLabel} ($intCount)") }
						)
					}
				}
			}

			if (listFilteredTokens.isEmpty()) {
				item(key = "tokens_empty") {
					Card(
						modifier = Modifier.fillMaxWidth(),
						colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
					) {
						Column(
							modifier = Modifier.padding(20.dp),
							verticalArrangement = Arrangement.spacedBy(6.dp)
						) {
							Text(
								text = if (listTokens.isEmpty()) "No custom tokens yet" else "No tokens match this filter",
								style = MaterialTheme.typography.titleMedium,
								fontWeight = FontWeight.SemiBold
							)
							Text(
								text = "Tap + to add a token such as {home} (Geofence) or {device_name} (Text).",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
					}
				}
			} else {
				items(listFilteredTokens, key = { it.stringId }) { objToken ->
					val boolNeedsSetup = objToken.boolIsUndefined || !isTokenValidOnDevice(objToken)
					UserTokenCard(
						objToken = objToken,
						listAllTokens = listTokens,
						boolNeedsSetup = boolNeedsSetup,
						onDuplicate = {
							val setKeys = listTokens.map { TokenKeyHelper.normalizeTokenKey(it.stringKey) }.toSet()
							val stringNewKey = TokenKeyHelper.generateUniqueKey("${objToken.stringKey}_copy", setKeys)
							val objCopy = objToken.copy(
								stringId = java.util.UUID.randomUUID().toString(),
								stringKey = stringNewKey,
								stringDisplayName = "${objToken.stringDisplayName} (Copy)"
							)
							onSaveToken(objCopy)
						},
						onEdit = { objEditingToken = objToken },
						onDelete = { objConfirmDelete = objToken }
					)
				}
			}
		}
	}

	if (boolShowCreateDialog) {
		UserTokenEditDialog(
			objInitialToken = null,
			setSupportedTypes = setSupportedTypes,
			setSupportedListKinds = setSupportedListKinds,
			listAllTokens = listTokens,
			listInstalledApps = listInstalledApps,
			setExistingKeys = listTokens.map { TokenKeyHelper.normalizeTokenKey(it.stringKey) }.toSet(),
			onDismiss = { boolShowCreateDialog = false },
			onSave = { objSaved ->
				onSaveToken(objSaved)
				boolShowCreateDialog = false
			}
		)
	}

	objEditingToken?.let { objTarget ->
		UserTokenEditDialog(
			objInitialToken = objTarget,
			setSupportedTypes = setSupportedTypes,
			setSupportedListKinds = setSupportedListKinds,
			listAllTokens = listTokens,
			listInstalledApps = listInstalledApps,
			setExistingKeys = listTokens
				.filter { it.stringId != objTarget.stringId }
				.map { TokenKeyHelper.normalizeTokenKey(it.stringKey) }
				.toSet(),
			onDismiss = { objEditingToken = null },
			onSave = { objSaved ->
				onSaveToken(objSaved)
				objEditingToken = null
			}
		)
	}

	objConfirmDelete?.let { objTarget ->
		AlertDialog(
			onDismissRequest = { objConfirmDelete = null },
			title = { Text("Delete ${objTarget.getPlaceholder()}?") },
			text = {
				Text("Any sets referencing ${objTarget.getPlaceholder()} (${objTarget.stringDisplayName}) will no longer resolve this token.")
			},
			confirmButton = {
				TextButton(
					onClick = {
						onDeleteToken(objTarget.stringId)
						objConfirmDelete = null
					}
				) {
					Text("Delete", color = MaterialTheme.colorScheme.error)
				}
			},
			dismissButton = {
				TextButton(onClick = { objConfirmDelete = null }) {
					Text("Cancel")
				}
			}
		)
	}
}


// ---- Token Card ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserTokenCard(
	objToken: UserToken,
	listAllTokens: List<UserToken>,
	boolNeedsSetup: Boolean,
	onDuplicate: () -> Unit,
	onEdit: () -> Unit,
	onDelete: () -> Unit
) {
	Card(
		modifier = Modifier.fillMaxWidth(),
		colors = if (boolNeedsSetup) {
			CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f))
		} else {
			CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
		}
	) {
		Column(
			modifier = Modifier.padding(14.dp),
			verticalArrangement = Arrangement.spacedBy(8.dp)
		) {
			Row(
				modifier = Modifier.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.SpaceBetween
			) {
				Row(
					modifier = Modifier.weight(1f),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(10.dp)
				) {
					Icon(
						imageVector = getTokenTypeIcon(objToken.enumType),
						contentDescription = null,
						tint = if (boolNeedsSetup) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
					)
					Column(modifier = Modifier.weight(1f)) {
						Text(
							text = objToken.stringDisplayName,
							style = MaterialTheme.typography.titleMedium,
							fontWeight = FontWeight.SemiBold,
							maxLines = 1,
							overflow = TextOverflow.Ellipsis
						)
						Text(
							text = objToken.getPlaceholder(),
							style = MaterialTheme.typography.labelLarge,
							fontFamily = FontFamily.Monospace,
							color = MaterialTheme.colorScheme.primary
						)
					}
				}
				Row {
					IconButton(onClick = onDuplicate) {
						Icon(
							Icons.Default.ContentCopy,
							contentDescription = "Duplicate Token",
							tint = MaterialTheme.colorScheme.secondary
						)
					}
					IconButton(onClick = onEdit) {
						Icon(Icons.Default.Edit, contentDescription = "Edit Token")
					}
					IconButton(onClick = onDelete) {
						Icon(
							Icons.Default.Delete,
							contentDescription = "Delete Token",
							tint = MaterialTheme.colorScheme.error
						)
					}
				}
			}

			FlowRow(
				horizontalArrangement = Arrangement.spacedBy(6.dp),
				verticalArrangement = Arrangement.spacedBy(6.dp)
			) {
				TokenBadgeChip(stringLabel = objToken.enumType.stringLabel)
				if (objToken.boolPerDevice) {
					TokenBadgeChip(
						stringLabel = "Per-Device",
						icon = Icons.Default.PhoneAndroid
					)
				}
				if (objToken.boolIsWritable) {
					TokenBadgeChip(
						stringLabel = "Writable",
						icon = Icons.Default.Edit
					)
				}
				if (objToken.boolIsUndefined) {
					TokenBadgeChip(
						stringLabel = TokenKeyHelper.UNDEFINED_PLACEHOLDER,
						boolIsError = true
					)
				} else if (boolNeedsSetup) {
					TokenBadgeChip(
						stringLabel = "Invalid on this device",
						boolIsError = true
					)
				}
			}

			Text(
				text = objToken.getDisplaySummary(listAllTokens),
				style = MaterialTheme.typography.bodySmall,
				color = if (boolNeedsSetup) {
					MaterialTheme.colorScheme.error
				} else {
					MaterialTheme.colorScheme.onSurfaceVariant
				},
				maxLines = 2,
				overflow = TextOverflow.Ellipsis
			)
		}
	}
}

@Composable
private fun TokenBadgeChip(
	stringLabel: String,
	icon: ImageVector? = null,
	boolIsError: Boolean = false
) {
	Surface(
		shape = MaterialTheme.shapes.small,
		color = if (boolIsError) {
			MaterialTheme.colorScheme.error
		} else {
			MaterialTheme.colorScheme.secondaryContainer
		}
	) {
		Row(
			modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(4.dp)
		) {
			if (icon != null) {
				Icon(
					imageVector = icon,
					contentDescription = null,
					modifier = Modifier.size(13.dp),
					tint = if (boolIsError) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondaryContainer
				)
			}
			Text(
				text = stringLabel,
				style = MaterialTheme.typography.labelSmall,
				color = if (boolIsError) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondaryContainer
			)
		}
	}
}

/**
 * Maps each [TokenType] to its Material icon.
 *
 * @param enumType Token type to represent.
 * @return Matching Material [ImageVector].
 */
fun getTokenTypeIcon(enumType: TokenType): ImageVector = when (enumType) {
	TokenType.TEXT -> Icons.Default.TextFields
	TokenType.NUMBER -> Icons.Default.Numbers
	TokenType.TIME -> Icons.Default.Schedule
	TokenType.DATE -> Icons.Default.CalendarToday
	TokenType.DATETIME -> Icons.Default.Event
	TokenType.GEOFENCE -> Icons.Default.LocationOn
	TokenType.SOUND -> Icons.Default.AudioFile
	TokenType.WEBHOOK -> Icons.Default.Webhook
	TokenType.SHAREX -> Icons.Default.CloudUpload
	TokenType.FILE_PATH -> Icons.Default.FolderOpen
	TokenType.LIST -> Icons.AutoMirrored.Filled.FormatListBulleted
}


// ---- Add / Edit User Token Dialog ----

/**
 * Modal editor for creating or modifying a typed [UserToken] with forced-lowercase key generation,
 * reserved-key collision protection, and per-device toggle.
 *
 * @param objInitialToken Existing token to edit, or null to create a new one.
 * @param setSupportedTypes Allowed token types for this app.
 * @param setSupportedListKinds Allowed [CoreListItemKind]s when creating a [TokenType.LIST] token.
 * @param listAllTokens All existing user tokens (used for Geofence list checkboxes).
 * @param listInstalledApps Optional list of `(label, packageName)` pairs for App Package list picking.
 * @param setExistingKeys Normalized keys already in use by other tokens.
 * @param onDismiss Dismiss callback.
 * @param onSave Save callback returning the validated [UserToken].
 */
@OptIn(ExperimentalLayoutApi::class)
@SuppressLint("MissingPermission")
@Composable
fun UserTokenEditDialog(
	objInitialToken: UserToken?,
	setSupportedTypes: Set<TokenType>,
	setSupportedListKinds: Set<CoreListItemKind> = CoreListItemKind.entries.toSet(),
	listAllTokens: List<UserToken> = emptyList(),
	listInstalledApps: List<Pair<String, String>> = emptyList(),
	setExistingKeys: Set<String>,
	onDismiss: () -> Unit,
	onSave: (UserToken) -> Unit
) {
	val objContext = LocalContext.current
	val boolIsEditing = objInitialToken != null

	var enumType by remember {
		mutableStateOf(
			objInitialToken?.enumType
				?: setSupportedTypes.firstOrNull()
				?: TokenType.TEXT
		)
	}
	var stringDisplayName by remember { mutableStateOf(objInitialToken?.stringDisplayName ?: "") }
	var stringKeyInput by remember { mutableStateOf(objInitialToken?.stringKey ?: "") }
	var boolCustomKeyTouched by remember { mutableStateOf(objInitialToken != null) }
	var boolPerDevice by remember { mutableStateOf(objInitialToken?.boolPerDevice ?: false) }
	var boolIsWritable by remember { mutableStateOf(objInitialToken?.boolIsWritable ?: false) }
	val boolCanBeWritable = enumType == TokenType.TEXT ||
		enumType == TokenType.NUMBER ||
		enumType == TokenType.TIME ||
		enumType == TokenType.DATE ||
		enumType == TokenType.DATETIME ||
		enumType == TokenType.FILE_PATH ||
		enumType == TokenType.LIST

	// Text / Number / File Path state
	var stringTextValue by remember { mutableStateOf(objInitialToken?.stringTextValue ?: "") }

	// Geofence state
	var doubleLat by remember { mutableDoubleStateOf(objInitialToken?.objGeofence?.doubleLatitude ?: 51.5074) }
	var doubleLng by remember { mutableDoubleStateOf(objInitialToken?.objGeofence?.doubleLongitude ?: -0.1278) }
	var floatRadius by remember { mutableFloatStateOf(objInitialToken?.objGeofence?.floatRadiusMeters ?: 150f) }
	var stringLatInput by remember { mutableStateOf(doubleLat.toString()) }
	var stringLngInput by remember { mutableStateOf(doubleLng.toString()) }

	// Sound state
	var enumSoundSource by remember {
		mutableStateOf(objInitialToken?.objSound?.enumSourceType ?: CoreSoundSourceType.SYSTEM_RINGTONE)
	}
	var enumRingtoneType by remember {
		mutableStateOf(objInitialToken?.objSound?.enumRingtoneType ?: CoreRingtoneType.NOTIFICATION)
	}
	var stringSoundUriOrPath by remember { mutableStateOf(objInitialToken?.objSound?.stringUriOrPath ?: "") }
	var stringSoundLabel by remember { mutableStateOf(objInitialToken?.objSound?.stringSourceLabel ?: "") }

	// Webhook state
	var enumWebhookType by remember {
		mutableStateOf(objInitialToken?.objWebhook?.enumType ?: CoreWebhookType.DISCORD)
	}
	var stringWebhookUrl by remember { mutableStateOf(objInitialToken?.objWebhook?.stringUrl ?: "") }
	var stringWebhookUsername by remember {
		mutableStateOf(objInitialToken?.objWebhook?.stringDefaultUsername ?: "Triggered Actions")
	}

	// ShareX state
	var stringShareXUrl by remember { mutableStateOf(objInitialToken?.objShareX?.stringRequestUrl ?: "") }
	var enumShareXMethod by remember {
		mutableStateOf(objInitialToken?.objShareX?.enumMethod ?: CoreShareXHttpMethod.POST)
	}
	var stringShareXFormName by remember {
		mutableStateOf(objInitialToken?.objShareX?.stringFileFormName ?: "file")
	}
	var stringShareXResponsePath by remember {
		mutableStateOf(objInitialToken?.objShareX?.stringResponseUrlPath ?: "{response}")
	}
	var mapShareXHeaders by remember {
		mutableStateOf(objInitialToken?.objShareX?.mapHeaders ?: emptyMap())
	}
	var mapShareXArgs by remember {
		mutableStateOf(objInitialToken?.objShareX?.mapArguments ?: emptyMap())
	}
	var stringSxcuPaste by remember { mutableStateOf("") }
	var stringSxcuStatus by remember { mutableStateOf<String?>(null) }

	// List / Array state
	var enumListKind by remember {
		mutableStateOf(
			objInitialToken?.enumListItemKind
				?: setSupportedListKinds.firstOrNull()
				?: CoreListItemKind.TEXT
		)
	}
	var listItems by remember { mutableStateOf(objInitialToken?.listValues ?: emptyList()) }
	var stringNewListItem by remember { mutableStateOf("") }
	var stringAppSearchQuery by remember { mutableStateOf("") }

	val objFolderTreeLauncher = rememberLauncherForActivityResult(
		ActivityResultContracts.OpenDocumentTree()
	) { uriTree ->
		if (uriTree != null) {
			runCatching {
				objContext.contentResolver.takePersistableUriPermission(
					uriTree,
					Intent.FLAG_GRANT_READ_URI_PERMISSION
				)
			}
			val stringUri = uriTree.toString()
			if (stringUri !in listItems) {
				listItems = listItems + stringUri
			}
		}
	}

	// Launchers
	val objRingtoneLauncher = rememberLauncherForActivityResult(
		ActivityResultContracts.StartActivityForResult()
	) { objResult ->
		if (objResult.resultCode == Activity.RESULT_OK) {
			@Suppress("DEPRECATION")
			val uriPicked = objResult.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
			if (uriPicked != null) {
				stringSoundUriOrPath = uriPicked.toString()
				stringSoundLabel = RingtoneManager.getRingtone(objContext, uriPicked)?.getTitle(objContext)
					?: uriPicked.lastPathSegment ?: "System Sound"
			}
		}
	}

	val objAudioFileLauncher = rememberLauncherForActivityResult(
		ActivityResultContracts.OpenDocument()
	) { uriPicked ->
		if (uriPicked != null) {
			runCatching {
				objContext.contentResolver.takePersistableUriPermission(
					uriPicked,
					Intent.FLAG_GRANT_READ_URI_PERMISSION
				)
			}
			val stringResolved = resolveDocumentUriToPath(uriPicked)
			stringSoundUriOrPath = stringResolved
			stringSoundLabel = stringResolved.substringAfterLast('/')
		}
	}

	val objFilePathLauncher = rememberLauncherForActivityResult(
		ActivityResultContracts.OpenDocument()
	) { uriPicked ->
		if (uriPicked != null) {
			stringTextValue = resolveDocumentUriToPath(uriPicked)
		}
	}

	val objSxcuFileLauncher = rememberLauncherForActivityResult(
		ActivityResultContracts.OpenDocument()
	) { uriPicked ->
		if (uriPicked != null) {
			runCatching {
				val stringRaw = objContext.contentResolver.openInputStream(uriPicked)
					?.bufferedReader()?.use { it.readText() } ?: ""
				val objParsed = parseCoreSxcuJson(stringRaw)
				if (objParsed != null) {
					stringShareXUrl = objParsed.stringRequestUrl
					enumShareXMethod = objParsed.enumMethod
					stringShareXFormName = objParsed.stringFileFormName
					stringShareXResponsePath = objParsed.stringResponseUrlPath
					mapShareXHeaders = objParsed.mapHeaders
					mapShareXArgs = objParsed.mapArguments
					stringSxcuStatus = "Imported .sxcu successfully!"
				} else {
					stringSxcuStatus = "Could not parse .sxcu JSON (missing RequestURL)."
				}
			}.onFailure { objEx ->
				stringSxcuStatus = "Error reading .sxcu: ${objEx.message}"
			}
		}
	}

	val stringNormalizedKey = remember(stringDisplayName, stringKeyInput, boolCustomKeyTouched) {
		val stringSource = if (boolCustomKeyTouched) stringKeyInput else stringDisplayName
		TokenKeyHelper.normalizeTokenKey(stringSource)
	}
	val boolReservedError = stringNormalizedKey.isNotBlank() && TokenKeyHelper.isReservedKey(stringNormalizedKey)
	val boolDuplicateError = stringNormalizedKey.isNotBlank() && stringNormalizedKey in setExistingKeys
	val boolCanSave = stringDisplayName.isNotBlank() &&
		stringNormalizedKey.isNotBlank() &&
		!boolReservedError &&
		!boolDuplicateError

	AlertDialog(
		onDismissRequest = onDismiss,
		properties = DialogProperties(usePlatformDefaultWidth = false),
		modifier = Modifier
			.fillMaxWidth(0.95f)
			.padding(vertical = 16.dp),
		title = {
			Text(if (boolIsEditing) "Edit Token" else "New Custom Token")
		},
		text = {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.verticalScroll(rememberScrollState()),
				verticalArrangement = Arrangement.spacedBy(12.dp)
			) {
				if (!boolIsEditing) {
					Text(
						text = "Token Type",
						style = MaterialTheme.typography.labelLarge,
						fontWeight = FontWeight.SemiBold
					)
					FlowRow(
						horizontalArrangement = Arrangement.spacedBy(8.dp),
						verticalArrangement = Arrangement.spacedBy(6.dp)
					) {
						TokenType.entries.filter { it in setSupportedTypes }.forEach { enumCandidate ->
							FilterChip(
								selected = enumType == enumCandidate,
								onClick = {
									enumType = enumCandidate
									if (enumCandidate == TokenType.SOUND && enumSoundSource == CoreSoundSourceType.SYSTEM_RINGTONE) {
										boolPerDevice = true
									}
								},
								label = { Text(enumCandidate.stringLabel) }
							)
						}
					}
					Text(
						text = enumType.stringDescription,
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				}

				PlaceholderHintTextField(
					stringValue = stringDisplayName,
					onValueChange = { stringDisplayName = it },
					stringLabel = "Display Name",
					stringExamplePlaceholder = when (enumType) {
						TokenType.GEOFENCE -> "e.g. Home"
						TokenType.TEXT -> "e.g. Device Name"
						TokenType.NUMBER -> "e.g. Max Battery Limit"
						TokenType.TIME -> "e.g. Time Day Start"
						TokenType.DATE -> "e.g. Trip Start Date"
						TokenType.DATETIME -> "e.g. Appointment Time"
						TokenType.SOUND -> "e.g. Alert Chime"
						TokenType.WEBHOOK -> "e.g. Discord Alerts"
						TokenType.SHAREX -> "e.g. Personal ShareX"
						TokenType.FILE_PATH -> "e.g. Screenshots Folder"
						TokenType.LIST -> "e.g. Medical Centre"
					},
					modifier = Modifier.fillMaxWidth()
				)

				OutlinedTextField(
					value = if (boolCustomKeyTouched) stringKeyInput else stringNormalizedKey,
					onValueChange = {
						boolCustomKeyTouched = true
						stringKeyInput = it.lowercase()
					},
					label = { Text("Token Key (forced lowercase)") },
					supportingText = {
						when {
							boolReservedError -> Text(
								"Reserved built-in token name. Choose a different key.",
								color = MaterialTheme.colorScheme.error
							)
							boolDuplicateError -> Text(
								"Another token already uses {$stringNormalizedKey}.",
								color = MaterialTheme.colorScheme.error
							)
							stringNormalizedKey.isNotBlank() -> Text(
								"Use as: {$stringNormalizedKey}",
								fontFamily = FontFamily.Monospace
							)
							else -> Text("Letters, numbers, and underscores only.")
						}
					},
					isError = boolReservedError || boolDuplicateError,
					singleLine = true,
					modifier = Modifier.fillMaxWidth()
				)

				Card(
					colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
					modifier = Modifier.fillMaxWidth()
				) {
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.padding(horizontal = 12.dp, vertical = 10.dp),
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.SpaceBetween
					) {
						Column(modifier = Modifier.weight(1f)) {
							Text(
								text = "Per-Device Token",
								style = MaterialTheme.typography.titleSmall,
								fontWeight = FontWeight.SemiBold
							)
							Text(
								text = "When imported onto another device, keep {$stringNormalizedKey} but set its value to [undefined] until configured on that device.",
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
						Spacer(Modifier.width(8.dp))
						Switch(
							checked = boolPerDevice,
							onCheckedChange = { boolPerDevice = it }
						)
					}
				}

				if (boolCanBeWritable) {
					Card(
						colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
						modifier = Modifier.fillMaxWidth()
					) {
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.padding(horizontal = 12.dp, vertical = 10.dp),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.SpaceBetween
						) {
							Column(modifier = Modifier.weight(1f)) {
								Text(
									text = "Writable by Actions",
									style = MaterialTheme.typography.titleSmall,
									fontWeight = FontWeight.SemiBold
								)
								Text(
									text = "Allow Action Sets to update {$stringNormalizedKey} at runtime using the Set Token action. Off by default for safety.",
									style = MaterialTheme.typography.bodySmall,
									color = MaterialTheme.colorScheme.onSurfaceVariant
								)
							}
							Spacer(Modifier.width(8.dp))
							Switch(
								checked = boolIsWritable,
								onCheckedChange = { boolIsWritable = it }
							)
						}
					}
				}

				HorizontalDivider()

				// Type-specific value editors
				when (enumType) {
					TokenType.TEXT -> {
						PlaceholderHintTextField(
							stringValue = stringTextValue,
							onValueChange = { stringTextValue = it },
							stringLabel = "Text Value",
							stringExamplePlaceholder = "e.g. {device_name} is in {text_loud} mode for {trigger_option}.",
							boolSingleLine = false,
							intMinLines = 2,
							modifier = Modifier.fillMaxWidth()
						)
						Text(
							text = "Tip: You can nest other custom or system {tokens} inside a Text token.",
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.onSurfaceVariant
						)
					}

					TokenType.NUMBER -> {
						PlaceholderHintTextField(
							stringValue = stringTextValue,
							onValueChange = { stringVal ->
								if (stringVal.isEmpty() || stringVal.matches(Regex("^-?\\d*\\.?\\d*$"))) {
									stringTextValue = stringVal
								}
							},
							stringLabel = "Numeric Value",
							stringExamplePlaceholder = "e.g. 80",
							modifier = Modifier.fillMaxWidth()
						)
					}

					TokenType.TIME -> {
						val pairParsedTime = TokenKeyHelper.parseHourMinute(stringTextValue) ?: (8 to 0)
						Row(
							modifier = Modifier.fillMaxWidth(),
							horizontalArrangement = Arrangement.spacedBy(8.dp),
							verticalAlignment = Alignment.CenterVertically
						) {
							PlaceholderHintTextField(
								stringValue = stringTextValue,
								onValueChange = { stringTextValue = it },
								stringLabel = "Time (24h HH:mm)",
								stringExamplePlaceholder = "e.g. 08:00",
								modifier = Modifier.weight(1f)
							)
							OutlinedButton(
								onClick = {
									TimePickerDialog(
										objContext,
										{ _, intH, intM ->
											stringTextValue = String.format(Locale.US, "%02d:%02d", intH, intM)
										},
										pairParsedTime.first,
										pairParsedTime.second,
										true
									).show()
								}
							) {
								Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
								Spacer(Modifier.width(6.dp))
								Text("Pick")
							}
						}
					}

					TokenType.DATE -> {
						val objCal = remember { Calendar.getInstance() }
						val listDateParts = stringTextValue.trim().split("-")
						val intInitYear = listDateParts.getOrNull(0)?.toIntOrNull() ?: objCal.get(Calendar.YEAR)
						val intInitMonth = (listDateParts.getOrNull(1)?.toIntOrNull()?.minus(1)) ?: objCal.get(Calendar.MONTH)
						val intInitDay = listDateParts.getOrNull(2)?.toIntOrNull() ?: objCal.get(Calendar.DAY_OF_MONTH)
						Row(
							modifier = Modifier.fillMaxWidth(),
							horizontalArrangement = Arrangement.spacedBy(8.dp),
							verticalAlignment = Alignment.CenterVertically
						) {
							PlaceholderHintTextField(
								stringValue = stringTextValue,
								onValueChange = { stringTextValue = it },
								stringLabel = "Date (YYYY-MM-DD)",
								stringExamplePlaceholder = "e.g. 2026-12-25",
								modifier = Modifier.weight(1f)
							)
							OutlinedButton(
								onClick = {
									DatePickerDialog(
										objContext,
										{ _, intY, intM, intD ->
											stringTextValue = String.format(Locale.US, "%04d-%02d-%02d", intY, intM + 1, intD)
										},
										intInitYear,
										intInitMonth,
										intInitDay
									).show()
								}
							) {
								Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(18.dp))
								Spacer(Modifier.width(6.dp))
								Text("Pick")
							}
						}
					}

					TokenType.DATETIME -> {
						val objCal = remember { Calendar.getInstance() }
						val listDtParts = stringTextValue.trim().split(" ", "T", limit = 2)
						val stringDatePart = listDtParts.getOrNull(0).orEmpty()
						val stringTimePart = listDtParts.getOrNull(1).orEmpty()
						val listDateParts = stringDatePart.split("-")
						val intInitYear = listDateParts.getOrNull(0)?.toIntOrNull() ?: objCal.get(Calendar.YEAR)
						val intInitMonth = (listDateParts.getOrNull(1)?.toIntOrNull()?.minus(1)) ?: objCal.get(Calendar.MONTH)
						val intInitDay = listDateParts.getOrNull(2)?.toIntOrNull() ?: objCal.get(Calendar.DAY_OF_MONTH)
						val pairParsedTime = TokenKeyHelper.parseHourMinute(stringTimePart) ?: (9 to 0)

						PlaceholderHintTextField(
							stringValue = stringTextValue,
							onValueChange = { stringTextValue = it },
							stringLabel = "Date & Time (YYYY-MM-DD HH:mm)",
							stringExamplePlaceholder = "e.g. 2026-12-25 09:00",
							modifier = Modifier.fillMaxWidth()
						)
						Row(
							modifier = Modifier.fillMaxWidth(),
							horizontalArrangement = Arrangement.spacedBy(8.dp)
						) {
							OutlinedButton(
								onClick = {
									DatePickerDialog(
										objContext,
										{ _, intY, intM, intD ->
											val stringNewDate = String.format(Locale.US, "%04d-%02d-%02d", intY, intM + 1, intD)
											val stringExistingTime = stringTimePart.ifBlank {
												String.format(Locale.US, "%02d:%02d", pairParsedTime.first, pairParsedTime.second)
											}
											stringTextValue = "$stringNewDate $stringExistingTime"
										},
										intInitYear,
										intInitMonth,
										intInitDay
									).show()
								},
								modifier = Modifier.weight(1f)
							) {
								Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(18.dp))
								Spacer(Modifier.width(6.dp))
								Text("Pick Date")
							}
							OutlinedButton(
								onClick = {
									TimePickerDialog(
										objContext,
										{ _, intH, intM ->
											val stringNewTime = String.format(Locale.US, "%02d:%02d", intH, intM)
											val stringExistingDate = stringDatePart.ifBlank {
												String.format(Locale.US, "%04d-%02d-%02d", intInitYear, intInitMonth + 1, intInitDay)
											}
											stringTextValue = "$stringExistingDate $stringNewTime"
										},
										pairParsedTime.first,
										pairParsedTime.second,
										true
									).show()
								},
								modifier = Modifier.weight(1f)
							) {
								Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
								Spacer(Modifier.width(6.dp))
								Text("Pick Time")
							}
						}
					}

					TokenType.FILE_PATH -> {
						PlaceholderHintTextField(
							stringValue = stringTextValue,
							onValueChange = { stringTextValue = it },
							stringLabel = "File or Directory Path",
							stringExamplePlaceholder = "e.g. /storage/emulated/0/Pictures/Screenshots",
							modifier = Modifier.fillMaxWidth()
						)
						OutlinedButton(
							onClick = { objFilePathLauncher.launch(arrayOf("*/*")) },
							modifier = Modifier.fillMaxWidth()
						) {
							Icon(Icons.Default.FolderOpen, contentDescription = null)
							Spacer(Modifier.width(8.dp))
							Text("Browse File")
						}
					}

					TokenType.GEOFENCE -> {
						InteractiveGeofenceMap(
							doubleLatitude = doubleLat,
							doubleLongitude = doubleLng,
							floatRadiusMeters = floatRadius,
							onLocationChanged = { doubleNewLat, doubleNewLng ->
								doubleLat = doubleNewLat
								doubleLng = doubleNewLng
								stringLatInput = String.format(java.util.Locale.US, "%.6f", doubleNewLat)
								stringLngInput = String.format(java.util.Locale.US, "%.6f", doubleNewLng)
							}
						)
						OutlinedButton(
							onClick = {
								runCatching {
									LocationServices.getFusedLocationProviderClient(objContext)
										.lastLocation
										.addOnSuccessListener { objLoc ->
											if (objLoc != null) {
												doubleLat = objLoc.latitude
												doubleLng = objLoc.longitude
												stringLatInput = String.format(java.util.Locale.US, "%.6f", objLoc.latitude)
												stringLngInput = String.format(java.util.Locale.US, "%.6f", objLoc.longitude)
											}
										}
								}
							},
							modifier = Modifier.fillMaxWidth()
						) {
							Icon(Icons.Default.MyLocation, contentDescription = null)
							Spacer(Modifier.width(8.dp))
							Text("Use Current GPS Location")
						}
						Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
							OutlinedTextField(
								value = stringLatInput,
								onValueChange = {
									stringLatInput = it
									it.toDoubleOrNull()?.let { doubleLat = it }
								},
								label = { Text("Latitude") },
								singleLine = true,
								modifier = Modifier.weight(1f)
							)
							OutlinedTextField(
								value = stringLngInput,
								onValueChange = {
									stringLngInput = it
									it.toDoubleOrNull()?.let { doubleLng = it }
								},
								label = { Text("Longitude") },
								singleLine = true,
								modifier = Modifier.weight(1f)
							)
						}
						Text(
							text = "Radius: ${floatRadius.roundToInt()} m",
							style = MaterialTheme.typography.labelMedium
						)
						Slider(
							value = floatRadius,
							onValueChange = { floatRadius = it },
							valueRange = 50f..2000f
						)
					}

					TokenType.SOUND -> {
						Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
							FilterChip(
								selected = enumSoundSource == CoreSoundSourceType.SYSTEM_RINGTONE,
								onClick = {
									enumSoundSource = CoreSoundSourceType.SYSTEM_RINGTONE
									boolPerDevice = true
								},
								label = { Text("System Sound") }
							)
							FilterChip(
								selected = enumSoundSource == CoreSoundSourceType.FILE_PATH,
								onClick = { enumSoundSource = CoreSoundSourceType.FILE_PATH },
								label = { Text("Audio File Path") }
							)
						}

						if (enumSoundSource == CoreSoundSourceType.SYSTEM_RINGTONE) {
							FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
								CoreRingtoneType.entries.forEach { enumRt ->
									FilterChip(
										selected = enumRingtoneType == enumRt,
										onClick = { enumRingtoneType = enumRt },
										label = { Text(enumRt.name.lowercase().replaceFirstChar { it.uppercase() }) }
									)
								}
							}
							OutlinedButton(
								onClick = {
									val intPickerType = when (enumRingtoneType) {
										CoreRingtoneType.ALARM -> RingtoneManager.TYPE_ALARM
										CoreRingtoneType.RINGTONE -> RingtoneManager.TYPE_RINGTONE
										CoreRingtoneType.NOTIFICATION, CoreRingtoneType.MEDIA -> RingtoneManager.TYPE_NOTIFICATION
									}
									val intentPicker = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
										putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, intPickerType)
										putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
										putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
										if (stringSoundUriOrPath.isNotBlank()) {
											putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(stringSoundUriOrPath))
										}
									}
									objRingtoneLauncher.launch(intentPicker)
								},
								modifier = Modifier.fillMaxWidth()
							) {
								Text(if (stringSoundLabel.isBlank()) "Pick System Sound" else "Selected: $stringSoundLabel")
							}
						} else {
							PlaceholderHintTextField(
								stringValue = stringSoundUriOrPath,
								onValueChange = {
									stringSoundUriOrPath = it
									stringSoundLabel = it.substringAfterLast('/')
								},
								stringLabel = "Direct Audio File Path",
								stringExamplePlaceholder = "/storage/emulated/0/Notifications/chime.mp3",
								modifier = Modifier.fillMaxWidth()
							)
							OutlinedButton(
								onClick = { objAudioFileLauncher.launch(arrayOf("audio/*")) },
								modifier = Modifier.fillMaxWidth()
							) {
								Icon(Icons.Default.FolderOpen, contentDescription = null)
								Spacer(Modifier.width(8.dp))
								Text("Browse Audio File")
							}
						}
					}

					TokenType.WEBHOOK -> {
						Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
							CoreWebhookType.entries.forEach { enumWh ->
								FilterChip(
									selected = enumWebhookType == enumWh,
									onClick = { enumWebhookType = enumWh },
									label = { Text(if (enumWh == CoreWebhookType.DISCORD) "Discord" else "Generic HTTP") }
								)
							}
						}
						PlaceholderHintTextField(
							stringValue = stringWebhookUrl,
							onValueChange = { stringWebhookUrl = it },
							stringLabel = "Webhook URL",
							stringExamplePlaceholder = "https://discord.com/api/webhooks/...",
							modifier = Modifier.fillMaxWidth()
						)
						if (enumWebhookType == CoreWebhookType.DISCORD) {
							PlaceholderHintTextField(
								stringValue = stringWebhookUsername,
								onValueChange = { stringWebhookUsername = it },
								stringLabel = "Default Bot Username",
								stringExamplePlaceholder = "Triggered Actions",
								modifier = Modifier.fillMaxWidth()
							)
						}
					}

					TokenType.SHAREX -> {
						Row(
							modifier = Modifier.fillMaxWidth(),
							horizontalArrangement = Arrangement.spacedBy(8.dp)
						) {
							OutlinedButton(
								onClick = { objSxcuFileLauncher.launch(arrayOf("*/*")) },
								modifier = Modifier.weight(1f)
							) {
								Text("Import .sxcu File")
							}
						}
						PlaceholderHintTextField(
							stringValue = stringSxcuPaste,
							onValueChange = { stringSxcuPaste = it },
							stringLabel = "Or Paste .sxcu JSON",
							stringExamplePlaceholder = "{\"RequestURL\": \"https://...\", \"FileFormName\": \"file\"}",
							boolSingleLine = false,
							intMinLines = 2,
							modifier = Modifier.fillMaxWidth()
						)
						if (stringSxcuPaste.isNotBlank()) {
							AssistChip(
								onClick = {
									val objParsed = parseCoreSxcuJson(stringSxcuPaste)
									if (objParsed != null) {
										stringShareXUrl = objParsed.stringRequestUrl
										enumShareXMethod = objParsed.enumMethod
										stringShareXFormName = objParsed.stringFileFormName
										stringShareXResponsePath = objParsed.stringResponseUrlPath
										mapShareXHeaders = objParsed.mapHeaders
										mapShareXArgs = objParsed.mapArguments
										stringSxcuStatus = "Parsed .sxcu JSON!"
									} else {
										stringSxcuStatus = "Invalid .sxcu JSON (RequestURL required)."
									}
								},
								label = { Text("Parse Pasted .sxcu") }
							)
						}
						stringSxcuStatus?.let {
							Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
						}
						PlaceholderHintTextField(
							stringValue = stringShareXUrl,
							onValueChange = { stringShareXUrl = it },
							stringLabel = "Request URL",
							stringExamplePlaceholder = "https://example.com/upload",
							modifier = Modifier.fillMaxWidth()
						)
						Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
							CoreShareXHttpMethod.entries.forEach { enumMethod ->
								FilterChip(
									selected = enumShareXMethod == enumMethod,
									onClick = { enumShareXMethod = enumMethod },
									label = { Text(enumMethod.name) }
								)
							}
						}
						Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
							PlaceholderHintTextField(
								stringValue = stringShareXFormName,
								onValueChange = { stringShareXFormName = it },
								stringLabel = "File Form Name",
								stringExamplePlaceholder = "file",
								modifier = Modifier.weight(1f)
							)
							PlaceholderHintTextField(
								stringValue = stringShareXResponsePath,
								onValueChange = { stringShareXResponsePath = it },
								stringLabel = "Response URL Template",
								stringExamplePlaceholder = "{response} or {json:url}",
								modifier = Modifier.weight(1f)
							)
						}
					}

					TokenType.LIST -> {
						Text(
							text = "List Item Kind",
							style = MaterialTheme.typography.labelLarge,
							fontWeight = FontWeight.SemiBold
						)
						FlowRow(
							horizontalArrangement = Arrangement.spacedBy(6.dp),
							verticalArrangement = Arrangement.spacedBy(6.dp)
						) {
							CoreListItemKind.entries.filter { it in setSupportedListKinds }.forEach { enumKind ->
								FilterChip(
									selected = enumListKind == enumKind,
									onClick = {
										enumListKind = enumKind
										if (enumKind == CoreListItemKind.FOLDER_URI) {
											boolPerDevice = true
										}
									},
									label = { Text(enumKind.stringLabel) }
								)
							}
						}

						when (enumListKind) {
							CoreListItemKind.GEOFENCE -> {
								val listGeoTokens = remember(listAllTokens, objInitialToken) {
									listAllTokens.filter { objCandidate ->
										objCandidate.stringId != objInitialToken?.stringId && (
											objCandidate.enumType == TokenType.GEOFENCE ||
												(objCandidate.enumType == TokenType.LIST && objCandidate.enumListItemKind == CoreListItemKind.GEOFENCE)
											)
									}
								}
								if (listGeoTokens.isEmpty()) {
									Text(
										text = "Create one or more Geofence tokens first to group them here.",
										style = MaterialTheme.typography.bodySmall,
										color = MaterialTheme.colorScheme.onSurfaceVariant
									)
								} else {
									Text(
										text = "Select Geofence Tokens (${listItems.size} selected):",
										style = MaterialTheme.typography.labelMedium
									)
									FlowRow(
										horizontalArrangement = Arrangement.spacedBy(6.dp),
										verticalArrangement = Arrangement.spacedBy(6.dp)
									) {
										listGeoTokens.forEach { objGeo ->
											val boolSelected = objGeo.stringId in listItems
											FilterChip(
												selected = boolSelected,
												onClick = {
													listItems = if (boolSelected) {
														listItems - objGeo.stringId
													} else {
														listItems + objGeo.stringId
													}
												},
												label = { Text("${objGeo.stringDisplayName} (${objGeo.getPlaceholder()})") }
											)
										}
									}
								}
							}

							CoreListItemKind.FOLDER_URI -> {
								OutlinedButton(
									onClick = { objFolderTreeLauncher.launch(null) },
									modifier = Modifier.fillMaxWidth()
								) {
									Icon(Icons.Default.FolderOpen, contentDescription = null)
									Spacer(Modifier.width(8.dp))
									Text("Add Folder")
								}
							}

							CoreListItemKind.APP_PACKAGE -> {
								if (listInstalledApps.isNotEmpty()) {
									PlaceholderHintTextField(
										stringValue = stringAppSearchQuery,
										onValueChange = { stringAppSearchQuery = it },
										stringLabel = "Search Installed Apps",
										stringExamplePlaceholder = "e.g. Spotify, Xbox, Gmail",
										modifier = Modifier.fillMaxWidth()
									)
									var boolShowAllApps by remember(stringAppSearchQuery) { mutableStateOf(false) }
									val listMatchedApps = remember(listInstalledApps, stringAppSearchQuery) {
										TokenKeyHelper.filterAndRankInstalledApps(listInstalledApps, stringAppSearchQuery)
									}
									val intDefaultLimit = 48
									val listVisibleApps = if (boolShowAllApps || listMatchedApps.size <= intDefaultLimit) {
										listMatchedApps
									} else {
										listMatchedApps.take(intDefaultLimit)
									}
									val stringSummaryLabel = if (stringAppSearchQuery.trim().isEmpty()) {
										"Showing ${listVisibleApps.size} of ${listMatchedApps.size} installed apps"
									} else {
										"Showing ${listVisibleApps.size} of ${listMatchedApps.size} matching app(s)"
									}
									Row(
										modifier = Modifier.fillMaxWidth(),
										horizontalArrangement = Arrangement.SpaceBetween,
										verticalAlignment = Alignment.CenterVertically
									) {
										Text(
											text = stringSummaryLabel,
											style = MaterialTheme.typography.labelSmall,
											color = MaterialTheme.colorScheme.onSurfaceVariant
										)
										if (!boolShowAllApps && listMatchedApps.size > intDefaultLimit) {
											TextButton(
												onClick = { boolShowAllApps = true },
												contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
											) {
												Text("Show All (${listMatchedApps.size})")
											}
										}
									}
									if (listVisibleApps.isEmpty()) {
										Text(
											text = "No installed apps match \"${stringAppSearchQuery.trim()}\".",
											style = MaterialTheme.typography.bodySmall,
											color = MaterialTheme.colorScheme.onSurfaceVariant
										)
									} else {
										Surface(
											shape = RoundedCornerShape(10.dp),
											tonalElevation = 1.dp,
											modifier = Modifier
												.fillMaxWidth()
												.heightIn(max = 240.dp)
										) {
											Box(
												modifier = Modifier
													.fillMaxWidth()
													.verticalScroll(rememberScrollState())
													.padding(8.dp)
											) {
												FlowRow(
													horizontalArrangement = Arrangement.spacedBy(6.dp),
													verticalArrangement = Arrangement.spacedBy(6.dp)
												) {
													listVisibleApps.forEach { (stringLabel, stringPkg) ->
														val boolSelected = stringPkg in listItems
														FilterChip(
															selected = boolSelected,
															onClick = {
																listItems = if (boolSelected) {
																	listItems - stringPkg
																} else {
																	listItems + stringPkg
																}
															},
															label = { Text(stringLabel) }
														)
													}
												}
											}
										}
									}
								}
								Row(
									modifier = Modifier.fillMaxWidth(),
									horizontalArrangement = Arrangement.spacedBy(8.dp),
									verticalAlignment = Alignment.CenterVertically
								) {
									PlaceholderHintTextField(
										stringValue = stringNewListItem,
										onValueChange = { stringNewListItem = it },
										stringLabel = "Add Package Manually",
										stringExamplePlaceholder = "com.example.app",
										modifier = Modifier.weight(1f)
									)
									OutlinedButton(
										onClick = {
											val stringClean = stringNewListItem.trim()
											if (stringClean.isNotEmpty() && stringClean !in listItems) {
												listItems = listItems + stringClean
												stringNewListItem = ""
											}
										}
									) {
										Text("Add")
									}
								}
							}

							CoreListItemKind.TEXT, CoreListItemKind.PHONE_NUMBER -> {
								Row(
									modifier = Modifier.fillMaxWidth(),
									horizontalArrangement = Arrangement.spacedBy(8.dp),
									verticalAlignment = Alignment.CenterVertically
								) {
									PlaceholderHintTextField(
										stringValue = stringNewListItem,
										onValueChange = { stringNewListItem = it },
										stringLabel = if (enumListKind == CoreListItemKind.PHONE_NUMBER) {
											"Add Phone Number"
										} else {
											"Add List Entry"
										},
										stringExamplePlaceholder = if (enumListKind == CoreListItemKind.PHONE_NUMBER) {
											"+447700900123"
										} else {
											"Home-5G, Pixel Buds, urgent"
										},
										modifier = Modifier.weight(1f)
									)
									OutlinedButton(
										onClick = {
											val listSplit = stringNewListItem
												.split(',')
												.map { it.trim() }
												.filter { it.isNotEmpty() && it !in listItems }
											if (listSplit.isNotEmpty()) {
												listItems = listItems + listSplit
												stringNewListItem = ""
											}
										}
									) {
										Text("Add")
									}
								}
							}
						}

						if (listItems.isNotEmpty() && enumListKind != CoreListItemKind.GEOFENCE) {
							Text(
								text = "Items (${listItems.size}):",
								style = MaterialTheme.typography.labelMedium,
								fontWeight = FontWeight.SemiBold
							)
							FlowRow(
								horizontalArrangement = Arrangement.spacedBy(6.dp),
								verticalArrangement = Arrangement.spacedBy(6.dp)
							) {
								listItems.forEach { stringItem ->
									val stringDisplay = if (enumListKind == CoreListItemKind.APP_PACKAGE) {
										listInstalledApps.find { it.second == stringItem }?.first ?: stringItem
									} else if (enumListKind == CoreListItemKind.FOLDER_URI) {
										Uri.decode(stringItem).substringAfterLast(':').ifBlank { stringItem }
									} else {
										stringItem
									}
									AssistChip(
										onClick = { listItems = listItems - stringItem },
										label = { Text(stringDisplay, maxLines = 1, overflow = TextOverflow.Ellipsis) },
										trailingIcon = {
											Icon(
												Icons.Default.Close,
												contentDescription = "Remove",
												modifier = Modifier.size(14.dp)
											)
										}
									)
								}
							}
						}
					}
				}
			}
		},
		confirmButton = {
			Button(
				enabled = boolCanSave,
				onClick = {
					val objSaved = UserToken(
						stringId = objInitialToken?.stringId ?: java.util.UUID.randomUUID().toString(),
						stringKey = stringNormalizedKey,
						stringDisplayName = stringDisplayName.trim(),
						enumType = enumType,
						boolPerDevice = boolPerDevice,
						boolIsUndefined = false,
						boolIsWritable = if (boolCanBeWritable) boolIsWritable else false,
						stringTextValue = when (enumType) {
							TokenType.TEXT, TokenType.NUMBER, TokenType.TIME, TokenType.DATE, TokenType.DATETIME, TokenType.FILE_PATH -> stringTextValue.trim()
							else -> ""
						},
						objGeofence = if (enumType == TokenType.GEOFENCE) {
							CoreGeofenceData(doubleLat, doubleLng, floatRadius)
						} else null,
						objSound = if (enumType == TokenType.SOUND) {
							CoreSoundData(
								enumSourceType = enumSoundSource,
								enumRingtoneType = enumRingtoneType,
								stringUriOrPath = stringSoundUriOrPath.trim(),
								stringSourceLabel = stringSoundLabel.trim()
							)
						} else null,
						objWebhook = if (enumType == TokenType.WEBHOOK) {
							CoreWebhookData(
								enumType = enumWebhookType,
								stringUrl = stringWebhookUrl.trim(),
								stringDefaultUsername = stringWebhookUsername.trim().ifBlank { "Triggered Actions" }
							)
						} else null,
						objShareX = if (enumType == TokenType.SHAREX) {
							CoreShareXData(
								stringRequestUrl = stringShareXUrl.trim(),
								enumMethod = enumShareXMethod,
								stringFileFormName = stringShareXFormName.trim().ifBlank { "file" },
								mapHeaders = mapShareXHeaders,
								mapArguments = mapShareXArgs,
								stringResponseUrlPath = stringShareXResponsePath.trim().ifBlank { "{response}" }
							)
						} else null,
						enumListItemKind = if (enumType == TokenType.LIST) enumListKind else CoreListItemKind.TEXT,
						listValues = if (enumType == TokenType.LIST) listItems else emptyList()
					)
					onSave(objSaved)
				}
			) {
				Text("Save Token")
			}
		},
		dismissButton = {
			TextButton(onClick = onDismiss) {
				Text("Cancel")
			}
		}
	)
}


// ---- Selective Cross-App Token Import Dialog ----

/**
 * Modal picker allowing the user to selectively import tokens from another Triggered app's JSON backup.
 * Tokens are grouped under tappable [TokenType] headers (e.g. `Geofence`, `Time`, `Text`) so the user can
 * toggle entire categories or individual tokens before importing.
 *
 * @param stringSourceLabel Source app label (e.g. `"Triggered Live Wallpaper"` or `"Triggered Device Actions"`).
 * @param listAvailableTokens Tokens parsed from the selected JSON file.
 * @param onDismiss Dismiss callback.
 * @param onConfirmImport Invoked with the subset of selected [UserToken]s to import.
 */
@Composable
fun SelectiveTokenImportDialog(
	stringSourceLabel: String,
	listAvailableTokens: List<UserToken>,
	onDismiss: () -> Unit,
	onConfirmImport: (List<UserToken>) -> Unit
) {
	var setSelectedIds by remember(listAvailableTokens) {
		mutableStateOf(listAvailableTokens.map { it.stringId }.toSet())
	}

	val listGroupedByType = remember(listAvailableTokens) {
		TokenType.entries
			.mapNotNull { enumType ->
				val listItems = listAvailableTokens
					.filter { it.enumType == enumType }
					.sortedBy { it.stringDisplayName.lowercase(Locale.US) }
				if (listItems.isEmpty()) null else enumType to listItems
			}
	}

	AlertDialog(
		onDismissRequest = onDismiss,
		properties = DialogProperties(usePlatformDefaultWidth = false),
		modifier = Modifier
			.fillMaxWidth(0.95f)
			.padding(vertical = 16.dp),
		title = {
			Column {
				Text("Import from $stringSourceLabel", fontWeight = FontWeight.Bold)
				Text(
					text = "Tap any type header to toggle all tokens in that group, or pick individual tokens.",
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
		},
		text = {
			Column(
				modifier = Modifier.fillMaxWidth(),
				verticalArrangement = Arrangement.spacedBy(8.dp)
			) {
				Row(
					modifier = Modifier.fillMaxWidth(),
					horizontalArrangement = Arrangement.spacedBy(8.dp)
				) {
					OutlinedButton(
						onClick = { setSelectedIds = listAvailableTokens.map { it.stringId }.toSet() },
						modifier = Modifier.weight(1f)
					) {
						Text("Select All (${listAvailableTokens.size})")
					}
					OutlinedButton(
						onClick = { setSelectedIds = emptySet() },
						modifier = Modifier.weight(1f)
					) {
						Text("Select None")
					}
				}

				if (listGroupedByType.isEmpty()) {
					Text(
						text = "No compatible tokens were found in this JSON file.",
						style = MaterialTheme.typography.bodyMedium,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				} else {
					LazyColumn(
						modifier = Modifier
							.fillMaxWidth()
							.height(360.dp),
						verticalArrangement = Arrangement.spacedBy(6.dp)
					) {
						listGroupedByType.forEach { (enumType, listGroupTokens) ->
							val intSelectedInGroup = listGroupTokens.count { it.stringId in setSelectedIds }
							val enumTriState = when (intSelectedInGroup) {
								0 -> ToggleableState.Off
								listGroupTokens.size -> ToggleableState.On
								else -> ToggleableState.Indeterminate
							}
							val funcToggleGroup = {
								val setGroupIds = listGroupTokens.map { it.stringId }.toSet()
								setSelectedIds = if (intSelectedInGroup == listGroupTokens.size) {
									setSelectedIds - setGroupIds
								} else {
									setSelectedIds + setGroupIds
								}
							}

							item(key = "hdr_${enumType.name}") {
								Surface(
									shape = MaterialTheme.shapes.small,
									color = MaterialTheme.colorScheme.secondaryContainer,
									modifier = Modifier
										.fillMaxWidth()
										.clickable { funcToggleGroup() }
								) {
									Row(
										modifier = Modifier
											.fillMaxWidth()
											.padding(horizontal = 8.dp, vertical = 6.dp),
										verticalAlignment = Alignment.CenterVertically,
										horizontalArrangement = Arrangement.spacedBy(8.dp)
									) {
										TriStateCheckbox(
											state = enumTriState,
											onClick = funcToggleGroup
										)
										Icon(
											imageVector = getTokenTypeIcon(enumType),
											contentDescription = null,
											tint = MaterialTheme.colorScheme.onSecondaryContainer,
											modifier = Modifier.size(18.dp)
										)
										Text(
											text = "${enumType.stringLabel} ($intSelectedInGroup/${listGroupTokens.size})",
											style = MaterialTheme.typography.titleSmall,
											fontWeight = FontWeight.Bold,
											color = MaterialTheme.colorScheme.onSecondaryContainer,
											modifier = Modifier.weight(1f)
										)
									}
								}
							}

							items(listGroupTokens, key = { "tok_${it.stringId}" }) { objTok ->
								val boolChecked = objTok.stringId in setSelectedIds
								val funcToggleItem = {
									setSelectedIds = if (boolChecked) {
										setSelectedIds - objTok.stringId
									} else {
										setSelectedIds + objTok.stringId
									}
								}
								Row(
									modifier = Modifier
										.fillMaxWidth()
										.clickable { funcToggleItem() }
										.padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
									verticalAlignment = Alignment.CenterVertically,
									horizontalArrangement = Arrangement.spacedBy(8.dp)
								) {
									Checkbox(
										checked = boolChecked,
										onCheckedChange = { funcToggleItem() }
									)
									Column(modifier = Modifier.weight(1f)) {
										Text(
											text = objTok.stringDisplayName,
											style = MaterialTheme.typography.bodyMedium,
											fontWeight = FontWeight.SemiBold,
											maxLines = 1,
											overflow = TextOverflow.Ellipsis
										)
										Text(
											text = "${objTok.getPlaceholder()} • ${objTok.getDisplaySummary(listAvailableTokens)}",
											style = MaterialTheme.typography.bodySmall,
											color = MaterialTheme.colorScheme.onSurfaceVariant,
											maxLines = 1,
											overflow = TextOverflow.Ellipsis
										)
									}
								}
							}
						}
					}
				}
			}
		},
		confirmButton = {
			Button(
				enabled = setSelectedIds.isNotEmpty(),
				onClick = {
					val listSelected = listAvailableTokens.filter { it.stringId in setSelectedIds }
					onConfirmImport(listSelected)
				}
			) {
				Text("Import Selected (${setSelectedIds.size})")
			}
		},
		dismissButton = {
			TextButton(onClick = onDismiss) {
				Text("Cancel")
			}
		}
	)
}


// ---- Helper Utilities ----

/**
 * Resolves a SAF document URI on primary external storage into a portable `/storage/emulated/0/...` path when possible.
 *
 * @param uriPicked Document URI returned by `OpenDocument`.
 * @return Portable filesystem path if on primary storage, otherwise the URI string.
 */
private fun resolveDocumentUriToPath(uriPicked: Uri): String {
	return runCatching {
		if (uriPicked.authority == "com.android.externalstorage.documents") {
			val stringDocId = DocumentsContract.getDocumentId(uriPicked)
			val listParts = stringDocId.split(":", limit = 2)
			if (listParts.size == 2 && listParts[0].equals("primary", ignoreCase = true)) {
				"${Environment.getExternalStorageDirectory().absolutePath}/${listParts[1]}"
			} else {
				uriPicked.toString()
			}
		} else {
			uriPicked.toString()
		}
	}.getOrElse { uriPicked.toString() }
}

/**
 * Parses a ShareX `.sxcu` JSON string into a [CoreShareXData] payload.
 *
 * @param stringRaw Raw `.sxcu` JSON content.
 * @return Parsed [CoreShareXData] or null if invalid.
 */
private fun parseCoreSxcuJson(stringRaw: String): CoreShareXData? {
	return runCatching {
		val objRoot = Json.parseToJsonElement(stringRaw).jsonObject
		val stringUrl = objRoot["RequestURL"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
		if (stringUrl.isBlank()) return null
		val stringMethodRaw = objRoot["RequestMethod"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: "POST"
		val enumMethod = if (stringMethodRaw == "PUT") CoreShareXHttpMethod.PUT else CoreShareXHttpMethod.POST
		val stringFileForm = objRoot["FileFormName"]?.jsonPrimitive?.contentOrNull?.ifBlank { "file" } ?: "file"
		val stringRawUrl = objRoot["URL"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
		val stringUrlTemplate = stringRawUrl.ifBlank { "{response}" }

		val mapHeaders = (objRoot["Headers"] as? JsonObject)
			?.mapNotNull { (k, v) -> v.jsonPrimitive.contentOrNull?.let { k to it } }
			?.toMap()
			?: emptyMap()
		val mapArgs = (objRoot["Arguments"] as? JsonObject)
			?.mapNotNull { (k, v) -> v.jsonPrimitive.contentOrNull?.let { k to it } }
			?.toMap()
			?: emptyMap()

		CoreShareXData(
			stringRequestUrl = stringUrl,
			enumMethod = enumMethod,
			stringFileFormName = stringFileForm,
			mapHeaders = mapHeaders,
			mapArguments = mapArgs,
			stringResponseUrlPath = stringUrlTemplate
		)
	}.getOrNull()
}
