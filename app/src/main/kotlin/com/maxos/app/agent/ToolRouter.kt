package com.maxos.app.agent

import com.maxos.app.access.Pt
import com.maxos.app.access.SensitiveApps
import com.maxos.app.core.DiagLog
import com.maxos.app.coworkers.FieldKind
import com.maxos.app.coworkers.ScreenRead
import com.maxos.app.skills.NeedsAccess
import com.maxos.app.skills.Skill
import com.maxos.app.skills.Step
import com.maxos.app.storage.MemoryStore
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Executes model tool calls (§4). Actuating tools are single-flight; every call has a hard timeout
 * and can be cancelled by id. Every action passes through [guard] first.
 */
class ToolRouter(
    private val phone: PhoneController,
    private val guard: SafetyGuard,
    private val broker: ConfirmationBroker,
    private val ledger: Ledger,
    private val scope: CoroutineScope,
    private val tasks: TaskRunner? = null,
    private val snapshots: SnapshotSender? = null,
    private val onEndSession: () -> Unit = {},
    private val onHold: (id: String, question: String) -> Unit = { _, _ -> },
    private val onResolved: (id: String) -> Unit = {},
    private val approvalRequired: () -> Boolean = { true },
    private val memory: MemoryStore? = null,
    skills: List<Skill> = emptyList(),
    private val timeoutMs: Long = 15_000,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private val actuation = Mutex()
    private val skillFor = skills.flatMap { s -> s.tools.map { it to s } }.toMap()
    private val heldSkills = ConcurrentHashMap<String, suspend () -> ToolResult>()
    private val waiters = ConcurrentHashMap<String, CompletableDeferred<ToolResult>>()
    private val inFlight = ConcurrentHashMap<String, Deferred<ToolResult>>()

    suspend fun execute(call: ToolCall): ToolResult {
        val job = scope.async { guarded(call) }
        inFlight[call.id] = job
        val result = try {
            job.await()
        } catch (e: CancellationException) {
            if (!job.isCancelled) throw e // our caller was cancelled, not the tool
            ToolResult.cancelled()
        } finally {
            inFlight.remove(call.id)
        }
        ledger.record(call.name, result.status.wire, ledgerArgs(call))
        return result
    }

    /** toolCallCancellation: a cancelled id never reports success. */
    fun cancel(ids: List<String>) = ids.forEach { inFlight[it]?.cancel() }

    /** Orb "stop": cancel everything, including held confirmations. */
    fun cancelAll() {
        inFlight.values.forEach { it.cancel() }
        cancelConfirmations()
        tasks?.stop(null)
    }

    fun cancelConfirmations() {
        broker.cancelAll()
        waiters.keys.toList().forEach { resolve(it, ToolResult.cancelled()) }
    }

    /** User pressed Cancel on the confirmation card. */
    fun declined(id: String) {
        broker.cancel(id)
        resolve(id, ToolResult(ToolStatus.CANCELLED, "The user declined."))
    }

    /** One guarded action on behalf of the Operator, which owns the phone while it runs. */
    suspend fun operatorAct(name: String, args: JsonObject): ToolResult {
        val call = ToolCall("operator", name, args)
        val r = try {
            withTimeout(timeoutMs) {
                if (name in ACTUATING) actuation.withLock { checkThenAct(call) } else route(call)
            }
        } catch (e: TimeoutCancellationException) {
            ToolResult.failed("That took too long.")
        }
        DiagLog.log { "op ${call.name} ${call.sizes()} ${r.diag(name)}" }
        ledger.record("op:$name", r.status.wire, ledgerArgs(call))
        return r
    }

    /** For a form: each field's name with its value, of which [Ledger] keeps only the length. */
    private fun ledgerArgs(call: ToolCall): Map<String, String> = if (call.name == "fill_form") {
        formFields(call.args).toMap()
    } else {
        call.args.mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull ?: v.toString() }
    }

    /** Suspends until a held action was run, declined, or expired. */
    suspend fun awaitConfirmation(id: String): ToolResult = waiters[id]?.await() ?: ToolResult.cancelled()

    private fun resolve(id: String, r: ToolResult) {
        heldSkills.remove(id)
        waiters.remove(id)?.complete(r)
        onResolved(id)
    }

    private suspend fun guarded(call: ToolCall): ToolResult = try {
        withTimeout(timeoutMs) { route(call) }
    } catch (e: TimeoutCancellationException) {
        ToolResult.failed("That took too long.")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ToolResult.failed("Couldn't do that: ${e.message ?: e::class.simpleName}")
    }

    private suspend fun route(call: ToolCall): ToolResult {
        val a = call.args
        return when (call.name) {
            "read_screen" -> screenResult(phone.readScreen(a.bool("interactive_only") ?: false))

            "wait_for" -> screenResult(phone.waitFor(a.str("text"), (a.long("timeout_ms") ?: 3_000).coerceIn(0, 8_000)))

            "task_status" -> tasks?.status(a.str("task_id").orEmpty()) ?: noTasks()

            "stop_task" -> {
                cancelConfirmations()
                tasks?.stop(a.str("task_id")) ?: noTasks()
            }

            "run_task" -> {
                val goal = a.str("goal") ?: return missing("goal")
                tasks?.run(goal) ?: noTasks()
            }

            "look_at_screen" -> snapshots?.lookAtScreen(a.str("reason")) ?: ToolResult.failed("Screenshots aren't available yet.")

            "end_session" -> {
                onEndSession()
                ToolResult.done("Goodbye.")
            }

            "remember_note" -> remember(a.str("text") ?: return missing("text"))

            "forget" -> forget(a)

            "confirm_action" -> confirm(a)

            in ACTUATING -> {
                if (tasks?.running == true) return ToolResult.blocked("A background task is using the phone. Say stop to cancel it.")
                actuation.withLock { checkThenAct(call) }
            }

            in skillFor -> runSkill(skillFor.getValue(call.name), call)

            else -> ToolResult.failed("Unknown tool ${call.name}.")
        }
    }

    /** Notes are saved only at the user's request, and never from a private screen. */
    private suspend fun remember(text: String): ToolResult {
        val m = memory?.takeIf { it.enabled } ?: return memoryOff()
        if (MemoryStore.isSecret(text)) return ToolResult.blocked("Passwords, codes, card and account numbers are never saved.")
        if (!broker.userAskedToRemember()) return ToolResult.blocked("Notes are saved only when the user asks. Don't save this.")
        val screen = runCatching { phone.readScreen(false) }.getOrNull()
        if (screen != null && (screen.secure || SensitiveApps.isSensitive(screen.packageName))) return ToolResult.blocked("Nothing is saved while a private screen is open.")
        m.remember(text)
        return ToolResult.done("Saved as [${m.facts.first { it.text.equals(m.clean(text), ignoreCase = true) }.id}].")
    }

    private fun forget(a: JsonObject): ToolResult {
        val m = memory ?: return memoryOff()
        if (a.bool("everything") == true) {
            m.forgetEverything()
            return ToolResult.done("Everything was forgotten.")
        }
        val id = a.int("id") ?: return missing("id")
        return if (m.forget(id)) ToolResult.done("Forgotten.") else ToolResult.failed("There is no note [$id].")
    }

    private fun memoryOff() = ToolResult.failed("Max notes are turned off in Settings.")

    private suspend fun checkThenAct(call: ToolCall): ToolResult {
        val a = call.args
        // Also stops the agent from pressing its own Approve button.
        if (broker.hasPending()) return ToolResult.blocked("Waiting for the user to confirm the last question.")
        if (call.name == "fill_form") return fillForm(a)
        val info = when (call.name) {
            "tap_xy" -> phone.inspectAt(a.int("x") ?: return missing("x"), a.int("y") ?: return missing("y"))

            "tap" -> phone.inspect(a.str("target") ?: return missing("target"))

            "double_tap", "long_press" -> phone.inspect(a.str("target") ?: return missing("target"))

            "swipe", "drag" -> strokeInfo(a.str("from") ?: return missing("from"), a.str("to") ?: return missing("to"))

            "draw_path" -> {
                val first = parsePoints(a.str("points").orEmpty())?.firstOrNull() ?: return missing("points")
                phone.inspectAt(first.x.toInt(), first.y.toInt())
            }

            "type_text" -> phone.inspectField(a.str("target"), broker.recentWords())

            "scroll", "pinch" -> phone.inspect(a.str("target"))

            else -> phone.inspect(null)
        }
        val text = a.str("text")
        val ctx = ActionContext(
            tool = call.name,
            packageName = info?.packageName,
            label = if (call.name in PRESSES) info?.label ?: a.str("target").orEmpty() else info?.label.orEmpty(),
            submit = a.bool("submit") ?: (call.name == "press_key" && a.str("key") == "enter"),
            targetPassword = info?.password ?: false,
            secureScreen = info?.secureScreen ?: false,
            textFromUser = text == null || broker.userSaid(text)
        )
        val secretOk = ctx.targetPassword
        return when (val v = guard.check(ctx)) {
            is Verdict.Block -> ToolResult.blocked(v.message)

            is Verdict.Hold -> {
                if (!approvalRequired()) return act(call.name, a.toStringMap(), secretOk)
                val q = question(call, ctx, v)
                hold(HeldAction(call.name, a.toStringMap(), q, v.approveTap, info?.label.orEmpty(), info?.packageName))
            }

            Verdict.Allow -> act(call.name, a.toStringMap(), secretOk)
        }
    }

    /** "x,y;x,y" in last-screenshot pixels, or null when malformed. */
    private fun parsePoints(raw: String): List<Pt>? = raw.split(';').mapNotNull { part ->
        val xy = part.split(',').map { it.trim().toIntOrNull() }
        if (xy.size == 2 && xy.all { it != null }) Pt(xy[0]!!.toFloat(), xy[1]!!.toFloat()) else null
    }.takeIf { it.size > 1 && it.size == raw.split(';').size }

    /** A stroke counts as touching both of its ends. */
    private suspend fun strokeInfo(from: String, to: String): TargetInfo? {
        val a = phone.inspect(from) ?: return null
        val b = phone.inspect(to) ?: return a
        return a.copy(label = "${a.label} ${b.label}".trim(), secureScreen = a.secureScreen || b.secureScreen)
    }

    private fun formFields(a: JsonObject): List<Pair<String, String>> = (a["fields"] as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        (o.str("field") ?: return@mapNotNull null) to ((o["value"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null)
    }

    /** Fills field by field, each through the guard. Submitting is a separate, held press of the button. */
    private suspend fun fillForm(a: JsonObject): ToolResult {
        val fields = formFields(a).ifEmpty { return missing("fields") }
        val started = clock()
        val reasons = LinkedHashMap<String, String?>()
        val words = broker.recentWords()
        // A date picker stays open for the user, so it goes last.
        val (pickers, others) = fields.map { it to (phone.inspectField(it.first, words, anyControl = true)?.kind == FieldKind.PICKER) }.partition { it.second }
        for ((name, value) in (others + pickers).map { it.first }) {
            reasons[name] = if (clock() - started > FORM_MS) "Not reached yet; call fill_form again with the rest." else fillOne(name, value)
        }
        val failed = reasons.filterValues { it != null }
        val data = buildJsonObject {
            putJsonArray("fields") {
                reasons.forEach { (name, why) ->
                    addJsonObject {
                        put("field", name)
                        put("ok", why == null)
                        why?.let { put("reason", it) }
                    }
                }
            }
        }
        if (failed.isNotEmpty()) {
            return ToolResult(
                ToolStatus.FAILED,
                "Filled ${reasons.size - failed.size} of ${reasons.size} fields. Not filled: " + failed.entries.joinToString("; ") { (n, why) -> "\"$n\": $why" } + " Nothing was submitted.",
                data,
                screen()
            )
        }
        if (a.bool("submit") != true) return ToolResult.done("Filled ${reasons.size} of ${reasons.size} fields. Not submitted.", data, screen())
        return submitForm(data)
    }

    private suspend fun screen() = phone.readScreen(false).takeUnless { it.secure }?.text

    /** Null when filled, otherwise why not. */
    private suspend fun fillOne(name: String, value: String): String? {
        var info = phone.inspectField(name, "", anyControl = true)
        formVerdict(name, value, info).let { if (it is Verdict.Block) return it.message }
        if (info?.id == null) {
            if (!phone.scrollUntil(name, "down", 2).ok) return "Not on the screen."
            info = phone.inspectField(name, "", anyControl = true)
        }
        return when (val v = formVerdict(name, value, info)) {
            is Verdict.Block -> v.message
            is Verdict.Hold if approvalRequired() -> "The user has to agree first. Do this one on its own with ${if (info?.kind == FieldKind.TEXT) "type_text" else "tap"}."
            else -> phone.fillField(info?.id ?: name, value, info.secret(name)).let { o -> if (o.ok) null else o.summary }
        }
    }

    private fun TargetInfo?.secret(name: String) = this?.password == true || SensitiveFields.matches(name)

    private fun formVerdict(name: String, value: String, info: TargetInfo?): Verdict {
        val typing = info?.kind == null || info.kind == FieldKind.TEXT
        return guard.check(
            ActionContext(
                tool = if (typing) "type_text" else "tap",
                packageName = info?.packageName,
                label = if (typing) name else "$name ${info?.label.orEmpty()} $value",
                targetPassword = info.secret(name),
                secureScreen = info?.secureScreen ?: false,
                textFromUser = broker.userSaid(value)
            )
        )
    }

    private suspend fun submitForm(data: JsonObject): ToolResult {
        val b = phone.findSubmit() ?: return ToolResult(ToolStatus.FAILED, "All fields are filled, but no submit button is visible. Scroll to it and tap it.", data, screen())
        val id = b.id ?: b.label
        // The rules for pressing a button, then the one for sending a form.
        val verdicts = listOf("tap", "fill_form").map { guard.check(ActionContext(it, b.packageName, b.label, submit = true, secureScreen = b.secureScreen)) }
        verdicts.firstNotNullOfOrNull { it as? Verdict.Block }?.let { return ToolResult(ToolStatus.BLOCKED, it.message, data) }
        val hold = verdicts.firstNotNullOfOrNull { it as? Verdict.Hold }
        if (hold != null && approvalRequired()) {
            val r = hold(HeldAction("tap", mapOf("target" to id), "Everything is filled in. Press \"${b.label}\"? ${hold.message}", hold.approveTap, b.label, b.packageName))
            return r.copy(data = JsonObject(r.data.orEmpty() + data))
        }
        return act("tap", mapOf("target" to id)).let { if (it.status == ToolStatus.DONE) it.copy(summary = "Filled the form and pressed \"${b.label}\".", data = data) else it }
    }

    /** Same rules as [checkThenAct], for work that doesn't go through the screen. */
    private suspend fun runSkill(skill: Skill, call: ToolCall): ToolResult = try {
        when (val step = skill.prepare(call.name, call.args, broker::userSaid)) {
            is Step.Result -> step.result

            is Step.Run -> if (broker.hasPending()) waiting() else actuation.withLock { step.run() }

            is Step.Ask -> when {
                broker.hasPending() -> waiting()
                !approvalRequired() && !step.always -> actuation.withLock { step.run() }
                else -> hold(HeldAction(call.name, emptyMap(), step.question, false), step.run)
            }
        }
    } catch (e: NeedsAccess) {
        ToolResult.failed("${e.what} is off. Ask the user to open Max OS, tap the gear, and turn on ${e.what} under Connections.")
    }

    private fun waiting() = ToolResult.blocked("Waiting for the user to confirm the last question.")

    private fun hold(action: HeldAction, skillRun: (suspend () -> ToolResult)? = null): ToolResult {
        val id = broker.hold(action)
        skillRun?.let { heldSkills[id] = it }
        waiters[id] = CompletableDeferred()
        onHold(id, action.question)
        scope.launch {
            delay(CONFIRM_WAIT_MS)
            if (waiters.containsKey(id)) {
                broker.cancel(id)
                resolve(id, ToolResult(ToolStatus.CANCELLED, "The user did not confirm in time."))
            }
        }
        return ToolResult(
            ToolStatus.NEEDS_CONFIRMATION,
            action.question,
            buildJsonObject {
                put("confirmation_id", id)
                put("question", action.question)
                if (action.requiresApproveTap) put("approve_tap_required", true)
            }
        )
    }

    private suspend fun confirm(a: JsonObject): ToolResult {
        val id = a.str("confirmation_id") ?: return missing("confirmation_id")
        return when (val r = broker.confirm(id, a.str("user_words").orEmpty())) {
            is ConfirmResult.Denied -> {
                if (!broker.isPending(id)) resolve(id, ToolResult(ToolStatus.CANCELLED, r.reason))
                ToolResult.blocked(r.reason)
            }

            is ConfirmResult.Approved -> {
                val skillRun = heldSkills.remove(id)
                val result = actuation.withLock {
                    if (skillRun != null) {
                        skillRun()
                    } else if (unchanged(r.action)) {
                        act(r.action.tool, r.action.args, secretOk = true, approved = true)
                    } else {
                        ToolResult.failed("The screen changed since the user was asked, so nothing was done. Read the screen and ask again.")
                    }
                }
                resolve(id, result)
                result
            }
        }
    }

    private suspend fun unchanged(h: HeldAction): Boolean {
        val info = when (h.tool) {
            "tap_xy" -> phone.inspectAt(h.args["x"]?.toIntOrNull() ?: 0, h.args["y"]?.toIntOrNull() ?: 0)
            "swipe", "drag" -> strokeInfo(h.args["from"].orEmpty(), h.args["to"].orEmpty())
            "type_text" -> phone.inspectField(h.args["target"], broker.recentWords())
            else -> phone.inspect(h.args["target"])
        }
        return info?.label.orEmpty() == h.label && info?.packageName == h.packageName
    }

    /** Runs an already-approved action. */
    private suspend fun act(tool: String, a: Map<String, String>, secretOk: Boolean = false, approved: Boolean = false): ToolResult {
        val o = when (tool) {
            "tap" -> phone.tap(a["target"] ?: return missing("target"), a["long"].toBoolean())

            "tap_xy" -> phone.tapXy(a["x"]?.toIntOrNull() ?: return missing("x"), a["y"]?.toIntOrNull() ?: return missing("y"))

            "type_text" -> phone.typeText(
                TypeRequest(
                    text = a["text"] ?: return missing("text"),
                    target = a["target"]?.takeIf { it.isNotBlank() },
                    clearFirst = a["clear_first"].toBoolean(),
                    submit = a["submit"].toBoolean(),
                    secretOk = secretOk,
                    userWords = broker.recentWords(),
                    mayPress = { label, pkg -> mayPress(label, pkg, approved) }
                )
            )

            "press_key" -> phone.pressKey(a["key"] ?: return missing("key"))

            "scroll" -> phone.scroll(a["direction"] ?: return missing("direction"), a["target"]?.takeIf { it.isNotBlank() }, a["amount"] ?: "page")

            "scroll_until" -> phone.scrollUntil(a["text"] ?: return missing("text"), a["direction"] ?: "down", (a["max"]?.toIntOrNull() ?: 10).coerceIn(1, 10))

            "swipe" -> phone.swipe(a["from"] ?: return missing("from"), a["to"] ?: return missing("to"), (a["duration_ms"]?.toLongOrNull() ?: 400).coerceIn(250, 2_000))

            "drag" -> phone.drag(a["from"] ?: return missing("from"), a["to"] ?: return missing("to"), (a["hold_ms"]?.toLongOrNull() ?: 500).coerceIn(300, 2_000))

            "double_tap" -> phone.doubleTap(a["target"] ?: return missing("target"))

            "long_press" -> phone.longPress(a["target"] ?: return missing("target"), (a["ms"]?.toLongOrNull() ?: 700).coerceIn(500, 5_000))

            "pinch" -> phone.pinch(a["target"]?.takeIf { it.isNotBlank() }, a["direction"] ?: return missing("direction"))

            "draw_path" -> {
                val pts = parsePoints(a["points"] ?: return missing("points"))
                    ?: return ToolResult.failed("Points must look like x,y;x,y in last-screenshot pixels.")
                phone.draw(pts, (a["duration_ms"]?.toLongOrNull() ?: 1_000).coerceIn(50, 8_000))
            }

            "go" -> phone.go(a["action"] ?: return missing("action"))

            "open_app" -> phone.openApp(a["name"] ?: return missing("name"))

            else -> return ToolResult.failed("Unknown action $tool.")
        }
        if (o.ok) return ToolResult.done(o.summary, screenAfter = o.screenAfter)
        val data = if (o.candidates.isEmpty()) null else buildJsonObject { put("candidates", o.candidates.joinToString("; ")) }
        return ToolResult(ToolStatus.FAILED, o.summary, data, o.screenAfter)
    }

    /** Pressing Send after typing follows the rules for tapping Send. [approved]: the user has agreed to this very submit. */
    private fun mayPress(label: String, pkg: String?, approved: Boolean): Boolean = when (guard.check(ActionContext("tap", pkg, label))) {
        Verdict.Allow -> true
        is Verdict.Hold -> approved || !approvalRequired()
        is Verdict.Block -> false
    }

    private fun question(call: ToolCall, ctx: ActionContext, v: Verdict.Hold): String = when (call.name) {
        "type_text" -> if (ctx.targetPassword) v.message else "Send \"${call.args.str("text").orEmpty().take(120)}\"?"
        "press_key" -> v.message + " Press enter?"
        "swipe", "drag" -> "Move across \"${ctx.label.take(60)}\"? ${v.message}"
        "draw_path" -> "Draw a stroke here? ${v.message}"
        else -> "Tap \"${ctx.label.ifBlank { call.args.str("target").orEmpty() }.take(60)}\"? ${v.message}"
    }

    private fun screenResult(r: ScreenRead): ToolResult = if (r.secure) {
        ToolResult.done("This screen is protected or asks for a permission, so it can't be read. The user has to do this part.", buildJsonObject { put("secure", true) })
    } else {
        ToolResult.done("Screen read.", screenAfter = r.text)
    }

    private fun noTasks() = ToolResult.failed("Background tasks aren't available yet.")
    private fun missing(arg: String) = ToolResult.failed("Missing argument $arg.")

    companion object {
        private const val CONFIRM_WAIT_MS = 31_000L

        /** A form stops taking new fields after this, inside the 15 s every tool gets. */
        private const val FORM_MS = 9_000L
        private val PRESSES = setOf("tap", "double_tap", "long_press")
        val ACTUATING = setOf(
            "tap",
            "tap_xy",
            "type_text",
            "press_key",
            "fill_form",
            "scroll",
            "scroll_until",
            "swipe",
            "drag",
            "double_tap",
            "long_press",
            "pinch",
            "draw_path",
            "go",
            "open_app"
        )

        /** Handled by [Skill]s. */
        val SKILLS = setOf(
            "calendar",
            "find_contact",
            "phone_call",
            "send_sms",
            "set_alarm",
            "navigate",
            "routine",
            "notifications",
            "reminder",
            "watch"
        )

        val ALL = ACTUATING + SKILLS + setOf(
            "read_screen",
            "wait_for",
            "task_status",
            "stop_task",
            "run_task",
            "look_at_screen",
            "end_session",
            "confirm_action",
            "remember_note",
            "forget"
        )

        /** Tools that read or touch the screen; their summaries quote any screen or typed text. */
        val PHONE = ACTUATING + setOf("read_screen", "wait_for", "look_at_screen")

        /** Work without access to the screen. */
        val OFF_SCREEN = setOf("end_session", "confirm_action", "remember_note", "forget") + SKILLS
    }
}

internal fun JsonObject.str(k: String): String? = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
internal fun JsonObject.bool(k: String): Boolean? = runCatching { this[k]?.jsonPrimitive?.booleanOrNull }.getOrNull()
internal fun JsonObject.int(k: String): Int? = runCatching { this[k]?.jsonPrimitive?.intOrNull }.getOrNull()
internal fun JsonObject.long(k: String): Long? = runCatching { this[k]?.jsonPrimitive?.longOrNull }.getOrNull()
internal fun JsonObject.toStringMap(): Map<String, String> = entries.mapNotNull { (k, v) -> (v as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap()
