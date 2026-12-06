package one.inbox.summary.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvidersTest {

    @Test
    fun presetsMatchSpecTable() {
        assertEquals(
            listOf("oneinbox", "anthropic", "openai", "deepseek", "qwen", "gemini", "moonshot", "xai", "mistral", "openrouter", "custom"),
            Providers.ALL.map { it.id },
        )
        val urls = Providers.ALL.associate { it.id to it.baseUrl }
        assertEquals("https://api.anthropic.com", urls["anthropic"])
        assertEquals("https://api.openai.com/v1", urls["openai"])
        assertEquals("https://api.deepseek.com", urls["deepseek"])
        assertEquals("https://dashscope-intl.aliyuncs.com/compatible-mode/v1", urls["qwen"])
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", urls["gemini"])
        assertEquals("https://api.moonshot.ai/v1", urls["moonshot"])
        assertEquals("https://api.x.ai/v1", urls["xai"])
        assertEquals("https://api.mistral.ai/v1", urls["mistral"])
        assertEquals("https://openrouter.ai/api/v1", urls["openrouter"])

        val claude = Providers.preset("anthropic")
        assertEquals("Claude", claude.name)
        assertEquals(ProviderFormat.Anthropic, claude.format)
        assertEquals("claude-opus-5-5", claude.model)

        val custom = Providers.preset("custom")
        assertNull(custom.format)
        assertEquals("", custom.baseUrl)
        assertEquals("", custom.model)

        Providers.ALL.filter { it.id != "custom" }.forEach {
            assertTrue("${it.id} model", it.model.isNotBlank())
            if (it.id != "anthropic") assertEquals(ProviderFormat.OpenAi, it.format)
        }
    }

    @Test
    fun unknownIdFallsBackToClaude() {
        assertEquals("anthropic", Providers.preset("nope").id)
    }

    @Test
    fun presetToConfigUsesItsDefaults() {
        assertEquals(
            ProviderConfig("anthropic", "Claude", ProviderFormat.Anthropic, "https://api.anthropic.com", "claude-opus-5-5"),
            Providers.preset("anthropic").toConfig(),
        )
    }

    @Test
    fun normalizeTrimsSlashAndAnthropicV1() {
        assertEquals("https://x.ai/v1", normalizeBaseUrl(" https://x.ai/v1/ ", ProviderFormat.OpenAi))
        assertEquals("https://gw.example.com", normalizeBaseUrl("https://gw.example.com/v1/", ProviderFormat.Anthropic))
        assertEquals("https://api.anthropic.com", normalizeBaseUrl("https://api.anthropic.com", ProviderFormat.Anthropic))
    }

    @Test
    fun onlyHttpsIsValid() {
        assertTrue(isValidBaseUrl("https://a.b"))
        assertTrue(isValidBaseUrl("https://a.b/v1"))
        assertFalse(isValidBaseUrl("http://a.b"))
        assertFalse(isValidBaseUrl(""))
        assertFalse(isValidBaseUrl("https://"))
        assertFalse(isValidBaseUrl("ftp://a"))
        assertFalse(isValidBaseUrl("https://has space.com"))
    }

    @Test
    fun customNameIsHost() {
        assertEquals("llm.example.com", customDisplayName("https://llm.example.com/v1"))
        assertEquals("Custom endpoint", customDisplayName(""))
        assertEquals("Custom endpoint", customDisplayName("not a url"))
    }

    @Test
    fun officialAnthropicByHost() {
        assertTrue(isOfficialAnthropic("https://api.anthropic.com"))
        assertFalse(isOfficialAnthropic("https://api.moonshot.ai/anthropic"))
        assertFalse(isOfficialAnthropic("https://api.anthropic.com.evil.example"))
    }
}
