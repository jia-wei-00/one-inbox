package one.inbox.feature.settings

import android.app.Activity
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import one.inbox.BuildConfig
import one.inbox.billing.SubscriptionPlan
import one.inbox.billing.SubscriptionStatus
import one.inbox.billing.Subscriptions
import one.inbox.core.AppInfoProvider
import one.inbox.core.ChatApps
import one.inbox.daily.DEFAULT_DAILY_MINUTES
import one.inbox.daily.DailyScheduler
import one.inbox.data.InboxCleaner
import one.inbox.data.InboxRepository
import one.inbox.data.settings.ApiKeyStore
import one.inbox.data.settings.ProviderSettings
import one.inbox.data.settings.SettingsStore
import one.inbox.feature.catchup.MSG_NO_API_KEY
import one.inbox.summary.ModelListResult
import one.inbox.summary.ModelLister
import one.inbox.summary.provider.ProviderConfig
import one.inbox.summary.provider.ProviderFormat
import one.inbox.summary.provider.ProviderPreset
import one.inbox.summary.provider.Providers
import one.inbox.summary.provider.isValidBaseUrl
import one.inbox.summary.provider.toConfig
import javax.inject.Inject

data class AppToggle(val packageName: String, val label: String, val allowed: Boolean)

data class SettingsUiState(
    /** Whether the selected provider has a saved key. */
    val hasKey: Boolean = false,
    val keyMessage: String? = null,
    val apps: List<AppToggle> = emptyList(),
    /** Auto-delete period for read chats in days; 0 is Off. */
    val autoDeleteDays: Int = 0,
    /** Chats with nothing unread, i.e. what "Clear read chats" would delete. */
    val readChats: Int = 0,
    val cleanupMessage: String? = null,
    /** A chosen auto-delete period that would delete chats right away, waiting for confirmation. */
    val confirmAutoDelete: AutoDeleteConfirm? = null,
    val providers: List<ProviderPreset> = Providers.ALL,
    /** The selected provider, with the owner's model and URL edits applied. */
    val provider: ProviderConfig = Providers.preset(Providers.DEFAULT_ID).toConfig(),
    /** Model ids from the last "Load models", for the picker. */
    val models: List<String> = emptyList(),
    val modelsLoading: Boolean = false,
    val modelsMessage: String? = null,
    val urlError: String? = null,
    val subscription: SubscriptionStatus = SubscriptionStatus.Checking,
    /** One Inbox AI's plans, priced by Play; empty until Play answers. */
    val plans: List<SubscriptionPlan> = emptyList(),
    val dailyCatchUp: Boolean = false,
    /** The daily catch-up's time, in minutes after midnight. */
    val dailyMinutes: Int = DEFAULT_DAILY_MINUTES,
)

data class AutoDeleteConfirm(val days: Int, val chats: Int)

private data class CleanupState(val days: Int, val readChats: Int, val message: String?, val confirm: AutoDeleteConfirm?)

private data class ModelsState(val ids: List<String> = emptyList(), val loading: Boolean = false, val message: String? = null)

private data class ProviderState(val config: ProviderConfig, val models: ModelsState, val urlError: String?)

private data class ExtrasState(
    val subscription: SubscriptionStatus,
    val plans: List<SubscriptionPlan>,
    val daily: Boolean,
    val dailyMinutes: Int,
)

const val MSG_KEY_SAVED = "Key saved"
const val MSG_KEY_SAVE_FAILED = "Couldn't save the key"
const val MSG_KEY_INVALID = "The key has spaces or hidden characters; copy it again"

/** API keys are printable ASCII; anything else (a newline, a zero-width space) can't go in a header. */
fun isValidKey(key: String): Boolean = key.isNotEmpty() && key.all { it in '!'..'~' }
const val URL_ERROR = "Use an https:// URL"
const val MSG_NO_MODELS = "No models returned"

