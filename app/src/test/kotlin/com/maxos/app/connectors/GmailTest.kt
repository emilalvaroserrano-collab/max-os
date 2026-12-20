package com.maxos.app.connectors

import com.maxos.app.agent.ToolStatus
import com.maxos.app.skills.GmailSkill
import com.maxos.app.skills.Step
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GmailTest {
    private lateinit var server: MockWebServer
    private lateinit var client: GmailClient

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
        client = GmailClient(OkHttpClient(), { "token" }, server.url("/gmail/v1/users/me").toString().trimEnd('/'))
    }

    @After fun tearDown() = server.close()

    @Test fun hidesCodesInBodies() {
        assertEquals("code ••••", GmailClient.hideCodes("code 123456"))
    }

    @Test fun searchReadDraftAndSendHold() = runTest {
        server.enqueue(MockResponse(body = """{"messages":[{"id":"m1"}]}"""))
        server.enqueue(MockResponse(body = """{"snippet":"hi","payload":{"headers":[{"name":"Subject","value":"Dinner"}]}}"""))
        val found = client.search("dinner")
        assertEquals("Dinner", found.single().subject)
        assertEquals("Bearer token", server.takeRequest().headers["Authorization"])

        server.enqueue(MockResponse(body = """{"payload":{"mimeType":"text/plain","body":{"data":"aGVsbG8gMTIzNDU2"},"filename":"x"}}"""))
        val body = client.read("m1")
        assertTrue(body.text.startsWith("hello"))
        assertFalse(body.text.contains("123456"))
        assertEquals(listOf("x"), body.attachments)

        server.enqueue(MockResponse(body = """{"id":"d1"}"""))
        assertEquals("d1", client.draft("kim@example.com", null, "Dinner", "late", null))

        val skill = GmailSkill(client)
        val held = skill.prepare("email_send", buildJsonObject { put("draft_id", "d1") }) { true } as Step.Ask
        server.enqueue(MockResponse(body = "{}"))
        assertEquals(ToolStatus.DONE, held.run().status)
    }
}
