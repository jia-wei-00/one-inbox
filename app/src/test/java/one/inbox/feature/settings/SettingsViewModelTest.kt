package one.inbox.feature.settings

import androidx.activity.ComponentActivity
import one.inbox.billing.FakeSubscriptions
import one.inbox.billing.SubscriptionPlan
import one.inbox.billing.SubscriptionStatus
import one.inbox.daily.DEFAULT_DAILY_MINUTES
import one.inbox.daily.DailyScheduler
import org.robolectric.Robolectric
import android.content.Context
import android.content.Intent
import androidx.room.Room
import org.robolectric.RuntimeEnvironment
import androidx.compose.ui.graphics.ImageBitmap
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import one.inbox.core.AppInfoProvider
import one.inbox.core.ChatApps
import one.inbox.capture.CapturedMessage
import one.inbox.data.InboxCleaner
import one.inbox.data.InboxRepository
import one.inbox.data.db.AppDatabase
import one.inbox.data.settings.ApiKeyStore
import one.inbox.data.settings.ProviderSettings
import one.inbox.data.settings.SettingsStore
import one.inbox.summary.ModelListResult
import one.inbox.summary.ModelLister
import one.inbox.summary.provider.ProviderConfig
import one.inbox.summary.provider.ProviderFormat
import one.inbox.feature.catchup.MSG_NO_API_KEY
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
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
class SettingsViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private val appInfo = object : AppInfoProvider {
        override fun label(pkg: String) = "label:$pkg"
        override fun icon(pkg: String): ImageBitmap? = null
        override fun isLaunchable(pkg: String) = pkg == "com.example.chat"
        override fun launchIntent(pkg: String): Intent? = null
    }
    private var failing = false
    private val stored = mutableMapOf<String, String>()
    private val keys = object : ApiKeyStore {
        override suspend fun get(providerId: String): String? = stored[providerId]
        override suspend fun set(providerId: String, key: String) {
            if (failing) throw IllegalStateException("keystore")
            stored[providerId] = key
        }
        override suspend fun clear(providerId: String) {
            if (failing) throw IllegalStateException("keystore")
            stored.remove(providerId)
        }
    }

    private var models: ModelListResult = ModelListResult.Ok(emptyList())
    private var listCalls = 0
    private val lister = object : ModelLister {
        override suspend fun listModels(config: ProviderConfig, apiKey: String): ModelListResult {
            listCalls++
            return models
        }
    }
    private lateinit var providers: ProviderSettings
    private val subscriptions = FakeSubscriptions()

    private class FakeScheduler : DailyScheduler {
        val scheduled = mutableListOf<Int>()
        var cancelled = 0
        override fun schedule(minuteOfDay: Int) { scheduled += minuteOfDay }
        override fun scheduleNext(minuteOfDay: Int) = error("only the worker calls this")
        override fun cancel() { cancelled++ }
    }
    private val scheduler = FakeScheduler()

    private lateinit var db: AppDatabase
    private lateinit var repo: InboxRepository

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = RuntimeEnvironment.getApplication() as Context
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = InboxRepository(db.inboxDao())
    }

    @After fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun kotlinx.coroutines.test.TestScope.vm(): Pair<SettingsViewModel, SettingsStore> {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tmp.root, "t.preferences_pb") }
        val store = SettingsStore(dataStore)
        providers = ProviderSettings(dataStore)
        return SettingsViewModel(store, keys, appInfo, repo, InboxCleaner(repo, store), providers, lister, subscriptions, scheduler) to store
    }

    @Test
    fun seenNonLaunchablePackagesAreHidden() = runTest {
        val (vm, store) = vm()
        store.addSeenPackage("com.example.chat")
        store.addSeenPackage("com.android.systemui")
        store.setAllowed("com.example.allowed", true)
        val pkgs = vm.state.first { "com.example.chat" in it.apps.map { a -> a.packageName } }.apps.map { it.packageName }
        assertFalse("com.android.systemui" in pkgs)
        assertTrue("com.example.allowed" in pkgs)
        assertTrue(ChatApps.DEFAULT.keys.all { it in pkgs })
    }

    @Test
    fun saveAndClearFailuresDoNotCrash() = runTest {
        val (vm, _) = vm()
        failing = true
        vm.saveKey("anthropic", "sk-x")
        assertEquals(MSG_KEY_SAVE_FAILED, vm.state.first { it.keyMessage != null }.keyMessage)
        vm.clearKey("anthropic")
        assertEquals(MSG_KEY_SAVE_FAILED, vm.state.first().keyMessage)
    }

    private fun msg(dedupe: String, conv: String, ts: Long) =
        CapturedMessage(conv, "com.whatsapp", conv, false, "Someone", false, "hi", ts, dedupe)

    @Test
    fun clearReadChatsKeepsUnreadOnesAndReportsTheCount() = runTest {
        val (vm, _) = vm()
        repo.save(listOf(msg("a", "wa:read", 1000), msg("b", "wa:unread", 2000)))
        repo.markConversationRead("wa:read")
        assertEquals(1, vm.state.first { it.readChats == 1 }.readChats)
        vm.clearReadChats()
        val state = vm.state.first { it.cleanupMessage != null && it.readChats == 0 }
        assertEquals("Deleted 1 chat", state.cleanupMessage)
        assertEquals(0, state.readChats)
        assertEquals(listOf("wa:unread"), repo.conversations(null).first().map { it.key })
    }

    @Test
    fun aPeriodThatWouldDeleteChatsAsksFirst() = runTest {
        val (vm, store) = vm()
        val old = System.currentTimeMillis() - 40L * 24 * 60 * 60 * 1000
        repo.save(listOf(msg("a", "wa:old", old)))
        repo.markConversationRead("wa:old")
        assertEquals(0, vm.state.first { it.readChats == 1 }.autoDeleteDays)

        vm.setAutoDeleteDays(30)
        assertEquals(AutoDeleteConfirm(30, 1), vm.state.first { it.confirmAutoDelete != null }.confirmAutoDelete)
        assertEquals(0, store.autoDeleteDays.first())
        vm.cancelAutoDelete()
        assertEquals(null, vm.state.first { it.confirmAutoDelete == null }.confirmAutoDelete)
        assertEquals(1, repo.conversations(null).first().size)

        vm.setAutoDeleteDays(30)
        vm.state.first { it.confirmAutoDelete != null }
        vm.confirmAutoDelete()
        val done = vm.state.first { it.autoDeleteDays == 30 && it.readChats == 0 && it.cleanupMessage != null }
        assertEquals("Deleted 1 chat", done.cleanupMessage)
        assertTrue(repo.conversations(null).first().isEmpty())
    }

    @Test
    fun aPeriodThatDeletesNothingAppliesWithoutAsking() = runTest {
        val (vm, store) = vm()
        repo.save(listOf(msg("a", "wa:recent", System.currentTimeMillis())))
        repo.markConversationRead("wa:recent")
        vm.setAutoDeleteDays(7)
        assertEquals(7, vm.state.first { it.autoDeleteDays == 7 }.autoDeleteDays)
        assertEquals(null, vm.state.value.confirmAutoDelete)
        assertEquals(7, store.autoDeleteDays.first())
        assertEquals(1, repo.conversations(null).first().size)
    }

    @Test
    fun cleanupMessagePluralises() {
        assertEquals("Deleted 1 chat", cleanupMessage(1))
        assertEquals("Deleted 3 chats", cleanupMessage(3))
        assertEquals("No read chats to delete", cleanupMessage(0))
    }

    @Test
    fun selectingProviderShowsItsOwnKeyState() = runTest {
        stored["anthropic"] = "k-claude"
        val (vm, _) = vm()
        assertTrue(vm.state.first { it.hasKey }.hasKey)
        vm.selectProvider("openai")
        val openai = vm.state.first { it.provider.id == "openai" }
        assertFalse(openai.hasKey)
        assertEquals("ChatGPT (OpenAI)", openai.provider.displayName)
        vm.selectProvider("anthropic")
        assertTrue(vm.state.first { it.provider.id == "anthropic" && it.hasKey }.hasKey)
    }

    @Test
    fun saveKeyStoresUnderActiveProvider() = runTest {
        val (vm, _) = vm()
        vm.selectProvider("deepseek")
        vm.state.first { it.provider.id == "deepseek" }
        vm.saveKey("deepseek", " sk-ds ")
        vm.state.first { it.hasKey }
        assertEquals(mapOf("deepseek" to "sk-ds"), stored)
        vm.clearKey("deepseek")
        vm.state.first { !it.hasKey }
        assertTrue(stored.isEmpty())
    }

    @Test
    fun modelAndUrlEditsAreSavedForActiveProvider() = runTest {
        val (vm, _) = vm()
        vm.selectProvider("qwen")
        vm.saveModel("qwen", "qwen-max")
        vm.saveBaseUrl("qwen", "https://dashscope.aliyuncs.com/compatible-mode/v1/")
        val s = vm.state.first { it.provider.model == "qwen-max" && it.provider.baseUrl.contains("//dashscope.") }
        assertEquals("https://dashscope.aliyuncs.com/compatible-mode/v1", s.provider.baseUrl)
        assertEquals(null, s.urlError)
    }

    @Test
    fun invalidUrlIsRejectedAndNotSaved() = runTest {
        val (vm, _) = vm()
        vm.saveBaseUrl("anthropic", "http://x.example.com")
        val s = vm.state.first { it.urlError != null }
        assertEquals(URL_ERROR, s.urlError)
        assertEquals("https://api.anthropic.com", s.provider.baseUrl)
    }

    @Test
    fun customFormatIsSaved() = runTest {
        val (vm, _) = vm()
        vm.selectProvider("custom")
        vm.setCustomFormat(ProviderFormat.Anthropic)
        assertEquals(ProviderFormat.Anthropic, vm.state.first { it.provider.format == ProviderFormat.Anthropic && it.provider.id == "custom" }.provider.format)
    }

    @Test
    fun loadModelsFillsList() = runTest {
        stored["anthropic"] = "k"
        models = ModelListResult.Ok(listOf("a", "b"))
        val (vm, _) = vm()
        vm.state.first { it.hasKey }
        vm.loadModels()
        val s = vm.state.first { it.models.isNotEmpty() }
        assertEquals(listOf("a", "b"), s.models)
        assertFalse(s.modelsLoading)
        assertEquals(null, s.modelsMessage)
    }

    @Test
    fun loadModelsReportsFailureAndEmptyList() = runTest {
        stored["anthropic"] = "k"
        val (vm, _) = vm()
        vm.state.first { it.hasKey }
        models = ModelListResult.Failed("Invalid API key")
        vm.loadModels()
        assertEquals("Invalid API key", vm.state.first { it.modelsMessage != null }.modelsMessage)
        models = ModelListResult.Ok(emptyList())
        vm.loadModels()
        assertEquals("No models returned", vm.state.first { it.modelsMessage == "No models returned" }.modelsMessage)
    }

    @Test
    fun loadModelsWithoutKey() = runTest {
        val (vm, _) = vm()
        vm.loadModels()
        assertEquals(MSG_NO_API_KEY, vm.state.first { it.modelsMessage != null }.modelsMessage)
        assertEquals(0, listCalls)
    }

    @Test
    fun switchingProviderClearsModelList() = runTest {
        stored["anthropic"] = "k"
        models = ModelListResult.Ok(listOf("a"))
        val (vm, _) = vm()
        vm.state.first { it.hasKey }
        vm.loadModels()
        vm.state.first { it.models.isNotEmpty() }
        vm.selectProvider("mistral")
        val s = vm.state.first { it.provider.id == "mistral" }
        assertTrue(s.models.isEmpty())
        assertEquals(null, s.modelsMessage)
    }

    @Test
    fun keyWithInvalidCharactersIsRejected() = runTest {
        val (vm, _) = vm()
        vm.saveKey("anthropic", "sk-abc\ndef")
        assertEquals(MSG_KEY_INVALID, vm.state.first { it.keyMessage != null }.keyMessage)
        vm.saveKey("anthropic", "sk-abc\u200Bdef")
        assertTrue(stored.isEmpty())
    }

    @Test
    fun savesTargetTheProviderShownNotTheActiveOne() = runTest {
        val (vm, _) = vm()
        vm.saveModel("deepseek", "ds-model")
        assertEquals("ds-model", providers.config("deepseek").first { it.model == "ds-model" }.model)
        assertEquals("claude-opus-5-5", providers.config("anthropic").first().model)
    }

    @Test
    fun aModelListForAnotherProviderIsDropped() = runTest {
        stored["anthropic"] = "k"
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slow = object : ModelLister {
            override suspend fun listModels(config: ProviderConfig, apiKey: String): ModelListResult {
                gate.await()
                return ModelListResult.Ok(listOf("claude-a"))
            }
        }
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tmp.root, "slow.preferences_pb") }
        val store = SettingsStore(dataStore)
        providers = ProviderSettings(dataStore)
        val vm = SettingsViewModel(store, keys, appInfo, repo, InboxCleaner(repo, store), providers, slow, subscriptions, scheduler)
        vm.state.first { it.hasKey }
        vm.loadModels()
        vm.state.first { it.modelsLoading }
        vm.selectProvider("mistral")
        vm.state.first { it.provider.id == "mistral" }
        gate.complete(Unit)
        val s = vm.state.first { it.provider.id == "mistral" && !it.modelsLoading }
        assertTrue(s.models.isEmpty())
    }

    @Test
    fun asksPlayAboutTheSubscriptionOnOpen() = runTest {
        subscriptions.token = "play-token"
        val (vm, _) = vm()
        assertEquals(SubscriptionStatus.Active, vm.state.first { it.subscription == SubscriptionStatus.Active }.subscription)
        assertEquals(1, subscriptions.refreshes)
    }

    @Test
    fun plansAndPurchasesGoThroughPlay() = runTest {
        val plan = SubscriptionPlan("offer", "RM 3.90", yearly = false)
        subscriptions.plans.value = listOf(plan)
        val (vm, _) = vm()
        assertEquals(listOf(plan), vm.state.first { it.plans.isNotEmpty() }.plans)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).get()
        vm.purchase(activity, plan)
        assertEquals(listOf(plan), subscriptions.purchased)
        vm.restorePurchases()
        assertEquals(2, subscriptions.refreshes)
    }

    @Test
    fun dailyCatchUpIsScheduledMovedAndCancelled() = runTest {
        val (vm, _) = vm()
        assertFalse(vm.state.first().dailyCatchUp)
        vm.setDailyCatchUp(true)
        val on = vm.state.first { it.dailyCatchUp }
        assertEquals(DEFAULT_DAILY_MINUTES, on.dailyMinutes)
        vm.setDailyTime(21 * 60 + 30)
        vm.state.first { it.dailyMinutes == 21 * 60 + 30 }
        vm.setDailyCatchUp(false)
        vm.state.first { !it.dailyCatchUp }
        assertEquals(listOf(DEFAULT_DAILY_MINUTES, 21 * 60 + 30), scheduler.scheduled)
        assertEquals(1, scheduler.cancelled)
    }

    @Test
    fun changingTheTimeWhileOffSchedulesNothing() = runTest {
        val (vm, _) = vm()
        vm.setDailyTime(7 * 60)
        vm.state.first { it.dailyMinutes == 7 * 60 }
        assertEquals(emptyList<Int>(), scheduler.scheduled)
    }
}
