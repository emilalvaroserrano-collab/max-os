package com.maxos.app.agent

import com.maxos.app.access.MaxOsAccessibilityService
import com.maxos.app.access.Shot
import com.maxos.app.core.AgentState
import com.maxos.app.core.PendingConfirmation
import com.maxos.app.coworkers.Operator
import com.maxos.app.coworkers.OperatorBrain
import com.maxos.app.live.SessionTools
import com.maxos.app.storage.MemoryStore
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
    private val memory: MemoryStore? = null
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
        memory = memory
    ).also { operator.router = it }

    override val busy get() = operator.running
    override val lastTask get() = operator.lastGoal

    override suspend fun execute(call: ToolCall): ToolResult {
        if (MaxOsAccessibilityService.instance.value == null && call.name !in ToolRouter.OFF_SCREEN) {
            return ToolResult.failed("Phone control is off. Ask the user to turn on Max OS in Accessibility settings.")
        }
        return router.execute(call)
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

    fun shutdown() = router.cancelAll()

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
    override suspend fun inspectAt(x: Int, y: Int) = c.inspectAt(x, y)
    override suspend fun tap(target: String, long: Boolean) = c.tap(target, long)
    override suspend fun tapXy(x: Int, y: Int) = c.tapXy(x, y)
    override suspend fun typeText(text: String, target: String?, clearFirst: Boolean, submit: Boolean) = c.typeText(text, target, clearFirst, submit)
    override suspend fun scroll(direction: String, target: String?) = c.scroll(direction, target)
    override suspend fun go(action: String) = c.go(action)
    override suspend fun openApp(name: String) = c.openApp(name)
    override suspend fun waitFor(text: String?, timeoutMs: Long) = c.waitFor(text, timeoutMs)
}
