package com.maxos.app.providers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WireTest {
    @Test fun everyProviderAskedForExists() {
        val ids = Providers.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        listOf("gemini", "openai", "anthropic", "openrouter", "groq", "deepseek", "xai", "mistral", "qwen", "kimi", "glm", "minimax", "moss", "maxlive", "ollama", "lmstudio", "mlx", "vllm", "custom")
            .forEach { assertTrue(it, it in ids) }
        // Built-in addresses are the vendors' own and encrypted.
        Providers.all.filter { it.baseUrl.isNotEmpty() }.forEach { assertTrue(it.id, it.baseUrl.startsWith("https://")) }
    }

    @Test fun plainHttpOnlyReachesTheUsersOwnNetwork() {
        listOf("localhost", "127.0.0.1", "10.0.0.5", "192.168.1.20", "172.16.0.1", "172.31.255.1", "100.64.0.9", "mac.local", "box.lan", "node.tailnet.ts.net", "[::1]", "fd12::1")
            .forEach { assertTrue(it, Network.isPrivateHost(it)) }
        listOf("api.openai.com", "8.8.8.8", "172.32.0.1", "100.128.0.1", "10.evil.com", "192.168.1.20.nip.io", "local", "fdic.gov")
            .forEach { assertFalse(it, Network.isPrivateHost(it)) }
        assertTrue(Network.allowed("http://192.168.1.20:11434/v1"))
        assertTrue(Network.allowed("https://api.example.com/v1"))
        assertFalse(Network.allowed("http://api.example.com/v1"))
        assertFalse(Network.allowed("http://10.0.0.1@evil.com/v1"))
        assertFalse(Network.allowed("ftp://localhost"))
        assertFalse(Network.allowed("not a url"))
    }

    @Test fun keysTravelOnlyInHeaders() {
        val openai = Wire.models(Protocol.OPENAI, "https://a.test/v1/", "sk-1")
        assertEquals("https://a.test/v1/models", openai.url)
        assertEquals("Bearer sk-1", openai.headers["Authorization"])
        val claude = Wire.models(Protocol.ANTHROPIC, "https://api.anthropic.com/v1", "sk-ant")
        assertEquals("sk-ant", claude.headers["x-api-key"])
        assertEquals("2026-10-21", claude.headers["anthropic-version"])
        val gemini = Wire.chat(Protocol.GEMINI, "https://g.test/v1beta", "AIza", "gemini-x", "hi", null)
        assertEquals("https://g.test/v1beta/models/gemini-x:generateContent", gemini.url)
        assertEquals("AIza", gemini.headers["x-goog-api-key"])
        assertNull("a local server with no key gets no header", Wire.models(Protocol.OPENAI, "http://localhost:1234/v1", null).headers["Authorization"])
    }

    @Test fun openRouterPublishesPriceAndCapabilities() {
        val body = """{"data":[
            {"id":"a/free","name":"Free one","context_length":32000,"pricing":{"prompt":"0","completion":"0"},"architecture":{"input_modalities":["text","image"]},"supported_parameters":["tools"]},
            {"id":"b/paid","pricing":{"prompt":"0.000002","completion":"0.000008"},"architecture":{"input_modalities":["text"]},"supported_parameters":["temperature"]},
            {"id":"c/router","pricing":{"prompt":"-1","completion":"-1"}}]}"""
        val (free, paid, router) = Wire.parseModels(Protocol.OPENAI, body)
        assertTrue(free.free)
        assertEquals(true, free.vision)
        assertEquals(true, free.tools)
        assertEquals(32000, free.context)
        assertEquals(2.0, paid.inputPrice!!, 1e-9)
        assertEquals(8.0, paid.outputPrice!!, 1e-9)
        assertEquals(false, paid.vision)
        assertEquals(false, paid.tools)
        assertNull("a variable price is unknown, never free", router.inputPrice)
        assertFalse(router.free)
    }

    @Test fun otherModelListsAreReadTheirOwnWay() {
        val plain = Wire.parseModels(Protocol.OPENAI, """{"object":"list","data":[{"id":"gpt-realtime-2.1"},{"id":"x","context_window":128000,"input_modalities":["text","image"]}]}""")
        assertTrue(plain[0].live)
        assertNull("unpublished is unknown", plain[0].vision)
        assertEquals(128000, plain[1].context)
        assertEquals(true, plain[1].vision)
        val claude = Wire.parseModels(Protocol.ANTHROPIC, """{"data":[{"type":"model","id":"claude-x","display_name":"Claude X","max_input_tokens":200000}]}""").single()
        assertEquals("Claude X", claude.name)
        assertEquals(200000, claude.context)
        val gemini = Wire.parseModels(
            Protocol.GEMINI,
            """{"models":[{"name":"models/g-text","displayName":"G","supportedGenerationMethods":["generateContent"]},
                {"name":"models/g-live","supportedGenerationMethods":["bidiGenerateContent"]},
                {"name":"models/g-embed","supportedGenerationMethods":["embedContent"]}]}"""
        )
        assertEquals(listOf("g-text", "g-live"), gemini.map { it.id })
        assertEquals(listOf(false, true), gemini.map { it.live })
    }

    @Test fun chatRequestsAndRepliesPerProtocol() {
        val image = byteArrayOf(1, 2, 3)
        fun body(call: HttpCall) = Json.parseToJsonElement(call.body!!).jsonObject
        val openai = body(Wire.chat(Protocol.OPENAI, "https://a.test/v1", "k", "m", "look", image))
        val parts = openai.getValue("messages").jsonArray[0].jsonObject.getValue("content").jsonArray
        assertEquals("data:image/jpeg;base64,AQID", parts[1].jsonObject.getValue("image_url").jsonObject.getValue("url").jsonPrimitive.content)
        assertEquals("look", body(Wire.chat(Protocol.OPENAI, "https://a.test/v1", "k", "m", "look", null)).getValue("messages").jsonArray[0].jsonObject.getValue("content").jsonPrimitive.content)
        val claude = body(Wire.chat(Protocol.ANTHROPIC, "https://a.test/v1", "k", "m", "look", image))
        assertTrue("max_tokens" in claude)
        assertFalse("the current API version rejects sampling settings", "temperature" in claude)
        assertEquals("image", claude.getValue("messages").jsonArray[0].jsonObject.getValue("content").jsonArray[0].jsonObject.getValue("type").jsonPrimitive.content)

        assertEquals(Reply("hi", 5, 2), Wire.reply(Protocol.OPENAI, """{"choices":[{"message":{"content":"hi"}}],"usage":{"prompt_tokens":5,"completion_tokens":2}}"""))
        assertEquals(Reply("ab", 7, 3), Wire.reply(Protocol.ANTHROPIC, """{"content":[{"type":"thinking","thinking":"x"},{"type":"text","text":"a"},{"type":"text","text":"b"}],"usage":{"input_tokens":7,"output_tokens":3}}"""))
        assertEquals(Reply("yo", 4, 1), Wire.reply(Protocol.GEMINI, """{"candidates":[{"content":{"parts":[{"text":"yo"}]}}],"usageMetadata":{"promptTokenCount":4,"candidatesTokenCount":1}}"""))
    }
}
