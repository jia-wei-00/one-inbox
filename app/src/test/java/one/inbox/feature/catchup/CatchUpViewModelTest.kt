package one.inbox.feature.catchup

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import one.inbox.capture.CapturedMessage
import one.inbox.core.AppInfoProvider
import one.inbox.billing.FakeSubscriptions
import one.inbox.data.InboxRepository
import one.inbox.data.db.AppDatabase
import one.inbox.data.settings.ApiKeyStore
import one.inbox.data.settings.ProviderSettings
import one.inbox.data.settings.SettingsStore
import one.inbox.summary.provider.ProviderConfig
import one.inbox.summary.CatchUpRepository
import one.inbox.summary.SummarizeResult
import one.inbox.summary.Summarizer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

private class GatedSummarizer(val gate: CompletableDeferred<Unit>, val json: String) : Summarizer {
    @Volatile var calls = 0
    override suspend fun summarize(prompt: String, config: ProviderConfig, apiKey: String): SummarizeResult {
        calls++
        gate.await()
        return SummarizeResult.Json(json)
    }
}

private const val REPLY_JSON =
    """{"needs_reply":[{"conversation_id":"c1","summary":"Bob asks about lunch"}],"worth_knowing":[],"low_priority":[]}"""

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CatchUpViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var inbox: InboxRepository

    private val waIcon = ImageBitmap(4, 4)

    private val appInfo = object : AppInfoProvider {
        override fun label(pkg: String) = "label:$pkg"
        override fun icon(pkg: String): ImageBitmap? = if (pkg == "com.whatsapp") waIcon else null
        override fun isLaunchable(pkg: String) = true
        override fun launchIntent(pkg: String): Intent? = null
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication() as Context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        inbox = InboxRepository(db.inboxDao())
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private lateinit var providers: ProviderSettings

    private fun TestScope.repo(key: String?, summarizer: Summarizer): CatchUpRepository {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tmp.root, "t.preferences_pb") }
        providers = ProviderSettings(dataStore)
        return CatchUpRepository(
            inbox,
            SettingsStore(dataStore),
            providers,
            FakeKeyStore(key),
            FakeSubscriptions(),
            summarizer,
            backgroundScope, // stands in for the application scope: outlives the ViewModel
        )
    }

    private fun TestScope.vm(repo: CatchUpRepository): CatchUpViewModel =
        CatchUpViewModel(repo, inbox, appInfo, providers).also {
            it.state.onEach { }.launchIn(backgroundScope)
        }

    private fun TestScope.vm(key: String?, summarizer: Summarizer): CatchUpViewModel = vm(repo(key, summarizer))

    private suspend fun seed() = inbox.save(
        listOf(
            CapturedMessage("wa:alice", "com.whatsapp", "Alice", false, "A", false, "hi", 1000, "a"),
            CapturedMessage("tg:bob", "org.telegram.messenger", "Bob", false, "B", false, "yo", 2000, "b"),
        ),
    )

    @Test
    fun summarizeShowsRunningThenLatest() = runTest {
        seed()
        val gate = CompletableDeferred<Unit>()
        val summarizer = GatedSummarizer(gate, REPLY_JSON)
        val vm = vm("k", summarizer)
        vm.summarize()
        assertTrue(vm.state.first { it.running }.running)
        vm.summarize() // ignored while running
        gate.complete(Unit)
        val s = vm.state.first { !it.running && it.latest != null }
        assertEquals(1, summarizer.calls)
        assertNull(s.message)
        assertEquals(2, s.latest!!.unreadCount)
        val label = s.labels["tg:bob"]
        assertNotNull(label)
        assertEquals("Bob", label!!.title)
        assertEquals("label:org.telegram.messenger", label.appName)
    }

    @Test
    fun closingTheScreenMidRunStillStoresTheSummary() = runTest {
        seed()
        val gate = CompletableDeferred<Unit>()
        val summarizer = GatedSummarizer(gate, REPLY_JSON)
        val repo = repo("k", summarizer)
        val vm = vm(repo)
        vm.summarize()
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { while (summarizer.calls == 0) delay(10) }
        }
        vm.viewModelScope.cancel() // what ViewModel.onCleared does when the screen is popped
        gate.complete(Unit)
        val stored = withContext(Dispatchers.Default) {
            withTimeout(5_000) { repo.latest.first { it != null } }
        }
        assertEquals(2, stored!!.unreadCount)
    }

    @Test
    fun noApiKeySetsMessage() = runTest {
        seed()
        val vm = vm(null, GatedSummarizer(CompletableDeferred(), REPLY_JSON))
        vm.summarize()
        val s = vm.state.first { it.message != null }
        assertFalse(s.running)
        assertEquals("Add an API key in Settings", s.message)
        assertNull(s.latest)
    }

    @Test
    fun markAllReadDelegatesToRepository() = runTest {
        seed()
        val gate = CompletableDeferred<Unit>().also { it.complete(Unit) }
        val vm = vm("k", GatedSummarizer(gate, REPLY_JSON))
        vm.summarize()
        vm.state.first { it.latest != null && !it.running }
        assertEquals(2, inbox.unread().size)
        inbox.save(listOf(CapturedMessage("wa:alice", "com.whatsapp", "Alice", false, "A", false, "later", 3000, "late")))
        vm.markAllRead()
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { while (inbox.unread().size > 1) delay(20) }
        }
        assertEquals(listOf("late"), inbox.unread().map { it.dedupeKey })
    }

    @Test
    fun missingConversationRowFallsBackToAppNameFromKey() = runTest {
        val key = "0|com.whatsapp|Ghost"
        inbox.save(listOf(CapturedMessage(key, "com.whatsapp", "Ghost", false, "G", false, "boo", 1000, "g")))
        db.openHelper.writableDatabase.execSQL("DELETE FROM conversations")
        val json = """{"needs_reply":[{"conversation_id":"c1","summary":"Ghost says boo"}],"worth_knowing":[],"low_priority":[]}"""
        val vm = vm("k", GatedSummarizer(CompletableDeferred<Unit>().also { it.complete(Unit) }, json))
        vm.summarize()
        val s = vm.state.first { it.latest != null && !it.running }
        assertEquals(ItemLabel(title = null, appName = "label:com.whatsapp"), s.labels[key])
    }

    @Test
    fun iconsAreLookedUpByPackage() = runTest {
        val vm = vm(null, GatedSummarizer(CompletableDeferred(), REPLY_JSON))
        assertSame(waIcon, vm.icon("com.whatsapp"))
        assertNull(vm.icon("org.telegram.messenger"))
    }

    @Test
    fun packageOfSplitsTheConversationKey() {
        assertEquals("com.whatsapp", packageOf("0|com.whatsapp|Mom"))
        assertEquals("org.telegram.messenger", packageOf("0|org.telegram.messenger|Bob|with|bars"))
        assertNull(packageOf("malformed-key"))
    }

    @Test
    fun stateNamesTheActiveProvider() = runTest {
        val vm = vm(null, GatedSummarizer(CompletableDeferred(), REPLY_JSON))
        assertEquals("Claude", vm.state.first().providerName)
        providers.setActive("qwen")
        assertEquals("Qwen (Alibaba)", vm.state.first { it.providerName != "Claude" }.providerName)
    }
}
