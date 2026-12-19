package com.maxos.app.coworkers

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

class GeminiTextBrainTest {
    @Test
    fun fallsBackWhenTheFirstModelIsOverloaded() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse(code = 503))
            server.enqueue(MockResponse(body = """{"candidates":[{"content":{"parts":[{"text":"hi"}]}}]}"""))
            server.start()
            val brain = GeminiTextBrain(OkHttpClient(), "k", listOf("big", "small"), baseUrl = server.url("/v1").toString())
            assertEquals("hi", brain.decide("x", null))
            assertEquals("/v1/models/big:generateContent", server.takeRequest().url.encodedPath)
            assertEquals("/v1/models/small:generateContent", server.takeRequest().url.encodedPath)
        }
    }
}
