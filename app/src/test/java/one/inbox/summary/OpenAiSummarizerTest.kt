package one.inbox.summary

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import one.inbox.summary.http.HttpResponse
import one.inbox.summary.provider.Providers
import one.inbox.summary.provider.toConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OpenAiSummarizerTest {
    private val deepseek = Providers.preset("deepseek").toConfig().copy(model = "m-1")
    private val obj = """{"needs_reply":[],"worth_knowing":[],"low_priority":[]}"""

    private fun completion(content: String, finish: String = "stop") = HttpResponse(
        200,
        Json.encodeToString(
            kotlinx.serialization.json.JsonObject.serializer(),
            kotlinx.serialization.json.buildJsonObject {
                put("choices", kotlinx.serialization.json.buildJsonArray {
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("finish_reason", kotlinx.serialization.json.JsonPrimitive(finish))
                        put("message", kotlinx.serialization.json.buildJsonObject {
                            put("role", kotlinx.serialization.json.JsonPrimitive("assistant"))
                            put("content", kotlinx.serialization.json.JsonPrimitive(content))
                        })
                    })
                })
            },
        ),
    )

    @Test
    fun sendsChatCompletionWithBearerAndJsonMode() = runTest {
        val t = FakeTransport(completion(obj))
        OpenAiSummarizer(t).summarize("PROMPT", deepseek, "sk-1")
        val r = t.requests.single()
        assertEquals("POST", r.method)
        assertEquals("https://api.deepseek.com/chat/completions", r.url)
        assertEquals("Bearer sk-1", r.headers["Authorization"])
        val body = Json.parseToJsonElement(r.body!!).jsonObject
        assertEquals("m-1", body["model"]!!.jsonPrimitive.content)
        assertEquals("json_object", body["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        val messages = body["messages"]!!.jsonArray
        assertTrue(messages[0].jsonObject["content"]!!.jsonPrimitive.content.endsWith(JSON_SHAPE_INSTRUCTIONS))
        assertEquals("PROMPT", messages[1].jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun returnsExtractedContent() = runTest {
        val result = OpenAiSummarizer(FakeTransport(completion("```json\n$obj\n```"))).summarize("p", deepseek, "k")
        assertEquals(SummarizeResult.Json(obj), result)
    }

    @Test
    fun contentFilterIsRefused() = runTest {
        val result = OpenAiSummarizer(FakeTransport(completion("", "content_filter"))).summarize("p", deepseek, "k")
        assertEquals(SummarizeResult.Refused, result)
    }

    @Test
    fun retriesOnceWithoutResponseFormat() = runTest {
        val t = FakeTransport(
            HttpResponse(400, """{"error":{"message":"response_format is not supported"}}"""),
            completion(obj),
        )
        val result = OpenAiSummarizer(t).summarize("p", deepseek, "k")
        assertEquals(SummarizeResult.Json(obj), result)
        assertEquals(2, t.requests.size)
        assertFalse(Json.parseToJsonElement(t.requests[1].body!!).jsonObject.containsKey("response_format"))
    }

    @Test
    fun statusErrorsMapToMessages() = runTest {
        assertEquals(
            SummarizeResult.Failed("Invalid API key"),
            OpenAiSummarizer(FakeTransport(HttpResponse(401, "{}"))).summarize("p", deepseek, "k"),
        )
        assertEquals(
            SummarizeResult.Failed("DeepSeek is busy, try again shortly"),
            OpenAiSummarizer(FakeTransport(HttpResponse(429, "{}"))).summarize("p", deepseek, "k"),
        )
    }

    @Test
    fun ioExceptionIsNoConnection() = runTest {
        val result = OpenAiSummarizer(FakeTransport(IOException("down"))).summarize("p", deepseek, "k")
        assertEquals(SummarizeResult.Failed("No connection"), result)
    }

    @Test
    fun listsModelIdsSorted() = runTest {
        val t = FakeTransport(HttpResponse(200, """{"object":"list","data":[{"id":"b"},{"id":"a"}]}"""))
        assertEquals(ModelListResult.Ok(listOf("a", "b")), OpenAiSummarizer(t).listModels(deepseek, "sk-2"))
        assertEquals("GET", t.requests.single().method)
        assertEquals("https://api.deepseek.com/models", t.requests.single().url)
        assertEquals("Bearer sk-2", t.requests.single().headers["Authorization"])
    }

    @Test
    fun unexpectedErrorsNeverEchoTheKey() = runTest {
        val leak = IllegalArgumentException("Unexpected char 0x0a in header value: Bearer sk-secret")
        val result = OpenAiSummarizer(FakeTransport(leak)).summarize("p", deepseek, "sk-secret")
        assertTrue(result is SummarizeResult.Failed)
        assertFalse((result as SummarizeResult.Failed).message.contains("sk-secret"))
        val models = OpenAiSummarizer(FakeTransport(leak)).listModels(deepseek, "sk-secret")
        assertFalse((models as ModelListResult.Failed).message.contains("sk-secret"))
    }

    @Test
    fun timeoutNamesTheProvider() = runTest {
        val result = OpenAiSummarizer(FakeTransport(java.net.SocketTimeoutException("read timed out"))).summarize("p", deepseek, "k")
        assertEquals(SummarizeResult.Failed("DeepSeek took too long, try again"), result)
    }

    @Test
    fun retriesWhenJsonModeIsRejectedInOtherWords() = runTest {
        val t = FakeTransport(
            HttpResponse(400, """{"error":{"message":"JSON mode is not supported for this model"}}"""),
            completion(obj),
        )
        assertEquals(SummarizeResult.Json(obj), OpenAiSummarizer(t).summarize("p", deepseek, "k"))
        assertEquals(2, t.requests.size)
    }
}
