package one.inbox.summary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonTextTest {
    private val obj = """{"needs_reply":[],"worth_knowing":[],"low_priority":[]}"""

    @Test
    fun plainJsonUnchanged() {
        assertEquals(obj, extractJsonObject(obj))
    }

    @Test
    fun stripsJsonFence() {
        assertEquals(obj, extractJsonObject("```json\n$obj\n```"))
    }

    @Test
    fun takesOutermostObjectFromProse() {
        assertEquals("""{"a":{"b":1}}""", extractJsonObject("Here you go:\n{\"a\":{\"b\":1}}\nThanks"))
    }

    @Test
    fun noBraceReturnsInputTrimmed() {
        assertEquals("sorry, no", extractJsonObject("  sorry, no \n"))
    }

    @Test
    fun shapeInstructionsNameEveryBucket() {
        listOf("needs_reply", "worth_knowing", "low_priority", "conversation_id").forEach {
            assertTrue(it, JSON_SHAPE_INSTRUCTIONS.contains(it))
        }
    }
}
