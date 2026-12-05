package one.inbox.summary

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private const val MAX_MESSAGE = 200

internal const val NO_CONNECTION = "No connection"

/** A request that ran past the read timeout. */
internal fun tookTooLong(providerName: String) = "$providerName took too long, try again"

/**
 * For anything unexpected (e.g. a key with a character HTTP headers can't carry): a fixed text,
 * never the exception's message, which can quote the key.
 */
internal fun requestFailed(providerName: String) = "$providerName request failed"

/** A short, owner-facing message for a failed provider call. Never includes the request or key. */
fun httpErrorMessage(code: Int, body: String, providerName: String): String = when (code) {
    401, 403 -> "Invalid API key"
    404 -> "Model or URL not found"
    429 -> "$providerName is busy, try again shortly"
    else -> serverMessage(body)?.take(MAX_MESSAGE) ?: "$providerName request failed (HTTP $code)"
}

/** `error.message` from an OpenAI- or Anthropic-style error body. */
private fun serverMessage(body: String): String? = runCatching {
    val root = Json.parseToJsonElement(body) as? JsonObject
    ((root?.get("error") as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull?.trim()
}.getOrNull()?.takeIf { it.isNotEmpty() }
