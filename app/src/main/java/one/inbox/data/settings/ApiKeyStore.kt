package one.inbox.data.settings

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import one.inbox.summary.provider.Providers
import javax.inject.Inject

/** One API key per provider id (see [one.inbox.summary.provider.Providers]). */
interface ApiKeyStore {
    suspend fun get(providerId: String): String?
    suspend fun set(providerId: String, key: String)
    suspend fun clear(providerId: String)
}

/**
 * The DataStore entry for a provider's key. Claude keeps the entry it had before providers
 * existed, so an installed app's key carries over.
 */
internal fun apiKeyPrefName(providerId: String): String =
    if (providerId == Providers.DEFAULT_ID) "api_key_enc" else "api_key_enc_$providerId"

/** API keys encrypted with an AES/GCM key held in AndroidKeyStore; DataStore keeps base64(iv + ciphertext). */
class KeystoreApiKeyStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : ApiKeyStore {
    private fun prefKey(providerId: String) = stringPreferencesKey(apiKeyPrefName(providerId))

    override suspend fun get(providerId: String): String? {
        val stored = dataStore.data.first()[prefKey(providerId)] ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, IV_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun set(providerId: String, key: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.iv + cipher.doFinal(key.toByteArray(Charsets.UTF_8))
        dataStore.edit { it[prefKey(providerId)] = Base64.encodeToString(encrypted, Base64.NO_WRAP) }
    }

    override suspend fun clear(providerId: String) {
        dataStore.edit { it.remove(prefKey(providerId)) }
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "one_inbox_api_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ApiKeyModule {
    @Binds
    abstract fun apiKeyStore(impl: KeystoreApiKeyStore): ApiKeyStore
}
