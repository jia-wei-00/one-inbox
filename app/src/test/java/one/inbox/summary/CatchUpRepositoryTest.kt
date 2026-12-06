package one.inbox.summary

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import one.inbox.billing.FakeSubscriptions
import one.inbox.billing.Subscriptions
import one.inbox.capture.CapturedMessage
import one.inbox.data.InboxRepository
import one.inbox.data.db.AppDatabase
import one.inbox.data.settings.ApiKeyStore
import one.inbox.data.settings.ProviderSettings
import one.inbox.data.settings.SettingsStore
import one.inbox.summary.provider.ProviderConfig
import one.inbox.summary.provider.Providers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

private class FakeKeyStore(key: String?, providerId: String = "anthropic") : ApiKeyStore {
    val keys = mutableMapOf<String, String>().apply { if (key != null) put(providerId, key) }
    override suspend fun get(providerId: String) = keys[providerId]
    override suspend fun set(providerId: String, key: String) { keys[providerId] = key }
    override suspend fun clear(providerId: String) { keys.remove(providerId) }
}

private class FakeSummarizer(var result: SummarizeResult) : Summarizer {
    var calls = 0
    var lastPrompt: String? = null
    var lastConfig: ProviderConfig? = null
    var lastKey: String? = null
    override suspend fun summarize(prompt: String, config: ProviderConfig, apiKey: String): SummarizeResult {
        calls++
        lastPrompt = prompt
        lastConfig = config
        lastKey = apiKey
        return result
    }
}

