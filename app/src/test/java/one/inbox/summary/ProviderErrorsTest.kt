package one.inbox.summary

import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderErrorsTest {
    @Test
    fun knownStatuses() {
        assertEquals("Invalid API key", httpErrorMessage(401, "", "Qwen"))
        assertEquals("Invalid API key", httpErrorMessage(403, "", "Qwen"))
        assertEquals("Model or URL not found", httpErrorMessage(404, "", "Qwen"))
        assertEquals("Qwen is busy, try again shortly", httpErrorMessage(429, "", "Qwen"))
    }

    @Test
    fun serverMessageFromOpenAiOrAnthropicShape() {
        assertEquals("bad model", httpErrorMessage(400, """{"error":{"message":"bad model"}}""", "X"))
        assertEquals("overloaded", httpErrorMessage(529, """{"type":"error","error":{"type":"overloaded_error","message":"overloaded"}}""", "X"))
    }

    @Test
    fun fallbackNamesTheCode() {
        assertEquals("Mistral request failed (HTTP 502)", httpErrorMessage(502, "<html>bad gateway</html>", "Mistral"))
    }

    @Test
    fun longMessagesAreCapped() {
        val long = "x".repeat(500)
        assertEquals(200, httpErrorMessage(400, """{"error":{"message":"$long"}}""", "X").length)
    }
}
