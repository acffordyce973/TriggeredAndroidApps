package com.antigravity.triggeredactions.data

import com.antigravity.triggeredactions.model.ActionSet
import com.antigravity.triggeredactions.model.ActionsConfigData
import com.antigravity.triggeredactions.model.SetAction
import com.antigravity.triggeredcore.model.TokenKeyHelper
import com.antigravity.triggeredcore.model.TokenType
import com.antigravity.triggeredcore.model.UserToken

/**
 * Builds a portable backup with the requested webhook and ShareX credential policy.
 *
 * @param objConfig Complete local configuration.
 * @param boolIncludeSecrets Whether to retain integration credentials and payload templates.
 * @return Export snapshot. Local invocation permissions are always cleared.
 */
internal fun prepareActionsConfigExport(objConfig: ActionsConfigData, boolIncludeSecrets: Boolean): ActionsConfigData {
	val objExport = objConfig.copy(listActionSets = objConfig.listActionSets.map { prepareActionSetExport(it, boolIncludeSecrets) })
	if (boolIncludeSecrets) return objExport
	return objExport.copy(
		listUserTokens = redactIntegrationTokens(objExport.listUserTokens, findCredentialTokenKeys(objConfig)),
		listWebhookProfiles = objExport.listWebhookProfiles.map { it.copy(stringUrl = "", mapHeaders = emptyMap()) },
		listShareXProfiles = objExport.listShareXProfiles.map {
			it.copy(
				stringRequestUrl = "",
				mapHeaders = emptyMap(),
				mapParameters = emptyMap(),
				mapArguments = emptyMap(),
				stringUrlTemplate = "{response}",
				stringErrorTemplate = "{response}"
			)
		}
	)
}

/**
 * Prepares a set for export without granting external invocation on another installation.
 *
 * @param objSet Local Action Set.
 * @param boolIncludeSecrets Whether to retain credential-bearing integration fields.
 * @return Portable copy of the set.
 */
internal fun prepareActionSetExport(objSet: ActionSet, boolIncludeSecrets: Boolean): ActionSet {
	val listActions = if (boolIncludeSecrets) objSet.listActions else objSet.listActions.map { objAction ->
		when (objAction) {
			is SetAction.SendWebhookAction -> objAction.copy(
				stringCustomUrl = "",
				mapCustomHeaders = emptyMap(),
				stringBodyOrMessageTemplate = "",
				stringDiscordThumbnailUrl = ""
			)
			is SetAction.ShareXUploadAction -> objAction.copy(stringTextContentTemplate = "")
			else -> objAction
		}
	}
	return objSet.copy(listActions = listActions, boolAllowExternalInvocation = false)
}

/**
 * Finds custom tokens used in integration URLs, credentials, or request payloads.
 *
 * @param objConfig Unredacted configuration.
 * @return Normalized keys of tokens used directly or through nested text and list tokens.
 */
private fun findCredentialTokenKeys(objConfig: ActionsConfigData): Set<String> {
	val listTemplates = buildList {
		for (objSet in objConfig.listActionSets) {
			for (objAction in objSet.listActions) {
				when (objAction) {
					is SetAction.SendWebhookAction -> {
						add(objAction.stringCustomUrl)
						addAll(objAction.mapCustomHeaders.values)
						add(objAction.stringBodyOrMessageTemplate)
						add(objAction.stringDiscordThumbnailUrl)
					}
					is SetAction.ShareXUploadAction -> add(objAction.stringTextContentTemplate)
					else -> Unit
				}
			}
		}
		for (objProfile in objConfig.listWebhookProfiles) {
			add(objProfile.stringUrl)
			addAll(objProfile.mapHeaders.values)
		}
		for (objProfile in objConfig.listShareXProfiles) {
			add(objProfile.stringRequestUrl)
			addAll(objProfile.mapHeaders.values)
			addAll(objProfile.mapParameters.values)
			addAll(objProfile.mapArguments.values)
			add(objProfile.stringUrlTemplate)
			add(objProfile.stringErrorTemplate)
		}
		for (objToken in objConfig.listUserTokens) {
			objToken.objWebhook?.let {
				add(it.stringUrl)
				addAll(it.mapHeaders.values)
			}
			objToken.objShareX?.let {
				add(it.stringRequestUrl)
				addAll(it.mapHeaders.values)
				addAll(it.mapArguments.values)
				add(it.stringResponseUrlPath)
			}
		}
	}

	val mapTokens = objConfig.listUserTokens.associateBy { TokenKeyHelper.normalizeTokenKey(it.stringKey) }
	val regexReference = Regex("\\{([a-zA-Z0-9_]+)(?:[.:][a-zA-Z0-9_.:]+)?\\}")
	val listPending = ArrayDeque(listTemplates)
	val setKeys = mutableSetOf<String>()
	while (listPending.isNotEmpty()) {
		val stringTemplate = listPending.removeFirst()
		for (objMatch in regexReference.findAll(stringTemplate)) {
			val stringKey = TokenKeyHelper.normalizeTokenKey(objMatch.groupValues[1])
			val objToken = mapTokens[stringKey] ?: continue
			if (setKeys.add(stringKey)) {
				listPending.add(objToken.stringTextValue)
				listPending.addAll(objToken.listValues)
			}
		}
	}
	return setKeys
}

/**
 * Removes request credentials from the typed integration tokens in a backup.
 *
 * @param listTokens Local user tokens.
 * @param setCredentialKeys Normalized keys referenced by credential-bearing fields.
 * @return Tokens with integration endpoints, headers, and form values cleared.
 */
private fun redactIntegrationTokens(listTokens: List<UserToken>, setCredentialKeys: Set<String>): List<UserToken> {
	return listTokens.map { objToken ->
		when (objToken.enumType) {
			TokenType.WEBHOOK -> objToken.copy(
				stringTextValue = "",
				objWebhook = objToken.objWebhook?.copy(stringUrl = "", mapHeaders = emptyMap())
			)
			TokenType.SHAREX -> objToken.copy(
				stringTextValue = "",
				objShareX = objToken.objShareX?.copy(
					stringRequestUrl = "",
					mapHeaders = emptyMap(),
					mapArguments = emptyMap(),
					stringResponseUrlPath = "{response}"
				)
			)
			else -> if (TokenKeyHelper.normalizeTokenKey(objToken.stringKey) in setCredentialKeys) {
				objToken.copy(stringTextValue = "", listValues = emptyList(), boolIsUndefined = true)
			} else {
				objToken
			}
		}
	}
}