private const val REPLY_JSON =
    """{"needs_reply":[{"conversation_id":"c1","summary":"Alice asks about lunch"}],"worth_knowing":[],"low_priority":[{"conversation_id":"c2","summary":"Bob memes"}]}"""

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CatchUpRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var inbox: InboxRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication() as Context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        inbox = InboxRepository(db.inboxDao())
    }

    @After
    fun tearDown() = db.close()

    private lateinit var providers: ProviderSettings
    private lateinit var settings: SettingsStore

    private fun TestScope.repo(key: String?, summarizer: Summarizer) = repo(FakeKeyStore(key), summarizer)

    private fun TestScope.repo(
        keys: FakeKeyStore,
        summarizer: Summarizer,
        subscriptions: Subscriptions = FakeSubscriptions(),
    ): CatchUpRepository {
        // One DataStore, as in the app: settings and provider settings share the "settings" file.
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tmp.root, "t.preferences_pb") }
        settings = SettingsStore(dataStore)
        providers = ProviderSettings(dataStore)
        return CatchUpRepository(inbox, settings, providers, keys, subscriptions, summarizer, backgroundScope)
    }

    private fun msg(dedupe: String, conv: String, pkg: String, ts: Long) =
        CapturedMessage(conv, pkg, conv, false, "S", false, "text $dedupe", ts, dedupe)

    private suspend fun seed() = inbox.save(
        listOf(
            msg("a", "wa:alice", "com.whatsapp", 1000),
            msg("b", "tg:bob", "org.telegram.messenger", 2000),
        ),
    )

    @Test
    fun noApiKeyShortCircuits() = runTest {
        seed()
        val s = FakeSummarizer(SummarizeResult.Json(REPLY_JSON))
        assertEquals(CatchUpOutcome.NoApiKey, repo(null, s).run())
        assertEquals(0, s.calls)
    }

    @Test
    fun oneInboxAiSendsThePlayPurchaseTokenAsTheKey() = runTest {
        seed()
        val s = FakeSummarizer(SummarizeResult.Json(REPLY_JSON))
        val r = repo(FakeKeyStore(null), s, FakeSubscriptions(token = "play-token"))
        providers.setActive(Providers.ONE_INBOX_ID)
        assertTrue(r.run() is CatchUpOutcome.Done)
        assertEquals("play-token", s.lastKey)
        assertEquals(Providers.ONE_INBOX_ID, s.lastConfig?.id)
    }

    @Test
    fun oneInboxAiWithoutASubscriptionAsksForOne() = runTest {
        seed()
        val s = FakeSummarizer(SummarizeResult.Json(REPLY_JSON))
        // A saved key for another provider must not be sent to the One Inbox AI server.
        val r = repo(FakeKeyStore("sk-claude"), s, FakeSubscriptions(token = null))
        providers.setActive(Providers.ONE_INBOX_ID)
        assertEquals(CatchUpOutcome.NoSubscription, r.run())
        assertEquals(0, s.calls)
    }

    @Test
    fun noUnreadShortCircuits() = runTest {
        val s = FakeSummarizer(SummarizeResult.Json(REPLY_JSON))
        assertEquals(CatchUpOutcome.NoUnread, repo("k", s).run())
        assertEquals(0, s.calls)
    }

    @Test
    fun successStoresLatestWithCountsAndKeys() = runTest {
        seed()
        val r = repo("k", FakeSummarizer(SummarizeResult.Json(REPLY_JSON)))
        val outcome = r.run()
        assertTrue(outcome is CatchUpOutcome.Done)
        val stored = r.latest.first()
        assertNotNull(stored)
        assertEquals((outcome as CatchUpOutcome.Done).stored, stored)
        assertEquals(2, stored!!.unreadCount)
        assertEquals(2, stored.appCount)
        assertEquals(0, stored.droppedCount)
        assertEquals(2, stored.includedIds.size)
        // newest conversation (tg:bob) is c1
        assertEquals(listOf("tg:bob"), stored.catchUp.needsReply.map { it.conversationKey })
        assertEquals(listOf("wa:alice"), stored.catchUp.lowPriority.map { it.conversationKey })
        assertEquals(2, inbox.unread().size)
    }

    @Test
    fun markSummaryReadOnlyClearsIncluded() = runTest {
        seed()
        val r = repo("k", FakeSummarizer(SummarizeResult.Json(REPLY_JSON)))
        r.run()
        inbox.save(listOf(msg("c", "wa:alice", "com.whatsapp", 3000)))
        assertEquals(1, r.newSinceCount.first())
        r.markSummaryRead()
        assertEquals(listOf("c"), inbox.unread().map { it.dedupeKey })
        assertEquals(1, r.newSinceCount.first())
    }

    @Test
    fun ownRepliesSinceOldestUnreadAreSentButNotCounted() = runTest {
        seed()
        inbox.save(
            listOf(
                CapturedMessage("wa:alice", "com.whatsapp", "wa:alice", false, "You", true, "on my way", 1500, "me1"),
                CapturedMessage("wa:alice", "com.whatsapp", "wa:alice", false, "You", true, "old reply", 500, "me0"),
            ),
        )
        val s = FakeSummarizer(SummarizeResult.Json(REPLY_JSON))
        val outcome = repo("k", s).run()
        assertTrue(outcome is CatchUpOutcome.Done)
        val prompt = s.lastPrompt!!
        assertTrue(prompt, prompt.contains("You: on my way"))
        assertFalse(prompt, prompt.contains("old reply"))
        val stored = (outcome as CatchUpOutcome.Done).stored
        assertEquals(2, stored.unreadCount)
        assertEquals(inbox.unread().map { it.id }.sorted(), stored.includedIds.sorted())
    }

    @Test
    fun failureLeavesUnreadAndPreviousSummary() = runTest {
        seed()
        val s = FakeSummarizer(SummarizeResult.Json(REPLY_JSON))
        val r = repo("k", s)
        r.run()
        val first = r.latest.first()
        s.result = SummarizeResult.Failed("No connection")
        assertEquals(CatchUpOutcome.Failed("No connection"), r.run())
        assertEquals(first, r.latest.first())
        s.result = SummarizeResult.Refused
        assertEquals(CatchUpOutcome.Refused("Claude"), r.run())
        assertEquals(first, r.latest.first())
        s.result = SummarizeResult.Json("not json")
        assertEquals(CatchUpOutcome.Failed("Couldn't read the summary"), r.run())
        assertEquals(first, r.latest.first())
        assertEquals(2, inbox.unread().size)
    }

    @Test
    fun usesActiveProviderAndItsKey() = runTest {
        seed()
        val keys = FakeKeyStore("k-claude").apply { keys["deepseek"] = "k-ds" }
        val s = FakeSummarizer(SummarizeResult.Json(REPLY_JSON))
        val r = repo(keys, s)
        providers.setActive("deepseek")
        assertTrue(r.run() is CatchUpOutcome.Done)
        assertEquals("deepseek", s.lastConfig!!.id)
        assertEquals("k-ds", s.lastKey)
        assertEquals("DeepSeek", r.latest.first()!!.providerName)
    }

    @Test
    fun switchingToProviderWithoutKeyIsNoApiKey() = runTest {
        seed()
        val s = FakeSummarizer(SummarizeResult.Json(REPLY_JSON))
        val r = repo("k-claude", s)
        providers.setActive("openai")
        assertEquals(CatchUpOutcome.NoApiKey, r.run())
        assertEquals(0, s.calls)
    }

    @Test
    fun upgradeKeepsClaude() = runTest {
        seed()
        val s = FakeSummarizer(SummarizeResult.Json(REPLY_JSON))
        assertTrue(repo("k-claude", s).run() is CatchUpOutcome.Done)
        assertEquals("anthropic", s.lastConfig!!.id)
        assertEquals("claude-opus-5-5", s.lastConfig!!.model)
        assertEquals("k-claude", s.lastKey)
    }

    @Test
    fun fencedJsonIsParsed() = runTest {
        seed()
        val fenced = "```json\n" + REPLY_JSON + "\n```"
        assertTrue(repo("k", FakeSummarizer(SummarizeResult.Json(fenced))).run() is CatchUpOutcome.Done)
    }

    @Test
    fun oldStoredSummaryDecodesAsClaude() = runTest {
        val r = repo("k", FakeSummarizer(SummarizeResult.Json(REPLY_JSON)))
        settings.setLastCatchUpJson(
            """{"catchUp":{"needsReply":[],"worthKnowing":[],"lowPriority":[]},"generatedAt":1,"includedIds":[],""" +
                """"unreadCount":0,"appCount":0,"droppedCount":0}""",
        )
        assertEquals("Claude", r.latest.first()!!.providerName)
    }

    @Test
    fun unexpectedSummarizerErrorBecomesAFailedOutcome() = runTest {
        seed()
        val r = repo("k", object : Summarizer {
            override suspend fun summarize(prompt: String, config: ProviderConfig, apiKey: String): SummarizeResult =
                throw IllegalStateException("boom with k")
        })
        r.start()
        val outcome = r.lastOutcome.first { it != null }
        assertEquals(CatchUpOutcome.Failed(MSG_SUMMARY_FAILED), outcome)
        assertFalse(r.running.first { !it })
    }

    @Test
    fun customWithoutBaseUrlAsksForOne() = runTest {
        seed()
        val keys = FakeKeyStore("k", "custom")
        val s = FakeSummarizer(SummarizeResult.Json(REPLY_JSON))
        val r = repo(keys, s)
        providers.setActive("custom")
        assertEquals(CatchUpOutcome.Failed(MSG_ADD_BASE_URL), r.run())
        providers.setBaseUrl("custom", "https://llm.example.com/v1")
        assertEquals(CatchUpOutcome.Failed(MSG_ADD_MODEL), r.run())
        assertEquals(0, s.calls)
    }
}
