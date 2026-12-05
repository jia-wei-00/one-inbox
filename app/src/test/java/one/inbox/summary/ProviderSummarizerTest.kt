package one.inbox.summary

import kotlinx.coroutines.test.runTest
import one.inbox.summary.provider.ProviderConfig
import one.inbox.summary.provider.Providers
import one.inbox.summary.provider.toConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderSummarizerTest {
    private class Tagged(val tag: String) : ProviderClient {
        override suspend fun summarize(prompt: String, config: ProviderConfig, apiKey: String) = SummarizeResult.Failed(tag)
        override suspend fun listModels(config: ProviderConfig, apiKey: String) = ModelListResult.Failed(tag)
    }

    private val dispatcher = ProviderSummarizer(Tagged("anthropic"), Tagged("openai"))

    @Test
    fun dispatchesOnFormat() = runTest {
        assertEquals(SummarizeResult.Failed("anthropic"), dispatcher.summarize("p", Providers.preset("anthropic").toConfig(), "k"))
        assertEquals(SummarizeResult.Failed("openai"), dispatcher.summarize("p", Providers.preset("qwen").toConfig(), "k"))
        assertEquals(ModelListResult.Failed("anthropic"), dispatcher.listModels(Providers.preset("anthropic").toConfig(), "k"))
        assertEquals(ModelListResult.Failed("openai"), dispatcher.listModels(Providers.preset("gemini").toConfig(), "k"))
    }
}
