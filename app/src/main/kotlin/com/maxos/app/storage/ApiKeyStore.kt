package com.maxos.app.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

interface ApiKeyStore {
    fun get(): String?
    fun set(key: String)
    fun clear()
}

internal fun securePrefs(context: Context, file: String): SharedPreferences = EncryptedSharedPreferences.create(
    context,
    file,
    MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
)

/** API key encrypted with an Android Keystore-backed master key (D7). Never logged. */
class SecureApiKeyStore(context: Context) : ApiKeyStore {
    private val prefs = securePrefs(context, FILE)

    override fun get(): String? = prefs.getString(KEY, null)?.takeIf { it.isNotBlank() }
    override fun set(key: String) = prefs.edit().putString(KEY, key.trim()).apply()
    override fun clear() = prefs.edit().remove(KEY).apply()

    private companion object {
        const val FILE = "maxos_secure"
        const val KEY = "gemini_api_key"
    }
}
