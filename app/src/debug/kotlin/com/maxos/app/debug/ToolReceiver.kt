package com.maxos.app.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import com.maxos.app.R
import com.maxos.app.agent.AgentTools
import com.maxos.app.agent.SafetyGuard
import com.maxos.app.agent.ToolCall
import com.maxos.app.agent.ToolDeclarations
import com.maxos.app.audio.AudioEngine
import com.maxos.app.audio.Pcm
import com.maxos.app.audio.WakeDetector
import com.maxos.app.core.AgentStateHolder
import com.maxos.app.live.Live1BidiBackend
import com.maxos.app.live.LiveConfig
import com.maxos.app.live.LiveEvent
import com.maxos.app.live.systemInstruction
import com.maxos.app.service.phoneSkills
import com.maxos.app.skills.openActivity
import com.maxos.app.storage.MemoryStore
import com.maxos.app.storage.SecureApiKeyStore
import com.maxos.app.storage.routineStore
import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient

/**
 * Debug builds only: run one tool without a model, via
 * `adb shell am broadcast -n com.maxos.app/.debug.ToolReceiver --es tool tap --es args <base64 json>`.
 * `--es said "yes"` feeds the user transcript. Results go to logcat tag MaxTool.
 */
class ToolReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val t = tools ?: create(context).also { tools = it }
        intent.getStringExtra("said")?.let(t::onUserSaid)
        intent.getStringExtra("wake")?.let { return testWake(context, File(context.filesDir, it)) }
        intent.getStringExtra("chat")?.let { return chat(context, t, it) }
        val name = intent.getStringExtra("tool") ?: return
        val args = intent.getStringExtra("args")?.let { String(Base64.decode(it, Base64.DEFAULT)) } ?: "{}"
        scope.launch {
            val r = t.execute(ToolCall("adb", name, Json.parseToJsonElement(args).jsonObject))
            r.toJson().toString().chunked(3_000).forEach { Log.i("MaxTool", it) }
        }
    }

    /** `--es wake dir`: runs every WAV (16 kHz mono) in files/dir through the wake word detector. */
    private fun testWake(context: Context, dir: File) {
        thread {
            dir.listFiles().orEmpty().sorted().forEach { f ->
                val d = WakeDetector(context.assets)
                val pcm = ByteArray(16_000) + f.readBytes().drop(44).toByteArray() + ByteArray(32_000)
                val t0 = SystemClock.elapsedRealtime()
                val heard = pcm.toList().chunked(AudioEngine.FRAME_BYTES).mapNotNull { d.feed(Pcm.toFloats(it.toByteArray())) }
                Log.i("MaxTool", "wake ${f.name}: $heard ${SystemClock.elapsedRealtime() - t0}ms for ${pcm.size / 32}ms")
                d.release()
            }
            Log.i("MaxTool", "wake finished")
        }
    }

    /** `--es chat "hi|how are you"`: text turns with the real model, saved key, instruction and memory. A name ending in .wav is sent as speech, all at once. */
    private fun chat(context: Context, t: AgentTools, script: String) {
        val key = SecureApiKeyStore(context).get() ?: return
        val memory = MemoryStore.open(context)
        memory.beginSession()
        val live = Live1BidiBackend(
            OkHttpClient(),
            key,
            LiveConfig(systemInstruction = systemInstruction(false, memory.notes(), routineStore(context).all.map { it.name }), functionDeclarations = ToolDeclarations.array),
            scope
        )
        Companion.live = live
        com.maxos.app.skills.CameraFeed.sink = live::sendImage
        val said = StringBuilder()
        val done = Channel<Unit>(Channel.UNLIMITED)
        scope.launch {
            runCatching { live.connect() }.onFailure { return@launch Unit.also { _ -> Log.i("MaxTool", "${it.message}\nchat finished") } }
            val job = launch {
                live.events.collect { e ->
                    when (e) {
                        is LiveEvent.OutputTranscript -> said.append(e.text)

                        is LiveEvent.InputTranscript -> Log.i("MaxTool", "heard: ${e.text}")

                        LiveEvent.TurnComplete -> done.trySend(Unit)

                        is LiveEvent.ToolCalls -> e.calls.forEach {
                            Log.i("MaxTool", "call: ${it.name} ${it.args}")
                            live.sendToolResponse(it.id, it.name, t.execute(it).toJson())
                        }

                        else -> Unit
                    }
                }
            }
            for (line in script.split("|")) {
                Log.i("MaxTool", "YOU: $line")
                if (line.endsWith(".wav")) {
                    (File(context.filesDir, line).readBytes().drop(44) + List(48_000) { 0.toByte() }).chunked(AudioEngine.FRAME_BYTES).forEach { live.sendAudio(it.toByteArray()) }
                } else {
                    live.sendText(line)
                    t.onUserSaid(line)
                }
                withTimeoutOrNull(25_000) { done.receive() }
                delay(1_500)
                Log.i("MaxTool", "MAX: $said")
                t.onMaxSaid(said.toString())
                said.clear()
            }
            job.cancel()
            live.close()
            Companion.live = null
            Log.i("MaxTool", "chat finished")
        }
    }

    private fun create(context: Context) = AgentTools(
        guard = SafetyGuard.fromJson(context.resources.openRawResource(R.raw.safety_rules).bufferedReader().use { it.readText() }),
        brain = { _, _ -> """{"action":"failed","summary":"no model in debug"}""" },
        clock = SystemClock::elapsedRealtime,
        scope = scope,
        state = AgentStateHolder.mutable,
        pushUpdate = { Log.i("MaxTool", "update: $it") },
        sendImage = { live?.sendImage(it) ?: Log.i("MaxTool", "image: ${it.size} bytes") },
        saveUsage = {},
        endSession = {},
        memory = MemoryStore.open(context),
        skills = phoneSkills(context.applicationContext),
        openCamera = { context.applicationContext.openActivity(Intent(context, com.maxos.app.ui.MainActivity::class.java)) }
    )

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        var tools: AgentTools? = null
        var live: Live1BidiBackend? = null
    }
}
