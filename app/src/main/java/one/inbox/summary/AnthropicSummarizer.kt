package one.inbox.summary

import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import one.inbox.summary.http.HttpResponse
import one.inbox.summary.http.HttpTransport
import one.inbox.summary.provider.ProviderConfig
import one.inbox.summary.provider.isOfficialAnthropic
import java.io.IOException
import java.net.SocketTimeoutException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

private const val ANTHROPIC_VERSION = "2023-06-01"

/** Tries after the first, for an overloaded or failing server (408, 409, 429, 5xx) or a dropped connection. */
private const val MAX_RETRIES = 2

/**
 * The Anthropic Messages API: Claude itself, or an Anthropic-compatible gateway (Kimi, DeepSeek,
 * MiniMax, ...) at another base URL. Only Claude's own API gets schema output and the fallback beta.
 *
 * Plain HTTP rather than anthropic-java: the SDK (with Jackson, Kotlin reflection and OkHttp) was
 * over half the app's code for this one call. Its retry policy is kept: two more tries, backing off.
 */
class AnthropicSummarizer @Inject constructor(private val transport: HttpTransport) : ProviderClient {

    override suspend fun summarize(prompt: String, config: ProviderConfig, apiKey: String): SummarizeResult =
        try {
            val response = withRetries {
                transport.execute(
                    "POST",
                    "${config.baseUrl}/v1/messages",
                    anthropicHeaders(config, apiKey) + ("Content-Type" to "application/json"),
                    anthropicRequestBody(prompt, config),
                )
            }
            if (response.code in 200..299) {
                parseMessage(response.body, config.displayName)
            } else {
                SummarizeResult.Failed(httpErrorMessage(response.code, response.body, config.displayName))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            SummarizeResult.Failed(tookTooLong(config.displayName))
        } catch (e: IOException) {
            SummarizeResult.Failed(NO_CONNECTION)
        } catch (e: Exception) {
            // e.g. a key with a character headers can't carry; never the exception text, which can quote it.
            SummarizeResult.Failed(requestFailed(config.displayName))
        }

    override suspend fun listModels(config: ProviderConfig, apiKey: String): ModelListResult =
        try {
            val response = transport.execute(
                "GET",
                "${config.baseUrl}/v1/models?limit=1000",
                anthropicHeaders(config, apiKey),
                null,
            )
            if (response.code in 200..299) {
                ModelListResult.Ok(parseModelIds(response.body))
            } else {
                ModelListResult.Failed(httpErrorMessage(response.code, response.body, config.displayName))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            ModelListResult.Failed(tookTooLong(config.displayName))
        } catch (e: IOException) {
            ModelListResult.Failed(NO_CONNECTION)
        } catch (e: Exception) {
            ModelListResult.Failed(requestFailed(config.displayName))
        }

    /** Retries what the SDK retried, after 0.5s then 1s. A timeout isn't retried: it already waited minutes. */
    private suspend fun withRetries(call: suspend () -> HttpResponse): HttpResponse {
        var attempt = 0
        while (true) {
            val response = try {
                call()
            } catch (e: SocketTimeoutException) {
                throw e
            } catch (e: IOException) {
                if (attempt == MAX_RETRIES) throw e
                null
            }
            if (response != null && (attempt == MAX_RETRIES || !isRetryable(response.code))) return response
            delay(500L shl attempt)
            attempt++
        }
    }

    private fun isRetryable(code: Int) = code == 408 || code == 409 || code == 429 || code >= 500

    /** The text blocks joined, minus anything around the JSON; a refusal is reported as such. */
    private fun parseMessage(body: String, providerName: String): SummarizeResult {
        val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return SummarizeResult.Failed("Couldn't read the $providerName reply")
        if ((root["stop_reason"] as? JsonPrimitive)?.contentOrNull == "refusal") return SummarizeResult.Refused
        val text = (root["content"] as? JsonArray).orEmpty()
            .filterIsInstance<JsonObject>()
            .filter { (it["type"] as? JsonPrimitive)?.contentOrNull == "text" }
            .joinToString("") { (it["text"] as? JsonPrimitive)?.contentOrNull.orEmpty() }
        return SummarizeResult.Json(extractJsonObject(text))
    }
}

private fun anthropicHeaders(config: ProviderConfig, apiKey: String): Map<String, String> = buildMap {
    put("x-api-key", apiKey)
    put("anthropic-version", ANTHROPIC_VERSION)
    if (isOfficialAnthropic(config.baseUrl)) put("anthropic-beta", "server-side-fallback-2026-07-01")
}

/** The request for [config]: Claude's own API keeps schema output, low effort and server-side fallback. */
internal fun anthropicRequestBody(prompt: String, config: ProviderConfig): String = buildJsonObject {
    put("model", config.model)
    put("max_tokens", 16000)
    putJsonArray("messages") {
        addJsonObject {
            put("role", "user")
            put("content", prompt)
        }
    }
    if (isOfficialAnthropic(config.baseUrl)) {
        put("system", SYSTEM_PROMPT)
        putJsonObject("output_config") {
            put("effort", "low")
            putJsonObject("format") {
                put("type", "json_schema")
                put("schema", CATCH_UP_SCHEMA)
            }
        }
        put("fallbacks", "default")
    } else {
        put("system", SYSTEM_PROMPT + "\n\n" + JSON_SHAPE_INSTRUCTIONS)
    }
}.toString()

private fun JsonObjectBuilder.stringProperty(name: String) = putJsonObject(name) { put("type", "string") }

private fun JsonObjectBuilder.bucket(name: String) = putJsonObject(name) {
    put("type", "array")
    putJsonObject("items") {
        put("type", "object")
        putJsonObject("properties") {
            stringProperty("conversation_id")
            stringProperty("summary")
        }
        putJsonArray("required") {
            add("conversation_id")
            add("summary")
        }
        put("additionalProperties", false)
    }
}

private val CATCH_UP_SCHEMA = buildJsonObject {
    put("type", "object")
    putJsonObject("properties") {
        bucket("needs_reply")
        bucket("worth_knowing")
        bucket("low_priority")
    }
    putJsonArray("required") {
        add("needs_reply")
        add("worth_knowing")
        add("low_priority")
    }
    put("additionalProperties", false)
}
