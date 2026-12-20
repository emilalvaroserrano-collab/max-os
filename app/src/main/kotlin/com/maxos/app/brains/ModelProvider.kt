package com.maxos.app.brains

/** Capabilities of a sub-agent model. Voice is never routed through here. */
data class Capabilities(val tools: Boolean, val vision: Boolean, val json: Boolean, val maxContext: Int = 32_000)

interface ModelProvider {
    val id: String
    val capabilities: Capabilities
    suspend fun chat(prompt: String, image: ByteArray? = null, model: String? = null): String
    suspend fun health(): Boolean
}

data class ModelInfo(val id: String, val provider: String, val free: Boolean, val pricePerMillion: Double = 0.0)

/** Only models the user ticked may be used. Free models are on by default; paid are never auto-approved. */
class ApprovalChecklist(private val load: (String) -> String?, private val save: (String, String?) -> Unit) {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private var approved: Set<String> = load(KEY)?.let { runCatching { json.decodeFromString<Set<String>>(it) }.getOrNull() }.orEmpty().toSet()
    private var autoFree = loadAuto()

    private fun loadAuto(): Boolean = load(AUTO_KEY)?.toBooleanStrictOrNull() ?: true

    fun isApproved(model: ModelInfo): Boolean = if (model.free && autoFree) true else model.id in approved
    fun approve(id: String) {
        approved = approved + id
        persist()
    }
    fun revoke(id: String) {
        approved = approved - id
        persist()
    }
    fun setAutoFree(on: Boolean) {
        autoFree = on
        persist()
    }
    fun autoFree() = autoFree
    fun approved() = approved.toSet()

    private fun persist() {
        save(KEY, json.encodeToString(approved))
        save(AUTO_KEY, autoFree.toString())
    }

    companion object {
        const val KEY = "approved_models"
        const val AUTO_KEY = "auto_free_models"
    }
}

/** Watches quota signals and picks the next ready model. Rotates models, never accounts. */
class ModelRotator(
    private val models: () -> List<ModelInfo>,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val cooldownMs: Long = 15 * 60_000L,
    private val maxSwitches: Int = 5
) {
    private val cooling = HashMap<String, Long>()
    private var switches = 0

    fun ready(): List<ModelInfo> {
        val now = clock()
        cooling.entries.removeIf { it.value <= now }
        return models().filterNot { it.id in cooling }
    }

    fun nextAfter(failed: String): ModelInfo? {
        val current = models().firstOrNull { failed.contains(it.id) }
        if (current != null) cooling[current.id] = clock() + cooldownMs
        return ready().firstOrNull()
    }

    fun isQuotaError(http: Int, body: String): Boolean = http == 429 || http == 402 ||
        Regex("(quota|rate.?limit|out of budget|budget exceeded|free tier|daily cap)", RegexOption.IGNORE_CASE).containsMatchIn(body)

    fun resetSwitches() {
        switches = 0
    }
    fun canSwitch() = switches < maxSwitches
    fun noteSwitch() {
        switches++
    }
    fun cooldowns(): Map<String, Long> = cooling.toMap()
}
