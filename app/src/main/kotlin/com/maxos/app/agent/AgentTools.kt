package com.maxos.app.agent

import com.maxos.app.access.MaxOsAccessibilityService
import com.maxos.app.access.Shot
import com.maxos.app.core.AgentState
import com.maxos.app.core.DiagLog
import com.maxos.app.core.PendingConfirmation
import com.maxos.app.coworkers.Operator
import com.maxos.app.coworkers.OperatorBrain
import com.maxos.app.live.SessionTools
import com.maxos.app.skills.Skill
import com.maxos.app.skills.TeachRecorder
import com.maxos.app.skills.WatchSkill
import com.maxos.app.storage.MemoryStore
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One session's agent: router, safety, confirmations, Operator and screenshots wired together. */
class AgentTools(
    guard: SafetyGuard,
    brain: OperatorBrain,
    clock: () -> Long,
    scope: CoroutineScope,
    private val state: MutableStateFlow<AgentState>,
    private val pushUpdate: (String) -> Unit,
    private val sendImage: (ByteArray) -> Unit,
    private val saveUsage: (Usage) -> Unit,
    endSession: () -> Unit,
    approvalRequired: () -> Boolean = { true },
    private val memory: MemoryStore? = null,
    skills: List<Skill> = emptyList(),
    openCamera: () -> Boolean = { false },
    /** Calls, messages, notifications and places are off limits to whoever holds a locked phone. */
    private val locked: () -> Boolean = { false }
) : SessionTools {
    private val broker = ConfirmationBroker(clock)
    private val ledger = Ledger(clock)
    private val phone = LivePhone()
    private val operator = Operator(
        phone = phone,
        brain = brain,
        scope = scope,
        notify = pushUpdate,
        screenshot = { (shoot() as? Shot.Taken)?.jpeg }
    )
    private val watch = WatchSkill(
        scope = scope,
        state = state,
        shoot = ::shoot,
        send = sendImage,
        tell = pushUpdate,
        openCamera = openCamera,
        canSeeScreen = { MaxOsAccessibilityService.instance.value != null }
    )
    private val router = ToolRouter(
        phone, guard, broker, ledger, scope,
        tasks = operator,
        snapshots = object : SnapshotSender {
            override suspend fun lookAtScreen(reason: String?) = look()
        },
        onEndSession = endSession,
        onHold = { id, q -> state.update { it.copy(confirmation = PendingConfirmation(id, q), awaitingConfirmation = true) } },
        onResolved = { id ->
            state.update { if (it.confirmation?.id == id) it.copy(confirmation = null, awaitingConfirmation = false) else it }
        },
        approvalRequired = approvalRequired,
        memory = memory,
        skills = skills + watch
    ).also { operator.router = it }

    override val busy get() = operator.running || watch.watching
    override val lastTask get() = operator.lastGoal
    private val acting = AtomicInteger()
    override val workingIn get() = if (operator.running || acting.get() > 0) MaxOsAccessibilityService.instance.value?.currentApp else null

    override suspend fun execute(call: ToolCall): ToolResult {
        if (MaxOsAccessibilityService.instance.value == null && call.name !in ToolRouter.OFF_SCREEN) {
            DiagLog.log { "a11y off" }
            return ToolResult.failed("Phone control is off: the user has to turn on Max OS in Accessibility settings (Max, gear, Phone control). Until then you can't see or touch the screen.")
        }
        if (locked() && call.name in ToolRouter.SKILLS && call.name != "set_alarm") return ToolResult.blocked("The phone is locked. Ask the user to unlock it first.")
        if (call.name !in ToolRouter.ACTUATING) return router.execute(call)
        acting.incrementAndGet()
        return try {
            router.execute(call)
        } finally {
            acting.decrementAndGet()
        }
    }

    override fun cancel(ids: List<String>) = router.cancel(ids)
    override val talkSoFar get() = memory?.takeIf { it.enabled }?.currentTalk().orEmpty()
    override fun onUserSaid(text: String) {
        broker.noteUserTranscript(text)
        memory?.addTurn(user = true, text)
    }

    override fun onMaxSaid(text: String) {
        memory?.addTurn(user = false, text)
    }

    override fun onUsage(usage: Usage) {
        ledger.addUsage(usage)
        saveUsage(usage)
    }

    /** The user pressed a button on the confirmation card. */
    fun onCardAnswer(id: String, approved: Boolean) {
        if (!broker.isPending(id)) return
        if (approved) {
            broker.approveTapped(id)
            pushUpdate("The user tapped Approve for confirmation_id=$id. Call confirm_action now if they have also said yes; payments need both.")
        } else {
            router.declined(id)
            pushUpdate("The user tapped Cancel for confirmation_id=$id. Nothing was done.")
        }
    }

    /** Settings changed mid-session. Turning approvals off drops any question still on screen. */
    fun onControlModeChanged(autonomous: Boolean) {
        if (autonomous) router.cancelConfirmations()
    }

    fun shutdown() {
        watch.stop()
        TeachRecorder.active = null
        router.cancelAll()
    }

    private suspend fun shoot(): Shot {
        val s = MaxOsAccessibilityService.instance.value ?: return Shot.Refused("Phone control is off.", false)
        return s.snapshot.take().also { if (it is Shot.Taken) s.flashOrb() }
    }

    private suspend fun look(): ToolResult = when (val s = shoot()) {
        is Shot.Refused -> if (s.privacy) ToolResult.blocked(s.reason) else ToolResult.failed(s.reason)

        is Shot.Taken -> {
            sendImage(s.jpeg)
            ToolResult.done(
                "Screenshot sent. For tap_xy use pixels of this ${s.width}x${s.height} image.",
                buildJsonObject {
                    put("width", s.width)
                    put("height", s.height)
                    if (s.ocr.isNotEmpty()) put("ocr", s.ocr)
                }
            )
        }
    }
}

