package com.hex.droid.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeLevelTest {
    @Test fun aQuietRoomStaysFlatAndSpeechMoves() {
        val level = ScopeLevel()
        // Room hum around rms .001 to .003, well under what MicCapture counts as voiced (.004).
        for (rms in listOf(.0005f, .001f, .002f, .003f, .0025f)) assertEquals(0f, level.of(rms), 0f)
        assertTrue(level.of(.02f) > .2f)
        assertTrue(level.of(.05f) > .6f)
        assertEquals(1f, level.of(.2f), 0f)
    }

    @Test fun aNoisyRoomSettlesFlatButHeldSpeechNeverDoes() {
        val fan = ScopeLevel()
        repeat(1500) { fan.of(.008f) }
        assertEquals(0f, fan.of(.008f), 0f)
        assertTrue(fan.of(.05f) > .3f)
        // A minute of unbroken loud speech: the floor stops rising, so the wave is still there.
        val talk = ScopeLevel()
        repeat(6000) { talk.of(.05f) }
        assertTrue(talk.of(.05f) > .3f)
        // Quiet again: the floor follows down at once.
        talk.of(.001f)
        assertTrue(talk.of(.02f) > .2f)
    }
}
