package one.inbox.summary

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import one.inbox.summary.provider.ProviderConfig

interface Summarizer {
    suspend fun summarize(prompt: String, config: ProviderConfig, apiKey: String): SummarizeResult
}

sealed interface SummarizeResult {
    data class Json(val text: String) : SummarizeResult
    data object Refused : SummarizeResult
    data class Failed(val message: String) : SummarizeResult
}

/** Asks an endpoint which models it offers, for the Settings model picker. */
interface ModelLister {
    suspend fun listModels(config: ProviderConfig, apiKey: String): ModelListResult
}

sealed interface ModelListResult {
    data class Ok(val ids: List<String>) : ModelListResult
    data class Failed(val message: String) : ModelListResult
}

/** `data[].id` from a model list response (OpenAI and Anthropic share this shape), sorted. */
internal fun parseModelIds(body: String): List<String> {
    val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject
    val data = root?.get("data") as? JsonArray ?: return emptyList()
    return data.mapNotNull { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.content }.sorted()
}
