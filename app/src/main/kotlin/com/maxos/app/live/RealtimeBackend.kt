package com.maxos.app.live

import com.maxos.app.core.DiagLog
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** Where and how to reach a Realtime-compatible voice model. */
class RealtimeConfig(
    val baseUrl: String,
    val apiKey: String?,
    val model: String,
    val voice: String,
    val systemInstruction: String,
    val functionDeclarations: JsonArray
)

/**
 * The voice conversation over the Realtime API. The server keeps nothing between connections, so a
 * reconnect sets the session up again and the app supplies what was said.
 */
class RealtimeBackend(
    private val client: OkHttpClient,
    private val config: RealtimeConfig,
    private val scope: CoroutineScope,
    private val fallbackContext: () -> String? = { null },
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }
) : LiveBackend {
    private val out = Channel<LiveEvent>(Channel.UNLIMITED)
    override val events = out.receiveAsFlow()

    private class Connection(val session: RealtimeSession) {
        val ready = CompletableDeferred<Unit>()
        var socket: WebSocket? = null
    }

    @Volatile private var current: Connection? = null

    @Volatile private var closed = false
    private var recovery: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    override suspend fun connect() {
        closed = false
        open()
    }

    private suspend fun open() {
        val connection = Connection(RealtimeSession(clock))
        val request = Request.Builder().url(RealtimeWire.url(config.baseUrl, config.model))
        config.apiKey?.let { request.header("Authorization", "Bearer $it") }
        current = connection
        connection.socket = client.newWebSocket(request.build(), listener(connection))
        try {
            withTimeout(SETUP_MS) { connection.ready.await() }
        } catch (e: TimeoutCancellationException) {
            connection.socket?.cancel()
            throw IOException("The voice service didn't answer in time.")
        }
    }

    private fun listener(connection: Connection) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            val context = fallbackContext()
            val instructions = if (context == null) config.systemInstruction else "${config.systemInstruction}\n\n$context"
            webSocket.send(RealtimeWire.sessionUpdate(config.model, instructions, config.voice, config.functionDeclarations))
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (current !== connection) return
            val outcome = connection.session.receive(text)
            outcome.failed?.let {
                connection.ready.completeExceptionally(IOException(it))
                webSocket.close(NORMAL, null)
                return
            }
            if (outcome.ready) connection.ready.complete(Unit)
            apply(webSocket, outcome)
            if (connection.session.holding) releaseLater(connection)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL, null)
            dropped(connection, IOException("The voice service closed the connection ($code)."))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val code = response?.code
            DiagLog.log { "realtime failed http=$code ${t.javaClass.simpleName}" }
            val why = if (code == 401 || code == 403) "The service key was refused. Check it in Settings." else "Can't reach the voice service. Check your internet connection."
            dropped(connection, IOException(why))
        }
    }

    private fun apply(socket: WebSocket, outcome: RealtimeSession.Outcome) {
        outcome.send.forEach { socket.send(it) }
        outcome.events.forEach { out.trySend(it) }
    }

    private fun releaseLater(connection: Connection) {
        scope.launch {
            delay(TRANSCRIPT_WAIT_MS)
            val socket = connection.socket ?: return@launch
            if (current === connection) apply(socket, connection.session.releaseHeld())
        }
    }

    /** A connection that never became ready fails [open]; one that did is replaced. */
    private fun dropped(connection: Connection, error: IOException) {
        if (connection.ready.completeExceptionally(error)) return
        synchronized(wake) {
            if (closed || current !== connection || recovery?.isActive == true) return
            recovery = scope.launch {
                out.trySend(LiveEvent.Reconnecting)
                var last = error
                for (attempt in 0 until MAX_ATTEMPTS) {
                    // A returning network cuts the backoff short.
                    kotlinx.coroutines.withTimeoutOrNull(BACKOFF_MS shl attempt.coerceAtMost(MAX_SHIFT)) { wake.receive() }
                    if (closed) return@launch
                    try {
                        open()
                        out.trySend(LiveEvent.Reconnected(resumed = false))
                        return@launch
                    } catch (e: IOException) {
                        last = e
                    }
                }
                out.trySend(LiveEvent.Closed(last.message ?: "Connection lost", true))
            }
        }
    }

    override fun retryNow() {
        wake.trySend(Unit)
    }

    private fun send(frames: (RealtimeSession) -> List<String>) {
        val connection = current?.takeIf { it.ready.isCompleted } ?: return
        frames(connection.session).forEach { connection.socket?.send(it) }
    }

    override fun sendAudio(pcm: ByteArray) = send { listOf(it.audio(pcm)) }
    override fun sendText(text: String, turnComplete: Boolean) = send { it.userText(text, respond = turnComplete) }
    override fun sendImage(jpeg: ByteArray) = send { listOf(it.image(jpeg)) }
    override fun sendToolResponse(id: String, name: String, response: JsonObject) = send { it.toolOutput(id, response) }

    override fun close() {
        closed = true
        recovery?.cancel()
        current?.socket?.close(NORMAL, null)
        current = null
    }

    private companion object {
        const val NORMAL = 1000
        const val SETUP_MS = 15_000L
        const val TRANSCRIPT_WAIT_MS = 4_000L
        const val BACKOFF_MS = 500L
        const val MAX_SHIFT = 5
        const val MAX_ATTEMPTS = 8
    }
}
