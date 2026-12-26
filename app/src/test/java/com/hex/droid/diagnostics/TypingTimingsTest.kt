package com.hex.droid.diagnostics

import org.junit.Assert.*
import org.junit.Test

class TypingTimingsTest {
    private var now = 0L
    private val times = TypingTimings(3) { now * 1_000_000L }

    @Test fun holdWorkDrawAndActualCorrectionAreDistinct() {
        times.keyDown()
        now = 80
        times.lifted()
        now = 81
        times.begin()
        times.connection(read = true)
        times.connection(read = false)
        now = 82
        times.corrected()
        times.submitted(false)
        now = 84
        times.end()
        times.connection(read = true) // Selection callback outside the key.
        now = 93
        times.drawn()
        val report = times.report()
        assertTrue(report.contains("Down → engine (1) 84.00"))
        assertTrue(report.contains("Down → strip (1) 93.00"))
        assertTrue(report.contains("Lift → strip (1) 13.00"))
        assertTrue(report.contains("Space → fix committed (1) 2.00"))
        assertTrue(report.contains("Editor calls (1) 2 / 2 / 2"))
        assertTrue(report.contains("Editor reads (1) 1 / 1 / 1"))
    }

    @Test fun coalescedAndAbandonedEditsDoNotGetAnotherKeysDraw() {
        repeat(2) {
            times.begin(); times.submitted(true); times.end()
        }
        now = 5
        times.drawn()
        now = 110
        times.submitted(true); times.drawn()
        times.begin(); times.submitted(false); times.end()
        times.resetField(); times.drawn()
        assertEquals(listOf(-1L, 5_000_000L, -1L), times.samples().map { it.strip })
        assertEquals(listOf(-1L, 5_000_000L, -1L), times.samples().map { it.chip })
        assertFalse(times.report().contains("fix committed"))
    }

    @Test fun ringOnlyReportsLastKeysAndResetsAllCounters() {
        repeat(5) { i ->
            times.begin()
            if (i < 2) { times.corrected(); times.connection(true) }
            now += i + 1
            times.end()
        }
        assertEquals(listOf(3L, 4L, 5L), times.samples().map { it.engine / 1_000_000 })
        val report = times.report()
        assertTrue(report.contains("Lift → engine (3) 4.00 / 5.00 / 5.00"))
        assertTrue(report.contains("Editor calls (3) 0 / 0 / 0"))
        assertFalse(report.contains("fix committed"))
    }
}
