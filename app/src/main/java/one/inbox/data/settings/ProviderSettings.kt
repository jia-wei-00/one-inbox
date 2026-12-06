package one.inbox.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import one.inbox.summary.provider.ProviderConfig
import one.inbox.summary.provider.ProviderFormat
import one.inbox.summary.provider.Providers
import one.inbox.summary.provider.customDisplayName
import one.inbox.summary.provider.normalizeBaseUrl
import one.inbox.summary.provider.toConfig
import javax.inject.Inject

/**
 * Which provider Catch-up uses, and the owner's per-provider overrides of the preset base URL and
 * model (plus the custom slot's format). Keys live in [ApiKeyStore], one per provider id.
 */
class ProviderSettings @Inject constructor(private val dataStore: DataStore<Preferences>) {
    private val activeKey = stringPreferencesKey("active_provider")
    private val customFormatKey = stringPreferencesKey("provider_custom_format")
    private fun baseUrlKey(id: String) = stringPreferencesKey("provider_${id}_base_url")
    private fun modelKey(id: String) = stringPreferencesKey("provider_${id}_model")

    val activeId: Flow<String> = dataStore.data.map { Providers.preset(it[activeKey] ?: Providers.DEFAULT_ID).id }
        .distinctUntilChanged()

    suspend fun setActive(id: String) {
        dataStore.edit { it[activeKey] = Providers.preset(id).id }
    }

    fun config(id: String): Flow<ProviderConfig> = dataStore.data.map { resolve(it, id) }.distinctUntilChanged()

    val activeConfig: Flow<ProviderConfig> =
        dataStore.data.map { resolve(it, Providers.preset(it[activeKey] ?: Providers.DEFAULT_ID).id) }
            .distinctUntilChanged()

    /** Saves a base URL override, normalized for the provider's format; blank restores the preset's. */
    suspend fun setBaseUrl(id: String, raw: String) {
        dataStore.edit { prefs ->
            val url = normalizeBaseUrl(raw, formatOf(prefs, id))
            if (url.isEmpty()) prefs.remove(baseUrlKey(id)) else prefs[baseUrlKey(id)] = url
        }
    }

    /** Saves a model override; blank restores the preset's. */
    suspend fun setModel(id: String, raw: String) {
        dataStore.edit { prefs ->
            val model = raw.trim()
            if (model.isEmpty()) prefs.remove(modelKey(id)) else prefs[modelKey(id)] = model
        }
    }

    suspend fun setCustomFormat(format: ProviderFormat) {
        dataStore.edit { it[customFormatKey] = format.name }
    }

    private fun formatOf(prefs: Preferences, id: String): ProviderFormat =
        Providers.preset(id).format
            ?: prefs[customFormatKey]?.let { name -> ProviderFormat.entries.firstOrNull { it.name == name } }
            ?: ProviderFormat.OpenAi

    private fun resolve(prefs: Preferences, id: String): ProviderConfig {
        val preset = Providers.preset(id)
        // Its server picks the model, and its URL is part of the build.
        if (Providers.isManaged(preset.id)) return preset.toConfig()
        val format = formatOf(prefs, preset.id)
        // Normalized again on read: the custom format may have changed since the URL was saved.
        val baseUrl = normalizeBaseUrl(prefs[baseUrlKey(preset.id)] ?: preset.baseUrl, format)
        val name = if (preset.id == Providers.CUSTOM_ID) customDisplayName(baseUrl) else preset.name
        return ProviderConfig(preset.id, name, format, baseUrl, prefs[modelKey(preset.id)] ?: preset.model)
    }
}
