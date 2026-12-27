package com.hex.droid.typing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordUseTest {
    private fun WordUse.times(n: Int, word: String, previous: String? = null) = repeat(n) { used(word, previous) }

    @Test fun completionsAreYourMostUsedWordsOnceTypedThreeTimes() {
        val use = WordUse()
        use.times(2, "computer"); use.times(5, "Computadora"); use.times(3, "compra"); use.times(9, "casa")
        assertEquals(listOf("computadora", "compra"), use.completions("com", 3))
        assertEquals(listOf("computadora"), use.completions("comp", 1))
        // The word itself is no completion of itself.
        assertEquals(emptyList<String>(), use.completions("compra", 3))
        assertEquals(listOf("casa" to 9, "computadora" to 5, "compra" to 3), use.top(10))
    }

    @Test fun nextWordsFollowTheWordBefore() {
        val use = WordUse()
        use.times(2, "días", "buenos"); use.times(3, "noches", "buenos"); use.used("tardes", "buenos")
        assertEquals(listOf("noches", "días"), use.next("Buenos", 3))
        assertEquals(emptyList<String>(), use.next("malos", 3))
    }

    @Test fun theCountsSurviveBeingStoredAndForgettingRemovesPairsToo() {
        val use = WordUse()
        use.times(4, "noches", "buenas"); use.times(3, "don't")
        val again = WordUse().also { it.decode(use.encode() + "garbage\nw\tBad Word\t3\t1\nw\tx\tmany\t1\n") }
        assertEquals(use.top(10), again.top(10))
        assertEquals(listOf("noches"), again.next("buenas", 3))
        again.forget("noches")
        assertEquals(emptyList<String>(), again.next("buenas", 3))
        assertEquals(listOf("don't" to 3), again.top(10))
        assertTrue(again.changed)
        again.clear()
        assertEquals(0, again.size)
    }

    @Test fun theLeastUsedGoWhenTheListIsFull() {
        val use = WordUse()
        use.times(5, "siempre")
        for (i in 0..WordUse.MAX_WORDS) use.used("w" + i.toString().map { 'a' + (it - '0') }.joinToString(""))
        assertTrue(use.size <= WordUse.MAX_WORDS)
        assertEquals(listOf("siempre" to 5), use.top(1))
    }

    @Test fun theLastWordOfTheTextIsFoundWithTheOneBeforeIt() {
        assertEquals(WordUse.Last("noches", "buenas", "Buenas noches"), WordUse.last("Buenas noches, "))
        assertEquals("don't", WordUse.last("I don\u2019t ")!!.word)
        // A mark between two words, or a line start, leaves no word before.
        assertNull(WordUse.last("Hola, mundo ")!!.previous)
        assertNull(WordUse.last("mundo")!!.previous)
        // Handles, paths and numbers are not words.
        assertNull(WordUse.last("mail me@example "))
        assertNull(WordUse.last("see example.com "))
        assertNull(WordUse.last("42 "))
        assertNull(WordUse.last("  "))
        assertNull(WordUse.last("a "))
    }
}
