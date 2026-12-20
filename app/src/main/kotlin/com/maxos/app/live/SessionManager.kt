package com.maxos.app.live

import com.maxos.app.agent.ToolCall
import com.maxos.app.agent.ToolResult
import com.maxos.app.agent.Usage
import com.maxos.app.audio.AudioIO
import com.maxos.app.core.AgentPhase
import com.maxos.app.core.AgentState
import com.maxos.app.core.Captioner
import com.maxos.app.core.DiagLog
import com.maxos.app.core.IdleEnder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the session needs from the agent side. */
interface SessionTools {
    suspend fun execute(call: ToolCall): ToolResult
    fun cancel(ids: List<String>)
    fun onUserSaid(text: String)
    fun onMaxSaid(text: String) = Unit
    fun onUsage(usage: Usage)
    val busy: Boolean
    val lastTask: String?

    /** Name of the app being operated right now, or null. */
    val workingIn: String? get() = null

    /** Recent words of this session, or empty. */
    val talkSoFar: String get() = ""
}

/**
 * Wires audio <-> backend <-> tools <-> state. Transport-agnostic: wire details live in [LiveBackend].
 * Runs on a single-threaded [scope]. [onEnded] fires exactly once.
 */
class SessionManager(
    private val backend: LiveBackend,
    private val audio: AudioIO,
    private val state: MutableStateFlow<AgentState>,
    private val captioner: Captioner,
    private val idle: IdleEnder,
    scope: CoroutineScope,
    private val tools: SessionTools? = null,
    /** Frees the mic and returns what was said while connecting, starting with the wake word. */
    private val leadIn: () -> List<ByteArray> = { emptyList() },
    /** News that made the app start this session, e.g. a reminder that is due. */
    private val opening: String? = null,
    private val onEnded: (error: String?) -> Unit = {}
) {
    private val scope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
    private var ended = false
    private var ending = false
    private val userTurn = StringBuilder()
    private val maxTurn = StringBuilder()

    fun start() {
        state.value = AgentState(phase = AgentPhase.Connecting)
        scope.launch {
            try {
                backend.connect()
                val early = leadIn()
                audio.start()
                early.forEach(backend::sendAudio)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                finish(t.message ?: "Could not connect")
                return@launch
            }
            idle.noteActivity()
            state.update { it.copy(phase = AgentPhase.Listening) }
            launchPipes()
            opening?.let(::pushUpdate)
        }
    }

    fun setMuted(muted: Boolean) = state.update { it.copy(muted = muted) }

    fun stop() = finish(null)

    /** App-side news for the model (§3.4). [text] is built by code, never raw screen text. */
    fun pushUpdate(text: String) {
        if (ended) return
        idle.noteActivity()
        backend.sendText("(Max OS update) $text")
    }

    /** Let the goodbye finish playing, then close. */
    fun endAfterGoodbye() {
        if (ending || ended) return
        ending = true
        scope.launch {
            delay(GOODBYE_MIN_MS)
            var waited = GOODBYE_MIN_MS
            while (audio.playbackRemainingMs > 0 && waited < GOODBYE_MAX_MS) {
                delay(100)
                waited += 100
            }
            finish(null)
        }
    }

    private fun launchPipes() {
        scope.launch {
            audio.micFrames.collect { if (!state.value.muted) backend.sendAudio(it) }
        }
        scope.launch {
            // The server drops a session after 120 s without client input, so keep it alive while muted.
            while (isActive) {
                delay(KEEPALIVE_MS)
                if (state.value.muted) backend.sendAudio(SILENCE)
            }
        }
        scope.launch {
            while (isActive) {
                state.update { s ->
                    s.copy(
                        workingIn = tools?.workingIn,
                        level = when {
                            s.phase == AgentPhase.Speaking -> audio.speakerLevel.value
                            s.muted -> 0f
                            else -> audio.micLevel.value
                        }
                    )
                }
                delay(50)
            }
        }
        scope.launch {
            while (isActive) {
                delay(1_000)
                if (tools?.busy == true) idle.noteActivity()
                if (!ending && idle.isIdle()) {
                    backend.sendText("(Max OS update) Nobody has spoken for two minutes. Say a short goodbye; the session is closing.")
                    endAfterGoodbye()
                }
            }
        }
        scope.launch { backend.events.collect(::onEvent) }
    }

    private fun onEvent(e: LiveEvent) {
        when (e) {
            is LiveEvent.AudioChunk -> {
                flushUserTurn()
                idle.noteActivity()
                audio.play(e.pcm)
                state.update { it.copy(phase = AgentPhase.Speaking) }
            }

            is LiveEvent.InputTranscript -> {
                idle.noteActivity()
                if (userTurn.isEmpty()) state.update { it.copy(userLine = "") }
                userTurn.append(e.text)
                state.update {
                    it.copy(
                        userLine = (it.userLine + e.text).takeLast(160),
                        phase = if (it.phase == AgentPhase.Speaking) it.phase else AgentPhase.Thinking
                    )
                }
            }

            is LiveEvent.OutputTranscript -> {
                idle.noteActivity()
                maxTurn.append(e.text)
                state.update { it.copy(captions = captioner.onFragment(e.text)) }
            }

            LiveEvent.Interrupted -> {
                audio.flush() // barge-in: silence now
                flushMaxTurn()
                state.update { it.copy(phase = AgentPhase.Listening) }
            }

            LiveEvent.TurnComplete -> {
                flushUserTurn()
                flushMaxTurn()
                state.update { it.copy(phase = AgentPhase.Listening) }
            }

            is LiveEvent.ToolCalls -> {
                flushUserTurn() // confirm_action must see what the user just said
                e.calls.forEach(::runTool)
            }

            is LiveEvent.ToolCancelled -> tools?.cancel(e.ids)

            is LiveEvent.UsageUpdate -> tools?.onUsage(e.usage)

            LiveEvent.Reconnecting -> {
                audio.flush()
                state.update { it.copy(phase = AgentPhase.Reconnecting) }
            }

            is LiveEvent.Reconnected -> {
                state.update { if (it.phase == AgentPhase.Reconnecting) it.copy(phase = AgentPhase.Listening) else it }
                if (!e.resumed) {
                    val talk = tools?.talkSoFar.orEmpty()
                    pushUpdate(
                        "Resumed after a disconnect. Last task: ${tools?.lastTask ?: "none"}. " +
                            if (talk.isEmpty()) "Earlier conversation was lost." else "Carry on naturally. The conversation so far, as notes:\n$talk"
                    )
                }
            }

            is LiveEvent.Closed -> finish(if (e.error) e.reason ?: "Connection closed" else null)
        }
    }

    private fun runTool(call: ToolCall) {
        scope.launch {
            DiagLog.log { "call ${call.id} ${call.name} ${call.sizes()}" }
            state.update { it.copy(acting = true) }
            val result = tools?.execute(call) ?: ToolResult.failed("Phone control isn't available.")
            state.update { it.copy(acting = false) }
            DiagLog.log { "result ${call.id} ${result.diag(call.name)}" }
            backend.sendToolResponse(call.id, call.name, result.toJson())
        }
    }

    private fun flushUserTurn() {
        if (userTurn.isEmpty()) return
        tools?.onUserSaid(userTurn.toString().trim())
        userTurn.clear()
    }

    private fun flushMaxTurn() {
        if (maxTurn.isEmpty()) return
        tools?.onMaxSaid(maxTurn.toString().trim())
        maxTurn.clear()
    }

    private fun finish(error: String?) {
        if (ended) return
        ended = true
        flushUserTurn()
        flushMaxTurn()
        backend.close()
        audio.stop()
        captioner.clear()
        state.value = AgentState(phase = if (error != null) AgentPhase.Error else AgentPhase.Idle, error = error)
        onEnded(error)
        scope.cancel()
    }

    private companion object {
        const val GOODBYE_MIN_MS = 4_000L
        const val GOODBYE_MAX_MS = 12_000L
        const val KEEPALIVE_MS = 30_000L
        val SILENCE = ByteArray(3_200)
    }
}
