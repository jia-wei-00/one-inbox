package one.inbox.summary

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import one.inbox.summary.http.HttpResponse
import one.inbox.summary.provider.ProviderFormat
import one.inbox.summary.provider.Providers
import one.inbox.summary.provider.toConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class AnthropicSummarizerTest {
    private val claude = Providers.preset("anthropic").toConfig()
    private val gateway = claude.copy(
        id = "custom", displayName = "api.moonshot.ai", baseUrl = "https://api.moonshot.ai/anthropic", model = "kimi-k3",
    )

    private val ok = HttpResponse(200, """{"content":[{"type":"text","text":"{\"needs_reply\":[]}"}],"stop_reason":"end_turn"}""")

    private fun json(s: String) = Json.parseToJsonElement(s)

    private val item = """{"type":"object","properties":{"conversation_id":{"type":"string"},"summary":{"type":"string"}},
        "required":["conversation_id","summary"],"additionalProperties":false}"""

    /** What anthropic-java 2.34.0 serialized for Claude's own API, captured before the SDK was dropped. */
    private val officialBody = """{"max_tokens":16000,"messages":[{"content":"p","role":"user"}],"model":"claude-opus-5-5",
        "output_config":{"effort":"low","format":{"type":"json_schema","schema":{"type":"object",
        "properties":{"needs_reply":{"type":"array","items":$item},"worth_knowing":{"type":"array","items":$item},
        "low_priority":{"type":"array","items":$item}},
        "required":["needs_reply","worth_knowing","low_priority"],"additionalProperties":false}}},
        "fallbacks":"default"}"""

    @Test
    fun officialRequestMatchesWhatTheSdkSent() = runTest {
        val t = FakeTransport(ok)
        AnthropicSummarizer(t).summarize("p", claude, "sk-ant")
        val r = t.requests.single()
        assertEquals("POST", r.method)
        assertEquals("https://api.anthropic.com/v1/messages", r.url)
        val body = json(r.body!!) as JsonObject
        assertEquals(JsonPrimitive(SYSTEM_PROMPT), body["system"])
        assertEquals(json(officialBody), JsonObject(body - "system"))
        assertEquals("sk-ant", r.headers["x-api-key"])
        assertEquals("2023-06-01", r.headers["anthropic-version"])
        assertEquals("server-side-fallback-2026-07-01", r.headers["anthropic-beta"])
        assertEquals("application/json", r.headers["Content-Type"])
    }

    @Test
    fun compatibleRequestIsPlain() = runTest {
        val t = FakeTransport(ok)
        AnthropicSummarizer(t).summarize("p", gateway, "k")
        val r = t.requests.single()
        assertEquals("https://api.moonshot.ai/anthropic/v1/messages", r.url)
        assertEquals(
            json("""{"max_tokens":16000,"messages":[{"content":"p","role":"user"}],"model":"kimi-k3"}"""),
            JsonObject((json(r.body!!) as JsonObject) - "system"),
        )
        assertEquals(
            JsonPrimitive(SYSTEM_PROMPT + "\n\n" + JSON_SHAPE_INSTRUCTIONS),
            (json(r.body!!) as JsonObject)["system"],
        )
        assertFalse(r.headers.containsKey("anthropic-beta"))
    }

    @Test
    fun joinsTheTextBlocksAndDropsFences() = runTest {
        val reply = HttpResponse(
            200,
            """{"content":[{"type":"thinking","thinking":"{no}"},{"type":"text","text":"```json\n{\"a\":"},
               {"type":"text","text":"1}\n```"}],"stop_reason":"end_turn"}""",
        )
        assertEquals(SummarizeResult.Json("""{"a":1}"""), AnthropicSummarizer(FakeTransport(reply)).summarize("p", claude, "k"))
    }

    @Test
    fun refusalIsRefused() = runTest {
        val reply = HttpResponse(200, """{"content":[],"stop_reason":"refusal"}""")
        assertEquals(SummarizeResult.Refused, AnthropicSummarizer(FakeTransport(reply)).summarize("p", claude, "k"))
    }

    @Test
    fun errorsUseTheSharedMessages() = runTest {
        assertEquals(
            SummarizeResult.Failed("Invalid API key"),
            AnthropicSummarizer(FakeTransport(HttpResponse(401, "{}"))).summarize("p", claude, "k"),
        )
        assertEquals(
            SummarizeResult.Failed("max_tokens: too large"),
            AnthropicSummarizer(FakeTransport(HttpResponse(400, """{"type":"error","error":{"message":"max_tokens: too large"}}""")))
                .summarize("p", claude, "k"),
        )
        assertEquals(
            SummarizeResult.Failed("Couldn't read the Claude reply"),
            AnthropicSummarizer(FakeTransport(HttpResponse(200, "<html>"))).summarize("p", claude, "k"),
        )
    }

    /** Like the SDK: an overloaded or failing server gets two more tries. */
    @Test
    fun retriesBusyAndServerErrorsTwice() = runTest {
        val t = FakeTransport(HttpResponse(529, "{}"), HttpResponse(500, "{}"), ok)
        assertEquals(SummarizeResult.Json("""{"needs_reply":[]}"""), AnthropicSummarizer(t).summarize("p", claude, "k"))
        assertEquals(3, t.requests.size)

        val busy = FakeTransport(HttpResponse(429, "{}"), HttpResponse(429, "{}"), HttpResponse(429, "{}"))
        assertEquals(SummarizeResult.Failed("Claude is busy, try again shortly"), AnthropicSummarizer(busy).summarize("p", claude, "k"))
        assertEquals(3, busy.requests.size)
    }

    @Test
    fun clientErrorsAreNotRetried() = runTest {
        val t = FakeTransport(HttpResponse(400, "{}"))
        AnthropicSummarizer(t).summarize("p", claude, "k")
        assertEquals(1, t.requests.size)
    }

    @Test
    fun timeoutsAndNetworkErrors() = runTest {
        assertEquals(
            SummarizeResult.Failed("Claude took too long, try again"),
            AnthropicSummarizer(FakeTransport(SocketTimeoutException())).summarize("p", claude, "k"),
        )
        assertEquals(
            SummarizeResult.Failed(NO_CONNECTION),
            AnthropicSummarizer(FakeTransport(IOException(), IOException(), IOException())).summarize("p", claude, "k"),
        )
        assertEquals(
            SummarizeResult.Failed("Claude request failed"),
            AnthropicSummarizer(FakeTransport(IllegalArgumentException("sk-ant-secret"))).summarize("p", claude, "k"),
        )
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
