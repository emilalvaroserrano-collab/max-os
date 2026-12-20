package com.maxos.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedLogTest {
    @Test fun percentilesUseNearestRank() {
        val stats = SpeedLog.of((1L..100L).toList())
        assertEquals(100, stats.count)
        assertEquals(50, stats.p50)
        assertEquals(90, stats.p90)
        assertEquals(95, stats.p95)
        assertEquals(99, stats.p99)
    }

    @Test fun smallSamplesDoNotOverflow() {
        val one = SpeedLog.of(listOf(42))
        assertEquals(SpeedLog.Stats(1, 42, 42, 42, 42), one)
        val two = SpeedLog.of(listOf(10, 20))
        assertEquals(10, two.p50)
        assertEquals(20, two.p99)
    }

    @Test fun emptySamplesAreZero() {
        assertEquals(SpeedLog.Stats(0, 0, 0, 0, 0), SpeedLog.of(emptyList()))
    }

    @Test fun recordingKeepsTheLastFifty() {
        SpeedLog.reset()
        repeat(60) { SpeedLog.record("tap", it.toLong()) }
        assertEquals(SpeedLog.KEEP, SpeedLog.samples.value.size)
        assertEquals(10L, SpeedLog.samples.value.first().ms)
        assertEquals(59L, SpeedLog.samples.value.last().ms)
        SpeedLog.reset()
    }
}
