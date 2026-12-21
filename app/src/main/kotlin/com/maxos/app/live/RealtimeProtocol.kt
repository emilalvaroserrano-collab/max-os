package com.maxos.app.live

import com.maxos.app.agent.ToolCall
import com.maxos.app.agent.Usage
import java.net.URLEncoder
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Wire shapes of the OpenAI Realtime API (GA, `type: realtime`). */
object RealtimeWire {
    const val SAMPLE_RATE = 24_000
    private const val TRANSCRIPTION_MODEL = "gpt-transcribe"

    fun url(base: String, model: String): String {
        val root = base.trimEnd('/').replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        return "$root/realtime?model=${URLEncoder.encode(model, "UTF-8")}"
    }

    fun sessionUpdate(model: String, instructions: String, voice: String, declarations: JsonArray): String = event("session.update") {
        putJsonObject("session") {
            put("type", "realtime")
            put("model", model)
            put("instructions", instructions)
            putJsonArray("output_modalities") { add("audio") }
            putJsonObject("audio") {
                putJsonObject("input") {
                    putJsonObject("format") { pcm() }
                    putJsonObject("transcription") { put("model", TRANSCRIPTION_MODEL) }
                    putJsonObject("turn_detection") {
                        put("type", "server_vad")
                        put("create_response", true)
                        put("interrupt_response", true)
                    }
                }
                putJsonObject("output") {
                    putJsonObject("format") { pcm() }
                    put("voice", voice)
                }
            }
            putJsonArray("tools") {
                declarations.forEach { declaration ->
                    val o = declaration as JsonObject
                    addJsonObject {
                        put("type", "function")
                        o["name"]?.let { put("name", it) }
                        o["description"]?.let { put("description", it) }
                        o["parameters"]?.let { put("parameters", jsonSchema(it)) }
                    }
                }
            }
            put("tool_choice", "auto")
        }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.pcm() {
        put("type", "audio/pcm")
        put("rate", SAMPLE_RATE)
    }

    /** The app's declarations name types in capitals; JSON Schema wants them lowercase. */
    private fun jsonSchema(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.mapValues { (key, value) -> if (key == "type" && value is JsonPrimitive) JsonPrimitive(value.content.lowercase()) else jsonSchema(value) })
        is JsonArray -> JsonArray(element.map(::jsonSchema))
        else -> element
    }

    /** The app records at 16 kHz and the API takes 24 kHz only: two samples become three. */
    fun upsample(pcm16k: ByteArray): ByteArray {
        val count = pcm16k.size / 2
        if (count == 0) return ByteArray(0)
        fun sample(i: Int) = (pcm16k[i * 2 + 1].toInt() shl 8) or (pcm16k[i * 2].toInt() and 0xFF)
        val out = ByteArray(count * 3 / 2 * 2)
        for (i in 0 until count * 3 / 2) {
            val position = i * 2.0 / 3.0
            val low = position.toInt().coerceAtMost(count - 1)
            val high = (low + 1).coerceAtMost(count - 1)
            val value = (sample(low) + (sample(high) - sample(low)) * (position - low)).toInt()
            out[i * 2] = value.toByte()
            out[i * 2 + 1] = (value shr 8).toByte()
        }
        return out
    }

    fun event(type: String, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): String = buildJsonObject {
        put("type", type)
        body()
    }.toString()
}

/** Everything one Realtime connection remembers, without the socket. */
class RealtimeSession(private val clock: () -> Long) {
    class Outcome(
        val events: List<LiveEvent> = emptyList(),
        val send: List<String> = emptyList(),
        val ready: Boolean = false,
        /** Set when the connection can't be used. Never quotes the server, which could echo a key. */
        val failed: String? = null
    )

    private var ready = false
    private var responding = false
    private var wantResponse = false
    private var awaitingTranscript = false
    private var playbackEndsAt = 0L
    private val collected = ArrayList<ToolCall>()
    private var held: List<ToolCall> = emptyList()
    private val unanswered = HashSet<String>()

    /** True while tool calls wait for the transcript of what the user just said. */
    val holding: Boolean @Synchronized get() = held.isNotEmpty()

    private fun JsonElement?.obj() = this as? JsonObject
    private fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement?.long() = (this as? JsonPrimitive)?.longOrNull ?: 0