fun cleanupMessage(deleted: Int): String = when (deleted) {
    0 -> "No read chats to delete"
    1 -> "Deleted 1 chat"
    else -> "Deleted $deleted chats"
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsStore,
    private val apiKeys: ApiKeyStore,
    private val appInfo: AppInfoProvider,
    private val inbox: InboxRepository,
    private val cleaner: InboxCleaner,
    private val providers: ProviderSettings,
    private val modelLister: ModelLister,
    private val subscriptions: Subscriptions,
    private val dailyScheduler: DailyScheduler,
) : ViewModel() {
    /** Bumped on every key save or clear, so [hasKey] re-reads the store. */
    private val keyVersion = MutableStateFlow(0)
    private val keyMessage = MutableStateFlow<String?>(null)
    private val cleanupStatus = MutableStateFlow<String?>(null)
    private val pendingAutoDelete = MutableStateFlow<AutoDeleteConfirm?>(null)
    private val models = MutableStateFlow(ModelsState())
    private val urlError = MutableStateFlow<String?>(null)
    private var modelsJob: Job? = null

    /** Tagged with the provider it was read for, so a switch never shows the old provider's answer. */
    private val keyState = combine(providers.activeId, keyVersion) { id, _ -> id }
        .mapLatest { id -> id to (readKey(id) != null) }

    // PackageManager lookups (isLaunchable, label) stay off the main thread.
    private val apps = combine(settings.allowedPackages, settings.seenPackages) { allowed, seen ->
        val packages = (ChatApps.DEFAULT.keys + allowed + seen.filter(appInfo::isLaunchable))
            .filter { it != BuildConfig.APPLICATION_ID }.distinct()
        packages.map { AppToggle(it, appInfo.label(it), it in allowed) }
            .sortedBy { it.label.lowercase() }
    }.flowOn(Dispatchers.Default)

    private val cleanup = combine(
        settings.autoDeleteDays,
        inbox.readConversationCount(),
        cleanupStatus,
        pendingAutoDelete,
        ::CleanupState,
    )

    private val provider = combine(providers.activeConfig, models, urlError, ::ProviderState)

    private val extras = combine(
        subscriptions.status,
        subscriptions.plans,
        settings.dailyCatchUp,
        settings.dailyCatchUpMinutes,
        ::ExtrasState,
    )

    val state: StateFlow<SettingsUiState> = combine(
        combine(keyState, keyMessage, ::Pair),
        apps,
        cleanup,
        provider,
        extras,
    ) { (key, msg), apps, c, p, x ->
        SettingsUiState(
            hasKey = key.first == p.config.id && key.second,
            keyMessage = msg,
            apps = apps,
            autoDeleteDays = c.days,
            readChats = c.readChats,
            cleanupMessage = c.message,
            confirmAutoDelete = c.confirm,
            provider = p.config,
            models = p.models.ids,
            modelsLoading = p.models.loading,
            modelsMessage = p.models.message,
            urlError = p.urlError,
            subscription = x.subscription,
            plans = x.plans,
            dailyCatchUp = x.daily,
            dailyMinutes = x.dailyMinutes,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        // Play's prices and the owner's subscription, for the One Inbox AI choice.
        if (Providers.ALL.any { it.id == Providers.ONE_INBOX_ID }) viewModelScope.launch { subscriptions.refresh() }
    }

    fun icon(packageName: String): ImageBitmap? = appInfo.icon(packageName)

    /** Switches the provider Catch-up uses; the screen then shows that provider's own key, model and URL. */
    fun selectProvider(id: String) {
        // A list still loading belongs to the old provider.
        modelsJob?.cancel()
        keyMessage.value = null
        models.value = ModelsState()
        urlError.value = null
        viewModelScope.launch { providers.setActive(id) }
    }

    /** Saves the key for [providerId], the provider the screen showed when Save was tapped. */
    fun saveKey(providerId: String, raw: String, onSaved: () -> Unit = {}) {
        val key = raw.trim()
        if (key.isEmpty()) return
        if (!isValidKey(key)) {
            keyMessage.value = MSG_KEY_INVALID
            return
        }
        viewModelScope.launch {
            keyMessage.value = try {
                withContext(Dispatchers.IO) { apiKeys.set(providerId, key) }
                keyVersion.value++
                onSaved()
                MSG_KEY_SAVED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MSG_KEY_SAVE_FAILED
            }
        }
    }

    fun clearKey(providerId: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { apiKeys.clear(providerId) }
                keyVersion.value++
                keyMessage.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                keyMessage.value = MSG_KEY_SAVE_FAILED
            }
        }
    }

    /** Blank restores the preset's default model. */
    fun saveModel(providerId: String, raw: String) {
        viewModelScope.launch { providers.setModel(providerId, raw) }
    }

    /** Blank restores the preset's URL; anything but https is refused and not saved. */
    fun saveBaseUrl(providerId: String, raw: String) {
        val url = raw.trim()
        if (url.isNotEmpty() && !isValidBaseUrl(url)) {
            urlError.value = URL_ERROR
            return
        }
        urlError.value = null
        viewModelScope.launch { providers.setBaseUrl(providerId, url) }
    }

    fun setCustomFormat(format: ProviderFormat) {
        viewModelScope.launch { providers.setCustomFormat(format) }
    }

    /** Asks the selected endpoint for its models, with the saved key. */
    fun loadModels() {
        modelsJob?.cancel()
        modelsJob = viewModelScope.launch {
            val config = providers.activeConfig.first()
            val key = readKey(config.id)
            if (key == null) {
                models.value = ModelsState(message = MSG_NO_API_KEY)
                return@launch
            }
            models.value = ModelsState(loading = true)
            val result = modelLister.listModels(config, key)
            // Dropped if the owner switched provider meanwhile (cancellation can miss a blocking call).
            if (providers.activeId.first() != config.id) return@launch
            models.value = when (result) {
                is ModelListResult.Ok ->
                    if (result.ids.isEmpty()) ModelsState(message = MSG_NO_MODELS) else ModelsState(ids = result.ids)
                is ModelListResult.Failed -> ModelsState(message = result.message)
            }
        }
    }

    fun purchase(activity: Activity, plan: SubscriptionPlan) = subscriptions.purchase(activity, plan)

    /** Asks Play again, e.g. after subscribing on another phone. */
    fun restorePurchases() {
        viewModelScope.launch { subscriptions.refresh() }
    }

    fun setDailyCatchUp(enabled: Boolean) {
        viewModelScope.launch {
            settings.setDailyCatchUp(enabled)
            if (enabled) dailyScheduler.schedule(settings.dailyCatchUpMinutes.first()) else dailyScheduler.cancel()
        }
    }

    fun setDailyTime(minuteOfDay: Int) {
        viewModelScope.launch {
            settings.setDailyCatchUpMinutes(minuteOfDay)
            if (settings.dailyCatchUp.first()) dailyScheduler.schedule(minuteOfDay)
        }
    }

    fun setAllowed(packageName: String, allowed: Boolean) {
        viewModelScope.launch { settings.setAllowed(packageName, allowed) }
    }

    /**
     * Chooses the auto-delete period. It applies at once; if that would delete chats right away,
     * it waits for [confirmAutoDelete] instead (a mis-tap on "7 days" shouldn't wipe a month of chats).
     */
    fun setAutoDeleteDays(days: Int) {
        viewModelScope.launch {
            val chats = cleaner.wouldDelete(days)
            if (chats > 0) pendingAutoDelete.value = AutoDeleteConfirm(days, chats) else applyAutoDelete(days)
        }
    }

    fun confirmAutoDelete() {
        val pending = pendingAutoDelete.value ?: return
        pendingAutoDelete.value = null
        viewModelScope.launch { applyAutoDelete(pending.days) }
    }

    fun cancelAutoDelete() {
        pendingAutoDelete.value = null
    }

    private suspend fun applyAutoDelete(days: Int) {
        settings.setAutoDeleteDays(days)
        val deleted = cleaner.autoClean()
        if (deleted > 0) cleanupStatus.value = cleanupMessage(deleted)
    }

    /** Deletes every chat with nothing unread (the UI confirms first). */
    fun clearReadChats() {
        viewModelScope.launch {
            cleanupStatus.value = cleanupMessage(inbox.deleteReadConversations())
        }
    }

    private suspend fun readKey(providerId: String): String? = try {
        withContext(Dispatchers.IO) { apiKeys.get(providerId) }?.takeIf { it.isNotBlank() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
