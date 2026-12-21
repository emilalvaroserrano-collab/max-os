package com.maxos.app.storage

import android.content.Context
import com.maxos.app.agent.ToolResult
import com.maxos.app.agent.ToolStatus
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A tracked effect's lifecycle. PENDING and UNCERTAIN block new tracked effects until reviewed. */
@Serializable
enum class EffectState { PENDING, COMPLETED, FAILED, UNCERTAIN }

/**
 * One write-ahead record. Only identifiers, tool names, timestamps and short non-secret hints are
 * kept; never executable arguments, screen contents or reusable consent.
 */
@Serializable
data class EffectRecord(
    val id: String,
    val tool: String,
    val state: EffectState,
    val at: Long,
    val taskId: String? = null,
    val expected: String? = null,
    val observed: String? = null
) {
    val unresolved: Boolean get() = state == EffectState.PENDING || state == EffectState.UNCERTAIN
}

/** What to record before dispatching a tracked effect. */
data class EffectRequest(val tool: String, val taskId: String? = null, val expected: String? = null)

/**
 * Write-ahead journal for approved effects. The marker is committed before dispatch, so a crash
 * can only leave an unresolved record, never a silently replayed action. Keeps the last
 * [MAX_RECORDS] settled records plus every unresolved one.
 */
class EffectJournal(
    initial: List<EffectRecord> = emptyList(),
    private val save: suspend (List<EffectRecord>) -> Boolean,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val newId: () -> String = { UUID.randomUUID().toString() }
) {
    private val gate = Mutex()
    private val records = initial.toMutableList()
    private val _history = MutableStateFlow(records.toList())
    val history: StateFlow<List<EffectRecord>> = _history.asStateFlow()
    private val review = MutableStateFlow(records.any { it.unresolved })
    val needsReview = review.asStateFlow()

    suspend fun run(request: EffectRequest = EffectRequest(tool = "effect"), dispatch: suspend () -> ToolResult): ToolResult = gate.withLock {
        if (review.value) return reviewRequired()
        val record = EffectRecord(
            id = newId(),
            tool = request.tool.take(64),
            state = EffectState.PENDING,
            at = now(),
            taskId = request.taskId?.take(64),
            expected = request.expected?.take(120)
        )
        // Do not enter the action unless the write-ahead record was durably committed.
        if (!commit(records + record, updateReview = false)) {
            review.value = true
            return ToolResult.blocked("Could not save progress. No action was taken.")
        }
        var settled = false
        var recorded = false
        try {
            currentCoroutineContext().ensureActive()
            val result = dispatch()
            settled = result.status == ToolStatus.DONE || result.status == ToolStatus.BLOCKED
            val nextState = when (result.status) {
                ToolStatus.DONE -> EffectState.COMPLETED
                ToolStatus.BLOCKED -> EffectState.FAILED
                else -> EffectState.UNCERTAIN
            }
            commit(update(record.id, nextState, result.status.wire))
            recorded = true
            if (settled) {
                result
            } else {
                ToolResult.failed(
                    "I couldn't verify the outcome. Check the app before retrying and review the interruption in Max settings.",
                    buildJsonObject { put("reason", "outcome_unknown") }
                )
            }
        } finally {
            // Cancellation or an exception before a result is recorded stays UNCERTAIN, never silently cleared.
            if (!recorded) commit(update(record.id, EffectState.UNCERTAIN, "interrupted"))
        }
    }

    /** Settings only. Marks reviewed records failed so the marker clears. Cannot execute anything. */
    suspend fun reviewed(id: String? = null): Boolean = gate.withLock {
        val next = records.map { r ->
            if (r.unresolved && (id == null || r.id == id)) r.copy(state = EffectState.FAILED, observed = "reviewed") else r
        }
        commit(next)
    }

    fun reviewRequired() = ToolResult.blocked("Check the previous action in its app, then review the interruption in Max settings.")

    private fun update(id: String, state: EffectState, observed: String?): List<EffectRecord> =
        records.map { if (it.id == id) it.copy(state = state, observed = observed) else it }

    private suspend fun commit(next: List<EffectRecord>, updateReview: Boolean = true): Boolean {
        val pruned = prune(next)
        val ok = withContext(NonCancellable) { save(pruned) }
        if (ok) {
            records.clear()
            records.addAll(pruned)
            _history.value = records.toList()
        }
        if (updateReview) review.value = !ok || records.any { it.unresolved }
        return ok
    }

    /** Every unresolved record is kept; settled history is bounded. */
    private fun prune(list: List<EffectRecord>): List<EffectRecord> {
        val unresolved = list.filter { it.unresolved }
        val keepSettled = (MAX_RECORDS - unresolved.size).coerceAtLeast(0)
        val settled = list.filterNot { it.unresolved }.takeLast(keepSettled)
        val keep = (unresolved + settled).map { it.id }.toSet()
        return list.filter { it.id in keep }
    }

    companion object {
        const val MAX_RECORDS = 20
        private val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }
        private val LIST = ListSerializer(EffectRecord.serializer())
        private var instance: EffectJournal? = null

        internal fun encodeRecords(records: List<EffectRecord>): String = JSON.encodeToString(LIST, records)

        internal fun decodeRecords(raw: String): List<EffectRecord> =
            runCatching { JSON.decodeFromString(LIST, raw) }.getOrDefault(emptyList())

        /**
         * Records from disk. A PENDING record means the process stopped mid-effect, and a marker
         * from the older boolean format still needs review, even if it cannot be read as records.
         */
        internal fun loadRecords(stored: String?, legacyMarker: Boolean): List<EffectRecord> {
            val loaded = stored?.let(::decodeRecords).orEmpty()
            val initial = loaded.map {
                if (it.state == EffectState.PENDING) it.copy(state = EffectState.UNCERTAIN, observed = "interrupted before finishing") else it
            }.toMutableList()
            if (legacyMarker && initial.none { it.unresolved }) {
                initial += EffectRecord(
                    id = "legacy-${initial.size + 1}",
                    tool = "unknown",
                    state = EffectState.UNCERTAIN,
                    at = 0L,
                    observed = "interrupted in an earlier version"
                )
            }
            return initial
        }

        @Synchronized
        fun open(context: Context): EffectJournal {
            instance?.let { return it }
            val prefs = securePrefs(context.applicationContext, "maxos_effects")
            val initial = loadRecords(prefs.getString("records", null), prefs.contains("pending"))
            return EffectJournal(initial, { next ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        val editor = prefs.edit().putString("records", encodeRecords(next))
                        if (next.any { it.unresolved }) editor.putString("pending", "v2") else editor.remove("pending")
                        editor.commit()
                    }.getOrDefault(false)
                }
            }).also { instance = it }
        }
    }
}
