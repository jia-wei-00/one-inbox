package one.inbox.summary

import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import one.inbox.summary.provider.ProviderConfig
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

class ClaudeSummarizer @Inject constructor() : Summarizer {

    override suspend fun summarize(prompt: String, config: ProviderConfig, apiKey: String): SummarizeResult =
        withContext(Dispatchers.IO) {
            try {
                val client = AnthropicOkHttpClient.builder().apiKey(apiKey).build()
                try {
                    val message = client.messages().create(buildParams(prompt, config.model))
                    if (message.stopReason().orElse(null) == StopReason.REFUSAL) {
                        SummarizeResult.Refused
                    } else {
                        val text = message.content()
                            .flatMap { listOfNotNull(it.text().orElse(null)) }
                            .joinToString("") { it.text() }
                        SummarizeResult.Json(text)
                    }
                } finally {
                    client.close()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                SummarizeResult.Failed("Invalid API key")
            } catch (e: AnthropicIoException) {
                SummarizeResult.Failed("No connection")
            } catch (e: IOException) {
                SummarizeResult.Failed("No connection")
            } catch (e: RateLimitException) {
                SummarizeResult.Failed("Claude is busy, try again shortly")
            } catch (e: AnthropicServiceException) {
                SummarizeResult.Failed(e.message ?: "Claude request failed")
            } catch (e: Exception) {
                SummarizeResult.Failed(e.message ?: "Claude request failed")
            }
        }

    private fun buildParams(prompt: String, model: String): MessageCreateParams =
        MessageCreateParams.builder()
            .model(model)
            .maxTokens(16000L)
            .system(SYSTEM_PROMPT)
            .addUserMessage(prompt)
            .outputConfig(
                OutputConfig.builder()
                    .effort(OutputConfig.Effort.LOW)
                    .format(JsonOutputFormat.builder().schema(SCHEMA).build())
                    .build(),
            )
            .putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
            .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
            .build()

    private companion object {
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

        val SCHEMA: JsonOutputFormat.Schema = JsonOutputFormat.Schema.builder()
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
    }
}
