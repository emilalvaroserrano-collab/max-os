package com.maxos.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ActivityLogTest {
    private val log = ActivityLog(capacity = 3)
    private val ledger = Ledger(clock = { 5L }, sink = log::add)

    @Test fun keepsTheNewestEntriesAcrossLedgersWithoutArgumentText() {
        ledger.record("type_text", "done", mapOf("text" to "secret words"))
        Ledger(clock = { 6L }, sink = log::add).record("tap", "failed", mapOf("target" to "n2"))
        assertEquals(listOf("tap", "type_text"), log.recent().map { it.tool })
        assertFalse(log.recent().joinToString().contains("secret words"))
    }

    @Test fun failedOperationsAreTheFailedAndBlockedOnes() {
        listOf("done", "failed", "blocked", "cancelled").forEach { ledger.record(it, it, emptyMap()) }
        assertEquals(listOf("blocked", "failed"), log.failed().map { it.status })
    }
}
