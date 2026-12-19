package com.maxos.app.agent

import com.maxos.app.coworkers.ScreenRead

/** What a target points at, for the SafetyGuard. */
data class TargetInfo(val label: String, val packageName: String?, val password: Boolean, val secureScreen: Boolean)

/** Outcome of one physical action. */
data class ActionOutcome(
    val ok: Boolean,
    val summary: String,
    val candidates: List<String> = emptyList(),
    val screenAfter: String? = null
)

/** The phone as the tools see it. Implemented by the accessibility service; faked in tests. */
interface PhoneController {
    suspend fun readScreen(interactiveOnly: Boolean): ScreenRead

    /** Details of [target] (or the focused field when null); null if it can't be found. */
    suspend fun inspect(target: String?): TargetInfo?

    /** Details of whatever is under a point given in last-screenshot pixels. */
    suspend fun inspectAt(x: Int, y: Int): TargetInfo?
    suspend fun tap(target: String, long: Boolean): ActionOutcome
    suspend fun tapXy(x: Int, y: Int): ActionOutcome
    suspend fun typeText(text: String, target: String?, clearFirst: Boolean, submit: Boolean): ActionOutcome
    suspend fun scroll(direction: String, target: String?): ActionOutcome
    suspend fun go(action: String): ActionOutcome
    suspend fun openApp(name: String): ActionOutcome
    suspend fun waitFor(text: String?, timeoutMs: Long): ScreenRead
}

/** Background multi-step tasks (Operator). */
interface TaskRunner {
    val running: Boolean
    suspend fun run(goal: String): ToolResult
    fun status(taskId: String): ToolResult
    fun stop(taskId: String?): ToolResult
}

/** Takes and sends one screenshot to the model (§5.7). */
interface SnapshotSender {
    suspend fun lookAtScreen(reason: String?): ToolResult
}