/** Follows the accessibility service as the user switches it on and off. */
private class LivePhone : PhoneController {
    private val c: PhoneController
        get() = MaxOsAccessibilityService.instance.value?.controller ?: error("phone control was turned off")

    override suspend fun readScreen(interactiveOnly: Boolean) = c.readScreen(interactiveOnly)
    override suspend fun inspect(target: String?) = c.inspect(target)
    override suspend fun inspectField(target: String?, userWords: String, anyControl: Boolean) = c.inspectField(target, userWords, anyControl)
    override suspend fun findSubmit() = c.findSubmit()
    override suspend fun inspectAt(x: Int, y: Int) = c.inspectAt(x, y)
    override suspend fun tap(target: String, long: Boolean) = c.tap(target, long)
    override suspend fun tapXy(x: Int, y: Int) = c.tapXy(x, y)
    override suspend fun typeText(r: TypeRequest) = c.typeText(r)
    override suspend fun fillField(field: String, value: String, secretOk: Boolean) = c.fillField(field, value, secretOk)
    override suspend fun pressKey(key: String) = c.pressKey(key)
    override suspend fun scroll(direction: String, target: String?, amount: String) = c.scroll(direction, target, amount)
    override suspend fun scrollUntil(text: String, direction: String, max: Int) = c.scrollUntil(text, direction, max)
    override suspend fun swipe(from: String, to: String, ms: Long) = c.swipe(from, to, ms)
    override suspend fun drag(from: String, to: String, holdMs: Long) = c.drag(from, to, holdMs)
    override suspend fun doubleTap(target: String) = c.doubleTap(target)
    override suspend fun longPress(target: String, ms: Long) = c.longPress(target, ms)
    override suspend fun pinch(target: String?, direction: String) = c.pinch(target, direction)
    override suspend fun draw(points: List<com.maxos.app.access.Pt>, durationMs: Long) = c.draw(points, durationMs)
    override suspend fun go(action: String) = c.go(action)
    override suspend fun openApp(name: String) = c.openApp(name)
    override suspend fun waitFor(text: String?, timeoutMs: Long) = c.waitFor(text, timeoutMs)
}