    @Synchronized
    fun receive(frame: String): Outcome {
        val o = runCatching { Json.parseToJsonElement(frame).obj() }.getOrNull() ?: return Outcome()
        return when (o["type"].text()) {
            "session.updated" -> Outcome(ready = !ready).also { ready = true }
            "response.created" -> Outcome().also { responding = true }
            "response.output_audio.delta" -> audioDelta(o["delta"].text())
            "response.output_audio_transcript.delta" -> Outcome(listOfNotNull(o["delta"].text()?.let(LiveEvent::OutputTranscript)))
            "input_audio_buffer.speech_started" -> speechStarted()
            "input_audio_buffer.speech_stopped" -> Outcome().also { awaitingTranscript = true }
            "conversation.item.input_audio_transcription.completed" -> transcribed(o["transcript"].text())
            "conversation.item.input_audio_transcription.failed" -> transcribed(null)
            "response.function_call_arguments.done" -> Outcome().also { collect(o) }
            "response.done" -> responseDone(o["response"].obj())
            "error" -> if (ready) Outcome() else Outcome(failed = "The voice service refused the session (${o["error"].obj()?.get("code").text() ?: "unknown"}).")
            else -> Outcome()
        }
    }

    private fun audioDelta(delta: String?): Outcome {
        val pcm = delta?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() } ?: return Outcome()
        playbackEndsAt = maxOf(clock(), playbackEndsAt) + pcm.size * 1_000L / (RealtimeWire.SAMPLE_RATE * 2)
        return Outcome(listOf(LiveEvent.AudioChunk(pcm)))
    }

    /** An interruption stops the app's work, so it is reported only when there is something to interrupt. */
    private fun speechStarted(): Outcome {
        val audible = responding || clock() < playbackEndsAt
        playbackEndsAt = 0
        return Outcome(if (audible) listOf(LiveEvent.Interrupted) else emptyList())
    }

    private fun transcribed(text: String?): Outcome {
        awaitingTranscript = false
        val heard = listOfNotNull(text?.takeIf { it.isNotBlank() }?.let(LiveEvent::InputTranscript))
        return Outcome(heard + release())
    }

    private fun release(): List<LiveEvent> {
        val calls = held
        held = emptyList()
        return if (calls.isEmpty()) emptyList() else listOf(LiveEvent.ToolCalls(calls))
    }

    /** Stops waiting for a transcript. */
    @Synchronized
    fun releaseHeld(): Outcome {
        awaitingTranscript = false
        return Outcome(release())
    }

    private fun collect(o: JsonObject) {
        val id = o["call_id"].text() ?: return
        val name = o["name"].text() ?: return
        val args = runCatching { Json.parseToJsonElement(o["arguments"].text().orEmpty()).obj() }.getOrNull() ?: JsonObject(emptyMap())
        collected += ToolCall(id, name, args)
    }

    private fun responseDone(response: JsonObject?): Outcome {
        responding = false
        val events = ArrayList<LiveEvent>()
        response?.get("usage").obj()?.let { events += LiveEvent.UsageUpdate(usage(it)) }
        val calls = if (response?.get("status").text() == "cancelled") emptyList() else collected.toList()
        collected.clear()
        calls.forEach { unanswered += it.id }
        val send = ArrayList<String>()
        if (calls.isEmpty()) {
            events += LiveEvent.TurnComplete
            if (wantResponse) send += RealtimeWire.event("response.create")
            wantResponse = false
        } else {
            held = calls
            if (!awaitingTranscript) events += release()
        }
        return Outcome(events, send)
    }

    private fun usage(u: JsonObject): Usage {
        val input = u["input_token_details"].obj()
        val output = u["output_token_details"].obj()
        return Usage(
            audioInTokens = input?.get("audio_tokens").long(),
            audioOutTokens = output?.get("audio_tokens").long(),
            videoInTokens = input?.get("image_tokens").long(),
            textInTokens = input?.get("text_tokens").long(),
            textOutTokens = output?.get("text_tokens").long()
        )
    }

    private fun item(body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = RealtimeWire.event("conversation.item.create") { putJsonObject("item", body) }

    private fun message(type: String, field: String, value: String) = item {
        put("type", "message")
        put("role", "user")
        putJsonArray("content") {
            addJsonObject {
                put("type", type)
                put(field, value)
            }
        }
    }

    fun audio(pcm16k: ByteArray): String = RealtimeWire.event("input_audio_buffer.append") {
        put("audio", Base64.getEncoder().encodeToString(RealtimeWire.upsample(pcm16k)))
    }

    fun image(jpeg: ByteArray): String = message("input_image", "image_url", "data:image/jpeg;base64,${Base64.getEncoder().encodeToString(jpeg)}")

    @Synchronized
    fun userText(text: String, respond: Boolean): List<String> {
        val frames = arrayListOf(message("input_text", "text", text))
        if (respond) {
            if (responding) wantResponse = true else frames += RealtimeWire.event("response.create")
        }
        return frames
    }

    @Synchronized
    fun toolOutput(callId: String, result: JsonObject): List<String> {
        val frames = arrayListOf(
            item {
                put("type", "function_call_output")
                put("call_id", callId)
                put("output", result.toString())
            }
        )
        if (unanswered.remove(callId) && unanswered.isEmpty()) {
            wantResponse = false
            if (responding) wantResponse = true else frames += RealtimeWire.event("response.create")
        }
        return frames
    }
}
