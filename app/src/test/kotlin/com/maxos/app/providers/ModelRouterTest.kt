package com.maxos.app.providers

import com.maxos.app.coworkers.OperatorBrain
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private fun openAiReply(text: String) = HttpReply(200, """{"choices":[{"message":{"content":"$text"}}],"usage":{"prompt_tokens":1000,"completion_tokens":1000}}""")

class ModelRouterTest {
    private val disk = HashMap<String, String>()
    private val settings = ProviderSettings({ disk[it] }, { k, v -> if (v == null) disk.remove(k) else disk[k] = v }, geminiKey = { "AIza" })
    private val calls = ArrayList<HttpCall>()
    private var answer: (HttpCall) -> HttpReply = { openAiReply("ok") }
    private var now = 0L
    private val spent = ArrayList<Double>()
    private val events = ArrayList<String>()
    private val router = ModelRouter(
        settings,
        { call ->
            calls += call
            answer(call)
        },
        clock = { now },
        onEvent = { kind, detail -> events += "$kind $detail" },
        onSpend = { spent += it }
    )
    private val builtIn = OperatorBrain { _, _ -> "built-in" }
    private fun brain(role: Role = Role.OPERATOR, deep: () -> Boolean = { false }) = RoutedBrain(router, role, builtIn, deep)

    private val groq = ModelRef("groq", "fast")
    private val router2 = ModelRef("openrouter", "a/free")

    private fun setUp() {
        settings.setKey("groq", "gsk")
        settings.setKey("openrouter", "sk-or")
        settings.setModels("openrouter", listOf(Model("a/free", inputPrice = 0.0, outputPrice = 0.0, vision = true)))
        settings.setModels("groq", listOf(Model("fast", inputPrice = 1.0, outputPrice = 3.0, vision = false)))
    }

    @Test fun nothingChosenMeansTheBuiltInModel() = runTest {
        assertEquals("built-in", brain().decide("x", null))
        assertTrue(calls.isEmpty())
    }

    @Test fun theChosenModelIsUsedAndItsCostRecorded() = runTest {
        setUp()
        settings.choose(Role.OPERATOR, groq)
        assertEquals("ok", brain().decide("x", null))
        assertEquals("https://api.groq.com/openai/v1/chat/completions", calls.single().url)
        assertEquals("Bearer gsk", calls.single().headers["Authorization"])
        assertEquals(0.004, spent.single(), 1e-9)
        val used = settings.usage().getValue("groq::fast")
        assertEquals(1, used.requests)
        assertEquals(2000, used.inputTokens + used.outputTokens)
    }

    @Test fun aFailedModelFallsBackAndRests() = runTest {
        setUp()
        settings.choose(Role.OPERATOR, groq)
        settings.choose(Role.FALLBACK, router2)
        answer = { if ("groq" in it.url) HttpReply(429, "slow down, sk-secret") else openAiReply("second") }
        assertEquals("second", brain().decide("x", null))
        calls.clear()
        assertEquals("second", brain().decide("x", null))
        assertEquals("the limited model is tried last for a while", 1, calls.size)
        assertTrue(events.toString(), events.any { "groq" in it && "429" in it })
        assertTrue(events.none { "sk-secret" in it })
        now += ModelRouter.REST_MS + 1
        calls.clear()
        brain().decide("x", null)
        assertEquals(2, calls.size)
    }

    @Test fun rolesPickTheirOwnModelAndBlindModelsSkipScreenshots() = runTest {
        setUp()
        settings.choose(Role.OPERATOR, groq)
        settings.choose(Role.REASONING, router2)
        var deep = false
        brain { deep }.decide("x", null)
        deep = true
        brain { deep }.decide("x", null)
        assertEquals(listOf(true, false), calls.map { "groq" in it.url })
        calls.clear()
        deep = false
        assertEquals("a model known to have no vision is not sent a screenshot", "built-in", brain().decide("x", byteArrayOf(1)))
        settings.choose(Role.VISION, router2)
        assertEquals("ok", brain().decide("x", byteArrayOf(1)))
        assertTrue("openrouter" in calls.single().url)
    }

    @Test fun freeOnlyNeverFallsBackToAnythingPaid() = runTest {
        setUp()
        settings.freeOnly = true
        settings.choose(Role.OPERATOR, router2)
        settings.choose(Role.FALLBACK, groq)
        answer = { HttpReply(500, "") }
        try {
            brain().decide("x", null)
            fail("there is nothing free left to try")
        } catch (e: IOException) {
            assertTrue(calls.all { "openrouter" in it.url })
        }
        settings.choose(Role.OPERATOR, ModelRef("openrouter", "unlisted"))
        calls.clear()
        try {
            brain().decide("x", null)
            fail("an unknown price is not free")
        } catch (e: IOException) {
            assertTrue(e.message!!, "Free-only" in e.message!!)
            assertTrue(calls.isEmpty())
        }
    }

    @Test fun privateOnlyStaysOnTheUsersOwnHardware() = runTest {
        setUp()
        settings.privateOnly = true
        settings.choose(Role.OPERATOR, groq)
        try {
            brain().decide("x", null)
            fail("nothing private is set")
        } catch (e: IOException) {
            assertTrue(calls.isEmpty())
        }
        settings.setBaseUrl("ollama", "http://192.168.1.4:11434/v1")
        settings.choose(Role.FALLBACK, ModelRef("ollama", "llama"))
        assertEquals("ok", brain().decide("x", null))
        assertEquals("http://192.168.1.4:11434/v1/chat/completions", calls.single().url)
        assertEquals("your own hardware costs nothing here", 0.0, spent.single(), 0.0)
    }

    @Test fun anUnusableProviderIsNeverCalled() = runTest {
        settings.choose(Role.OPERATOR, groq) // no key
        assertEquals("built-in", brain().decide("x", null))
        settings.setBaseUrl("custom", "http://public.example.com/v1")
        settings.choose(Role.OPERATOR, ModelRef("custom", "m"))
        assertEquals("built-in", brain().decide("x", null))
        assertTrue(calls.isEmpty())
    }

    @Test fun discoveryCachesTheListAndReportsRefusals() = runTest {
        setUp()
        answer = { HttpReply(200, """{"data":[{"id":"m1"}]}""") }
        assertEquals(listOf("m1"), router.discover(Providers.find("groq")!!).map { it.id })
        assertEquals(listOf("m1"), settings.models("groq").map { it.id })
        settings.setBaseUrl("ollama", "http://localhost:11434/v1")
        assertTrue("local models are free", router.discover(Providers.find("ollama")!!).single().free)
        answer = { HttpReply(401, "bad key sk-secret") }
        try {
            router.discover(Providers.find("groq")!!)
            fail()
        } catch (e: ModelException) {
            assertTrue(e.message!!, "key" in e.message!! && "sk-secret" !in e.message!!)
        }
    }
}
