package one.inbox.summary

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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
import java.io.IOException
import java.net.SocketTimeoutException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Any OpenAI-compatible `chat/completions` endpoint (OpenAI, DeepSeek, Qwen, Gemini, Kimi, Grok,
 * Mistral, OpenRouter, custom). Asks for JSON mode and spells out the shape in the system prompt;
 * a 400 (often JSON mode being unsupported) gets one retry without it.
 */
class OpenAiSummarizer @Inject constructor(private val transport: HttpTransport) : ProviderClient {

    override suspend fun summarize(prompt: String, config: ProviderConfig, apiKey: String): SummarizeResult =
        try {
            var response = post(config, apiKey, requestBody(prompt, config.model, jsonMode = true))
            // Servers word a JSON-mode rejection differently; any 400 gets one plain retry.
            if (response.code == 400) {
                response = post(config, apiKey, requestBody(prompt, config.model, jsonMode = false))
            }
            if (response.code in 200..299) {
                parseCompletion(response.body, config.displayName)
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
            SummarizeResult.Failed(requestFailed(config.displayName))
        }

    override suspend fun listModels(config: ProviderConfig, apiKey: String): ModelListResult =
        try {
            val response = transport.execute(
                "GET", "${config.baseUrl}/models", mapOf("Authorization" to "Bearer $apiKey"), null,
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

    private suspend fun post(config: ProviderConfig, apiKey: String, body: String): HttpResponse =
        transport.execute(
            "POST",
            "${config.baseUrl}/chat/completions",
            mapOf("Authorization" to "Bearer $apiKey", "Content-Type" to "application/json"),
            body,
        )

    private fun requestBody(prompt: String, model: String, jsonMode: Boolean): String = buildJsonObject {
        put("model", model)
        putJsonArray("messages") {
            addJsonObject {
                put("role", "system")
                put("content", SYSTEM_PROMPT + "\n\n" + JSON_SHAPE_INSTRUCTIONS)
            }
            addJsonObject {
                put("role", "user")
                put("content", prompt)
            }
        }
        if (jsonMode) putJsonObject("response_format") { put("type", "json_object") }
    }.toString()

    private fun parseCompletion(body: String, providerName: String): SummarizeResult {
        val unreadable = SummarizeResult.Failed("Couldn't read the $providerName reply")
        val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return unreadable
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return unreadable
        if ((choice["finish_reason"] as? JsonPrimitive)?.contentOrNull == "content_filter") return SummarizeResult.Refused
        val content = ((choice["message"] as? JsonObject)?.get("content") as? JsonPrimitive)?.contentOrNull
            ?: return unreadable
        return SummarizeResult.Json(extractJsonObject(content))
    }
}
