package com.maxos.app.providers

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

data class HttpCall(val url: String, val headers: Map<String, String>, val body: String? = null)
data class HttpReply(val code: Int, val body: String)
data class Reply(val text: String, val inputTokens: Long = 0, val outputTokens: Long = 0)

/** Request and response shapes. No I/O, so each provider's format is testable on its own. */
object Wire {
    /** The version the Messages API documents; it rejects temperature and top_p. */
    private const val ANTHROPIC_VERSION = "2026-10-21"
    private const val ANTHROPIC_MAX_TOKENS = 16_000

    private fun headers(protocol: Protocol, key: String?): Map<String, String> = when {
        protocol == Protocol.ANTHROPIC -> mapOf("anthropic-version" to ANTHROPIC_VERSION) + listOfNotNull(key?.let { "x-api-key" to it })
        key == null -> emptyMap()
        protocol == Protocol.GEMINI -> mapOf("x-goog-api-key" to key)
        else -> mapOf("Authorization" to "Bearer $key")
    }

    fun models(protocol: Protocol, base: String, key: String?): HttpCall {
        val page = when (protocol) {
            Protocol.OPENAI -> "models"
            Protocol.ANTHROPIC -> "models?limit=1000"
            Protocol.GEMINI -> "models?pageSize=1000"
        }
        return HttpCall("${base.trimEnd('/')}/$page", headers(protocol, key))
    }

    fun chat(protocol: Protocol, base: String, key: String?, model: String, prompt: String, image: ByteArray?): HttpCall {
        val root = base.trimEnd('/')
        val data = image?.let { Base64.getEncoder().encodeToString(it) }
        val (url, body) = when (protocol) {
            Protocol.OPENAI -> "$root/chat/completions" to openAi(model, prompt, data)
            Protocol.ANTHROPIC -> "$root/messages" to anthropic(model, prompt, data)
            Protocol.GEMINI -> "$root/models/$model:generateContent" to gemini(prompt, data)
        }
        return HttpCall(url, headers(protocol, key), body.toString())
    }

    private fun openAi(model: String, prompt: String, image: String?) = buildJsonObject {
        put("model", model)
        putJsonArray("messages") {
            addJsonObject {
                put("role", "user")
                // Many compatible servers accept only a plain string unless there is a picture.
                if (image == null) {
                    put("content", prompt)
                } else {
                    putJsonArray("content") {
                        addJsonObject {
                            put("type", "text")
                            put("text", prompt)
                        }
                        addJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") { put("url", "data:image/jpeg;base64,$image") }
                        }
                    }
                }
            }
        }
    }

    private fun anthropic(model: String, prompt: String, image: String?) = buildJsonObject {
        put("model", model)
        put("max_tokens", ANTHROPIC_MAX_TOKENS)
        putJsonArray("messages") {
            addJsonObject {
                put("role", "user")
                putJsonArray("content") {
                    if (image != null) {
                        addJsonObject {
                            put("type", "image")
                            putJsonObject("source") {
                                put("type", "base64")
                                put("media_type", "image/jpeg")
                                put("data", image)
                            }
                        }
                    }
                    addJsonObject {
                        put("type", "text")
                        put("text", prompt)
                    }
                }
            }
        }
    }

    private fun gemini(prompt: String, image: String?) = buildJsonObject {
        putJsonArray("contents") {
            addJsonObject {
                put("role", "user")
                putJsonArray("parts") {
                    addJsonObject { put("text", prompt) }
                    if (image != null) {
                        addJsonObject {
                            putJsonObject("inlineData") {
                                put("mimeType", "image/jpeg")
                                put("data", image)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun JsonElement?.obj() = this as? JsonObject
    private fun JsonElement?.list() = (this as? JsonArray).orEmpty()
    private fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement?.int() = (this as? JsonPrimitive)?.intOrNull
    private fun JsonElement?.long() = (this as? JsonPrimitive)?.longOrNull ?: 0
    private fun parse(body: String) = Json.parseToJsonElement(body).obj() ?: JsonObject(emptyMap())

    fun parseModels(protocol: Protocol, body: String): List<Model> {
        val root = parse(body)
        return when (protocol) {
            Protocol.GEMINI -> root["models"].list().mapNotNull { geminiModel(it.obj() ?: return@mapNotNull null) }

            Protocol.ANTHROPIC -> root["data"].list().mapNotNull {
                val o = it.obj() ?: return@mapNotNull null
                val id = o["id"].text() ?: return@mapNotNull null
                Model(id, o["display_name"].text() ?: id, context = o["max_input_tokens"].int())
            }

            Protocol.OPENAI -> root["data"].list().mapNotNull { openAiModel(it.obj() ?: return@mapNotNull null) }
        }
    }

    private fun geminiModel(o: JsonObject): Model? {
        val id = o["name"].text()?.removePrefix("models/") ?: return null
        val methods = o["supportedGenerationMethods"].list().mapNotNull { it.text() }
        val live = "bidiGenerateContent" in methods && "generateContent" !in methods
        if (!live && "generateContent" !in methods) return null
        return Model(id, o["displayName"].text() ?: id, context = o["inputTokenLimit"].int(), live = live)
    }

    /** The bare list has only ids; some vendors add limits, prices and capabilities. */
    private fun openAiModel(o: JsonObject): Model? {
        val id = o["id"].text() ?: return null
        val inputs = (o["architecture"].obj()?.get("input_modalities") ?: o["input_modalities"]) as? JsonArray
        val supported = o["supported_parameters"] as? JsonArray
        val pricing = o["pricing"].obj()
        fun perMillion(field: String) = pricing?.get(field).text()?.toDoubleOrNull()?.takeIf { it >= 0 }?.let { it * 1_000_000 }
        return Model(
            id,
            o["name"].text() ?: id,
            vision = inputs?.any { it.text() == "image" },
            tools = supported?.any { it.text() == "tools" },
            context = o["context_length"].int() ?: o["context_window"].int(),
            inputPrice = perMillion("prompt"),
            outputPrice = perMillion("completion"),
            live = "realtime" in id
        )
    }

    fun reply(protocol: Protocol, body: String): Reply {
        val root = parse(body)
        return when (protocol) {
            Protocol.OPENAI -> {
                val message = root["choices"].list().firstOrNull().obj()?.get("message").obj()
                val usage = root["usage"].obj()
                Reply(message?.get("content").text().orEmpty(), usage?.get("prompt_tokens").long(), usage?.get("completion_tokens").long())
            }

            Protocol.ANTHROPIC -> {
                val text = root["content"].list().mapNotNull { it.obj() }.filter { it["type"].text() == "text" }.joinToString("") { it["text"].text().orEmpty() }
                val usage = root["usage"].obj()
                Reply(text, usage?.get("input_tokens").long(), usage?.get("output_tokens").long())
            }

            Protocol.GEMINI -> {
                val parts = root["candidates"].list().firstOrNull().obj()?.get("content").obj()?.get("parts").list()
                val usage = root["usageMetadata"].obj()
                Reply(parts.joinToString("") { it.obj()?.get("text").text().orEmpty() }, usage?.get("promptTokenCount").long(), usage?.get("candidatesTokenCount").long())
            }
        }
    }
}
