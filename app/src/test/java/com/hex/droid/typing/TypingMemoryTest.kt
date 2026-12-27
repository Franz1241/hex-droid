package com.hex.droid.typing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypingMemoryTest {
    @Test fun aSpellingIsCountedWhateverItsCapitalsAndKeepsItsNewestOne() {
        var list = emptyList<TypingMemory.Seen>()
        var count = 0
        for (word in listOf("tailscale", "Tailscale", "tailscale")) TypingMemory.see(list, "en", word).let { list = it.first; count = it.second }
        assertEquals(3, count)
        assertEquals(listOf(TypingMemory.Seen("en", "tailscale", 3)), list)
        // Another language's count is its own.
        assertEquals(1, TypingMemory.see(list, "es", "tailscale").second)
    }

    @Test fun theListsSurviveBeingStored() {
        val seen = listOf(TypingMemory.Seen("auto", "jajaja", 2), TypingMemory.Seen("en", "y'all", 1))
        assertEquals(seen, TypingMemory.seen(TypingMemory.encodeSeen(seen)))
        val rejected = listOf(TypingMemory.Rejected("en", "teh", "the", 2), TypingMemory.Rejected("es", "a ver", "haber", 1))
        assertEquals(rejected, TypingMemory.rejected(TypingMemory.encodeRejected(rejected)))
        assertEquals(emptyList<TypingMemory.Seen>(), TypingMemory.seen(null))
        assertEquals(emptyList<TypingMemory.Seen>(), TypingMemory.seen("broken\nen\tword\tmany"))
        assertEquals(emptyList<TypingMemory.Rejected>(), TypingMemory.rejected(""))
    }

    @Test fun onlyTheNewestAreKept() {
        var list = emptyList<TypingMemory.Seen>()
        for (i in 0 until TypingMemory.MAX_SEEN + 5) list = TypingMemory.see(list, "en", "word" + ('a' + i % 26) + ('a' + i / 26)).first
        assertEquals(TypingMemory.MAX_SEEN, list.size)
        assertFalse(list.any { it.word == "wordaa" })
    }

    @Test fun aCorrectionUndoneTwiceIsBlockedInItsLanguageOnly() {
        var list = TypingMemory.reject(emptyList(), "en", "Dont", "Don\u2019t")
        assertFalse(TypingMemory.blocks(list, listOf("en"), "dont", "don't"))
        list = TypingMemory.reject(list, "en", "dont", "don't")
        assertEquals(listOf(TypingMemory.Rejected("en", "dont", "don't", 2)), list)
        assertTrue(TypingMemory.blocks(list, listOf("auto", "en"), "DONT", "don\u2019t"))
        assertFalse(TypingMemory.blocks(list, listOf("es"), "dont", "don't"))
        assertEquals(2, TypingMemory.reject(list, "en", "dont", "don't").single().count)
    }

    @Test fun textThatWouldBreakALineIsNeverStored() {
        assertEquals(0, TypingMemory.see(emptyList(), "en", "a\tb").second)
        assertTrue(TypingMemory.reject(emptyList(), "en", "a\nb", "c").isEmpty())
        assertEquals(listOf("word"), TypingMemory.forget(TypingMemory.forget(emptyList(), "Word"), "word"))
    }
}
