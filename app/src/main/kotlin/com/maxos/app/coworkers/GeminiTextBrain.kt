package com.maxos.app.coworkers

import java.io.IOException
import java.util.Base64
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Operator brain on `generateContent` with a Flash-class text model. */
class GeminiTextBrain(
    private val client: OkHttpClient,
    private val apiKey: String,
    /** Tried in order: the bigger model is often overloaded (503), and a step must not stall on it. */
    private val models: List<String> = listOf("gemini-3.8-flash", "gemini-3.5-flash-lite"),
    private val attemptMs: Long = 12_000,
    private val baseUrl: String = "https://generativelanguage.googleapis.com/v1beta"
) : OperatorBrain {
    override suspend fun decide(prompt: String, screenshot: ByteArray?): String {
        val body = buildJsonObject {
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        addJsonObject { put("text", prompt) }
                        screenshot?.let {
                            addJsonObject {
                                putJsonObject("inlineData") {
                                    put("mimeType", "image/jpeg")
                                    put("data", Base64.getEncoder().encodeToString(it))
                                }
                            }
                        }
                    }
                }
            }
            putJsonObject("generationConfig") { put("responseMimeType", "application/json") }
        }.toString()
        var last: Exception? = null
        for (model in models) {
            try {
                return withTimeoutOrNull(attemptMs) { ask(model, body) } ?: throw IOException("Planner model timed out")
            } catch (e: IOException) {
                last = e
            }
        }
        throw last ?: IOException("No planner model")
    }

    private suspend fun ask(model: String, body: String): String {
        val request = Request.Builder().url("$baseUrl/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val text = client.newCall(request).await()
        return Json.parseToJsonElement(text).jsonObject["candidates"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray
            ?.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }.orEmpty()
    }

    private suspend fun Call.await(): String = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        if (!it.isSuccessful) throw IOException("Planner model returned HTTP ${it.code}")
                        it.body.string()
                    }
                }
                result.fold(cont::resume, cont::resumeWithException)
            }
        })
    }
}
