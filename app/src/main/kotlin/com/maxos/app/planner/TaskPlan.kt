package com.maxos.app.planner

import com.maxos.app.agent.ToolResult
import com.maxos.app.agent.str
import com.maxos.app.coworkers.ScreenRead
import com.maxos.app.storage.MemoryStore
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What kind of visible evidence a checkpoint accepts. */
enum class GoalKind {
    /** A unique visible, non-editable control with this exact label. */
    CONTROL,

    /** The screen body contains this text, e.g. what was just typed, a file name or a result. */
    TEXT,

    /** The screen body no longer contains this text, e.g. a dialog or error was dismissed. */
    ABSENT
}

/** A linear plan. Each checkpoint depends only on its predecessor and can never invoke a tool. */
data class GoalCheck(val label: String, val pkg: String?, val checked: Boolean?, val kind: GoalKind = GoalKind.CONTROL) {
    fun met(read: ScreenRead): Boolean {
        if (read.secure || read.packageName == null) return false
        if (pkg != null && read.packageName != pkg) return false
        return when (kind) {
            GoalKind.CONTROL -> controlMet(read)
            GoalKind.TEXT -> body(read).contains(label, ignoreCase = true)
            GoalKind.ABSENT -> !body(read).contains(label, ignoreCase = true)
        }
    }

    private fun controlMet(read: ScreenRead): Boolean {
        val node = read.index.values.singleOrNull {
            it.visible && !it.password && !it.editable && it.label.equals(label, ignoreCase = true)
        } ?: return false
        return checked == null || (node.checkable && node.checked == checked)
    }

    /** The formatter's first line is the app header; a package name there is not on-screen evidence. */
    private fun body(read: ScreenRead) = read.text.substringAfter('\n', "")

    fun describe(): String = when (kind) {
        GoalKind.CONTROL -> "a visible control \"$label\"" + (checked?.let { if (it) " (on)" else " (off)" } ?: "")
        GoalKind.TEXT -> "the text \"$label\" on screen"
        GoalKind.ABSENT -> "\"$label\" gone from the screen"
    }

    companion object {
        fun parse(raw: JsonElement?): GoalCheck? {
            val obj = raw as? JsonObject ?: return null
            if (obj.keys.any { it !in setOf("label", "package", "checked", "kind") }) return null
            val label = (obj["label"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: return null
            if (label.length !in 1..120 || MemoryStore.isSecret(label)) return null
            val pkg = obj.str("package")
            if ("package" in obj && (pkg == null || !PACKAGE.matches(pkg))) return null
            val kind = if ("kind" !in obj) {
                GoalKind.CONTROL
            } else {
                val raw = (obj["kind"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: return null
                GoalKind.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: return null
            }
            val checked = (obj["checked"] as? JsonPrimitive)?.booleanOrNull
            if ("checked" in obj && (checked == null || kind != GoalKind.CONTROL)) return null
            return GoalCheck(label, pkg, checked, kind)
        }

        private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(?:[.][A-Za-z0-9_]+)+")
    }
}

class TaskPlan(private val checks: List<GoalCheck>) {
    var completed = 0
        private set
    val next get() = checks.getOrNull(completed)
    val total get() = checks.size

    /** A model summary cannot stand in for a matched observation. */
    fun verify(screen: ScreenRead, proposal: JsonObject): ToolResult? {
        val check = next ?: GoalCheck.parse(proposal["evidence"])
        if (check == null || !check.met(screen)) {
            return ToolResult.failed(
                "I couldn't verify the requested result on the current screen. Check it before retrying.",
                buildJsonObject { put("reason", "unverified_goal") }
            )
        }
        completed++
        if (completed < total) return null
        val state = check.checked?.let { if (it) " (on)" else " (off)" }.orEmpty()
        val summary = when (check.kind) {
            GoalKind.CONTROL -> "Verified on screen: ${check.label}$state."
            GoalKind.TEXT -> "The screen shows \"${check.label}\". This proves the text is visible, not that it was delivered."
            GoalKind.ABSENT -> "\"${check.label}\" is no longer on the screen."
        }
        return ToolResult.done(
            summary,
            buildJsonObject {
                put("verified_steps", completed)
                put(
                    "evidence_type",
                    when (check.kind) {
                        GoalKind.CONTROL -> "visible_control"
                        GoalKind.TEXT -> "visible_text"
                        GoalKind.ABSENT -> "absent_text"
                    }
                )
            }
        )
    }

    companion object {
        fun parse(raw: JsonElement?): TaskPlan? {
            if (raw == null) return TaskPlan(emptyList())
            if (raw !is JsonArray || raw.size !in 1..8) return null
            return TaskPlan(raw.map { GoalCheck.parse(it) ?: return null })
        }
    }
}
