package one.inbox.summary.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneInboxPresetTest {
    @Test
    fun oneInboxAiIsListedFirstWhenTheServerIsConfigured() {
        val presets = Providers.presets(oneInboxAiUrl = "https://ai.example/v1")
        assertEquals(
            ProviderPreset(Providers.ONE_INBOX_ID, "One Inbox AI", ProviderFormat.OpenAi, "https://ai.example/v1", "default"),
            presets.first(),
        )
        assertEquals(Providers.DEFAULT_ID, presets[1].id)
    }

    @Test
    fun oneInboxAiIsHiddenWithoutAServer() {
        assertFalse(Providers.presets(oneInboxAiUrl = "").any { it.id == Providers.ONE_INBOX_ID })
    }

    @Test
    fun onlyOneInboxAiIsManaged() {
        assertTrue(Providers.isManaged(Providers.ONE_INBOX_ID))
        assertFalse(Providers.isManaged(Providers.DEFAULT_ID))
        assertFalse(Providers.isManaged(Providers.CUSTOM_ID))
    }
}
