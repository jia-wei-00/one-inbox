package one.inbox.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import one.inbox.summary.provider.ProviderConfig
import one.inbox.summary.provider.ProviderFormat
import one.inbox.summary.provider.Providers
import one.inbox.summary.provider.toConfig
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProviderSettingsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.settings() = ProviderSettings(
        PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tmp.root, "p.preferences_pb") },
    )

    @Test
    fun freshInstallIsClaude() = runTest {
        val s = settings()
        assertEquals("anthropic", s.activeId.first())
        assertEquals(
            ProviderConfig("anthropic", "Claude", ProviderFormat.Anthropic, "https://api.anthropic.com", "claude-opus-5-5"),
            s.activeConfig.first(),
        )
    }

    @Test
    fun activeFollowsSelectionAndUnknownIdIsClaude() = runTest {
        val s = settings()
        s.setActive("deepseek")
        assertEquals("DeepSeek", s.activeConfig.first().displayName)
        s.setActive("gone-provider")
        assertEquals("anthropic", s.activeId.first())
    }

    @Test
    fun oneInboxAiIgnoresUrlAndModelEdits() = runTest {
        val s = settings()
        s.setActive(Providers.ONE_INBOX_ID)
        s.setModel(Providers.ONE_INBOX_ID, "qwen-max")
        s.setBaseUrl(Providers.ONE_INBOX_ID, "https://elsewhere.example/v1")
        assertEquals(Providers.preset(Providers.ONE_INBOX_ID).toConfig(), s.activeConfig.first())
    }

    @Test
    fun overridesArePerProvider() = runTest {
        val s = settings()
        s.setModel("openai", " m1 ")
        assertEquals("m1", s.config("openai").first().model)
        assertEquals(Providers.preset("deepseek").model, s.config("deepseek").first().model)
        s.setModel("openai", "  ")
        assertEquals(Providers.preset("openai").model, s.config("openai").first().model)
    }

    @Test
    fun baseUrlIsNormalized() = runTest {
        val s = settings()
        s.setCustomFormat(ProviderFormat.Anthropic)
        s.setBaseUrl("custom", "https://gw.example.com/v1/")
        assertEquals("https://gw.example.com", s.config("custom").first().baseUrl)
        s.setBaseUrl("qwen", "https://dashscope.aliyuncs.com/compatible-mode/v1/")
        assertEquals("https://dashscope.aliyuncs.com/compatible-mode/v1", s.config("qwen").first().baseUrl)
        s.setBaseUrl("qwen", "")
        assertEquals(Providers.preset("qwen").baseUrl, s.config("qwen").first().baseUrl)
    }

    @Test
    fun customUsesHostNameAndChosenFormat() = runTest {
        val s = settings()
        val fresh = s.config("custom").first()
        assertEquals("Custom endpoint", fresh.displayName)
        assertEquals(ProviderFormat.OpenAi, fresh.format)
        s.setBaseUrl("custom", "https://llm.example.com/v1")
        s.setCustomFormat(ProviderFormat.Anthropic)
        val c = s.config("custom").first()
        assertEquals("llm.example.com", c.displayName)
        assertEquals(ProviderFormat.Anthropic, c.format)
    }

    @Test
    fun apiKeyPrefNames() {
        assertEquals("api_key_enc", apiKeyPrefName("anthropic"))
        assertEquals("api_key_enc_qwen", apiKeyPrefName("qwen"))
    }
}
