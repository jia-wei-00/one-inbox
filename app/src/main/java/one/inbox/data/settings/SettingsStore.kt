package one.inbox.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import one.inbox.BuildConfig
import one.inbox.core.ChatApps
import one.inbox.daily.DEFAULT_DAILY_MINUTES
import javax.inject.Inject

class SettingsStore @Inject constructor(private val dataStore: DataStore<Preferences>) {
    private val allowedKey = stringSetPreferencesKey("allowed_packages")
    private val onboardingKey = booleanPreferencesKey("onboarding_done")
    private val seenKey = stringSetPreferencesKey("seen_packages")
    private val sidebarKey = booleanPreferencesKey("sidebar_open")
    private val catchUpKey = stringPreferencesKey("last_catch_up_json")
    private val autoDeleteKey = intPreferencesKey("auto_delete_read_days")
    private val dailyKey = booleanPreferencesKey("daily_catch_up")
    private val dailyMinutesKey = intPreferencesKey("daily_catch_up_minutes")

    private val defaults get() = ChatApps.defaultAllowlist(BuildConfig.DEBUG)

    val allowedPackages: Flow<Set<String>> = dataStore.data.map { it[allowedKey] ?: defaults }

    suspend fun setAllowed(packageName: String, allowed: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[allowedKey] ?: defaults
            prefs[allowedKey] = if (allowed) current + packageName else current - packageName
        }
    }

    val onboardingDone: Flow<Boolean> = dataStore.data.map { it[onboardingKey] ?: false }

    suspend fun setOnboardingDone(done: Boolean) {
        dataStore.edit { it[onboardingKey] = done }
    }

    val sidebarOpen: Flow<Boolean> = dataStore.data.map { it[sidebarKey] ?: true }

    suspend fun setSidebarOpen(open: Boolean) {
        dataStore.edit { it[sidebarKey] = open }
    }

    suspend fun toggleSidebar() {
        dataStore.edit { it[sidebarKey] = !(it[sidebarKey] ?: true) }
    }

    /** Read chats older than this many days are deleted automatically; 0 means never. */
    val autoDeleteDays: Flow<Int> = dataStore.data.map { it[autoDeleteKey] ?: 0 }

    suspend fun setAutoDeleteDays(days: Int) {
        dataStore.edit { it[autoDeleteKey] = days }
    }

    val dailyCatchUp: Flow<Boolean> = dataStore.data.map { it[dailyKey] ?: false }

    suspend fun setDailyCatchUp(enabled: Boolean) {
        dataStore.edit { it[dailyKey] = enabled }
    }

    /** The daily catch-up's time, in minutes after midnight. */
    val dailyCatchUpMinutes: Flow<Int> = dataStore.data.map { it[dailyMinutesKey] ?: DEFAULT_DAILY_MINUTES }

    suspend fun setDailyCatchUpMinutes(minutes: Int) {
        dataStore.edit { it[dailyMinutesKey] = minutes }
    }

    val lastCatchUpJson: Flow<String?> = dataStore.data.map { it[catchUpKey] }

    suspend fun setLastCatchUpJson(json: String) {
        dataStore.edit { it[catchUpKey] = json }
    }

    val seenPackages: Flow<Set<String>> = dataStore.data.map { it[seenKey] ?: emptySet() }

    suspend fun addSeenPackage(packageName: String) {
        dataStore.edit { prefs ->
            val current = prefs[seenKey] ?: emptySet()
            if (packageName !in current) prefs[seenKey] = current + packageName
        }
    }
}
