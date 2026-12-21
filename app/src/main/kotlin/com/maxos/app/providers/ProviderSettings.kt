package com.maxos.app.providers

import android.content.Context
import com.maxos.app.storage.SecureApiKeyStore
import com.maxos.app.storage.securePrefs
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** What one model has been used for on this phone. */
@Serializable
data class Spend(val requests: Int = 0, val inputTokens: Long = 0, val outputTokens: Long = 0, val usd: Double = 0.0)

/**
 * The user's provider setup. Production storage is sealed with an Android Keystore key, so keys and
 * addresses are never readable at rest and are never logged.
 */
class ProviderSettings(
    private val load: (String) -> String?,
    private val save: (String, String?) -> Unit,
    private val geminiKey: () -> String? = { null },
    private val setGeminiKey: (String?) -> Unit = {}
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun key(id: String): String? = if (id == Providers.GEMINI) geminiKey() else load("key_$id")?.takeIf { it.isNotBlank() }

    fun setKey(id: String, key: String?) {
        val clean = key?.trim()?.takeIf { it.isNotEmpty() }
        if (id == Providers.GEMINI) setGeminiKey(clean) else save("key_$id", clean)
    }

    fun baseUrl(provider: Provider): String = load("url_${provider.id}")?.takeIf { it.isNotBlank() } ?: provider.baseUrl

    fun setBaseUrl(id: String, url: String?) = save("url_$id", url?.trim()?.takeIf { it.isNotEmpty() })

    var freeOnly: Boolean
        get() = load(FREE_ONLY) == "true"
        set(value) = save(FREE_ONLY, value.toString())

    var privateOnly: Boolean
        get() = load(PRIVATE_ONLY) == "true"
        set(value) = save(PRIVATE_ONLY, value.toString())

    /** Who carries the live voice conversation, and with which model (null: the built-in default). */
    var voiceProvider: String
        get() = load(VOICE_PROVIDER)?.takeIf { Providers.find(it)?.realtime == true } ?: Providers.GEMINI
        set(value) = save(VOICE_PROVIDER, value)

    var voiceModel: String?
        get() = load(VOICE_MODEL)?.takeIf { it.isNotBlank() }
        set(value) = save(VOICE_MODEL, value?.trim())

    fun choice(role: Role): ModelRef? = ModelRef.parse(load("role_${role.key}"))

    fun choose(role: Role, ref: ModelRef?) = save("role_${role.key}", ref?.encode())

    fun models(id: String): List<Model> = load("models_$id")?.let { runCatching { json.decodeFromString(MODELS, it) }.getOrNull() }.orEmpty()

    fun setModels(id: String, models: List<Model>) = save("models_$id", json.encodeToString(MODELS, models.take(MAX_MODELS)))

    /** Whether a conversation can start with the chosen voice provider. */
    fun voiceReady(): Boolean = Providers.find(voiceProvider)?.let { usable(it) && (!privateOnly || isPrivate(it)) } == true

    fun usable(provider: Provider): Boolean = Network.allowed(baseUrl(provider)) && (!provider.needsKey || key(provider.id) != null)

    fun isPrivate(provider: Provider): Boolean = provider.private || Network.isPrivate(baseUrl(provider))

    fun usage(): Map<String, Spend> = load(USAGE)?.let { runCatching { json.decodeFromString(SPENDS, it) }.getOrNull() }.orEmpty()

    @Synchronized
    fun record(ref: ModelRef, reply: Reply, usd: Double) {
        val all = usage().toMutableMap()
        val old = all[ref.encode()] ?: Spend()
        all[ref.encode()] = Spend(old.requests + 1, old.inputTokens + reply.inputTokens, old.outputTokens + reply.outputTokens, old.usd + usd)
        save(USAGE, json.encodeToString(SPENDS, all))
    }

    fun clearUsage() = save(USAGE, null)

    companion object {
        private const val FREE_ONLY = "free_only"
        private const val PRIVATE_ONLY = "private_only"
        private const val VOICE_PROVIDER = "voice_provider"
        private const val VOICE_MODEL = "voice_model"
        private const val USAGE = "usage"
        private const val MAX_MODELS = 600
        private val MODELS = ListSerializer(Model.serializer())
        private val SPENDS = MapSerializer(String.serializer(), Spend.serializer())

        fun open(context: Context): ProviderSettings {
            val prefs = securePrefs(context.applicationContext, "maxos_providers")
            val gemini = SecureApiKeyStore(context.applicationContext)
            return ProviderSettings(
                { prefs.getString(it, null) },
                { key, value -> if (value == null) prefs.edit().remove(key).apply() else prefs.edit().putString(key, value).apply() },
                geminiKey = gemini::get,
                setGeminiKey = { if (it == null) gemini.clear() else gemini.set(it) }
            )
        }
    }
}
