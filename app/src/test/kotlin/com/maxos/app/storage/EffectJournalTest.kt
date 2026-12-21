package com.maxos.app.storage

import com.maxos.app.agent.ToolResult
import com.maxos.app.agent.ToolStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectJournalTest {
    private var saved = emptyList<EffectRecord>()
    private var clock = 1_000L
    private var ids = 0

    private fun open(saveOk: Boolean = true) = EffectJournal(
        initial = saved,
        save = { next ->
            if (saveOk) saved = next
            saveOk
        },
        now = { clock },
        newId = { "e${++ids}" }
    )

    @Test fun restartDoesNotReplayAnInterruptedEffect() = runTest {
        var calls = 0
        val original = open()
        try {
            original.run(EffectRequest(tool = "calendar.add")) {
                assertTrue(saved.single().let { it.state == EffectState.PENDING && it.tool == "calendar.add" })
                calls++
                throw CancellationException()
            }
        } catch (_: CancellationException) {
            assertTrue(original.needsReview.value)
        }
        val restarted = open()
        val blocked = restarted.run {
            calls++
            ToolResult.done("unexpected")
        }
        assertEquals(ToolStatus.BLOCKED, blocked.status)
        restarted.reviewed()
        assertEquals(1, calls)
        assertFalse(open().needsReview.value)
    }

    @Test fun failedCommitPreventsAnyDispatch() = runTest {
        val journal = open(saveOk = false)
        assertEquals(ToolStatus.BLOCKED, journal.run { error("should never run") }.status)
        assertTrue(journal.needsReview.value)
        assertTrue(journal.history.value.isEmpty())
    }

    @Test fun successfulAndAmbiguousOutcomesPersistDifferently() = runTest {
        open().run { ToolResult.done("receipt") }
        assertFalse(open().needsReview.value)
        assertEquals(EffectState.COMPLETED, saved.single().state)
        assertEquals("done", saved.single().observed)

        open().run { ToolResult.failed("timeout") }
        assertTrue(open().needsReview.value)
        assertEquals(2, saved.size)
        assertEquals(EffectState.UNCERTAIN, saved.last().state)
        assertEquals("failed", saved.last().observed)
    }

    @Test fun recordCarriesToolTaskExpectedStateAndTimestamp() = runTest {
        clock = 42_000L
        val done = open().run(
            EffectRequest(tool = "calendar.add", taskId = "t7", expected = "calendar event added")
        ) { ToolResult.done("Saved") }
        assertEquals(ToolStatus.DONE, done.status)
        val r = saved.single()
        assertEquals("e1", r.id)
        assertEquals("calendar.add", r.tool)
        assertEquals("t7", r.taskId)
        assertEquals("calendar event added", r.expected)
        assertEquals("done", r.observed)
        assertEquals(EffectState.COMPLETED, r.state)
        assertEquals(42_000L, r.at)
    }

    @Test fun ambiguousOutcomeReturnsFailureEvenIfToolReportedDone() = runTest {
        val result = open().run { ToolResult(ToolStatus.IN_PROGRESS, "still working") }
        assertEquals(ToolStatus.FAILED, result.status)
        assertEquals(EffectState.UNCERTAIN, saved.single().state)
        assertTrue(open().needsReview.value)
    }

    @Test fun reviewedClearsOnlyTheChosenRecord() = runTest {
        saved = listOf(
            EffectRecord("e1", "tap", EffectState.UNCERTAIN, 1L, expected = "first"),
            EffectRecord("e2", "tap", EffectState.PENDING, 2L, expected = "second")
        )
        val journal = open()
        assertTrue(journal.reviewed("e1"))
        assertEquals(EffectState.FAILED, saved.first { it.id == "e1" }.state)
        assertEquals("reviewed", saved.first { it.id == "e1" }.observed)
        assertEquals(EffectState.PENDING, saved.first { it.id == "e2" }.state)
        assertEquals("second", saved.first { it.id == "e2" }.expected)
        assertTrue(journal.needsReview.value)
        assertTrue(journal.reviewed())
        assertEquals(EffectState.FAILED, saved.first { it.id == "e2" }.state)
        assertFalse(journal.needsReview.value)
    }

    @Test fun settledHistoryIsBoundedButUnresolvedRecordsAreKept() = runTest {
        val journal = open()
        repeat(EffectJournal.MAX_RECORDS + 5) {
            clock++
            journal.run { ToolResult.done("ok") }
        }
        assertEquals(EffectJournal.MAX_RECORDS, saved.size)
        journal.run { ToolResult.failed("timeout") }
        assertEquals(EffectJournal.MAX_RECORDS, saved.size)
        val unresolved = saved.filter { it.unresolved }
        assertEquals(1, unresolved.size)
        assertEquals(EffectState.UNCERTAIN, unresolved.single().state)
        assertEquals(EffectJournal.MAX_RECORDS - 1, saved.count { it.state == EffectState.COMPLETED })
        assertTrue(journal.reviewed())
        assertEquals(EffectJournal.MAX_RECORDS, saved.size)
        assertFalse(saved.any { it.unresolved })
        val next = journal.run { ToolResult.done("ok") }
        assertEquals(ToolStatus.DONE, next.status)
        assertEquals(EffectJournal.MAX_RECORDS, saved.size)
        assertFalse(journal.needsReview.value)
    }

    @Test fun storedPendingAndLegacyMarkerBecomeUncertainOnce() {
        val pending = EffectRecord("e1", "tap", EffectState.PENDING, 10L, expected = "send")
        val loaded = EffectJournal.loadRecords(EffectJournal.encodeRecords(listOf(pending)), legacyMarker = false)
        assertEquals(1, loaded.size)
        assertEquals(EffectState.UNCERTAIN, loaded.single().state)
        assertEquals("interrupted before finishing", loaded.single().observed)
        assertEquals("send", loaded.single().expected)

        val legacy = EffectJournal.loadRecords(null, legacyMarker = true)
        assertEquals(EffectState.UNCERTAIN, legacy.single().state)
        assertEquals("unknown", legacy.single().tool)

        assertTrue(EffectJournal.loadRecords("not json", legacyMarker = false).isEmpty())
        val settled = EffectRecord("e2", "tap", EffectState.COMPLETED, 10L)
        val mixed = EffectJournal.loadRecords(EffectJournal.encodeRecords(listOf(settled)), legacyMarker = true)
        assertEquals(2, mixed.size)
        assertTrue(mixed.any { it.id == "e2" && it.state == EffectState.COMPLETED })
        assertTrue(mixed.any { it.unresolved && it.tool == "unknown" })
    }

    @Test fun serializationRoundTripsRecords() {
        val records = listOf(
            EffectRecord("e1", "tap", EffectState.PENDING, 10L, taskId = "t1", expected = "send", observed = null),
            EffectRecord("e2", "calendar.add", EffectState.FAILED, 20L)
        )
        val restored = EffectJournal.decodeRecords(EffectJournal.encodeRecords(records))
        assertEquals(records, restored)
    }
}
