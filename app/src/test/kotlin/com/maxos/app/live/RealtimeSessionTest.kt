package com.maxos.app.live

import com.maxos.app.agent.ToolDeclarations
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RealtimeSessionTest {
    private var now = 0L
    private val session = RealtimeSession { now }

    private fun frame(type: String, rest: String = "") = session.receive("""{"type":"$type"$rest}""")
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
    private fun JsonElement?.str() = this!!.jsonPrimitive.content
    private fun types(frames: List<String>) = frames.map { json(it)["type"].str() }
    private fun call(id: String) = frame("response.function_call_arguments.done", ""","call_id":"$id","name":"open_app","arguments":"{\"name\":\"Maps\"}"""")
    private fun done(status: String = "completed") = frame("response.done", ""","response":{"status":"$status"}""")

    @Test fun setupCarriesAudioVoiceAndEveryToolAsJsonSchema() {
        val setup = json(RealtimeWire.sessionUpdate("gpt-realtime-2.1", "Be Max.", "marin", ToolDeclarations.array)).getValue("session").jsonObject
        assertEquals("realtime", setup["type"].str())
        val audio = setup.getValue("audio").jsonObject
        assertEquals("24000", audio.getValue("input").jsonObject.getValue("format").jsonObject["rate"].str())
        assertEquals("marin", audio.getValue("output").jsonObject["voice"].str())
        val tools = setup.getValue("tools").jsonArray
        assertEquals(ToolDeclarations.array.size, tools.size)
        assertTrue(tools.all { it.jsonObject["type"].str() == "function" })
        assertTrue("JSON Schema type names are lowercase", Regex("\"type\":\"(OBJECT|STRING|ARRAY|NUMBER|INTEGER|BOOLEAN)\"").find(tools.toString()) == null)
    }

    @Test fun aWebAddressBecomesItsSocket() {
        assertEquals("wss://api.openai.com/v1/realtime?model=m", RealtimeWire.url("https://api.openai.com/v1/", "m"))
        assertEquals("ws://192.168.1.9:8000/v1/realtime?model=a%2Fb", RealtimeWire.url("http://192.168.1.9:8000/v1", "a/b"))
    }

    @Test fun microphoneAudioIsRaisedTo24k() {
        val in16k = byteArrayOf(0, 0, 100, 0, -56, 0, 44, 1) // samples 0, 100, 200, 300
        val out = RealtimeWire.upsample(in16k)
        assertEquals(12, out.size)
        val samples = out.toList().chunked(2) { (lo, hi) -> (hi.toInt() shl 8) or (lo.toInt() and 0xFF) }
        assertEquals(listOf(0, 66, 133, 200, 266, 300), samples)
    }

    @Test fun speechAndTranscriptsBecomeEvents() {
        assertTrue(frame("session.updated").ready)
        frame("response.created")
        val pcm = Base64.getEncoder().encodeToString(ByteArray(4))
        assertEquals(4, (frame("response.output_audio.delta", ""","delta":"$pcm"""").events.single() as LiveEvent.AudioChunk).pcm.size)
        assertEquals(LiveEvent.OutputTranscript("Sige"), frame("response.output_audio_transcript.delta", ""","delta":"Sige"""").events.single())
        assertEquals(LiveEvent.InputTranscript("oo nga"), frame("conversation.item.input_audio_transcription.completed", ""","transcript":"oo nga"""").events.single())
        val end = frame("response.done", ""","response":{"status":"completed","usage":{"input_token_details":{"audio_tokens":10,"text_tokens":5},"output_token_details":{"audio_tokens":20,"text_tokens":2}}}""")
        val usage = end.events.filterIsInstance<LiveEvent.UsageUpdate>().single().usage
        assertEquals(listOf(10L, 5L, 20L, 2L), listOf(usage.audioInTokens, usage.textInTokens, usage.audioOutTokens, usage.textOutTokens))
        assertEquals(LiveEvent.TurnComplete, end.events.last())
    }

    @Test fun userSpeechInterruptsOnlyWhileMaxIsAudible() {
        assertTrue(frame("input_audio_buffer.speech_started").events.isEmpty())
        frame("response.created")
        frame("response.output_audio.delta", ""","delta":"${Base64.getEncoder().encodeToString(ByteArray(48_000))}"""")
        done()
        now = 500 // one second of audio is still playing
        assertEquals(listOf(LiveEvent.Interrupted), frame("input_audio_buffer.speech_started").events)
        now = 5_000
        assertTrue(frame("input_audio_buffer.speech_started").events.isEmpty())
    }

    @Test fun toolCallsWaitForWhatTheUserSaidSoConfirmationCanSeeIt() {
        frame("input_audio_buffer.speech_stopped")
        frame("response.created")
        call("c1")
        assertTrue(done().events.none { it is LiveEvent.ToolCalls })
        val events = frame("conversation.item.input_audio_transcription.completed", ""","transcript":"yes"""").events
        assertEquals(LiveEvent.InputTranscript("yes"), events[0])
        val calls = (events[1] as LiveEvent.ToolCalls).calls
        assertEquals("c1", calls.single().id)
        assertEquals("Maps", calls.single().args["name"].str())
    }

    @Test fun aTranscriptThatNeverComesDoesNotStrandTheCall() {
        frame("input_audio_buffer.speech_stopped")
        frame("response.created")
        call("c1")
        done()
        assertTrue(session.holding)
        assertTrue(session.releaseHeld().events.single() is LiveEvent.ToolCalls)
        assertTrue(session.releaseHeld().events.isEmpty())
    }

    @Test fun theModelContinuesOnlyAfterEveryToolHasAnswered() {
        frame("response.created")
        call("c1")
        call("c2")
        assertEquals(2, (done().events.single() as LiveEvent.ToolCalls).calls.size)
        val result = buildJsonObject { put("status", "done") }
        assertEquals(listOf("conversation.item.create"), types(session.toolOutput("c1", result)))
        assertEquals(listOf("conversation.item.create", "response.create"), types(session.toolOutput("c2", result)))
    }

    @Test fun aCancelledReplyRunsNoTools() {
        frame("response.created")
        call("c1")
        assertTrue(done("cancelled").events.none { it is LiveEvent.ToolCalls })
    }

    @Test fun typedTextWaitsForTheCurrentReplyBeforeAskingForAnother() {
        assertEquals(listOf("conversation.item.create", "response.create"), types(session.userText("hi", respond = true)))
        assertEquals(listOf("conversation.item.create"), types(session.userText("quiet context", respond = false)))
        frame("response.created")
        assertEquals(listOf("conversation.item.create"), types(session.userText("more", respond = true)))
        assertEquals(listOf("response.create"), types(done().send))
    }

    @Test fun anErrorBeforeSetupFailsTheConnectionWithoutQuotingTheServer() {
        val refused = frame("error", ""","error":{"code":"invalid_api_key","message":"bad key sk-secret"}""")
        assertTrue(refused.failed!!, "sk-secret" !in refused.failed!!)
        frame("session.updated")
        assertNull("later errors are recoverable", frame("error", ""","error":{"code":"x"}""").failed)
    }
}
