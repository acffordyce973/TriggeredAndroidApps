package com.antigravity.triggeredactions.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.lifecycleScope
import com.antigravity.triggeredactions.data.ActionsRepository
import com.antigravity.triggeredactions.engine.TriggerDispatcher
import com.antigravity.triggeredactions.model.ActionSet
import com.antigravity.triggeredactions.model.SetTrigger
import com.antigravity.triggeredactions.share.ShareTargetManager
import com.antigravity.triggeredactions.theme.TriggeredActionsTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Receives Android `ACTION_SEND` / `ACTION_SEND_MULTIPLE` share intents and Direct Share shortcut invocations,
 * staging shared files into app cache and executing the matched [SetTrigger.ShareMenuTrigger] Action Set.
 */
class ShareReceiverActivity : ComponentActivity() {

	private data class ShareMatchCandidate(
		val objSet: ActionSet,
		val objTrigger: SetTrigger.ShareMenuTrigger
	)

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)

		lifecycleScope.launch {
			val objRepo = ActionsRepository.getInstance(applicationContext)
			objRepo.ensureLoaded()

			if (!objRepo.flowSettings.value.boolMasterEngineEnabled) {
				Toast.makeText(this@ShareReceiverActivity, "Triggered Device Actions engine is paused.", Toast.LENGTH_SHORT).show()
				finish()
				return@launch
			}

			val stringMime = intent?.type.orEmpty()
			val stringSubject = intent?.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
			val stringSharedText = intent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()

			val uriStream: Uri? = extractFirstSharedUri(intent)
			val pairStaged = if (uriStream != null) {
				withContext(Dispatchers.IO) { stageSharedUriToCache(uriStream) }
			} else {
				null
			}
			val stringFileName = pairStaged?.first.orEmpty()
			val stringFilePathOrSource = pairStaged?.second ?: stringSharedText
			val stringTitle = stringSubject.ifBlank { stringFileName.ifBlank { "Shared Content" } }
			val stringText = stringSharedText.ifBlank { stringFileName }

			val listAllSets = objRepo.flowActionSets.value.filter { it.boolIsEnabled }
			val stringShortcutId = intent?.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID).orEmpty()
			val stringExplicitSetId = intent?.getStringExtra(EXTRA_TARGET_SET_ID).orEmpty()
			val stringExplicitTrigId = intent?.getStringExtra(EXTRA_TARGET_TRIGGER_ID).orEmpty()

			// 1. Check for Direct Share shortcut match first
			val objDirectMatch = listAllSets.firstNotNullOfOrNull { objSet ->
				objSet.listTriggers.filterIsInstance<SetTrigger.ShareMenuTrigger>().firstOrNull { objTrig ->
					val stringBuiltId = ShareTargetManager.buildShortcutId(objSet.stringId, objTrig.stringId)
					(stringShortcutId.isNotBlank() && stringShortcutId == stringBuiltId) ||
						(stringExplicitSetId == objSet.stringId && stringExplicitTrigId == objTrig.stringId)
				}?.let { ShareMatchCandidate(objSet, it) }
			}

			if (objDirectMatch != null) {
				dispatchCandidate(objDirectMatch, stringMime, stringTitle, stringText, stringFilePathOrSource)
				return@launch
			}

			// 2. Otherwise find all enabled ShareMenuTriggers accepting this MIME type
			val listMatches = listAllSets.flatMap { objSet ->
				objSet.listTriggers
					.filterIsInstance<SetTrigger.ShareMenuTrigger>()
					.filter { ShareTargetManager.matchesShareContentType(stringMime, stringFileName, it.listAcceptedTypes) }
					.map { ShareMatchCandidate(objSet, it) }
			}

			when (listMatches.size) {
				0 -> {
					Toast.makeText(
						this@ShareReceiverActivity,
						"No enabled Share Menu triggers match this content type (${stringMime.ifBlank { "unknown" }}).",
						Toast.LENGTH_LONG
					).show()
					finish()
				}
				1 -> {
					dispatchCandidate(listMatches.first(), stringMime, stringTitle, stringText, stringFilePathOrSource)
				}
				else -> {
					setContent {
						TriggeredActionsTheme {
							AlertDialog(
								onDismissRequest = { finish() },
								title = { Text("Run Share Action", fontWeight = FontWeight.Bold) },
								text = {
									LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
										items(listMatches, key = { "${it.objSet.stringId}_${it.objTrigger.stringId}" }) { objCand ->
											val stringLabel = objCand.objTrigger.stringShareLabel.ifBlank { objCand.objSet.stringName }
											Column(
												modifier = Modifier
													.fillMaxWidth()
													.clickable {
														lifecycleScope.launch {
															dispatchCandidate(objCand, stringMime, stringTitle, stringText, stringFilePathOrSource)
														}
													}
													.padding(vertical = 12.dp, horizontal = 4.dp),
												verticalArrangement = Arrangement.spacedBy(2.dp)
											) {
												Text(
													text = stringLabel,
													style = MaterialTheme.typography.titleSmall,
													fontWeight = FontWeight.SemiBold
												)
												Text(
													text = objCand.objSet.stringName,
													style = MaterialTheme.typography.bodySmall,
													color = MaterialTheme.colorScheme.onSurfaceVariant
												)
											}
											HorizontalDivider()
										}
									}
								},
								confirmButton = {},
								dismissButton = {
									TextButton(onClick = { finish() }) { Text("Cancel") }
								}
							)
						}
					}
				}
			}
		}
	}

	private suspend fun dispatchCandidate(
		objCandidate: ShareMatchCandidate,
		stringMime: String,
		stringTitle: String,
		stringText: String,
		stringFilePathOrSource: String
	) {
		val stringLabel = objCandidate.objTrigger.stringShareLabel.ifBlank { objCandidate.objSet.stringName }
		Toast.makeText(this, "Running \"$stringLabel\"...", Toast.LENGTH_SHORT).show()
		TriggerDispatcher.onShareMenuTriggered(
			objContext = applicationContext,
			objSet = objCandidate.objSet,
			objTrigger = objCandidate.objTrigger,
			stringMimeType = stringMime,
			stringTitle = stringTitle,
			stringText = stringText,
			stringFilePathOrSource = stringFilePathOrSource
		)
		finish()
	}

	@Suppress("DEPRECATION")
	private fun extractFirstSharedUri(objIntent: Intent?): Uri? {
		if (objIntent == null) return null
		return when (objIntent.action) {
			Intent.ACTION_SEND -> {
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
					objIntent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
				} else {
					objIntent.getParcelableExtra(Intent.EXTRA_STREAM)
				}
			}
			Intent.ACTION_SEND_MULTIPLE -> {
				val listUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
					objIntent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
				} else {
					objIntent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
				}
				listUris?.firstOrNull()
			}
			else -> null
		}
	}

	private fun stageSharedUriToCache(uriSource: Uri): Pair<String, String>? {
		return runCatching {
			var stringDisplayName = ""
			contentResolver.query(uriSource, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { objCursor ->
				if (objCursor.moveToFirst()) {
					val intIdx = objCursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
					if (intIdx >= 0) stringDisplayName = objCursor.getString(intIdx).orEmpty()
				}
			}
			val stringSafeName = stringDisplayName
				.ifBlank { uriSource.lastPathSegment?.substringAfterLast('/') ?: "shared_${System.currentTimeMillis()}" }
				.replace(Regex("[^a-zA-Z0-9._-]"), "_")
			val dirShared = File(cacheDir, "shared").apply { mkdirs() }
			val fileOut = File(dirShared, stringSafeName)
			contentResolver.openInputStream(uriSource)?.use { objIn ->
				fileOut.outputStream().use { objOut -> objIn.copyTo(objOut) }
			}
			stringSafeName to fileOut.absolutePath
		}.getOrNull()
	}

	companion object {
		const val EXTRA_TARGET_SET_ID = "com.antigravity.triggeredactions.EXTRA_SHARE_SET_ID"
		const val EXTRA_TARGET_TRIGGER_ID = "com.antigravity.triggeredactions.EXTRA_SHARE_TRIGGER_ID"
	}
}
