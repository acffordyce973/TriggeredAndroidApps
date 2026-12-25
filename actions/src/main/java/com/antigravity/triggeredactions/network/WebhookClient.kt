package com.antigravity.triggeredactions.network

import android.util.Log
import com.antigravity.triggeredactions.model.DiscordMessageFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Result of executing a Discord or generic HTTP webhook request.
 */
data class WebhookExecutionResult(
	val boolSuccess: Boolean,
	val intStatusCode: Int,
	val stringDetail: String
)

/**
 * Dispatches Discord webhooks (content + optional rich embed) and generic HTTP REST webhooks.
 */
object WebhookClient {

	private const val TAG = "WebhookClient"

	val sharedHttpClient: OkHttpClient = OkHttpClient.Builder()
		.connectTimeout(15, TimeUnit.SECONDS)
		.readTimeout(20, TimeUnit.SECONDS)
		.writeTimeout(20, TimeUnit.SECONDS)
		.build()

	/**
	 * Sends a Discord-formatted JSON payload to a Discord Webhook URL.
	 *
	 * @param stringWebhookUrl Target Discord webhook URL.
	 * @param stringMessageContent Main text message (`content`).
	 * @param stringEmbedTitle Optional embed card title; if non-blank, wraps details in an embed.
	 * @param stringUsername Optional custom bot display name.
	 * @param mapHeaders Optional extra HTTP headers.
	 * @return [WebhookExecutionResult] describing HTTP status and outcome.
	 */
	suspend fun sendDiscordWebhook(
		stringWebhookUrl: String,
		stringMessageContent: String,
		stringEmbedTitle: String = "",
		stringUsername: String = "",
		mapHeaders: Map<String, String> = emptyMap(),
		discordFormat: DiscordMessageFormat = DiscordMessageFormat.EMBED,
		stringFooterText: String = "",
		stringThumbnailUrl: String = ""
	): WebhookExecutionResult = withContext(Dispatchers.IO) {
		val stringJsonBody = buildDiscordJsonPayload(
			stringContent = stringMessageContent,
			stringEmbedTitle = stringEmbedTitle,
			stringUsername = stringUsername,
			discordFormat = discordFormat,
			stringFooterText = stringFooterText,
			stringThumbnailUrl = stringThumbnailUrl
		)

		executeGenericWebhook(
			stringUrl = stringWebhookUrl,
			stringMethod = "POST",
			mapHeaders = mapHeaders + ("Content-Type" to "application/json"),
			stringBody = stringJsonBody
		)
	}

	/**
	 * Constructs the JSON string body for a Discord webhook call.
	 *
	 * - `EMBED`: sends a rich embed with optional `title`, `description`, top-right `thumbnail` URL,
	 *   and `footer.text` (defaulting to local `YYYY-MM-DD HH:MM:SS` when [stringFooterText] is blank).
	 * - `MARKDOWN`: sends plain `content` (`## {title}\n{message}` plus `\n\n*{footer}*` when footer is non-blank).
	 * - `STANDARD_LEGACY`: sends plain `content` (`> **{title}**\n{message}` plus `\n\n*{footer}*` when footer is non-blank).
	 *
	 * @param stringContent Primary content text.
	 * @param stringEmbedTitle Optional title text.
	 * @param stringUsername Optional webhook username override.
	 * @param discordFormat Output format (`EMBED`, `MARKDOWN`, or `STANDARD_LEGACY`).
	 * @param stringFooterText Optional footer text.
	 * @param stringThumbnailUrl Optional top-right thumbnail image URL (Embed mode only).
	 * @return Valid JSON string for Discord's webhook endpoint.
	 */
	fun buildDiscordJsonPayload(
		stringContent: String,
		stringEmbedTitle: String = "",
		stringUsername: String = "",
		discordFormat: DiscordMessageFormat = DiscordMessageFormat.EMBED,
		stringFooterText: String = "",
		stringThumbnailUrl: String = ""
	): String {
		val stringCleanFooter = stringFooterText.trim()
		val stringCleanThumb = stringThumbnailUrl.trim()
		val objPayload = buildJsonObject {
			if (stringUsername.isNotBlank()) {
				put("username", stringUsername)
			}
			when (discordFormat) {
				DiscordMessageFormat.EMBED -> {
					val stringEffectiveFooter = stringCleanFooter.ifBlank {
						SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
					}
					put(
						"embeds",
						buildJsonArray {
							add(
								buildJsonObject {
									if (stringEmbedTitle.isNotBlank()) {
										put("title", stringEmbedTitle)
									}
									put("description", stringContent)
									put("color", 0x38BDF8)
									put(
										"footer",
										buildJsonObject {
											put("text", stringEffectiveFooter)
										}
									)
									if (stringCleanThumb.startsWith("http://", ignoreCase = true) ||
										stringCleanThumb.startsWith("https://", ignoreCase = true)
									) {
										put(
											"thumbnail",
											buildJsonObject {
												put("url", stringCleanThumb)
											}
										)
									}
								}
							)
						}
					)
				}
				DiscordMessageFormat.MARKDOWN -> {
					val stringBase = if (stringEmbedTitle.isNotBlank()) {
						"## $stringEmbedTitle\n$stringContent"
					} else {
						stringContent
					}
					val stringFormatted = if (stringCleanFooter.isNotBlank()) {
						"$stringBase\n\n*$stringCleanFooter*"
					} else {
						stringBase
					}
					put("content", stringFormatted)
				}
				DiscordMessageFormat.STANDARD_LEGACY -> {
					val stringBase = if (stringEmbedTitle.isNotBlank()) {
						"> **$stringEmbedTitle**\n$stringContent"
					} else {
						stringContent
					}
					val stringFormatted = if (stringCleanFooter.isNotBlank()) {
						"$stringBase\n\n*$stringCleanFooter*"
					} else {
						stringBase
					}
					put("content", stringFormatted)
				}
			}
		}
		return objPayload.toString()
	}

