package com.maxos.app.connectors

import java.io.IOException
import java.time.Duration
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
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

data class MailSummary(val id: String, val from: String, val subject: String, val date: String, val snippet: String)
data class MailBody(val text: String, val attachments: List<String>)

/** Gmail REST client. Tokens come from the system account; only counts and lengths are logged. */
class GmailClient(
    private val client: OkHttpClient,
    private val token: () -> String?,
    private val base: String = "https://gmail.googleapis.com/gmail/v1/users/me"
) {

    suspend fun search(query: String, max: Int = 20): List<MailSummary> {
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        val root = get("/messages?q=$q&maxResults=${max.coerceIn(1, 50)}")
        return root["messages"]?.jsonArray?.mapNotNull { m ->
            val id = (m as? JsonObject)?.get("id")?.jsonPrimitive?.content ?: return@mapNotNull null
            val full = get("/messages/$id?format=metadata&metadataHeaders=From&metadataHeaders=Subject&metadataHeaders=Date")
            val headers = full["payload"]?.jsonObject?.get("headers")?.jsonArray.orEmpty().associate { h ->
                val o = h as? JsonObject ?: return@associate "" to ""
                (o["name"]?.jsonPrimitive?.content.orEmpty()) to (o["value"]?.jsonPrimitive?.content.orEmpty())
            }
            MailSummary(id, headers["From"].orEmpty(), headers["Subject"].orEmpty(), headers["Date"].orEmpty(), full["snippet"]?.jsonPrimitive?.content.orEmpty())
        }.orEmpty()
    }

    suspend fun read(id: String): MailBody {
        val root = get("/messages/$id?format=full")
        val payload = root["payload"]?.jsonObject
        val text = findText(payload)
        val attachments = ArrayList<String>()
        fun walk(n: JsonObject?) {
            n ?: return
            val name = n["filename"]?.jsonPrimitive?.content.orEmpty()
            if (name.isNotEmpty()) attachments += name
            n["parts"]?.jsonArray?.forEach { walk(it as? JsonObject) }
        }
        walk(payload)
        return MailBody(hideCodes(text), attachments.take(20))
    }

    suspend fun draft(to: String, cc: String?, subject: String, body: String, replyTo: String?): String {
        val headers = buildString {
            append("To: ").append(to.replace(Regex("[\r\n]"), " ")).append("\n")
            if (!cc.isNullOrBlank()) append("Cc: ").append(cc.replace(Regex("[\r\n]"), " ")).append("\n")
            append("Subject: ").append(subject.replace(Regex("[\r\n]"), " ")).append("\n\n")
            append(body)
        }
        val raw = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(headers.toByteArray())
        val payload = buildJsonObject {
            put("message", buildJsonObject { put("raw", raw) })
            if (replyTo != null) put("threadId", replyTo)
        }
        val root = request("POST", "/drafts", payload.toString())
        return root["id"]?.jsonPrimitive?.content.orEmpty()
    }

    suspend fun send(draftId: String) {
        request("POST", "/drafts/$draftId/send", "{}")
    }

    private suspend fun get(path: String): JsonObject = request("GET", path, null)
    private suspend fun request(method: String, path: String, body: String?): JsonObject {
        val bearer = token() ?: throw IOException("Google account isn't connected. Open Settings › Connections.")
        val req = Request.Builder()
            .url(base + path)
            .header("Authorization", "Bearer $bearer")
            .method(method, body?.toRequestBody("application/json".toMediaType()))
            .build()
        val text = client.newBuilder().readTimeout(Duration.ZERO).build().newCall(req).await()
        return runCatching { Json.parseToJsonElement(text).jsonObject }.getOrElse { JsonObject(emptyMap()) }
    }

    private fun findText(n: JsonObject?): String {
        n ?: return ""
        val mime = n["mimeType"]?.jsonPrimitive?.content.orEmpty()
        if (mime == "text/plain") {
            val data = n["body"]?.jsonObject?.get("data")?.jsonPrimitive?.content.orEmpty()
            if (data.isNotEmpty()) return runCatching { String(java.util.Base64.getUrlDecoder().decode(data + "=".repeat((4 - data.length % 4) % 4))) }.getOrDefault("")
        }
        return n["parts"]?.jsonArray?.firstNotNullOfOrNull { findText(it as? JsonObject) }.orEmpty()
    }

    private suspend fun Call.await(): String = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                val r = runCatching {
                    response.use {
                        if (!it.isSuccessful) throw IOException("Gmail returned HTTP ${it.code}")
                        it.body.string()
                    }
                }
                r.fold(cont::resume, cont::resumeWithException)
            }
        })
    }

    companion object {
        val CODES = Regex("""\b\d{4,8}\b|\b[A-Z0-9]{6,12}\b""")
        fun hideCodes(text: String): String = text.replace(CODES, "••••")
    }
}
