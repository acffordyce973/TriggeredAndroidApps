package com.antigravity.triggeredactions.share

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.antigravity.triggeredactions.R
import com.antigravity.triggeredactions.model.ActionSet
import com.antigravity.triggeredactions.model.SetTrigger
import com.antigravity.triggeredactions.model.ShareContentType
import com.antigravity.triggeredactions.ui.ShareReceiverActivity

/**
 * Manages Android Sharing Shortcuts (Direct Share targets) and MIME content-type matching for
 * [SetTrigger.ShareMenuTrigger] rules.
 */
object ShareTargetManager {

	private const val TAG = "ShareTargetManager"
	const val CATEGORY_SHARE_TARGET = "com.antigravity.triggeredactions.category.SHARE_TARGET"
	private const val SHORTCUT_PREFIX = "share_trig_"

	private val setArchiveExtensions = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz")
	private val setDocumentExtensions = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "txt", "csv", "md", "json", "xml")

	/**
	 * Builds a deterministic Direct Share shortcut ID encoding both set ID and trigger ID.
	 *
	 * @param stringSetId Parent ActionSet ID.
	 * @param stringTriggerId Target ShareMenuTrigger ID.
	 * @return Shortcut ID string.
	 */
	fun buildShortcutId(stringSetId: String, stringTriggerId: String): String {
		return "$SHORTCUT_PREFIX${stringSetId}__$stringTriggerId"
	}

	/**
	 * Publishes Android dynamic Sharing Shortcuts for all enabled [SetTrigger.ShareMenuTrigger] rules
	 * so Android's Share Sheet displays `"Triggered Device Actions" -> "<Custom Label>"` directly.
	 *
	 * @param objContext Android context.
	 * @param listActionSets All configured Action Sets.
	 * @param boolMasterEnabled Whether the master automation engine is enabled.
	 */
	fun synchronizeShareShortcuts(
		objContext: Context,
		listActionSets: List<ActionSet>,
		boolMasterEnabled: Boolean = true
	) {
		try {
			val listExistingShareIds = ShortcutManagerCompat.getDynamicShortcuts(objContext)
				.map { it.id }
				.filter { it.startsWith(SHORTCUT_PREFIX) }

			if (!boolMasterEnabled) {
				if (listExistingShareIds.isNotEmpty()) {
					ShortcutManagerCompat.removeDynamicShortcuts(objContext, listExistingShareIds)
				}
				return
			}

			val intMax = ShortcutManagerCompat.getMaxShortcutCountPerActivity(objContext).coerceIn(1, 10)
			val listShortcuts = mutableListOf<ShortcutInfoCompat>()
			for (objSet in listActionSets.filter { it.boolIsEnabled }) {
				for (objTrigger in objSet.listTriggers.filterIsInstance<SetTrigger.ShareMenuTrigger>()) {
					if (listShortcuts.size >= intMax) break
					val stringLabel = objTrigger.stringShareLabel.ifBlank { objSet.stringName }
					val stringShortcutId = buildShortcutId(objSet.stringId, objTrigger.stringId)
					val intentTarget = Intent(objContext, ShareReceiverActivity::class.java).apply {
						action = Intent.ACTION_SEND
						putExtra(ShareReceiverActivity.EXTRA_TARGET_SET_ID, objSet.stringId)
						putExtra(ShareReceiverActivity.EXTRA_TARGET_TRIGGER_ID, objTrigger.stringId)
					}
					val objShortcut = ShortcutInfoCompat.Builder(objContext, stringShortcutId)
						.setShortLabel(stringLabel.take(25))
						.setLongLabel(stringLabel.take(50))
						.setIcon(IconCompat.createWithResource(objContext, R.mipmap.ic_launcher))
						.setCategories(setOf(CATEGORY_SHARE_TARGET))
						.setLongLived(true)
						.setIntent(intentTarget)
						.build()
					listShortcuts.add(objShortcut)
				}
			}

			val setActiveIds = listShortcuts.map { it.id }.toSet()
			val listStale = listExistingShareIds.filterNot { it in setActiveIds }
			if (listStale.isNotEmpty()) {
				ShortcutManagerCompat.removeDynamicShortcuts(objContext, listStale)
			}
			for (objShortcut in listShortcuts) {
				ShortcutManagerCompat.pushDynamicShortcut(objContext, objShortcut)
			}
		} catch (objException: Exception) {
			Log.e(
				TAG,
				"[ShareTargetManager] Error synchronizing share shortcuts - ${objException.javaClass.simpleName}: ${objException.message}"
			)
		}
	}

	/**
	 * Checks whether an incoming Android Share MIME type (and optional filename) matches any of [listAcceptedTypes].
	 *
	 * @param stringMimeType MIME type from the incoming share Intent (e.g. `image/png`, `text/plain`, `application/zip`).
	 * @param stringFileName Optional resolved display filename.
	 * @param listAcceptedTypes Accepted [ShareContentType] categories configured on the trigger.
	 * @return True if the shared content is accepted by this trigger.
	 */
	fun matchesShareContentType(
		stringMimeType: String,
		stringFileName: String = "",
		listAcceptedTypes: List<ShareContentType>
	): Boolean {
		if (listAcceptedTypes.isEmpty() || ShareContentType.ANY in listAcceptedTypes) return true

		val stringMime = stringMimeType.trim().lowercase()
		val stringExt = stringFileName.substringAfterLast('.', "").lowercase()

		return listAcceptedTypes.any { enumAccepted ->
			when (enumAccepted) {
				ShareContentType.ANY -> true
				ShareContentType.TEXT -> stringMime.startsWith("text/") || stringMime.isEmpty()
				ShareContentType.IMAGE -> stringMime.startsWith("image/")
				ShareContentType.VIDEO -> stringMime.startsWith("video/")
				ShareContentType.AUDIO -> stringMime.startsWith("audio/")
				ShareContentType.ARCHIVE -> stringMime.contains("zip") ||
					stringMime.contains("rar") ||
					stringMime.contains("7z") ||
					stringMime.contains("tar") ||
					stringMime.contains("gzip") ||
					stringMime.contains("compressed") ||
					stringExt in setArchiveExtensions
				ShareContentType.DOCUMENT -> stringMime == "application/pdf" ||
					stringMime.contains("document") ||
					stringMime.contains("msword") ||
					stringMime.contains("spreadsheet") ||
					stringMime.contains("presentation") ||
					stringMime.contains("opendocument") ||
					stringExt in setDocumentExtensions
				ShareContentType.FILE -> !stringMime.startsWith("text/") || stringFileName.isNotBlank()
			}
		}
	}
}
