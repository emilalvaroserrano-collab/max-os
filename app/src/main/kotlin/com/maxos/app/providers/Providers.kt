package com.maxos.app.providers

import java.net.URI
import kotlinx.serialization.Serializable

/** The three wire formats. Most vendors copy OpenAI's. */
enum class Protocol { OPENAI, ANTHROPIC, GEMINI }

/** A model service. [baseUrl] is blank when only the user knows the address. */
data class Provider(
    val id: String,
    val name: String,
    val protocol: Protocol,
    val baseUrl: String,
    val needsKey: Boolean = true,
    /** Runs on hardware the user controls, so nothing leaves it and nothing is billed. */
    val private: Boolean = false,
    /** Can carry the live voice conversation. */
    val realtime: Boolean = false,
    val hint: String = ""
)

object Providers {
    const val GEMINI = "gemini"
    const val OPENAI = "openai"

    private fun cloud(id: String, name: String, url: String, protocol: Protocol = Protocol.OPENAI, realtime: Boolean = false, hint: String = "") = Provider(id, name, protocol, url, realtime = realtime, hint = hint)

    private fun own(id: String, name: String, hint: String, realtime: Boolean = false) = Provider(id, name, Protocol.OPENAI, "", needsKey = false, private = true, realtime = realtime, hint = hint)

    /** Addresses are each vendor's documented OpenAI-compatible base, except the two with their own format. */
    val all = listOf(
        cloud(GEMINI, "Google Gemini", "https://generativelanguage.googleapis.com/v1beta", Protocol.GEMINI, realtime = true),
        cloud(OPENAI, "OpenAI", "https://api.openai.com/v1", realtime = true),
        cloud("anthropic", "Anthropic Claude", "https://api.anthropic.com/v1", Protocol.ANTHROPIC),
        cloud("openrouter", "OpenRouter", "https://openrouter.ai/api/v1"),
        cloud("groq", "Groq", "https://api.groq.com/openai/v1"),
        cloud("deepseek", "DeepSeek", "https://api.deepseek.com"),
        cloud("xai", "xAI Grok", "https://api.x.ai/v1"),
        cloud("mistral", "Mistral", "https://api.mistral.ai/v1"),
        cloud("qwen", "Qwen", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1", hint = "Workspace keys use their own address: paste it here."),
        cloud("kimi", "Kimi", "https://api.moonshot.ai/v1"),
        cloud("glm", "GLM", "https://api.z.ai/api/paas/v4"),
        cloud("minimax", "MiniMax", "https://api.minimax.io/v1"),
        cloud("moss", "MOSS", "", hint = "Enter the address of an OpenAI-compatible MOSS server."),
        own("maxlive", "MAX-LIVE-1", "Your private endpoint, OpenAI or Realtime compatible.", realtime = true),
        own("ollama", "Ollama", "http://your-computer.local:11434/v1"),
        own("lmstudio", "LM Studio", "http://your-computer.local:1234/v1"),
        own("mlx", "MLX", "http://your-computer.local:8080/v1"),
        own("vllm", "vLLM", "http://your-computer.local:8000/v1"),
        Provider("custom", "Custom endpoint", Protocol.OPENAI, "", needsKey = false, hint = "Any OpenAI-compatible base address.")
    )

    fun find(id: String): Provider? = all.firstOrNull { it.id == id }
}

/** Where a request may go. Plain HTTP is allowed only inside the user's own network. */
object Network {
    private val SUFFIXES = listOf(".local", ".lan", ".ts.net")
    private val IPV4 = Regex("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})")

    fun isPrivateHost(host: String): Boolean {
        val h = host.lowercase().removeSurrounding("[", "]")
        if (h == "localhost" || h == "::1" || SUFFIXES.any { h.endsWith(it) }) return true
        if (':' in h) return h.startsWith("fd") || h.startsWith("fc")
        val (a, b) = IPV4.matchEntire(h)?.destructured?.let { (a, b, _, _) -> a.toInt() to b.toInt() } ?: return false
        return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 100 && b in 64..127)
    }

    private fun parse(url: String): URI? = runCatching { URI(url.trim()) }.getOrNull()?.takeIf { it.host != null && it.userInfo == null }

    fun allowed(url: String): Boolean {
        val uri = parse(url) ?: return false
        return when (uri.scheme?.lowercase()) {
            "https" -> true
            "http" -> isPrivateHost(uri.host)
            else -> false
        }
    }

    fun isPrivate(url: String): Boolean = parse(url)?.host?.let(::isPrivateHost) == true
}

/** What a provider says about a model. Null means it didn't say. Prices are USD per million tokens. */
@Serializable
data class Model(
    val id: String,
    val name: String = id,
    val vision: Boolean? = null,
    val tools: Boolean? = null,
    val context: Int? = null,
    val inputPrice: Double? = null,
    val outputPrice: Double? = null,
    /** A live voice model rather than a text one. */
    val live: Boolean = false
) {
    val free: Boolean get() = inputPrice == 0.0 && outputPrice == 0.0
}

data class ModelRef(val provider: String, val model: String) {
    fun encode() = "$provider::$model"

    companion object {
        fun parse(text: String?): ModelRef? {
            val parts = text?.split("::", limit = 2) ?: return null
            return if (parts.size == 2 && parts.all { it.isNotBlank() }) ModelRef(parts[0], parts[1]) else null
        }
    }
}

/** Jobs that can each have their own model. The live voice model is chosen separately. */
enum class Role(val key: String, val label: String, val detail: String) {
    OPERATOR("operator", "Phone operator", "Plans and runs longer phone tasks"),
    VISION("vision", "Vision", "Phone steps that need a screenshot"),
    REASONING("reasoning", "Reasoning", "Phone steps when thinking is set to Deep"),
    OBSERVER("observer", "Observer", "Sorts capability gaps in diagnostics"),
    CODING("coding", "Coding", "Writes and repairs code projects"),
    FALLBACK("fallback", "Fallback", "Tried when the chosen model fails")
}
