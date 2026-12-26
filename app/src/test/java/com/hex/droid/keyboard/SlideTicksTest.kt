package com.hex.droid.keyboard

import org.junit.Assert.*
import org.junit.Test

class SlideTicksTest {
    @Test fun fastMotionLeavesAGapAndDoesNotQueueTicks() {
        val ticks = SlideTicks()
        assertTrue(ticks.due(0))
        for (ms in 1L..44L) assertFalse(ticks.due(ms))
        assertTrue(ticks.due(45))
        assertFalse(ticks.due(45))
        assertTrue(ticks.due(200))
        assertTrue(ticks.due(250))
    }
}