	/**
	 * Executes an arbitrary HTTP request (`GET`, `POST`, `PUT`, `PATCH`, `DELETE`) with custom headers and body.
	 *
	 * @param stringUrl Target HTTP/HTTPS endpoint.
	 * @param stringMethod HTTP verb.
	 * @param mapHeaders Request headers.
	 * @param stringBody Rendered request payload.
	 * @return [WebhookExecutionResult] with status code and detail message.
	 */
	suspend fun executeGenericWebhook(
		stringUrl: String,
		stringMethod: String = "POST",
		mapHeaders: Map<String, String> = emptyMap(),
		stringBody: String = ""
	): WebhookExecutionResult = withContext(Dispatchers.IO) {
		val stringCleanUrl = stringUrl.trim()
		if (!stringCleanUrl.startsWith("http://", ignoreCase = true) &&
			!stringCleanUrl.startsWith("https://", ignoreCase = true)
		) {
			return@withContext WebhookExecutionResult(
				boolSuccess = false,
				intStatusCode = 0,
				stringDetail = "Invalid webhook URL: $stringCleanUrl"
			)
		}

		try {
			val stringVerb = stringMethod.trim().uppercase().ifBlank { "POST" }
			val stringTrimmedBody = stringBody.trim()
			val stringDefaultMime = if (stringTrimmedBody.startsWith("{") || stringTrimmedBody.startsWith("[")) {
				"application/json; charset=utf-8"
			} else {
				"text/plain; charset=utf-8"
			}
			val stringEffectiveMime = mapHeaders.entries
				.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
				?.value ?: stringDefaultMime

			val objReqBuilder = Request.Builder().url(stringCleanUrl)
			for ((stringHeaderKey, stringHeaderVal) in mapHeaders) {
				if (stringHeaderKey.isNotBlank()) {
					objReqBuilder.header(stringHeaderKey.trim(), stringHeaderVal)
				}
			}

			if (stringVerb == "GET" || stringVerb == "HEAD") {
				objReqBuilder.method(stringVerb, null)
			} else {
				val objRequestBody = stringBody.toRequestBody(stringEffectiveMime.toMediaType())
				objReqBuilder.method(stringVerb, objRequestBody)
			}

			sharedHttpClient.newCall(objReqBuilder.build()).execute().use { objResp ->
				val stringRespBody = objResp.body?.string().orEmpty().take(300)
				val boolOk = objResp.isSuccessful
				WebhookExecutionResult(
					boolSuccess = boolOk,
					intStatusCode = objResp.code,
					stringDetail = if (boolOk) {
						"HTTP ${objResp.code} OK"
					} else {
						"HTTP ${objResp.code}: $stringRespBody"
					}
				)
			}
		} catch (objException: Exception) {
			Log.e(
				TAG,
				"[WebhookClient] Failed sending webhook to $stringCleanUrl - ${objException.javaClass.simpleName}: ${objException.message}"
			)
			WebhookExecutionResult(
				boolSuccess = false,
				intStatusCode = -1,
				stringDetail = "${objException.javaClass.simpleName}: ${objException.message}"
			)
		}
	}
}
