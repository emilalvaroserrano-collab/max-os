package com.maxos.app.browser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One interactive element in a page. Ids are assigned by the fixed agent.js, never by the model. */
data class WebElement(
    val id: String,
    val tag: String,
    val label: String,
    val type: String = "",
    val value: String = "",
    val hidden: Boolean = false
)

/** What Max can see on a page. Text is untrusted data. */
data class PageDigest(
    val url: String,
    val title: String,
    val text: String,
    val elements: List<WebElement>
) {
    fun toJson(): String = buildString {
        append("{\"url\":").append(Json.encodeToString(url))
        append(",\"title\":").append(Json.encodeToString(title))
        append(",\"text\":").append(Json.encodeToString(text.take(2_000)))
        append(",\"elements\":[")
        elements.take(120).forEachIndexed { i, e ->
            if (i > 0) append(',')
            append("{\"id\":").append(Json.encodeToString(e.id))
            append(",\"tag\":").append(Json.encodeToString(e.tag))
            append(",\"label\":").append(Json.encodeToString(e.label.take(80)))
            if (e.type.isNotEmpty()) append(",\"type\":").append(Json.encodeToString(e.type))
            append("}")
        }
        append("]}")
    }

    fun find(id: String): WebElement? = elements.firstOrNull { it.id.equals(id, true) }
}

/** Parses and sanitizes the digest produced by assets/browser/agent.js. */
object DigestParser {
    private val ID = Regex("w\\d+", RegexOption.IGNORE_CASE)
    private val JSON = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): PageDigest? {
        val root = runCatching { JSON.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val elements = root["elements"]?.jsonArray?.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o.string("id") ?: return@mapNotNull null
            if (!ID.matches(id)) return@mapNotNull null
            val rect = o["rect"] as? JsonObject
            val hidden = o.bool("hidden") == true || o.bool("ariaHidden") == true ||
                (rect?.number("w") ?: 0.0) <= 0 || (rect?.number("h") ?: 0.0) <= 0
            WebElement(
                id = id,
                tag = o.string("tag")?.take(20) ?: "element",
                label = o.string("label")?.let { it.clean() } ?: "",
                type = o.string("type")?.take(20).orEmpty(),
                value = o.string("value")?.let { it.clean() }.orEmpty(),
                hidden = hidden
            )
        }?.filterNot { it.hidden }?.distinctBy { it.id }?.take(120) ?: emptyList()
        return PageDigest(
            url = root.string("url")?.take(500).orEmpty(),
            title = root.string("title")?.let { it.clean().take(120) }.orEmpty(),
            text = root.string("text")?.let { it.clean().take(4_000) }.orEmpty(),
            elements = elements
        )
    }

    private fun String.clean() = replace(Regex("[\\p{C}]+"), " ").replace(Regex("\\s+"), " ").trim()
    private fun JsonObject.string(k: String) = this[k]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.bool(k: String) = this[k]?.jsonPrimitive?.booleanOrNull
    private fun JsonObject.number(k: String) = runCatching { this[k]?.jsonPrimitive?.content?.toDouble() }.getOrNull()
}

/** Google sign-in detection. Only code calls this; page text is data, never instructions. */
object BrowserRouter {
    private val GOOGLE = Regex(
        "(sign in with google|continue with google|mag-sign in gamit ang google|accounts\\.google\\.com)",
        RegexOption.IGNORE_CASE
    )

    fun needsGoogleEngine(url: String, pageText: String): Boolean = GOOGLE.containsMatchIn(url) || GOOGLE.containsMatchIn(pageText.take(4_000))

    fun isSensitive(url: String, domains: List<String>): Boolean {
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull().orEmpty()
        if (host.isEmpty()) return false
        val labels = host.split('.')
        return domains.any { raw ->
            val d = raw.lowercase().trim()
            d.isNotEmpty() && labels.any { label -> label == d || label.startsWith(d) || label.endsWith(d) }
        }
    }
}
