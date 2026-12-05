package one.inbox.summary

import kotlinx.coroutines.test.runTest
import one.inbox.summary.http.HttpResponse
import one.inbox.summary.provider.ProviderFormat
import one.inbox.summary.provider.Providers
import one.inbox.summary.provider.toConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnthropicSummarizerTest {
    private val claude = Providers.preset("anthropic").toConfig()
    private val gateway = claude.copy(
        id = "custom", displayName = "api.moonshot.ai", baseUrl = "https://api.moonshot.ai/anthropic", model = "kimi-k3",
    )

    @Test
    fun officialParamsKeepSchemaEffortAndFallbacks() {
        val params = anthropicParams("p", claude)
        assertTrue(params.outputConfig().flatMap { it.format() }.isPresent)
        assertEquals(listOf("server-side-fallback-2026-07-01"), params._additionalHeaders().values("anthropic-beta"))
        assertTrue(params._additionalBodyProperties().containsKey("fallbacks"))
        assertEquals(SYSTEM_PROMPT, params.system().get().asString())
    }

    @Test
    fun compatibleParamsArePlain() {
        val params = anthropicParams("p", gateway)
        assertFalse(params.outputConfig().isPresent)
        assertTrue(params._additionalHeaders().values("anthropic-beta").isEmpty())
        assertFalse(params._additionalBodyProperties().containsKey("fallbacks"))
        assertTrue(params.system().get().asString().endsWith(JSON_SHAPE_INSTRUCTIONS))
    }

    @Test
    fun modelFromConfig() {
        assertEquals("claude-opus-5-5", anthropicParams("p", claude).model().asString())
        assertEquals("kimi-k3", anthropicParams("p", gateway).model().asString())
    }

    @Test
    fun listsAnthropicModelsAtV1() = runTest {
        val t = FakeTransport(HttpResponse(200, """{"data":[{"id":"claude-b"},{"id":"claude-a"}],"has_more":false}"""))
        val result = AnthropicSummarizer(t).listModels(claude, "sk-ant")
        assertEquals(ModelListResult.Ok(listOf("claude-a", "claude-b")), result)
        val r = t.requests.single()
        assertEquals("https://api.anthropic.com/v1/models?limit=1000", r.url)
        assertEquals("sk-ant", r.headers["x-api-key"])
        assertEquals("2023-06-01", r.headers["anthropic-version"])
    }

    @Test
    fun modelListErrorsNameTheProvider() = runTest {
        val t = FakeTransport(HttpResponse(429, "{}"))
        assertEquals(
            ModelListResult.Failed("Claude is busy, try again shortly"),
            AnthropicSummarizer(t).listModels(claude, "k"),
        )
    }

    @Test
    fun anthropicFormatStaysAnthropic() {
        assertEquals(ProviderFormat.Anthropic, gateway.format)
    }
}
