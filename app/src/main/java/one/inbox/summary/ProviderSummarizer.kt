package one.inbox.summary

import one.inbox.summary.provider.ProviderConfig
import one.inbox.summary.provider.ProviderFormat
import javax.inject.Inject

/** One provider wire format: it can summarize and list its models. */
interface ProviderClient : Summarizer, ModelLister

/** Sends each call to the client for the config's wire format. */
class ProviderSummarizer internal constructor(
    private val anthropic: ProviderClient,
    private val openAi: ProviderClient,
) : Summarizer, ModelLister {

    @Inject constructor(anthropic: AnthropicSummarizer, openAi: OpenAiSummarizer) :
        this(anthropic as ProviderClient, openAi as ProviderClient)

    private fun clientFor(config: ProviderConfig): ProviderClient = when (config.format) {
        ProviderFormat.Anthropic -> anthropic
        ProviderFormat.OpenAi -> openAi
    }

    override suspend fun summarize(prompt: String, config: ProviderConfig, apiKey: String): SummarizeResult =
        clientFor(config).summarize(prompt, config, apiKey)

    override suspend fun listModels(config: ProviderConfig, apiKey: String): ModelListResult =
        clientFor(config).listModels(config, apiKey)
}
