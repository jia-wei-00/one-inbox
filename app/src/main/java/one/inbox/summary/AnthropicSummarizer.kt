package one.inbox.summary

import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import one.inbox.summary.http.HttpTransport
import one.inbox.summary.provider.ProviderConfig
import one.inbox.summary.provider.isOfficialAnthropic
import java.io.IOException
import java.net.SocketTimeoutException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/**
 * The Anthropic Messages API: Claude itself, or an Anthropic-compatible gateway (Kimi, DeepSeek,
 * MiniMax, ...) at another base URL. Only Claude's own API gets schema output and the fallback beta.
 */
class AnthropicSummarizer @Inject constructor(private val transport: HttpTransport) : ProviderClient {

    override suspend fun summarize(prompt: String, config: ProviderConfig, apiKey: String): SummarizeResult =
        withContext(Dispatchers.IO) {
            try {
                val client = AnthropicOkHttpClient.builder().apiKey(apiKey).baseUrl(config.baseUrl).build()
                try {
                    val message = client.messages().create(anthropicParams(prompt, config))
                    if (message.stopReason().orElse(null) == StopReason.REFUSAL) {
                        SummarizeResult.Refused
                    } else {
                        val text = message.content()
                            .flatMap { listOfNotNull(it.text().orElse(null)) }
                            .joinToString("") { it.text() }
                        SummarizeResult.Json(extractJsonObject(text))
                    }
                } finally {
                    client.close()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AnthropicIoException) {
                SummarizeResult.Failed(NO_CONNECTION)
            } catch (e: IOException) {
                SummarizeResult.Failed(NO_CONNECTION)
            } catch (e: AnthropicServiceException) {
                // The server's own error message, trimmed; never the exception text.
                SummarizeResult.Failed(httpErrorMessage(e.statusCode(), e.body().toString(), config.displayName))
            } catch (e: Exception) {
                // e.g. a key with a character headers can't carry: OkHttp's message quotes the x-api-key value.
                SummarizeResult.Failed(requestFailed(config.displayName))
            }
        }

    override suspend fun listModels(config: ProviderConfig, apiKey: String): ModelListResult =
        try {
            val response = transport.execute(
                "GET",
                "${config.baseUrl}/v1/models?limit=1000",
                mapOf("x-api-key" to apiKey, "anthropic-version" to "2023-06-01"),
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
}

/** The request for [config]: Claude's own API keeps schema output, low effort and server-side fallback. */
internal fun anthropicParams(prompt: String, config: ProviderConfig): MessageCreateParams {
    val builder = MessageCreateParams.builder()
        .model(config.model)
        .maxTokens(16000L)
        .addUserMessage(prompt)
    return if (isOfficialAnthropic(config.baseUrl)) {
        builder
            .system(SYSTEM_PROMPT)
            .outputConfig(
                OutputConfig.builder()
                    .effort(OutputConfig.Effort.LOW)
                    .format(JsonOutputFormat.builder().schema(CATCH_UP_SCHEMA).build())
                    .build(),
            )
            .putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
            .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
            .build()
    } else {
        builder.system(SYSTEM_PROMPT + "\n\n" + JSON_SHAPE_INSTRUCTIONS).build()
    }
}

private val ITEM = mapOf(
    "type" to "object",
    "properties" to mapOf(
        "conversation_id" to mapOf("type" to "string"),
        "summary" to mapOf("type" to "string"),
    ),
    "required" to listOf("conversation_id", "summary"),
    "additionalProperties" to false,
)

private fun bucket() = mapOf("type" to "array", "items" to ITEM)

private val CATCH_UP_SCHEMA: JsonOutputFormat.Schema = JsonOutputFormat.Schema.builder()
    .putAdditionalProperty("type", JsonValue.from("object"))
    .putAdditionalProperty(
        "properties",
        JsonValue.from(
            mapOf(
                "needs_reply" to bucket(),
                "worth_knowing" to bucket(),
                "low_priority" to bucket(),
            ),
        ),
    )
    .putAdditionalProperty("required", JsonValue.from(listOf("needs_reply", "worth_knowing", "low_priority")))
    .putAdditionalProperty("additionalProperties", JsonValue.from(false))
    .build()
