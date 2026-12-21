package com.maxos.app.storage

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScreenPromptsTest {
    private val prompts = ScreenPrompts()
    private val shown = ArrayList<String>()

    @Test fun theUsersAnswerReachesTheCaller() = runTest {
        val gate = PromptAuthGate(prompts, { shown += it })
        for (answer in listOf(true, false)) {
            val result = async { gate.authenticate() }
            runCurrent()
            assertTrue(prompts.busy)
            prompts.answer(shown.last(), answer)
            assertEquals(answer, result.await())
            assertFalse(prompts.busy)
        }
    }

    @Test fun silenceAndAScreenThatCannotOpenAreRefusals() = runTest {
        assertFalse(PromptAuthGate(prompts, {}, timeoutMs = 1_000).authenticate())
        assertFalse(PromptAuthGate(prompts, { error("blocked from the background") }).authenticate())
        assertFalse(prompts.busy)
    }

    @Test fun oneAnswerCannotApproveTwoThings() = runTest {
        val gate = PromptAuthGate(prompts, { shown += it })
        val first = async { gate.authenticate() }
        runCurrent()
        assertFalse("a second request is refused while one is open", gate.authenticate())
        assertEquals(1, shown.size)
        prompts.answer(shown[0], true)
        assertTrue(first.await())
        val next = async { gate.authenticate() }
        runCurrent()
        prompts.answer(shown[0], true) // the old answer, arriving late
        runCurrent()
        assertFalse(next.isCompleted)
        prompts.answer(shown[1], false)
        assertFalse(next.await())
    }

    @Test fun thePromptIsClosedWhenTheCallerGivesUp() = runTest {
        var closed = 0
        val gate = PromptAuthGate(prompts, { token -> assertTrue(prompts.onClose(token) { closed++ }) })
        val waiting = async { gate.authenticate() }
        runCurrent()
        waiting.cancel()
        runCurrent()
        assertEquals(1, closed)
        assertFalse(prompts.busy)
        assertFalse("a prompt that opens too late is told to close", prompts.onClose("p1") {})
    }
}
