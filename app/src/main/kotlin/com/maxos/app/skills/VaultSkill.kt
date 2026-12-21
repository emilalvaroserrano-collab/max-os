package com.maxos.app.skills

import com.maxos.app.access.SensitiveApps
import com.maxos.app.agent.ToolResult
import com.maxos.app.agent.toStringMap
import com.maxos.app.coworkers.FieldFinder
import com.maxos.app.coworkers.Resolution
import com.maxos.app.coworkers.ScreenRead
import com.maxos.app.storage.Vault
import com.maxos.app.storage.VaultEntry
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray

/** A password box on screen: the app it belongs to and the id it has there. */
data class PasswordField(val packageName: String, val app: String, val id: String)

/** What the vault needs from the phone. Values only ever go to these two places: a password box, or the user's eyes. */
interface VaultHost {
    /** The password box [target] names on the current screen, or null. */
    suspend fun passwordField(target: String): PasswordField?
    suspend fun type(field: PasswordField, value: String): Boolean

    /** True once the value is actually on screen. */
    suspend fun reveal(label: String, value: String): Boolean
}

/** Only a visible password box in an ordinary app may be filled: never a chat or search box, Max, or a protected screen. */
fun passwordFieldIn(read: ScreenRead, target: String, appName: (String) -> String): PasswordField? {
    val pkg = read.packageName ?: return null
    if (read.secure || SensitiveApps.isSensitive(pkg) || pkg.startsWith("com.maxos.app")) return null
    val found = FieldFinder.resolve(target, read.index, textOnly = false) as? Resolution.Found ?: return null
    if (!found.node.password || !found.node.editable || !found.node.visible) return null
    return PasswordField(pkg, appName(pkg), found.id)
}

/** Password tools. Values never appear in results, logs, ledger or conversation history. */
class VaultSkill(private val vault: Vault, private val host: VaultHost? = null) : Skill {
    override val tools = setOf("vault_save", "vault_fill", "vault_list", "vault_show", "vault_delete")

    override suspend fun prepare(tool: String, args: JsonObject, userSaid: (String) -> Boolean): Step {
        val a = args.toStringMap()
        if (tool == "vault_list") return list()
        if (tool !in tools) return failed("Unknown vault tool.")
        val label = a["label"]?.trim() ?: return failed("Missing label.")
        if (tool == "vault_save") return save(label.take(60), a, userSaid)
        if (vault.labels().none { it.equals(label, true) }) return failed("There is no saved password called $label.")
        return when (tool) {
            "vault_fill" -> fill(label, a["target"] ?: return failed("Missing target."))

            "vault_show" -> Step.Ask("Show \"$label\" on screen for 30 seconds?") { show(label) }

            else -> Step.Ask("Delete \"$label\"?") {
                if (vault.delete(label)) ToolResult.done("Deleted \"$label\".") else ToolResult.failed("Not unlocked, so nothing was deleted.")
            }
        }
    }

    private fun list() = Step.Result(
        ToolResult.done(
            "Saved passwords (labels only).",
            buildJsonObject {
                putJsonArray("labels") { vault.labels().take(50).forEach { add(JsonPrimitive(it)) } }
            }
        )
    )

    private fun save(label: String, a: Map<String, String>, userSaid: (String) -> Boolean): Step {
        val value = a["value"]?.take(500)
        if (value.isNullOrBlank() || !userSaid(value)) {
            return Step.Result(ToolResult.blocked("The user has to say the password themselves, or import it in Max Vault. I can't invent it."))
        }
        val entry = VaultEntry(label, a["username"].orEmpty().take(120), a["app_or_site"].orEmpty().take(200), value)
        return Step.Ask("Save \"$label\" (${value.length} characters)?") {
            if (vault.saveEntry(entry)) {
                ToolResult.done("Saved \"$label\". I won't say it back.")
            } else {
                ToolResult.failed("Not unlocked, so nothing was saved.")
            }
        }
    }

    private suspend fun fill(label: String, target: String): Step {
        val phone = host ?: return failed("Filling passwords isn't available here.")
        val field = phone.passwordField(target) ?: return failed("That isn't a password box Max may fill. Read the screen and pick the password field.")
        return Step.Ask("Fill \"$label\" into the password box in ${field.app}?") {
            val value = vault.reveal(label)
            val now = if (value == null) null else returnedTo(phone, target, field)
            when {
                value == null -> ToolResult.failed("Not unlocked, so nothing was typed.")
                now == null -> ToolResult.failed("The screen changed, so nothing was typed.")
                phone.type(now, value) -> ToolResult.done("Filled \"$label\". I didn't read the password.")
                else -> ToolResult.failed("The password box didn't accept it.")
            }
        }
    }

    /** The unlock prompt covers the app for a moment; wait for the same app's password box to come back. */
    private suspend fun returnedTo(phone: VaultHost, target: String, asked: PasswordField): PasswordField? {
        repeat(RETURN_TRIES) {
            phone.passwordField(target)?.takeIf { it.packageName == asked.packageName }?.let { return it }
            delay(RETURN_POLL_MS)
        }
        return null
    }

    private suspend fun show(label: String): ToolResult {
        val phone = host ?: return ToolResult.failed("Showing passwords isn't available here.")
        val value = vault.reveal(label) ?: return ToolResult.failed("Not unlocked.")
        return if (phone.reveal(label, value)) {
            ToolResult.done("Shown on screen for 30 seconds. I won't say it or send it.")
        } else {
            ToolResult.failed("It couldn't be shown on screen. Ask the user to open Max OS and try again.")
        }
    }

    private companion object {
        const val RETURN_TRIES = 20
        const val RETURN_POLL_MS = 100L
    }
}
